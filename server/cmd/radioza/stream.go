package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"runtime"
	"strings"
	"time"

	"radioza/server/relay"
	"radioza/server/stations"
)

// Srautas ir „kas groja“ (docs/api.md, „Listening“).

func (a *app) stream(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	if !stations.ValidID(id) {
		http.Error(w, "blogas stoties id", http.StatusBadRequest)
		return
	}
	u := r.URL.Query().Get("u")
	if u != "" && !strings.HasPrefix(u, "http://") && !strings.HasPrefix(u, "https://") {
		http.Error(w, "blogas srauto adresas", http.StatusBadRequest)
		return
	}
	h, err := a.hubs.Get(r.Context(), id, u)
	switch {
	case errors.Is(err, stations.ErrNotFound):
		http.Error(w, "stotis nerasta", http.StatusNotFound)
		return
	case errors.Is(err, relay.ErrBusy):
		http.Error(w, err.Error(), http.StatusServiceUnavailable)
		return
	case err != nil:
		http.Error(w, "katalogas nepasiekiamas", http.StatusBadGateway)
		return
	}
	who, ip := a.listener(r)
	r = r.WithContext(relay.WithListener(r.Context(), who))
	st := h.Station()
	stop := a.listens.Start(who, ip, id, st.Name, st.Country, time.Now())
	defer func() { stop(time.Now()) }()
	h.Serve(w, r)
}

// geek – stoties relėjaus vidus geek režimui (web grotuvas, relay/geek.go): jungčių įvykiai, režimas, tavo vieta.
func (a *app) geek(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	if !stations.ValidID(id) {
		http.Error(w, "blogas stoties id", http.StatusBadRequest)
		return
	}
	h := a.hubs.Peek(id)
	if h == nil {
		w.Header().Set("Cache-Control", "no-store")
		writeJSON(w, map[string]any{"hub": false})
		return
	}
	who, _ := a.listener(r)
	w.Header().Set("Cache-Control", "no-store")
	writeJSON(w, h.Geek(who))
}

// now – „kas groja“ tik jau laikomoms stotims (naujų nejungia).
func (a *app) now(w http.ResponseWriter, r *http.Request) {
	ids, err := idsParam(r, 100)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	out := []relay.NowPlaying{}
	for _, id := range ids {
		if h := a.hubs.Peek(id); h != nil {
			out = append(out, h.NowPlaying())
		}
	}
	writeJSON(w, out)
}

