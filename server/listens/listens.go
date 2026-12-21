// Package listens – klausymų statistika populiariausių stočių sąrašui (docs/server.md „Statistics and privacy“).
//
// Klausymas = vienas klausytojas tą parą vienos stoties klausėsi iš viso bent [Config.Min] (pagal nutylėjimą 10 min,
// galima per kelis prisijungimus). Tas pats klausytojas tą pačią stotį per parą skaičiuojamas vieną kartą. Klausytojo
// id (web slapukas, programos įrenginio id arba IP + naršyklė) laikomas tik kaip HMAC su paros druska; diske lieka
// tik stočių sumos, o paros druska ir jos maišos ištrinamos, kai baigiasi para.
package listens

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"errors"
	"log/slog"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"

	"radioza/server/jsonfile"
)

type Config struct {
	Dir      string         // "" – tik atmintyje (testai)
	Min      time.Duration  // klausymo riba; numatyta 10 min
	PerIP    int            // daugiausia klausymų iš vieno IP vienai stočiai per parą; numatyta 10
	Loc      *time.Location // paros riba; numatyta Europe/Vilnius
	KeepDays int            // kiek dienų laikoma atmintyje; numatyta 400
	Log      *slog.Logger
}

// Count – vienos stoties vienos dienos suma.
type Count struct {
	Name    string `json:"name,omitempty"`
	Country string `json:"country,omitempty"`
	Listens int    `json:"listens"` // klausytojai, klausę ≥ Min
	Seconds int64  `json:"seconds"` // visas klausymo laikas
}

// People – kiek skirtingų klausytojų tą parą klausėsi bent peopleMin (bet kurių stočių, iš viso). Tik skaičiai: kas jie –
// nežinoma, o tas pats žmogus telefonu ir naršykle – du.
type People struct {
	Web   int `json:"web"`
	App   int `json:"app"`
	Other int `json:"other"` // be slapuko ir įrenginio id: senos programos, kiti grotuvai
}

const peopleMin = 60 // s

type day map[string]*Count // stoties id → suma

// today – einamosios paros būsena, kurią reikia išsaugoti per serverio paleidimą iš naujo.
type today struct {
	Date  string           `json:"date"`
	Salt  []byte           `json:"salt"`
	Acc   map[string]int64 `json:"acc"`   // HMAC(klausytojas|stotis) → sekundės
	PerIP map[string]int   `json:"perIP"` // HMAC(IP|stotis) → įskaityti klausymai
	Who   map[string]int64 `json:"who"`   // HMAC(klausytojas) → sekundės iš viso
}

// session – vienas klausytojas vienoje stotyje. Kelios jo jungtys vienu metu (persijungiant, keli langai) skaičiuojamos
// kaip viena: laikas eina, kol atvira bent viena, todėl daug jungčių klausymo nepagreitina.
type session struct {
	listener, ip, station string
	since                 time.Time
	open                  int
}

// Stats – visos statistikos būsena; saugi naudoti iš kelių gijų.
type Stats struct {
	cfg   Config
	mu    sync.Mutex
	days  map[string]day
	folk  map[string]People // data → klausytojų skaičius
	cur   today
	open  map[string]*session // klausytojas|stotis
	dirty map[string]bool
	meta  map[string]Count // naujausias pavadinimas ir šalis
	top   map[string]cached
}

type cached struct {
	at time.Time
	v  Top
}

func New(cfg Config) *Stats {
	if cfg.Min <= 0 {
		cfg.Min = 10 * time.Minute
	}
	if cfg.PerIP <= 0 {
		cfg.PerIP = 10
	}
	if cfg.Loc == nil {
		cfg.Loc = time.UTC
	}
	if cfg.KeepDays <= 0 {
		cfg.KeepDays = 400
	}
	if cfg.Log == nil {
		cfg.Log = slog.New(slog.DiscardHandler)
	}
	return &Stats{cfg: cfg, days: map[string]day{}, folk: map[string]People{}, open: map[string]*session{}, dirty: map[string]bool{},
		meta: map[string]Count{}, top: map[string]cached{}}
}

