// Package quality – stočių darbo kokybė per parą (docs/server.md „Statistics and privacy“).
//
// Tikslas – matyti, kurios stotys stringa ir su kuo susiduria klausytojai.
//
// Dvi pusės:
//   - serveris (relėjus): jungtys prie stoties, nutrūkimai, užšalimai, šokinėjimo režimas, susiūti ir nesusiūti
//     gabalai, persidengimas, atsakymo laikas, klausytojams nebuvo ką siųsti;
//   - klausytojai (web, vėliau Android): kiek laukta iki garso, strigimai ir jų trukmė, kokybės sumažinimai,
//     pasidavimai – tai, ką žmogus iš tikrųjų girdėjo.
//
// Diske – tik stočių paros sumos (Dir/days/YYYY-MM-DD.json); klausytojų id nelaikomi (tik atmintyje, ribai).
package quality

import (
	"encoding/json"
	"log/slog"
	"math"
	"os"
	"path/filepath"
	"sort"
	"sync"
	"time"

	"radioza/server/jsonfile"
)

type Config struct {
	Dir      string         // "" – tik atmintyje (testai)
	Loc      *time.Location // paros riba; numatyta UTC
	KeepDays int            // numatyta 60
	PerWho   int            // daugiausia klausytojo pranešimų vienai stočiai per 10 min.; numatyta 30
	Log      *slog.Logger
}

// Hist – trukmių ar dydžių pasiskirstymas: krepšiai 0..Base, ..2·Base, ..4·Base, … (paskutinis – viskas, kas didesnė).
type Hist [10]int

func (h *Hist) Add(v, base float64) {
	i := 0
	for lim := base; v > lim && i < len(h)-1; lim *= 2 {
		i++
	}
	h[i]++
}

func (h *Hist) merge(o Hist) {
	for i := range h {
		h[i] += o[i]
	}
}

func (h Hist) n() int {
	n := 0
	for _, c := range h {
		n += c
	}
	return n
}

// Q – apytikslis kvantilis (krepšio viršutinė riba; paskutinio krepšio – 2× jo apatinė); 0, jei tuščia.
func (h Hist) Q(q, base float64) float64 {
	n := h.n()
	if n == 0 {
		return 0
	}
	need := int(math.Ceil(q * float64(n)))
	acc := 0
	for i, c := range h {
		acc += c
		if acc >= need {
			return base * math.Pow(2, float64(i))
		}
	}
	return base * math.Pow(2, float64(len(h)-1))
}

// Bazės: ms – 125 ms (…, 1 s, 2 s, … 32 s+); KB – 1 KB.
const (
	MsBase = 125.0
	KBBase = 1.0
)

// Day – vienos stoties vienos paros suma.
type Day struct {
	Name    string `json:"name,omitempty"`
	Country string `json:"country,omitempty"`

	// Serveris ↔ stotis
	Conns     int   `json:"conns,omitempty"`     // jungtys (įprastos ir šokinėjimo gabalai)
	ConnSec   int64 `json:"connSec,omitempty"`   // įprastų jungčių bendra trukmė
	Fails     int   `json:"fails,omitempty"`     // nepavyko prisijungti / negauta garso
	Drops     int   `json:"drops,omitempty"`     // įprasta jungtis nutrūko (klaida)
	Freezes   int   `json:"freezes,omitempty"`   // nauja jungtis užšalo po pirmų KB
	Wait      Hist  `json:"wait"`                // ms iki pirmo garso baito (MsBase)
	Hops      int   `json:"hops,omitempty"`      // kartai įjungtas šokinėjimo režimas
	HopSec    int64 `json:"hopSec,omitempty"`    // laikas šokinėjimo režime
	Grabs     int   `json:"grabs,omitempty"`     // šokinėjimo gabalai su garsu
	Gaps      int   `json:"gaps,omitempty"`      // iš jų nesusiūti (trūkis)
	Overlap   Hist  `json:"overlap"`             // gabalų persidengimas, KB (KBBase)
	Dead      int   `json:"dead,omitempty"`      // serveris pasidavė – stotis neveikia
	Listeners int   `json:"listeners,omitempty"` // klausytojų prisijungimai per serverį
	ListenSec int64 `json:"listenSec,omitempty"`
	Starved   int   `json:"starved,omitempty"`   // klausytojui ≥ 3 s nebuvo ką siųsti
	StarvedMs int64 `json:"starvedMs,omitempty"` // jų bendra trukmė
	Overruns  int   `json:"overruns,omitempty"`  // klausytojas per lėtas – peršokta į priekį
	Cold      int   `json:"cold,omitempty"`      // klausytojas atėjo, kai stoties duomenų serveryje dar nebuvo
	ColdMs    Hist  `json:"coldMs"`              // kiek tada laukta stoties (MsBase)
	Warmed    int   `json:"warmed,omitempty"`    // šildymui prijungta stotis (eilės kaimynė)
	WarmUsed  int   `json:"warmUsed,omitempty"`  // iš jų kas nors klausė

	// Klausytojai praneša (web; „r“ – per serverį, „d“ – tiesiogiai iš stoties)
	Starts    int   `json:"starts,omitempty"`
	StartsR   int   `json:"startsR,omitempty"`
	StartMs   Hist  `json:"startMs"` // nuo paspaudimo iki garso (MsBase)
	Stalls    int   `json:"stalls,omitempty"`
	StallsR   int   `json:"stallsR,omitempty"`
	StallMs   Hist  `json:"stallMs"`             // strigimo trukmė (MsBase)
	Restarts  int   `json:"restarts,omitempty"`  // strigo ilgiau nei 12 s – jungtasi iš naujo
	Lowered   int   `json:"lowered,omitempty"`   // sumažinta kokybė
	GaveUp    int   `json:"gaveUp,omitempty"`    // visi srautai nepavyko
	PlayedSec int64 `json:"playedSec,omitempty"` // klausytojų pranešta grojimo trukmė (strigimų dažniui)
}

