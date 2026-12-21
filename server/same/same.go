// Package same – ta pati radija kataloge daug kartų skirtingais pavadinimais (docs/server.md „Duplicates“).
//
// Radio Browser atviras, todėl viena stotis ten kartais įrašyta dešimtis kartų: „# TOP 100 CLUB CHARTS“, „#CLUB RADIO –
// DEIN DJ @ HOME“ … – visos veda į tą patį BreakZ.FM srautą.
// Skiriasi ir pavadinimas, ir adresas (`?ref=…`, breakz-high / breakz-2012-high), todėl tai matyti tik nuėjus
// iki galutinio adreso. Kas kelias dienas peržiūrimas katalogas, įtartinos stotys atidaromos (tik antraštės) ir
// sugrupuojamos. Jungiama tik tai, kas įrodoma: geriau likęs dublis, negu paslėpta kita stotis.
package same

import (
	"context"
	"encoding/json"
	"log/slog"
	"net/http"
	"net/url"
	"os"
	"regexp"
	"sort"
	"strings"
	"sync"
	"time"

	"radioza/server/jsonfile"
	"radioza/server/stations"
)

// Final – kur stoties adresas nuvedė.
type Final struct {
	URL        *url.URL
	Redirected bool
	Name       string // icy-name
}

type Config struct {
	File    string        // same.json
	Every   time.Duration // kas kiek peržiūrėti katalogą (72 val.)
	Client  *http.Client
	Catalog func(ctx context.Context, each func(stations.Station)) error
	Done    func(all []stations.Station, groups [][]string)    // po peržiūros – tas pats katalogas puslapiams (pages paketas)
	Need    func() bool                                        // peržiūrėti anksčiau laiko (trūksta puslapių rodyklės)
	Probe   func(ctx context.Context, u string) (Final, error) // testams; numatytai – probe
	Log     *slog.Logger
}

// Data – grupės (uuid pradžios po 13 ženklų): pirma – geriausias pavadinimas, toliau pagal populiarumą.
type Data struct {
	At     int64      `json:"at"`
	Groups [][]string `json:"groups"`
}

type Store struct {
	cfg Config
	mu  sync.Mutex
	d   Data
}

func New(cfg Config) *Store {
	if cfg.Every == 0 {
		cfg.Every = 72 * time.Hour
	}
	if cfg.Log == nil {
		cfg.Log = slog.New(slog.DiscardHandler)
	}
	s := &Store{cfg: cfg, d: Data{Groups: [][]string{}}}
	if s.cfg.Probe == nil {
		s.cfg.Probe = s.probe
	}
	return s
}

func (s *Store) Load() error {
	b, err := os.ReadFile(s.cfg.File)
	if os.IsNotExist(err) {
		return nil
	}
	if err != nil {
		return err
	}
	var d Data
	if err := json.Unmarshal(b, &d); err != nil {
		return err
	}
	if d.Groups == nil {
		d.Groups = [][]string{}
	}
	s.mu.Lock()
	s.d = d
	s.mu.Unlock()
	return nil
}

func (s *Store) Data() Data {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.d
}

// Run – peržiūri katalogą, kai duomenys pasensta; nepavykus bando vėl po valandos.
func (s *Store) Run(ctx context.Context) {
	t := time.NewTimer(2 * time.Minute) // po paleidimo pirmiau klausytojai
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
		}
		if time.Since(time.Unix(s.Data().At, 0)) >= s.cfg.Every || (s.cfg.Need != nil && s.cfg.Need()) {
			if err := s.Scan(ctx); err != nil && ctx.Err() == nil {
				s.cfg.Log.Warn("dubliai: peržiūra nepavyko", "klaida", err)
			}
		}
		t.Reset(time.Hour)
	}
}