// songHistory – stoties neseniai grotos dainos, naujausia pirma (songs paketas; nėra – tuščias sąrašas).
func (a *app) songHistory(w http.ResponseWriter, r *http.Request) {
	id := strings.ToLower(r.PathValue("id"))
	if !stations.ValidID(id) {
		http.Error(w, "blogas id", http.StatusBadRequest)
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	writeJSON(w, map[string]any{"id": id, "songs": a.songs.Get(id)})
}

// events – SSE: „kas groja“ ir būsenos pokyčiai pasirinktoms stotims.
func (a *app) events(w http.ResponseWriter, r *http.Request) {
	ids, err := idsParam(r, 100)
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	sub := a.hubs.Subscribe(ids)
	defer a.hubs.Unsubscribe(sub)
	w.Header().Set("Content-Type", "text/event-stream")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Accel-Buffering", "no")
	rc := http.NewResponseController(w)
	send := func(np relay.NowPlaying) bool {
		b, _ := json.Marshal(np)
		_ = rc.SetWriteDeadline(time.Now().Add(30 * time.Second))
		if _, err := fmt.Fprintf(w, "event: now\ndata: %s\n\n", b); err != nil {
			return false
		}
		return rc.Flush() == nil
	}
	_, _ = fmt.Fprint(w, "retry: 5000\n\n")
	for _, id := range ids {
		if h := a.hubs.Peek(id); h != nil && !send(h.NowPlaying()) {
			return
		}
	}
	_ = rc.Flush()
	beat := time.NewTicker(25 * time.Second)
	defer beat.Stop()
	for {
		select {
		case <-r.Context().Done():
			return
		case np := <-sub.C:
			if !send(np) {
				return
			}
		case <-beat.C:
			_ = rc.SetWriteDeadline(time.Now().Add(30 * time.Second))
			if _, err := fmt.Fprint(w, ": ping\n\n"); err != nil || rc.Flush() != nil {
				return
			}
		}
	}
}

// warm – pradėti laikyti stotis (eilės kaimynės, mėgstamos), kad paleidimas būtų iš karto su buferiu.
// ?ids=a,b&min=10 – numatytieji srautai; JSON {"min":10,"stations":[{"id","u"}]} – konkretūs kokybės variantai,
// kuriuos klientas gros (0.9.10; kitaip šildomas ne tas srautas ir startas vis tiek šaltas).
func (a *app) warm(w http.ResponseWriter, r *http.Request) {
	var ts []relay.Target
	minutes := atoi(r.URL.Query().Get("min"), 10)
	if strings.HasPrefix(r.Header.Get("Content-Type"), "application/json") {
		var req struct {
			Min      int            `json:"min"`
			Stations []relay.Target `json:"stations"`
		}
		if err := json.NewDecoder(io.LimitReader(r.Body, 64<<10)).Decode(&req); err != nil || len(req.Stations) > 20 {
			http.Error(w, "blogas formatas (iki 20 stočių)", http.StatusBadRequest)
			return
		}
		if req.Min > 0 {
			minutes = req.Min
		}
		for _, t := range req.Stations {
			t.ID = strings.ToLower(t.ID)
			if !stations.ValidID(t.ID) || len(t.URL) > 2048 ||
				(t.URL != "" && !strings.HasPrefix(t.URL, "http://") && !strings.HasPrefix(t.URL, "https://")) {
				http.Error(w, "blogas stoties id ar srautas", http.StatusBadRequest)
				return
			}
			ts = append(ts, t)
		}
	} else {
		ids, err := idsParam(r, 20)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		for _, id := range ids {
			ts = append(ts, relay.Target{ID: id})
		}
	}
	minutes = min(max(minutes, 1), 60)
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
		defer cancel()
		a.hubs.Warm(ctx, ts, time.Duration(minutes)*time.Minute)
	}()
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(http.StatusAccepted)
	writeJSON(w, map[string]any{"warming": len(ts), "minutes": minutes})
}

// top – GET /v1/top?period=day|week|month&limit=50: populiariausios pagal klausymus (≥ 10 min).
func (a *app) top(w http.ResponseWriter, r *http.Request) {
	p := r.URL.Query().Get("period")
	if p == "" {
		p = "week"
	}
	limit := atoi(r.URL.Query().Get("limit"), 50)
	if limit < 1 || limit > 200 {
		limit = 50
	}
	t, err := a.listens.Top(p, limit, time.Now())
	if err != nil {
		http.Error(w, err.Error(), http.StatusBadRequest)
		return
	}
	w.Header().Set("Cache-Control", "public, max-age=60")
	writeJSON(w, t)
}

func (a *app) stats(w http.ResponseWriter, r *http.Request) {
	var ms runtime.MemStats
	runtime.ReadMemStats(&ms)
	writeJSON(w, map[string]any{
		"version": version, "uptimeSec": int(time.Since(a.started).Seconds()),
		"goroutines": runtime.NumGoroutine(), "heapMB": ms.HeapAlloc >> 20,
		"stations": a.hubs.All(),
		"listens":  a.listens.Today(),
		"people":   a.listens.People(30, time.Now()),
		"accounts": a.accounts.Count(),
		"health":   a.health.Count(time.Now()),
		"quality":  len(a.quality.Report(1, time.Now())),
		"links":    a.links.Count(),
	})
}
