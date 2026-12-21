package relay

import (
	"errors"
	"net/http"
	"strconv"
	"time"
)

// bytesPerSec – išmatuotas srauto greitis, kitaip deklaruotas, kitaip 128 kbps.
func (h *Hub) bytesPerSec() float64 {
	h.mu.Lock()
	defer h.mu.Unlock()
	if r := h.rate.perSec(); r > 0 {
		return r
	}
	if h.headerKbps > 0 {
		return float64(h.headerKbps) * 125
	}
	if h.st.Bitrate > 0 {
		return float64(h.st.Bitrate) * 125
	}
	return 128 * 125
}

// startPos – nuo kur siųsti naujam klausytojui: [sec] sekundžių atgal (kiek yra), kadro pradžioje.
func (h *Hub) startPos(sec float64) int64 {
	tail, head := h.ring.Bounds()
	from := max(tail, head-int64(h.bytesPerSec()*sec))
	start, b := h.ring.Slice(from, min(head, from+64<<10))
	h.mu.Lock()
	kind := h.kind
	h.mu.Unlock()
	if i, _ := Sync(b, 0, kind); i >= 0 {
		return start + int64(i)
	}
	return from
}

// Serve – klausytojo srautas: iš karto buferis (burst), toliau – gyvai.
// Tęsimas po trūkio: ?epoch=…&pos=… (iš ankstesnio atsakymo antraščių X-Radioza-Epoch / X-Radioza-Pos + gauti
// baitai) – jei tie baitai dar buferyje, siunčiama tiksliai nuo jų, be pertraukos ir be kartojimo.
func (h *Hub) Serve(w http.ResponseWriter, r *http.Request) {
	arrived := time.Now()
	var sum Listened
	select {
	case <-h.ready:
	default:
		sum.Cold = true // stoties duomenų dar nėra – laukiama prisijungimo prie stoties
	}
	select {
	case <-h.ready:
	case <-r.Context().Done():
		return
	case <-time.After(15 * time.Second):
		http.Error(w, "stotis neatsako", http.StatusGatewayTimeout)
		return
	}
	sum.ReadyMs = time.Since(arrived).Milliseconds()
	h.mu.Lock()
	state, err, ct := h.state, h.err, h.contentType
	if state != "failed" && state != "stopped" {
		h.listeners++
		h.used = true
	}
	h.mu.Unlock()
	if state == "failed" || state == "stopped" {
		if errors.Is(err, ErrHLS) {
			http.Error(w, "hls", http.StatusConflict)
		} else {
			http.Error(w, "stotis neveikia", http.StatusBadGateway)
		}
		return
	}
	defer func() {
		h.mu.Lock()
		h.listeners--
		h.lastUse = time.Now()
		h.mu.Unlock()
		h.publish(h.NowPlaying())
	}()
	h.publish(h.NowPlaying())

	pos, resumed := h.resumePos(r)
	if !resumed {
		pos = h.startPos(float64(h.cfg.BurstSec))
	}
	me := &lis{}
	me.who, _ = r.Context().Value(listenerKey{}).(string)
	me.pos.Store(pos)
	h.mu.Lock()
	if h.lis == nil {
		h.lis = map[*lis]struct{}{}
	}
	h.lis[me] = struct{}{}
	h.mu.Unlock()
	defer func() { h.mu.Lock(); delete(h.lis, me); h.mu.Unlock() }()
	w.Header().Set("Content-Type", ct)
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("X-Radioza-Epoch", h.epoch)
	w.Header().Set("X-Radioza-Pos", strconv.FormatInt(pos, 10))
	if resumed {
		w.Header().Set("X-Radioza-Resumed", "1")
	}
	w.WriteHeader(http.StatusOK)
	rc := http.NewResponseController(w)
	buf := make([]byte, 32<<10)
	began, lastData := time.Now(), time.Now()
	starve := func(now time.Time) {
		if g := now.Sub(lastData); g >= StarveMin {
			sum.Starved++
			sum.StarvedMs += g.Milliseconds()
		}
	}
	defer func() {
		starve(time.Now())
		sum.Dur = time.Since(began)
		h.observe(func(o Observer) { o.Listened(h.st, sum) })
	}()
	for {
		n, next, wait, err := h.ring.Read(pos, buf)
		if errors.Is(err, ErrOverrun) { // klientas per lėtas – peršokti į naujesnę vietą
			sum.Overruns++
			pos = h.startPos(2)
			continue
		}
		if n > 0 {
			now := time.Now()
			starve(now)
			lastData = now
			_ = rc.SetWriteDeadline(now.Add(30 * time.Second))
			if _, err := w.Write(buf[:n]); err != nil {
				return
			}
			_ = rc.Flush()
			pos, lastData = next, time.Now()
			me.pos.Store(pos)
			continue
		}
		if time.Since(lastData) > 60*time.Second { // stotis ilgai neatsigauna – klientas jungsis pats
			return
		}
		select {
		case <-wait:
		case <-h.ctx.Done():
			return
		case <-r.Context().Done():
			return
		case <-time.After(5 * time.Second):
		}
	}
}

// resumePos – kliento nurodyta pozicija, jei ji iš šio hub'o ir dar buferyje.
func (h *Hub) resumePos(r *http.Request) (int64, bool) {
	q := r.URL.Query()
	if q.Get("epoch") != h.epoch {
		return 0, false
	}
	pos, err := strconv.ParseInt(q.Get("pos"), 10, 64)
	tail, head := h.ring.Bounds()
	if err != nil || pos < tail || pos > head {
		return 0, false
	}
	return pos, true
}