func (d *Day) merge(o *Day) {
	if o.Name != "" {
		d.Name, d.Country = o.Name, o.Country
	}
	d.Conns += o.Conns
	d.ConnSec += o.ConnSec
	d.Fails += o.Fails
	d.Drops += o.Drops
	d.Freezes += o.Freezes
	d.Wait.merge(o.Wait)
	d.Hops += o.Hops
	d.HopSec += o.HopSec
	d.Grabs += o.Grabs
	d.Gaps += o.Gaps
	d.Overlap.merge(o.Overlap)
	d.Dead += o.Dead
	d.Listeners += o.Listeners
	d.ListenSec += o.ListenSec
	d.Starved += o.Starved
	d.StarvedMs += o.StarvedMs
	d.Overruns += o.Overruns
	d.Cold += o.Cold
	d.ColdMs.merge(o.ColdMs)
	d.Warmed += o.Warmed
	d.WarmUsed += o.WarmUsed
	d.Starts += o.Starts
	d.StartsR += o.StartsR
	d.StartMs.merge(o.StartMs)
	d.Stalls += o.Stalls
	d.StallsR += o.StallsR
	d.StallMs.merge(o.StallMs)
	d.Restarts += o.Restarts
	d.Lowered += o.Lowered
	d.GaveUp += o.GaveUp
	d.PlayedSec += o.PlayedSec
}

type day map[string]*Day

// Store – visų stočių paros sumos; saugi naudoti iš kelių gijų.
type Store struct {
	cfg   Config
	mu    sync.Mutex
	days  map[string]day
	dirty map[string]bool
	who   map[string]int // klausytojas|stotis → pranešimai šiame 10 min. lange (tik atmintyje)
	whoAt time.Time
}

func New(cfg Config) *Store {
	if cfg.Loc == nil {
		cfg.Loc = time.UTC
	}
	if cfg.KeepDays <= 0 {
		cfg.KeepDays = 60
	}
	if cfg.PerWho <= 0 {
		cfg.PerWho = 30
	}
	if cfg.Log == nil {
		cfg.Log = slog.New(slog.DiscardHandler)
	}
	return &Store{cfg: cfg, days: map[string]day{}, dirty: map[string]bool{}, who: map[string]int{}}
}

func (s *Store) date(t time.Time) string { return t.In(s.cfg.Loc).Format("2006-01-02") }

// Add – pakeisti stoties šiandienos sumą (name, country – jei žinomi).
func (s *Store) Add(id, name, country string, now time.Time, f func(*Day)) {
	if id == "" {
		return
	}
	k := s.date(now)
	s.mu.Lock()
	defer s.mu.Unlock()
	d := s.days[k]
	if d == nil {
		d = day{}
		s.days[k] = d
		s.prune(now)
	}
	c := d[id]
	if c == nil {
		c = &Day{}
		d[id] = c
	}
	if name != "" {
		c.Name, c.Country = name, country
	}
	f(c)
	s.dirty[k] = true
}

// Allow – ar priimti klausytojo pranešimą apie stotį (≤ PerWho per 10 min.; apsauga nuo šiukšlių).
func (s *Store) Allow(who, id string, now time.Time) bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	if now.Sub(s.whoAt) > 10*time.Minute {
		s.who, s.whoAt = map[string]int{}, now
	}
	k := who + "|" + id
	if s.who[k] >= s.cfg.PerWho {
		return false
	}
	s.who[k]++
	return true
}

func (s *Store) prune(now time.Time) {
	cut := now.In(s.cfg.Loc).AddDate(0, 0, -s.cfg.KeepDays).Format("2006-01-02")
	for k := range s.days {
		if k < cut {
			delete(s.days, k)
			if s.cfg.Dir != "" {
				_ = os.Remove(filepath.Join(s.cfg.Dir, "days", k+".json"))
			}
		}
	}
}