func (s *Stats) date(t time.Time) string { return t.In(s.cfg.Loc).Format("2006-01-02") }

// Start – klausytojas prisijungė prie stoties srauto. Grąžina funkciją, kurią reikia iškviesti atsijungus.
func (s *Stats) Start(listener, ip, station, name, country string, now time.Time) (stop func(time.Time)) {
	key := listener + "|" + station
	s.mu.Lock()
	c := s.open[key]
	if c == nil {
		c = &session{listener: listener, station: station, since: now}
		s.open[key] = c
	}
	c.ip = ip
	c.open++
	if name != "" {
		s.meta[station] = Count{Name: name, Country: country}
	}
	s.mu.Unlock()
	var once sync.Once
	return func(t time.Time) {
		once.Do(func() {
			s.mu.Lock()
			defer s.mu.Unlock()
			s.flush(c, t)
			if c.open--; c.open == 0 {
				delete(s.open, key)
			}
		})
	}
}

// Tick – periodiškai (kas ~30 s): suskaičiuoja atvirų prisijungimų laiką ir įrašo pakeistas dienas.
func (s *Stats) Tick(now time.Time) {
	s.mu.Lock()
	for _, c := range s.open {
		s.flush(c, now)
	}
	s.mu.Unlock()
	s.Save()
}

// Close – serverio išjungimas: atviri prisijungimai įskaitomi ir viskas įrašoma.
func (s *Stats) Close(now time.Time) {
	s.Tick(now)
}

// flush – klausymo laikas nuo paskutinio skaičiavimo priskiriamas dabartinei parai. Kviesti su s.mu.
func (s *Stats) flush(c *session, now time.Time) {
	d := now.Sub(c.since)
	if d <= 0 {
		return
	}
	c.since = now
	s.roll(now)
	dd := s.dayOf(s.cur.Date)
	cnt := dd[c.station]
	if cnt == nil {
		cnt = &Count{}
		dd[c.station] = cnt
	}
	if m, ok := s.meta[c.station]; ok {
		cnt.Name, cnt.Country = m.Name, m.Country
	}
	sec := int64(d.Round(time.Second) / time.Second)
	cnt.Seconds += sec
	k := s.hash(c.listener + "|" + c.station)
	before := s.cur.Acc[k]
	s.cur.Acc[k] = before + sec
	min := int64(s.cfg.Min / time.Second)
	if before < min && before+sec >= min {
		ipk := s.hash("ip|" + c.ip + "|" + c.station)
		if s.cur.PerIP[ipk] < s.cfg.PerIP {
			s.cur.PerIP[ipk]++
			cnt.Listens++
		}
	}
	s.addPerson(c.listener, sec)
	s.dirty[s.cur.Date] = true
	s.dirty["today"] = true
}

// addPerson – paros klausytojas įskaitomas, kai jo visas laikas pasiekia peopleMin. Kviesti su s.mu.
func (s *Stats) addPerson(listener string, sec int64) {
	k := s.hash("who|" + listener)
	before := s.cur.Who[k]
	s.cur.Who[k] = before + sec
	if before >= peopleMin || before+sec < peopleMin {
		return
	}
	p := s.folk[s.cur.Date]
	switch {
	case strings.HasPrefix(listener, "w:"):
		p.Web++
	case strings.HasPrefix(listener, "c:"):
		p.App++
	default:
		p.Other++
	}
	s.folk[s.cur.Date] = p
	s.dirty["people"] = true
}

