package relay

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"sort"
	"strings"
	"sync"
	"time"

	"radioza/server/stations"
)

// Resolver – stoties duomenys pagal uuid (stations.Resolver; testuose – netikras).
type Resolver interface {
	Station(ctx context.Context, id string) (stations.Station, error)
}

type Config struct {
	BufferSec int           // kiek sekundžių laikyti kiekvienos stoties buferyje
	BurstSec  int           // kiek sekundžių atiduoti klausytojui iš karto
	Idle      time.Duration // kiek laikyti stotį po paskutinio klausytojo
	MaxHubs   int           // apsauga nuo per daug vienu metu laikomų stočių
	// Užšalimas: stotis nesiunčia duomenų Stall (numatyta 15 s) – jungiamasi iš naujo. Kol nauja jungtis atsiuntė
	// mažiau nei YoungBytes (256 KB), užtenka YoungStall (4 s): kai kurių Rusijos stočių ryšiai su užsienio
	// duomenų centrais „užšąla“ po ~34 KB, bet ne visi – greičiau bandant greičiau randamas veikiantis (2026-12-04).
	Stall      time.Duration
	YoungStall time.Duration
	YoungBytes int
	// Užšąlanti stotis (Hub.hop): nauja trumpa jungtis kas HopEvery (1 s); jungtis baigta po HopQuiet (0,7 s)
	// tylos (pirmiems baitams + HopConnect); atsiuntusi HopHealthy (48 KB; užšąla ties ~34 KB) – neužšąla, grojama ja įprastai.
	HopEvery, HopQuiet, HopConnect time.Duration
	HopHealthy                     int
	Client                         *http.Client
	Log                            *slog.Logger
	Observer                       Observer // kokybės suvestinei (quality); nil – nerenkama
	// OnTitle – stotis pradėjo groti naują (išvalytą, netuščią) dainą – dainų istorijai (songs). Kviečiama ne po užraktu.
	OnTitle func(id, title string)
}

var ErrBusy = errors.New("per daug stočių vienu metu")

// Hubs – visos šiuo metu laikomos stotys ir „kas groja“ prenumeratoriai.
type Hubs struct {
	cfg   Config
	res   Resolver
	mu    sync.Mutex
	m     map[string]*Hub
	subs  map[*Sub]struct{}
	froze map[string]time.Time // stotis (id) → kada paskutinį kartą užšalo (tokių nešildome FrozeFor)
	noHLS map[string]time.Time // stotis (id) → kada jos HLS pasirodė nepalaikomas (MPEG-TS ir pan., hls.go)
}

// NoHLSFor – kiek laiko prisimenama, kad stoties HLS formato relėjus nemoka (klientai be savo HLS jos nerodo).
const NoHLSFor = 7 * 24 * time.Hour

// FrozeFor – kiek laiko nešildoma neseniai užšalusi stotis (šildant ji jungtųsi kas sekundę be klausytojų).
const FrozeFor = 6 * time.Hour

func NewHubs(cfg Config, res Resolver) *Hubs {
	s := &Hubs{cfg: cfg, res: res, m: map[string]*Hub{}, subs: map[*Sub]struct{}{}, froze: map[string]time.Time{}, noHLS: map[string]time.Time{}}
	go s.janitor()
	return s
}

// Get – stoties hub'as; jei jo nėra – sukuriamas ir pradeda jungtis prie stoties.
// [url] – konkretus stoties srautas (kokybės variantas); tuščias arba sutampantis su katalogo – numatytasis.
func (s *Hubs) Get(ctx context.Context, id, url string) (*Hub, error) {
	return s.get(ctx, id, url, false)
}