// Scan – visa peržiūra; senas sąrašas lieka, kol naujas neparuoštas.
func (s *Store) Scan(ctx context.Context) error {
	t0 := time.Now()
	var all []stations.Station
	if err := s.cfg.Catalog(ctx, func(st stations.Station) { all = append(all, st) }); err != nil {
		return err
	}
	fin := map[int]Final{}
	first := candidates(all)
	s.probeAll(ctx, all, first, fin)
	second := related(all, first, fin)
	s.probeAll(ctx, all, second, fin)
	if err := ctx.Err(); err != nil {
		return err
	}
	d := Data{At: time.Now().Unix(), Groups: group(all, fin)}
	if s.cfg.File != "" {
		if err := jsonfile.WriteJSON(s.cfg.File, d, jsonfile.Shared); err != nil {
			return err
		}
	}
	s.mu.Lock()
	s.d = d
	s.mu.Unlock()
	if s.cfg.Done != nil {
		s.cfg.Done(all, d.Groups)
	}
	n := 0
	for _, g := range d.Groups {
		n += len(g)
	}
	s.cfg.Log.Info("dubliai: katalogas peržiūrėtas", "stočių", len(all), "tikrinta", len(first)+len(second), "atsakė", len(fin),
		"grupių", len(d.Groups), "jose", n, "truko", time.Since(t0).Round(time.Second))
	return nil
}

// ------------------------------------------------------------------ ką tikrinti

// candidates – stotys skirtingais adresais, kurie sutampa be „?…“: tas pats srautas su kita žyma arba kita stotis
// (`?ch=jazz`) – atskirti galima tik atidarius.
func candidates(all []stations.Station) []int {
	g := map[string][]int{}
	for i, st := range all {
		if u := parse(st.URL); u != nil {
			k := strings.ToLower(u.Host) + strings.TrimRight(u.Path, "/")
			g[k] = append(g[k], i)
		}
	}
	var out []int
	for _, l := range g {
		urls := map[string]bool{}
		for _, i := range l {
			urls[trimURL(all[i].URL)] = true
		}
		if len(urls) > 1 {
			out = append(out, l...)
		}
	}
	sort.Ints(out)
	return out
}

const maxRelated = 300 // didelių platformų (laut.fm, zeno.fm …) visų stočių netikriname

// related – kitos tų pačių domenų stotys, kur jau rasti dubliai (breakz-high ir vienišas radio.breakz.fm).
func related(all []stations.Station, done []int, fin map[int]Final) []int {
	seen := map[int]bool{}
	for _, i := range done {
		seen[i] = true
	}
	byKey := map[string][]int{}
	for i, f := range fin {
		k := finalKey(f)
		byKey[k] = append(byKey[k], i)
	}
	doms := map[string]bool{}
	for _, l := range byKey {
		if len(l) > 1 {
			for _, i := range l {
				doms[domain(all[i].URL)] = true
			}
		}
	}
	byDom := map[string][]int{}
	for i, st := range all {
		if d := domain(st.URL); doms[d] {
			byDom[d] = append(byDom[d], i)
		}
	}
	var out []int
	for _, l := range byDom {
		if len(l) > maxRelated {
			continue
		}
		for _, i := range l {
			if !seen[i] {
				out = append(out, i)
			}
		}
	}
	sort.Ints(out)
	return out
}

// ------------------------------------------------------------------ grupavimas

func group(all []stations.Station, fin map[int]Final) [][]string {
	parent := make([]int, len(all))
	for i := range parent {
		parent[i] = i
	}
	var find func(int) int
	find = func(i int) int {
		if parent[i] != i {
			parent[i] = find(parent[i])
		}
		return parent[i]
	}
	byKey := map[string]int{}
	join := func(k string, i int) {
		if j, ok := byKey[k]; ok {
			parent[find(i)] = find(j)
		} else {
			byKey[k] = i
		}
	}
	for i, st := range all {
		if u := parse(st.URL); u != nil {
			join("u:"+urlKey(u, false), i)
		}
		if f, ok := fin[i]; ok {
			join("f:"+finalKey(f), i)
		}
	}
	sets := map[int][]int{}
	for i := range all {
		r := find(i)
		sets[r] = append(sets[r], i)
	}
	out := [][]string{}
	for _, l := range sets {
		if len(l) < 2 {
			continue
		}
		icy := ""
		for _, i := range l {
			if n := goodName(fin[i].Name); n != "" {
				icy = n
				break
			}
		}
		// Tikrasis vardas (jį sako pati stotis) – pirmas, iš jų trumpiausias; kiti – pagal populiarumą.
		own := func(i int) bool { return icy != "" && strings.Contains(stations.Norm(all[i].Name), icy) }
		sort.Slice(l, func(a, b int) bool {
			x, y := all[l[a]], all[l[b]]
			ox, oy := own(l[a]), own(l[b])
			if ox != oy {
				return ox
			}
			if nx, ny := len(stations.Norm(x.Name)), len(stations.Norm(y.Name)); ox && nx != ny {
				return nx < ny
			}
			if x.Clicks != y.Clicks {
				return x.Clicks > y.Clicks
			}
			return x.UUID < y.UUID
		})
		ids := make([]string, len(l))
		for k, i := range l {
			ids[k] = short(all[i].UUID)
		}
		out = append(out, ids)
	}
	sort.Slice(out, func(a, b int) bool { return out[a][0] < out[b][0] })
	return out
}