// roll – prasidėjus naujai parai pakeičiama druska ir išmetamos vakarykštės maišos.
func (s *Stats) roll(now time.Time) {
	d := s.date(now)
	if s.cur.Date == d {
		return
	}
	salt := make([]byte, 32)
	_, _ = rand.Read(salt)
	s.cur = today{Date: d, Salt: salt, Acc: map[string]int64{}, PerIP: map[string]int{}, Who: map[string]int64{}}
	s.dirty["today"] = true
	s.top = map[string]cached{}
	// Seni dienų duomenys atmintyje nebelaikomi (failai lieka).
	cut := now.In(s.cfg.Loc).AddDate(0, 0, -s.cfg.KeepDays).Format("2006-01-02")
	for k := range s.days {
		if k < cut {
			delete(s.days, k)
		}
	}
	// s.folk lieka visas – viena eilutė per parą.
}

func (s *Stats) hash(v string) string {
	m := hmac.New(sha256.New, s.cur.Salt)
	m.Write([]byte(v))
	return base64.RawURLEncoding.EncodeToString(m.Sum(nil)[:12])
}

func (s *Stats) dayOf(d string) day {
	dd := s.days[d]
	if dd == nil {
		dd = day{}
		s.days[d] = dd
	}
	return dd
}

// ------------------------------------------------------------------ populiariausios

type Entry struct {
	ID      string  `json:"id"`
	Name    string  `json:"name,omitempty"`
	Country string  `json:"country,omitempty"`
	Listens int     `json:"listens"`
	Hours   float64 `json:"hours"`
}

type Top struct {
	Period   string  `json:"period"`
	From     string  `json:"from"`
	To       string  `json:"to"`
	Updated  string  `json:"updated"`
	Min      int     `json:"minMinutes"`
	Stations []Entry `json:"stations"`
}

var Periods = map[string]int{"day": 1, "week": 7, "month": 30}

// Top – populiariausios per paskutines dienas (įskaitant šiandieną): pagal klausymus, lygiai – pagal laiką.
// Rodomos tik stotys, turinčios bent vieną klausymą. Rezultatas kešuojamas 1 min.
func (s *Stats) Top(period string, limit int, now time.Time) (Top, error) {
	n, ok := Periods[period]
	if !ok {
		return Top{}, errors.New("period: day, week arba month")
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if c, ok := s.top[period]; ok && now.Sub(c.at) < time.Minute {
		return trim(c.v, limit), nil
	}
	end := now.In(s.cfg.Loc)
	sum := map[string]*Entry{}
	for i := 0; i < n; i++ {
		d := end.AddDate(0, 0, -i).Format("2006-01-02")
		for id, c := range s.days[d] {
			e := sum[id]
			if e == nil {
				e = &Entry{ID: id}
				sum[id] = e
			}
			if e.Name == "" && c.Name != "" {
				e.Name, e.Country = c.Name, c.Country // naujausia diena pirmiau
			}
			e.Listens += c.Listens
			e.Hours += float64(c.Seconds) / 3600
		}
	}
	out := make([]Entry, 0, len(sum))
	for _, e := range sum {
		if e.Listens > 0 {
			e.Hours = float64(int(e.Hours*10+0.5)) / 10
			out = append(out, *e)
		}
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Listens != out[j].Listens {
			return out[i].Listens > out[j].Listens
		}
		if out[i].Hours != out[j].Hours {
			return out[i].Hours > out[j].Hours
		}
		return out[i].ID < out[j].ID
	})
	if len(out) > 200 {
		out = out[:200]
	}
	t := Top{Period: period, From: end.AddDate(0, 0, -(n - 1)).Format("2006-01-02"), To: end.Format("2006-01-02"),
		Updated: now.UTC().Format(time.RFC3339), Min: int(s.cfg.Min / time.Minute), Stations: out}
	s.top[period] = cached{now, t}
	return trim(t, limit), nil
}

func trim(t Top, limit int) Top {
	if limit > 0 && len(t.Stations) > limit {
		t.Stations = t.Stations[:limit]
	}
	return t
}