// get – [warm]: šildymui; pilnai užpildžius vietas šildymas nieko neišstumia (klausytojas – išstumia neklausomą).
func (s *Hubs) get(ctx context.Context, id, url string, warm bool) (*Hub, error) {
	id = strings.ToLower(id)
	if h := s.lookup(id, url); h != nil {
		return h, nil
	}
	st, err := s.res.Station(ctx, id)
	switch {
	case err == nil:
	case url != "":
		// Kataloge nėra (pvz. ištrinta) arba Radio Browser tuo metu neatsako (2026-12-05: visi serveriai HTTP 502 –
		// eilės kaimynė liko nešildyta) – adresą klientas žino, jungiamasi be katalogo (pavadinimas nežinomas).
		if !errors.Is(err, stations.ErrNotFound) {
			s.cfg.Log.Info("katalogas neatsako – jungiamasi kliento adresu", "id", id, "klaida", err)
		}
		st = stations.Station{UUID: id, URL: url}
	default:
		return nil, err
	}
	key := id
	if url != "" && url != st.URL && url != st.RawURL {
		key, st.URL = id+"|"+url, url
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if h := s.m[key]; h != nil && !h.stopped() {
		return h, nil
	}
	if len(s.m) >= s.cfg.MaxHubs && (warm || !s.evictLocked()) {
		return nil, ErrBusy
	}
	h := newHub(id, key, st, &s.cfg, s.publish)
	h.byWarm = warm
	h.onFreeze = func() {
		s.mu.Lock()
		s.froze[id] = time.Now()
		s.mu.Unlock()
	}
	h.onNoHLS = func(bad bool) {
		s.mu.Lock()
		if bad {
			s.noHLS[id] = time.Now()
		} else {
			delete(s.noHLS, id)
		}
		s.mu.Unlock()
	}
	s.m[key] = h
	go h.run()
	return h, nil
}

// NoHLS – stotys, kurių HLS relėjus nemoka (per NoHLSFor); GET /v1/dead „hls“.
func (s *Hubs) NoHLS(now time.Time) []string {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := []string{}
	for id, at := range s.noHLS {
		if now.Sub(at) > NoHLSFor {
			delete(s.noHLS, id)
			continue
		}
		out = append(out, id)
	}
	return out
}

func (s *Hubs) lookup(id, url string) *Hub {
	s.mu.Lock()
	defer s.mu.Unlock()
	if h := s.m[id]; h != nil && !h.stopped() && (url == "" || url == h.st.URL || url == h.st.RawURL) {
		return h
	}
	if h := s.m[id+"|"+url]; url != "" && h != nil && !h.stopped() {
		return h
	}
	return nil
}

// Peek – esamas stoties hub'as (jei keli srautai – labiausiai klausomas) arba nil; nekuriamas.
func (s *Hubs) Peek(id string) *Hub {
	id = strings.ToLower(id)
	s.mu.Lock()
	defer s.mu.Unlock()
	var best *Hub
	bestN := -1
	for _, h := range s.m {
		if h.id != id || h.stopped() {
			continue
		}
		h.mu.Lock()
		n := h.listeners
		h.mu.Unlock()
		if n > bestN {
			best, bestN = h, n
		}
	}
	return best
}

// evictLocked – vietą užleidžia seniausiai naudotas hub'as be klausytojų (pirmiausia – šildomi). Kviečiama su s.mu.
func (s *Hubs) evictLocked() bool {
	var victim string
	var oldest time.Time
	for k, h := range s.m {
		if h.stopped() {
			delete(s.m, k)
			return true
		}
		h.mu.Lock()
		n, last := h.listeners, h.lastUse
		h.mu.Unlock()
		if n == 0 && (victim == "" || last.Before(oldest)) {
			victim, oldest = k, last
		}
	}
	if victim == "" {
		return false
	}
	s.m[victim].log.Info("vietų nebėra – atjungiama neklausoma stotis")
	s.m[victim].Stop()
	delete(s.m, victim)
	return true
}

// Target – stotis ir konkretus jos srautas (kokybės variantas, kurį klientas gros; "" – numatytasis).
type Target struct {
	ID  string `json:"id"`
	URL string `json:"u,omitempty"`
}

// Warm – laikyti stotis paruoštas (buferis jau pilnas) iki [d]: eilės kaimynės (3 į priekį, 1 atgal), mėgstamos.
// Neseniai užšalusios (FrozeFor) nešildomos; vietų nebėra – šildymas praleidžiamas.
func (s *Hubs) Warm(ctx context.Context, ts []Target, d time.Duration) {
	until := time.Now().Add(d)
	for _, t := range ts {
		if ctx.Err() != nil {
			return
		}
		id := strings.ToLower(t.ID)
		s.mu.Lock()
		fr, ok := s.froze[id]
		if ok && time.Since(fr) > FrozeFor {
			delete(s.froze, id)
			ok = false
		}
		s.mu.Unlock()
		if ok {
			if h := s.lookup(id, t.URL); h != nil { // jau klausoma – tik pratęsti
				h.warm(until)
			}
			continue
		}
		h, err := s.get(ctx, id, t.URL, true)
		if err != nil {
			if !errors.Is(err, ErrBusy) {
				s.cfg.Log.Info("šildyti nepavyko", "id", id, "klaida", err)
			}
			continue
		}
		h.warm(until)
	}
}

func (s *Hubs) All() []NowPlaying {
	s.mu.Lock()
	hs := make([]*Hub, 0, len(s.m))
	for _, h := range s.m {
		hs = append(hs, h)
	}
	s.mu.Unlock()
	out := make([]NowPlaying, 0, len(hs))
	for _, h := range hs {
		out = append(out, h.NowPlaying())
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Name < out[j].Name })
	return out
}

func (s *Hubs) janitor() {
	for range time.Tick(30 * time.Second) {
		now := time.Now()
		s.mu.Lock()
		for id, h := range s.m {
			if h.stopped() {
				delete(s.m, id)
			} else if h.idle(now) {
				h.log.Info("niekas neklauso – atsijungiama")
				h.Stop()
				delete(s.m, id)
			}
		}
		s.mu.Unlock()
	}
}

// ------------------------------------------------------------------ „kas groja“ prenumerata

// Sub – vieno kliento (SSE) prenumerata pasirinktoms stotims.
type Sub struct {
	ids map[string]bool
	C   chan NowPlaying
}

func (s *Hubs) Subscribe(ids []string) *Sub {
	sub := &Sub{ids: map[string]bool{}, C: make(chan NowPlaying, 64)}
	for _, id := range ids {
		sub.ids[strings.ToLower(id)] = true
	}
	s.mu.Lock()
	s.subs[sub] = struct{}{}
	s.mu.Unlock()
	return sub
}

func (s *Hubs) Unsubscribe(sub *Sub) {
	s.mu.Lock()
	delete(s.subs, sub)
	s.mu.Unlock()
}

func (s *Hubs) publish(np NowPlaying) {
	s.mu.Lock()
	defer s.mu.Unlock()
	for sub := range s.subs {
		if sub.ids[np.ID] {
			select {
			case sub.C <- np:
			default: // lėtas klientas – praleidžiama (kitas įvykis atneš naujausią būseną)
			}
		}
	}
}
