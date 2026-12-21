// Package health – kurios stotys realiai negroja (docs/server.md „Dead stations“).
//
// Web ir Android praneša galutinį bandymo rezultatą (POST /v1/health): stotis pradėjo groti arba programa išbandė
// visus jos srautus ir pasidavė. Stotis laikoma neveikiančia, kai nuo paskutinio sėkmingo grojimo ji nepavyko bent
// [Config.MinFails] kartų per ne trumpesnį nei [Config.MinSpan] laiką (vienas blogas ryšys ar pertrauka stoties
// nepaslepia). Bet kam pavykus – iškart vėl rodoma. Po [Config.Forget] be naujų nesėkmių ji vėl rodoma; tada
// pirmas naujas nepavykęs bandymas ją vėl paslepia. Klausytojų id diske nelaikomi – tik stoties suvestinė.
package health

import (
	"encoding/json"
	"log/slog"
	"os"
	"sort"
	"sync"
	"time"

	"radioza/server/jsonfile"
)

type Config struct {
	File     string        // "" – tik atmintyje (testai)
	MinFails int           // numatyta 3
	MinSpan  time.Duration // numatyta 30 min
	Forget   time.Duration // numatyta 7 d.
	PerWho   time.Duration // to paties klausytojo nesėkmė tai stočiai skaičiuojama ne dažniau; numatyta 10 min
	Max      int           // daugiausia stočių įrašų; numatyta 100 000
	Log      *slog.Logger
}

// Rec – vienos stoties suvestinė (unix sekundės).
type Rec struct {
	OK    int64 `json:"ok,omitempty"`    // paskutinis sėkmingas grojimas
	Fails int   `json:"fails,omitempty"` // nesėkmės nuo paskutinio sėkmingo grojimo
	First int64 `json:"first,omitempty"` // pirmoji iš jų
	Last  int64 `json:"last,omitempty"`  // paskutinė
}

type Health struct {
	cfg   Config
	mu    sync.Mutex
	recs  map[string]*Rec
	seen  map[string]time.Time // klausytojas|stotis → paskutinė įskaityta nesėkmė (tik atmintyje)
	dirty bool
	dead  []string
	at    time.Time
}

func New(cfg Config) *Health {
	if cfg.MinFails <= 0 {
		cfg.MinFails = 3
	}
	if cfg.MinSpan <= 0 {
		cfg.MinSpan = 30 * time.Minute
	}
	if cfg.Forget <= 0 {
		cfg.Forget = 7 * 24 * time.Hour
	}
	if cfg.PerWho <= 0 {
		cfg.PerWho = 10 * time.Minute
	}
	if cfg.Max <= 0 {
		cfg.Max = 100_000
	}
	if cfg.Log == nil {
		cfg.Log = slog.New(slog.DiscardHandler)
	}
	return &Health{cfg: cfg, recs: map[string]*Rec{}, seen: map[string]time.Time{}}
}

// Report – stotis [id] pas klausytoją [who] pradėjo groti (ok) arba nepavyko visai.
func (h *Health) Report(who, id string, ok bool, now time.Time) {
	h.mu.Lock()
	defer h.mu.Unlock()
	r := h.recs[id]
	if r == nil {
		if !ok && len(h.recs) >= h.cfg.Max {
			return
		}
		r = &Rec{}
		h.recs[id] = r
	}
	t := now.Unix()
	if ok {
		if r.Fails > 0 && h.isDead(r, now) {
			h.cfg.Log.Info("stotis vėl groja", "stotis", id, "nesėkmių", r.Fails)
		}
		*r = Rec{OK: t}
	} else {
		k := who + "|" + id
		if last, ok := h.seen[k]; ok && now.Sub(last) < h.cfg.PerWho {
			return
		}
		h.seen[k] = now
		if r.Fails == 0 {
			r.First = t
		}
		r.Fails++
		r.Last = t
		if r.Fails == h.cfg.MinFails || h.isDead(r, now) && r.Fails%10 == 0 {
			h.cfg.Log.Info("stotis negroja", "stotis", id, "nesėkmių", r.Fails, "nepaslėpta", !h.isDead(r, now))
		}
	}
	h.dirty = true
	h.at = time.Time{} // sąrašas perskaičiuojamas
}

func (h *Health) isDead(r *Rec, now time.Time) bool {
	return r.Fails >= h.cfg.MinFails && r.Last-r.First >= int64(h.cfg.MinSpan/time.Second) &&
		now.Unix()-r.Last < int64(h.cfg.Forget/time.Second)
}

// Dead – šiuo metu neveikiančių stočių id (surikiuoti; perskaičiuojama ne dažniau kaip kas minutę).
func (h *Health) Dead(now time.Time) []string {
	h.mu.Lock()
	defer h.mu.Unlock()
	if !h.at.IsZero() && now.Sub(h.at) < time.Minute {
		return h.dead
	}
	out := []string{}
	for id, r := range h.recs {
		if h.isDead(r, now) {
			out = append(out, id)
		}
	}
	sort.Strings(out)
	h.dead, h.at = out, now
	return out
}

// Tick – seni įrašai ir klausytojų žymės išmetami, pakeitimai įrašomi.
func (h *Health) Tick(now time.Time) {
	h.mu.Lock()
	for k, t := range h.seen {
		if now.Sub(t) >= h.cfg.PerWho {
			delete(h.seen, k)
		}
	}
	old := now.Add(-4 * h.cfg.Forget).Unix()
	for id, r := range h.recs {
		if max(r.OK, r.Last) < old {
			delete(h.recs, id)
			h.dirty = true
		}
	}
	h.mu.Unlock()
	h.Save()
}

// Count – įrašų ir neveikiančių skaičius (/v1/stats).
func (h *Health) Count(now time.Time) map[string]int {
	dead := len(h.Dead(now))
	h.mu.Lock()
	defer h.mu.Unlock()
	return map[string]int{"tracked": len(h.recs), "dead": dead}
}

func (h *Health) Load() error {
	if h.cfg.File == "" {
		return nil
	}
	b, err := os.ReadFile(h.cfg.File)
	if os.IsNotExist(err) {
		return nil
	}
	if err != nil {
		return err
	}
	m := map[string]*Rec{}
	if err := json.Unmarshal(b, &m); err != nil {
		return err
	}
	h.mu.Lock()
	h.recs = m
	h.mu.Unlock()
	return nil
}

func (h *Health) Save() {
	h.mu.Lock()
	if !h.dirty || h.cfg.File == "" {
		h.dirty = false
		h.mu.Unlock()
		return
	}
	b, err := json.Marshal(h.recs)
	h.dirty = false
	h.mu.Unlock()
	if err == nil {
		err = jsonfile.Write(h.cfg.File, b, jsonfile.Shared)
	}
	if err != nil {
		h.cfg.Log.Error("stočių būklė: įrašyti nepavyko", "klaida", err)
		h.mu.Lock()
		h.dirty = true
		h.mu.Unlock()
	}
}