// short – uuid pradžia (48 bitai, visame kataloge unikalu): sąrašas klientams trigubai mažesnis.
func short(id string) string { return strings.ToLower(id[:min(13, len(id))]) }

var digits = regexp.MustCompile(`\d+`)

// finalKey – galutinis srautas. Nukreipus į apkrovos skirstytuvo serverį (stream37 / stream48.radiohost.de) numeris
// nesvarbus, bet tik jei stotis pati pasako vardą – s1 ir s2 be vardo gali būti skirtingos radijos.
func finalKey(f Final) string {
	if n := goodName(f.Name); f.Redirected && n != "" {
		return urlKey(f.URL, true) + "|" + n
	}
	return urlKey(f.URL, false)
}

func urlKey(u *url.URL, anyServer bool) string {
	host := strings.ToLower(u.Host)
	if anyServer {
		p := strings.Split(u.Hostname(), ".")
		for i := 0; i < len(p)-2; i++ {
			p[i] = digits.ReplaceAllString(strings.ToLower(p[i]), "#")
		}
		host = strings.ToLower(strings.Join(p, "."))
		if port := u.Port(); port != "" {
			host += ":" + port
		}
	}
	k := host + strings.TrimRight(u.EscapedPath(), "/")
	if strings.HasSuffix(u.Hostname(), ".laut.fm") { // stotį nusako kelias; „?…“ laut.fm nenaudoja
		return k
	}
	var q []string
	for _, p := range strings.Split(u.RawQuery, "&") {
		if n, _, _ := strings.Cut(p, "="); p != "" && !tracking(n) {
			q = append(q, p)
		}
	}
	if len(q) == 0 {
		return k
	}
	sort.Strings(q)
	return k + "?" + strings.Join(q, "&")
}

// tracking – užklausos dalys, kurios srauto nekeičia: nuorodos žyma, statistika, laikini raktai.
func tracking(n string) bool {
	n = strings.ToLower(n)
	switch n {
	case "ref", "referer", "referrer", "aggregator", "_art", "sabc", "listeningsessionid", "dist":
		return true
	}
	return strings.HasPrefix(n, "utm_") || strings.HasPrefix(n, "upd-") || strings.HasPrefix(n, "aw_")
}

// goodName – stoties vardas be skyrybos; "" – nėra arba serverio numatytasis.
func goodName(s string) string {
	n := stations.Norm(s)
	switch n {
	case "NONAME", "UNNAMED", "UNNAMEDSERVER", "UNSPECIFIEDNAME", "UNSPECIFIED", "THISISMYSERVERNAME", "MYSTATIONNAME", "STATIONNAME",
		"DEFAULT", "DEFAULTSTREAM", "STREAM", "RADIO", "AUTODJ", "LIVE", "ICECAST", "SHOUTCAST", "SHOUTCASTSERVER", "UNKNOWN", "NULL", "MYRADIO", "TEST", "NA":
		return ""
	}
	if len(n) < 3 {
		return ""
	}
	return n
}

func parse(s string) *url.URL {
	u, err := url.Parse(strings.TrimSpace(s))
	if err != nil || u.Host == "" || (u.Scheme != "http" && u.Scheme != "https") {
		return nil
	}
	return u
}

func trimURL(s string) string {
	_, r, _ := strings.Cut(strings.TrimSpace(s), "://")
	return strings.ToLower(strings.TrimRight(r, "/"))
}

func domain(s string) string {
	u := parse(s)
	if u == nil {
		return ""
	}
	p := strings.Split(strings.ToLower(u.Hostname()), ".")
	return strings.Join(p[max(0, len(p)-2):], ".")
}