// Today – šiandienos suvestinė serverio būsenai (/v1/stats).
func (s *Stats) Today() map[string]any {
	s.mu.Lock()
	defer s.mu.Unlock()
	l, sec := 0, int64(0)
	for _, c := range s.days[s.cur.Date] {
		l += c.Listens
		sec += c.Seconds
	}
	return map[string]any{"date": s.cur.Date, "listens": l, "hours": float64(sec) / 3600, "stations": len(s.days[s.cur.Date]), "open": len(s.open)}
}

// People – klausytojų skaičius per paskutines n parų (data → skaičiai); /v1/stats.
func (s *Stats) People(n int, now time.Time) map[string]People {
	s.mu.Lock()
	defer s.mu.Unlock()
	cut := now.In(s.cfg.Loc).AddDate(0, 0, -(n - 1)).Format("2006-01-02")
	out := map[string]People{}
	for d, p := range s.folk {
		if d >= cut {
			out[d] = p
		}
	}
	return out
}

// ------------------------------------------------------------------ diskas

// Load – dienų failai (Dir/days/YYYY-MM-DD.json) ir šiandienos būsena (Dir/today.json).
func (s *Stats) Load(now time.Time) error {
	if s.cfg.Dir == "" {
		return nil
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	files, err := filepath.Glob(filepath.Join(s.cfg.Dir, "days", "*.json"))
	if err != nil {
		return err
	}
	cut := now.In(s.cfg.Loc).AddDate(0, 0, -s.cfg.KeepDays).Format("2006-01-02")
	for _, f := range files {
		d := filepath.Base(f[:len(f)-len(".json")])
		if d < cut {
			continue
		}
		var dd day
		if err := jsonfile.ReadJSON(f, &dd); err != nil {
			s.cfg.Log.Warn("statistika: blogas failas", "failas", f, "klaida", err)
			continue
		}
		s.days[d] = dd
		for id, c := range dd {
			if c.Name != "" { // failai surikiuoti pagal datą – lieka naujausias
				s.meta[id] = Count{Name: c.Name, Country: c.Country}
			}
		}
	}
	if err := jsonfile.ReadJSON(filepath.Join(s.cfg.Dir, "people.json"), &s.folk); err != nil && !os.IsNotExist(err) {
		s.cfg.Log.Warn("statistika: blogas failas", "failas", "people.json", "klaida", err)
	}
	if s.folk == nil {
		s.folk = map[string]People{}
	}
	var t today
	if err := jsonfile.ReadJSON(filepath.Join(s.cfg.Dir, "today.json"), &t); err == nil && t.Date == s.date(now) && len(t.Salt) == 32 {
		if t.Acc == nil {
			t.Acc = map[string]int64{}
		}
		if t.PerIP == nil {
			t.PerIP = map[string]int{}
		}
		if t.Who == nil {
			t.Who = map[string]int64{}
		}
		s.cur = t
	}
	s.roll(now)
	return nil
}

// Save – įrašo pasikeitusias dienas ir šiandienos būseną (atomiškai: laikinas failas + pervadinimas).
func (s *Stats) Save() {
	if s.cfg.Dir == "" {
		s.mu.Lock()
		s.dirty = map[string]bool{}
		s.mu.Unlock()
		return
	}
	s.mu.Lock()
	var files jsonfile.Batch
	for k := range s.dirty {
		var v any
		path := filepath.Join(s.cfg.Dir, "days", k+".json")
		switch k {
		case "today":
			v, path = s.cur, filepath.Join(s.cfg.Dir, "today.json")
		case "people":
			v, path = s.folk, filepath.Join(s.cfg.Dir, "people.json")
		default:
			v = s.days[k]
		}
		files.Add(path, v)
	}
	s.dirty = map[string]bool{}
	s.mu.Unlock()
	files.Write(jsonfile.Shared, func(path string, err error) {
		s.cfg.Log.Error("statistika: įrašyti nepavyko", "failas", path, "klaida", err)
	})
}