// Row – stoties suma per kelias dienas su išvestiniais rodikliais (GET /v1/quality).
type Row struct {
	ID string `json:"id"`
	Day
	// išvestiniai
	DropsPerHour  float64 `json:"dropsPerHour"`  // nutrūkimai + užšalimai per jungties valandą
	GapPct        float64 `json:"gapPct"`        // nesusiūtų gabalų dalis, %
	WaitP50       float64 `json:"waitP50"`       // ms
	WaitP90       float64 `json:"waitP90"`       // ms
	OverlapP50    float64 `json:"overlapP50"`    // KB
	StartP50      float64 `json:"startP50"`      // ms
	StartP90      float64 `json:"startP90"`      // ms
	StallsPerHour float64 `json:"stallsPerHour"` // klausytojų strigimai per grojimo valandą
	StallP50      float64 `json:"stallP50"`      // ms
	Score         float64 `json:"score"`         // kuo didesnis, tuo blogiau (rikiavimui)
}

// Report – stočių sumos per paskutines [days] paras (įskaitant šiandien), blogiausios pirmos.
func (s *Store) Report(days int, now time.Time) []Row {
	if days <= 0 {
		days = 1
	}
	from := now.In(s.cfg.Loc).AddDate(0, 0, -(days - 1)).Format("2006-01-02")
	sum := map[string]*Day{}
	s.mu.Lock()
	keys := make([]string, 0, len(s.days))
	for k := range s.days {
		if k >= from {
			keys = append(keys, k)
		}
	}
	sort.Strings(keys)
	for _, k := range keys {
		for id, d := range s.days[k] {
			t := sum[id]
			if t == nil {
				t = &Day{}
				sum[id] = t
			}
			t.merge(d)
		}
	}
	s.mu.Unlock()
	out := make([]Row, 0, len(sum))
	for id, d := range sum {
		r := Row{ID: id, Day: *d}
		if d.ConnSec > 0 {
			r.DropsPerHour = round1(float64(d.Drops+d.Freezes) / float64(d.ConnSec) * 3600)
		}
		if d.Grabs > 0 {
			r.GapPct = round1(float64(d.Gaps) / float64(d.Grabs) * 100)
		}
		r.WaitP50, r.WaitP90 = d.Wait.Q(.5, MsBase), d.Wait.Q(.9, MsBase)
		r.OverlapP50 = d.Overlap.Q(.5, KBBase)
		r.StartP50, r.StartP90 = d.StartMs.Q(.5, MsBase), d.StartMs.Q(.9, MsBase)
		if d.PlayedSec > 0 {
			r.StallsPerHour = round1(float64(d.Stalls) / float64(d.PlayedSec) * 3600)
		}
		r.StallP50 = d.StallMs.Q(.5, MsBase)
		// Svarbiausia – ką girdi žmonės (strigimai, pasidavimai), tada serverio trūkiai.
		r.Score = round1(float64(d.Stalls)*3 + float64(d.Restarts)*5 + float64(d.GaveUp)*5 + float64(d.Lowered)*2 +
			float64(d.Gaps)*2 + float64(d.Drops+d.Freezes) + float64(d.Fails)*0.5 + float64(d.Dead)*3 + float64(d.Starved))
		out = append(out, r)
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Score != out[j].Score {
			return out[i].Score > out[j].Score
		}
		return out[i].ListenSec > out[j].ListenSec
	})
	return out
}

func round1(v float64) float64 { return math.Round(v*10) / 10 }

// ------------------------------------------------------------------ diskas

// Load – dienų failai (Dir/days/YYYY-MM-DD.json).
func (s *Store) Load(now time.Time) error {
	if s.cfg.Dir == "" {
		return nil
	}
	files, err := filepath.Glob(filepath.Join(s.cfg.Dir, "days", "*.json"))
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	for _, f := range files {
		var d day
		b, err := os.ReadFile(f)
		if err == nil {
			err = json.Unmarshal(b, &d)
		}
		if err != nil {
			s.cfg.Log.Warn("kokybė: blogas failas", "failas", f, "klaida", err)
			continue
		}
		s.days[filepath.Base(f[:len(f)-len(".json")])] = d
	}
	s.prune(now)
	return nil
}

// Save – įrašo pasikeitusias dienas (laikinas failas + pervadinimas).
func (s *Store) Save() {
	s.mu.Lock()
	var files jsonfile.Batch
	for k := range s.dirty {
		if s.cfg.Dir != "" {
			files.Add(filepath.Join(s.cfg.Dir, "days", k+".json"), s.days[k])
		}
	}
	s.dirty = map[string]bool{}
	s.mu.Unlock()
	files.Write(jsonfile.Shared, func(path string, err error) {
		s.cfg.Log.Error("kokybė: įrašyti nepavyko", "failas", path, "klaida", err)
	})
}
