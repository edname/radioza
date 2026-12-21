package relay

import (
	"context"
	"sync/atomic"
	"time"
)

// Geek režimas:
// stoties jungčių įvykiai, režimas, klausytojo atsilikimas. Tik rodymui – srauto neliečia.

// Event – viena jungtis prie stoties.
type Event struct {
	At      int64  `json:"at"`             // pradžia, unix ms
	Ms      int64  `json:"ms"`             // trukmė (vykstančiai – iki dabar)
	Kind    string `json:"kind"`           // flow – srautas eina, end – baigėsi, freeze – užšalo, grab – šokinėjimo gabalas, fail – nepavyko
	Got     int    `json:"got"`            // gauta garso baitų
	New     int    `json:"new"`            // iš jų nauji (po siuvimo)
	Overlap int    `json:"overlap"`        // persidengė su jau turėtu (praleista)
	Gap     bool   `json:"gap,omitempty"`  // nesusiūta – tarp gabalų trūkis
	Live    bool   `json:"live,omitempty"` // jungtis vis dar atvira
	Err     string `json:"err,omitempty"`
	Wait    int64  `json:"wait,omitempty"` // gabalas: ms iki pirmo garso baito (vėlavimas lemia, ar susius)
	Pos     int64  `json:"pos"`            // kur buferyje (baitais, kaip Head) prasideda šios jungties nauji baitai
}

// Geek – /v1/geek/{id} atsakymas.
type Geek struct {
	NowPlaying
	Now        int64    `json:"now"`  // serverio laikas, unix ms
	Mode       string   `json:"mode"` // normal, hop
	HopEveryMs int64    `json:"hopEveryMs"`
	ConnPerMin int      `json:"connPerMin"`
	Events     []Event  `json:"events"`              // paskutinės ~90 s, seniausia pirma
	YouLag     *float64 `json:"youLagSec,omitempty"` // tavo klausytojo vieta už buferio galo (dar neišsiųsta)
	Head       int64    `json:"head"`                // buferio galas baitais (nuo hub'o pradžios)
	You        *int64   `json:"you,omitempty"`       // iki kur tau jau išsiųsta (baitais, kaip Head) – web pagal tai rodo „čia girdi“
}

const maxEvents = 120

type listenerKey struct{}

// WithListener – kas klauso (main.listener), kad geek atsakyme būtų „tavo“ atsilikimas. Klientui negrąžinama.
func WithListener(ctx context.Context, who string) context.Context {
	return context.WithValue(ctx, listenerKey{}, who)
}

type lis struct {
	who string
	pos atomic.Int64
}

func (h *Hub) addEvent(e Event) {
	h.mu.Lock()
	h.events = append(h.events, e)
	if len(h.events) > maxEvents {
		h.events = append(h.events[:0], h.events[len(h.events)-maxEvents/2:]...)
	}
	h.mu.Unlock()
	h.observe(func(o Observer) { o.Conn(h.st, e) })
}

func (h *Hub) setMode(m string) {
	h.mu.Lock()
	h.mode = m
	h.mu.Unlock()
}

// Geek – būsena geek režimui; [who] – užklausos klausytojas (WithListener reikšmė).
func (h *Hub) Geek(who string) Geek {
	np := h.NowPlaying()
	_, head := h.ring.Bounds()
	bps := h.bytesPerSec()
	now := time.Now()
	g := Geek{NowPlaying: np, Now: now.UnixMilli(), Head: head, HopEveryMs: h.cfg.HopEvery.Milliseconds()}
	cut := now.Add(-90 * time.Second).UnixMilli()
	minute := now.Add(-time.Minute).UnixMilli()
	h.mu.Lock()
	g.Mode = h.mode
	if g.Mode == "" {
		g.Mode = "normal"
	}
	for _, e := range h.events {
		if e.At+e.Ms >= cut {
			g.Events = append(g.Events, e)
		}
		if e.At >= minute {
			g.ConnPerMin++
		}
	}
	if h.cur != nil {
		e := *h.cur
		e.Ms, e.Live = now.UnixMilli()-e.At, true
		g.Events = append(g.Events, e)
		if e.At >= minute {
			g.ConnPerMin++
		}
	}
	for l := range h.lis {
		if l.who == who && who != "" {
			lag := float64(head-l.pos.Load()) / bps
			if g.YouLag == nil || lag < *g.YouLag {
				p := l.pos.Load()
				g.YouLag, g.You = &lag, &p
			}
		}
	}
	h.mu.Unlock()
	if g.Events == nil {
		g.Events = []Event{}
	}
	return g
}
