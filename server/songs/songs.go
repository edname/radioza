// Package songs – kiekvienos stoties neseniai grotų dainų istorija.
// Pildoma iš relėjaus „kas groja“ (jau išvalyti pavadinimai, relay.CleanTitle),
// todėl istorija yra tik tų stočių, kurias kas nors klausė ar šildė. Išlieka po perkrovimo (JSON failas).
//
// Kam: (1) „Neseniai grojo“ sąrašas web'e ir programoje; (2) stotims, kurios prisijungus pavadinimo nesiunčia iki
// kitos dainos (Ybrid „0R - …“, EPIC CLASSICAL…), klientai rodo paskutinę žinomą dainą su „prieš N min.“.
package songs

import (
	"encoding/json"
	"errors"
	"io/fs"
	"log/slog"
	"os"
	"sort"
	"sync"
	"time"

	"radioza/server/jsonfile"
)

// Item – viena daina: kada pirmą kartą išgirsta (unix ms) ir pavadinimas.
type Item struct {
	T     int64  `json:"t"`
	Title string `json:"title"`
}

type entry struct {
	Items []Item `json:"items"` // seniausia pirma
}

// Config – PerStation dainų stočiai (numatyta 20), Stations – kiek stočių laikyti (numatyta 5000; išmetamos seniausiai
// girdėtos), Repeat – per kiek laiko ta pati daina nelaikoma nauja (hub'ui persijungus ji ateina iš naujo; numatyta 20 min.).
type Config struct {
	File       string
	PerStation int
	Stations   int
	Repeat     time.Duration
	Log        *slog.Logger
}

type Store struct {
	cfg   Config
	mu    sync.Mutex
	m     map[string]*entry
	dirty bool
}

func New(cfg Config) *Store {
	if cfg.PerStation <= 0 {
		cfg.PerStation = 20
	}
	if cfg.Stations <= 0 {
		cfg.Stations = 5000
	}
	if cfg.Repeat <= 0 {
		cfg.Repeat = 20 * time.Minute
	}
	if cfg.Log == nil {
		cfg.Log = slog.Default()
	}
	return &Store{cfg: cfg, m: map[string]*entry{}}
}

// Add – stotis id pradėjo groti title (tuščias – praleidžiama).
func (s *Store) Add(id, title string, now time.Time) {
	if id == "" || title == "" {
		return
	}
	ms := now.UnixMilli()
	s.mu.Lock()
	defer s.mu.Unlock()
	e := s.m[id]
	if e == nil {
		e = &entry{}
		s.m[id] = e
	}
	if n := len(e.Items); n > 0 && e.Items[n-1].Title == title && ms-e.Items[n-1].T < s.cfg.Repeat.Milliseconds() {
		return
	}
	e.Items = append(e.Items, Item{T: ms, Title: title})
	if over := len(e.Items) - s.cfg.PerStation; over > 0 {
		e.Items = append([]Item(nil), e.Items[over:]...)
	}
	s.dirty = true
	if len(s.m) > s.cfg.Stations {
		s.pruneLocked()
	}
}

// Get – stoties dainos, naujausia pirma (kopija; nėra – tuščias).
func (s *Store) Get(id string) []Item {
	s.mu.Lock()
	defer s.mu.Unlock()
	e := s.m[id]
	if e == nil {
		return []Item{}
	}
	out := make([]Item, len(e.Items))
	for i, it := range e.Items {
		out[len(e.Items)-1-i] = it
	}
	return out
}

// pruneLocked – lieka 90 % ribos: išmetamos seniausiai girdėtos stotys.
func (s *Store) pruneLocked() {
	type kv struct {
		id string
		t  int64
	}
	all := make([]kv, 0, len(s.m))
	for id, e := range s.m {
		var t int64
		if n := len(e.Items); n > 0 {
			t = e.Items[n-1].T
		}
		all = append(all, kv{id, t})
	}
	sort.Slice(all, func(i, j int) bool { return all[i].t < all[j].t })
	for _, x := range all[:len(all)-s.cfg.Stations*9/10] {
		delete(s.m, x.id)
	}
}

// Load – nuskaito failą (nėra – tuščia istorija).
func (s *Store) Load() error {
	if s.cfg.File == "" {
		return nil
	}
	b, err := os.ReadFile(s.cfg.File)
	if errors.Is(err, fs.ErrNotExist) {
		return nil
	}
	if err != nil {
		return err
	}
	m := map[string]*entry{}
	if err := json.Unmarshal(b, &m); err != nil {
		return err
	}
	s.mu.Lock()
	s.m = m
	s.mu.Unlock()
	return nil
}

// Save – įrašo, jei pasikeitė (laikinas failas + pervadinimas).
func (s *Store) Save() {
	if s.cfg.File == "" {
		return
	}
	s.mu.Lock()
	if !s.dirty {
		s.mu.Unlock()
		return
	}
	b, err := json.Marshal(s.m)
	s.dirty = false
	s.mu.Unlock()
	if err == nil {
		err = jsonfile.Write(s.cfg.File, b, jsonfile.Shared)
	}
	if err != nil {
		s.cfg.Log.Error("dainų istorija: įrašyti nepavyko", "klaida", err)
	}
}
