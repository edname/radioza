package relay

import (
	"context"
	"fmt"
	"time"
)

// grabbed – vienos trumpos jungties (Hub.hop) rezultatas; c != nil – jungtis neužšalo ir vis dar atvira.
type grabbed struct {
	data []byte
	c    *conn
	err  error
	at   time.Time
	ms   int64
	wait int64 // ms nuo jungimosi pradžios iki pirmo garso baito
}

// grab – trumpa jungtis: skaito, kol duomenys ateina (HopQuiet tylos – pabaiga); atsiuntus HopHealthy – sveika.
func (h *Hub) grab(ctx context.Context, url string) (g grabbed) {
	at := time.Now()
	var wait int64
	defer func() { g.at, g.ms, g.wait = at, time.Since(at).Milliseconds(), wait }()
	c, err := h.connect(ctx, url, 0)
	if err != nil {
		return grabbed{err: err}
	}
	quiet := time.AfterFunc(h.cfg.HopQuiet+h.cfg.HopConnect, c.cancel) // pirmiems baitams – ilgiau
	defer quiet.Stop()
	var data []byte
	buf := make([]byte, 16<<10)
	for {
		n, err := c.rd.Read(buf)
		if n > 0 {
			if data == nil {
				wait = max(1, time.Since(at).Milliseconds())
			}
			data = append(data, buf[:n]...)
			quiet.Reset(h.cfg.HopQuiet)
			if len(data) >= h.cfg.HopHealthy {
				quiet.Stop()
				return grabbed{data: data, c: c}
			}
		}
		if err != nil {
			c.close()
			if len(data) == 0 {
				return grabbed{err: err}
			}
			return grabbed{data: data}
		}
	}
}

// hop – „užšąlanti“ stotis (kai kurių Rusijos stočių jungtys iš užsienio duomenų centrų gauna ~34 KB ir sustoja):
// kas HopEvery (1 s) nauja jungtis, jų Icecast burst'ai persidengia ~18 KB – [stitcher] juos susiuva į ištisinį
// srautą (klausytojas – keliomis sekundėmis vėliau). Matuota 2026-12-04: Liquid DnB Station, 5 jungtys po 1,5 s –
// kiekviena atnešė 22–25 KB naujo garso (≈ 128 kbps). Pasitaikius neužšąlančiai jungčiai – grojama ja įprastai.
func (h *Hub) hop(url string) (ok bool, err error) {
	h.setMode("hop")
	began, ended := time.Now(), false
	endHop := func() {
		if !ended {
			ended = true
			h.observe(func(o Observer) { o.Hop(h.st, time.Since(began)) })
		}
	}
	defer endHop()
	ctx, stop := context.WithCancel(h.ctx)
	defer stop()
	order := make(chan chan grabbed, 8) // iki 2,7 s laukiant atsakymo – kelios jungtys vienu metu
	go func() {
		defer close(order)
		t := time.NewTicker(h.cfg.HopEvery)
		defer t.Stop()
		for {
			ch := make(chan grabbed, 1)
			// jungtis – nuo hub'o konteksto, ne nuo ctx: sustabdžius šokinėjimą (drain) neužšalusi jungtis lieka gyva
			go func() { ch <- h.grab(h.ctx, url) }()
			select {
			case order <- ch:
			case <-ctx.Done():
				go func() { closeGrab(<-ch) }()
				return
			}
			select {
			case <-t.C:
			case <-ctx.Done():
				return
			}
		}
	}()
	drain := func() {
		stop()
		go func() {
			for ch := range order {
				closeGrab(<-ch)
			}
		}()
	}
	fails := 0
	var prev grabbed
	for ch := range order {
		g := <-ch
		if h.ctx.Err() != nil {
			closeGrab(g)
			drain()
			return ok, h.ctx.Err()
		}
		if len(g.data) == 0 {
			e := Event{At: g.at.UnixMilli(), Ms: g.ms, Kind: "fail"}
			if g.err != nil {
				e.Err = g.err.Error()
			}
			h.addEvent(e)
			if fails++; fails >= 5 {
				drain()
				return ok, fmt.Errorf("šokinėjimas nepavyko: %v", g.err)
			}
			continue
		}
		fails = 0
		h.stitch.start()
		_, pos := h.ring.Bounds()
		nw := h.write(g.data)
		if g.c == nil {
			nw += h.writeRaw(h.stitch.flush())
			h.addEvent(Event{At: g.at.UnixMilli(), Ms: g.ms, Kind: "grab", Got: len(g.data), New: nw, Overlap: len(g.data) - nw, Gap: h.stitch.gap, Wait: g.wait, Pos: pos})
		}
		if h.stitch.gap && prev.data != nil {
			// tyrimui (2026-12-04): ar trūkį lemia vėluojantis atsakymas, ar per trumpas ankstesnis gabalas
			h.log.Info("gabalas nesusiūtas", "po", g.at.Sub(prev.at).Round(time.Millisecond), "laukta_ms", g.wait,
				"ankstesnis_laukta_ms", prev.wait, "ankstesnis_kb", len(prev.data)/1024, "kb", len(g.data)/1024)
		}
		prev = g
		if !ok {
			ok = true
			h.live()
		}
		if g.c != nil {
			drain()
			h.log.Info("neužšąlanti jungtis – grojama įprastai")
			h.setMode("normal")
			endHop()
			defer g.c.close()
			_, err := h.pump(g.c, len(g.data), g.at, nw)
			return true, err
		}
	}
	return ok, h.ctx.Err()
}

func closeGrab(g grabbed) {
	if g.c != nil {
		g.c.close()
	}
}
