package relay

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"

	"radioza/server/stations"
)

// errYoungFreeze – nauja jungtis „užšalo“ po pirmų KB (žr. Config.YoungStall).
var errYoungFreeze = errors.New("jungtis užšalo")

// ErrHLS – šio HLS (.m3u8) srauto relėjus nepalaiko (MPEG-TS, fMP4, šifruotas – hls.go): klientas groja tiesiai.
var ErrHLS = errors.New("HLS srautas – groti tiesiai")

// NowPlaying – stoties būsena ir „kas groja“ (ICY StreamTitle) klientams.
type NowPlaying struct {
	ID        string    `json:"id"`
	Name      string    `json:"name"`
	State     string    `json:"state"` // connecting, live, retrying, failed
	Title     string    `json:"title,omitempty"`
	TitleAt   time.Time `json:"titleAt,omitzero"`
	Listeners int       `json:"listeners"`
	Warm      bool      `json:"warm"`
	Kbps      int       `json:"kbps"`
	Buffered  float64   `json:"bufferedSec"`
}

// Hub – viena stotis: viena jungtis prie stoties serverio, žiedinis buferis ir visi jos klausytojai.
// Nutrūkus stoties srautui, hub'as jungiasi iš naujo, o klausytojai lieka prijungti ir laukia.
type Hub struct {
	id      string
	key     string // id arba id|adresas (pasirinktas kokybės variantas)
	epoch   string // atsitiktinis: klientas pagal jį žino, ar jo baitų pozicija dar galioja
	st      stations.Station
	cfg     *Config
	ring    *Ring
	ctx     context.Context
	cancel  context.CancelFunc
	ready   chan struct{} // uždaromas, kai atėjo pirmieji garso baitai arba hub'as baigėsi
	once    sync.Once
	publish func(NowPlaying)
	log     *slog.Logger

	mu          sync.Mutex
	contentType string
	kind        Kind
	state       string
	err         error
	title       string
	titleAt     time.Time
	listeners   int
	lastUse     time.Time
	warmUntil   time.Time
	headerKbps  int
	rate        rateMeter
	stitch      stitcher // tik run() gija
	mode        string   // normal, hop (geek)
	events      []Event  // geek: baigtos jungtys
	cur         *Event   // geek: vykstanti jungtis
	lis         map[*lis]struct{}
	byWarm      bool // sukurtas šildymui (ne klausytojo)
	used        bool // bent vienas klausytojas klausė
	onFreeze    func()
	onNoHLS     func(bad bool) // HLS: nepalaikomas formatas (true) arba pavyko groti (false)
}

func newHub(id, key string, st stations.Station, cfg *Config, publish func(NowPlaying)) *Hub {
	ctx, cancel := context.WithCancel(context.Background())
	cfg = cfg.withStallDefaults()
	var e [6]byte
	_, _ = rand.Read(e[:])
	return &Hub{
		id: id, key: key, epoch: hex.EncodeToString(e[:]), st: st, cfg: cfg, ctx: ctx, cancel: cancel, publish: publish,
		ring:  NewRing(ringSize(cfg.BufferSec, st.Bitrate)),
		ready: make(chan struct{}), state: "connecting", lastUse: time.Now(),
		log: cfg.Log.With("stotis", st.Name, "id", id),
	}
}

func (c *Config) withStallDefaults() *Config {
	cc := *c
	if cc.Stall <= 0 {
		cc.Stall = 15 * time.Second
	}
	if cc.YoungStall <= 0 {
		cc.YoungStall = 4 * time.Second
	}
	if cc.YoungBytes <= 0 {
		cc.YoungBytes = 256 << 10
	}
	if cc.HopEvery <= 0 {
		cc.HopEvery = time.Second // 1,5 s: viena praleista jungtis → 3 s tarpas > ~2,1 s gabalo (matuota 2026-12-04)
	}
	if cc.HopQuiet <= 0 {
		cc.HopQuiet = 700 * time.Millisecond
	}
	if cc.HopConnect <= 0 {
		cc.HopConnect = 2 * time.Second
	}
	if cc.HopHealthy <= 0 {
		cc.HopHealthy = 48 << 10
	}
	return &cc
}

// ringSize – buferio dydis pagal katalogo bitrate (+25 % atsargai, 64–320 kbps; nežinomas – 192 kbps), ne mažiau
// 384 KB. Anksčiau visada 320 kbps (1,2 MB 30 s) – 128 kbps stočiai 2,5 karto per daug; atminties riba svarbi
// šildant kelias stotis į priekį. Neteisingai deklaravusi stotis tiesiog turi
// trumpesnį buferį (burst 12 s vis tiek telpa).
func ringSize(bufferSec, kbps int) int {
	if kbps <= 0 {
		kbps = 192
	}
	kbps = min(max(kbps, 64), 320)
	return max(bufferSec*kbps*125*5/4, 384<<10)
}

// ------------------------------------------------------------------ stoties srautas

func (h *Hub) run() {
	defer h.finish(errors.New("sustabdyta"))
	h.log.Info("jungiamasi", "url", h.st.URL)
	backoff := time.Second
	everOK, fails, frozen := false, 0, 0
	for h.ctx.Err() == nil {
		var ok bool
		var err error
		if frozen >= 2 {
			if h.onFreeze != nil {
				h.onFreeze()
			}
			if h.warmOnly() {
				// Tik šildoma (dar niekas neklausė) užšąlanti stotis – nesijungiama kas sekundę be reikalo; klausytojui
				// atėjus hub'as sukuriamas iš naujo. Hubs.Warm tokių stočių kurį laiką nebešildo.
				h.log.Info("užšąla, o niekas neklauso – nešildoma")
				h.cancel()
				return
			}
			h.log.Info("jungtys užšąla – jungiamasi kas " + h.cfg.HopEvery.String() + " ir siuvama")
			ok, err = h.hop(h.st.URL)
		} else {
			ok, err = h.stream(h.st.URL)
		}
		if h.ctx.Err() != nil {
			return
		}
		if errors.Is(err, ErrHLS) || (!everOK && fails >= 2 && !ok) {
			h.finish(err)
			return
		}
		if ok {
			everOK, fails, backoff = true, 0, time.Second
		} else {
			fails++
		}
		// Dvi užšalusios jungtys iš eilės – toliau Hub.hop (trumpos jungtys kas HopEvery, susiuvamos).
		if errors.Is(err, errYoungFreeze) {
			frozen++
		} else {
			frozen = 0
		}
		h.setState("retrying", err)
		h.log.Info("srautas nutrūko – jungiamasi iš naujo", "po", backoff, "klaida", err)
		select {
		case <-h.ctx.Done():
			return
		case <-time.After(backoff):
		}
		backoff = min(backoff*2, 15*time.Second)
	}
}

// conn – viena atvira jungtis prie stoties (garsas be ICY metaduomenų).
type conn struct {
	rd     io.Reader
	body   io.Closer
	ctx    context.Context
	cancel context.CancelFunc
	stall  time.Duration // HLS: tylos riba pagal segmento trukmę, be „jaunos jungties užšalimo“ (0 – Config)
}

func (c *conn) close() { c.cancel(); c.body.Close() }

// connect – jungiasi prie stoties (grojaraščiai – iki 2 lygių, HLS – hls.go); ne garso turinys – klaida.
func (h *Hub) connect(parent context.Context, url string, depth int) (*conn, error) {
	if stations.IsHLS(url, "") {
		return h.openHLS(parent, url)
	}
	ctx, cancel := context.WithCancel(parent)
	resp, err := stations.Get(ctx, h.cfg.Client, url, map[string]string{"Icy-MetaData": "1"})
	if err != nil {
		cancel()
		return nil, err
	}
	fail := func(e error) (*conn, error) { resp.Body.Close(); cancel(); return nil, e }
	if resp.StatusCode != http.StatusOK {
		return fail(fmt.Errorf("HTTP %d", resp.StatusCode))
	}
	ct := resp.Header.Get("Content-Type")
	switch {
	case stations.IsHLS(resp.Request.URL.String(), ct):
		u := resp.Request.URL.String()
		resp.Body.Close()
		cancel()
		return h.openHLS(parent, u)
	case stations.IsPlaylistType(ct) || stations.IsPlaylistURL(url):
		u := stations.FirstPlaylistURL(resp.Body)
		resp.Body.Close()
		cancel()
		if u == "" || depth > 1 {
			return nil, errors.New("tuščias grojaraštis")
		}
		h.log.Info("grojaraštis", "url", u)
		return h.connect(parent, u, depth+1)
	case strings.HasPrefix(strings.ToLower(ct), "text/"):
		return fail(fmt.Errorf("ne garsas: %s", ct))
	}
	h.setFormat(ct, resp.Header.Get("icy-br"))
	metaint, _ := strconv.Atoi(resp.Header.Get("icy-metaint"))
	return &conn{rd: newIcyReader(resp.Body, metaint, h.setTitle), body: resp.Body, ctx: ctx, cancel: cancel}, nil
}

// write – garsas į buferį per [stitcher] (be pasikartojimo persijungiant).
func (h *Hub) write(b []byte) int { return h.writeRaw(h.stitch.feed(b)) }

// writeRaw – jau susiūti baitai (stitcher.flush rezultatas).
func (h *Hub) writeRaw(b []byte) int {
	if len(b) == 0 {
		return 0
	}
	h.ring.Write(b)
	h.mu.Lock()
	h.rate.add(len(b), time.Now())
	h.mu.Unlock()
	return len(b)
}

func (h *Hub) live() {
	h.setState("live", nil)
	h.once.Do(func() { close(h.ready) })
}

// stream – viena jungtis prie stoties; ok – gauta bent dalis garso.
func (h *Hub) stream(url string) (ok bool, err error) {
	at := time.Now()
	c, err := h.connect(h.ctx, url, 0)
	if err != nil {
		if h.ctx.Err() == nil {
			h.addEvent(Event{At: at.UnixMilli(), Ms: time.Since(at).Milliseconds(), Kind: "fail", Err: err.Error()})
		}
		return false, err
	}
	defer c.close()
	h.setMode("normal")
	return h.pump(c, 0, at, 0)
}

// pump – skaito jungtį iki galo. [got] – kiek baitų ši jungtis jau atsiuntė (Hub.hop atveju).
func (h *Hub) pump(c *conn, got int, at time.Time, gotNew int) (ok bool, err error) {
	h.mu.Lock()
	_, head := h.ring.Bounds()
	h.cur = &Event{At: at.UnixMilli(), Kind: "flow", Got: got, New: gotNew, Pos: head - int64(gotNew)}
	h.mu.Unlock()
	defer func() {
		h.mu.Lock()
		e := *h.cur
		h.cur = nil
		h.mu.Unlock()
		e.Ms, e.Overlap = time.Since(at).Milliseconds(), e.Got-e.New
		switch {
		case errors.Is(err, errYoungFreeze):
			e.Kind = "freeze"
		case h.ctx.Err() != nil:
			e.Kind = "end"
		default:
			e.Kind = "end"
			if err != nil {
				e.Err = err.Error()
			}
		}
		h.addEvent(e)
	}()
	// Jei stotis nesiunčia nieko Stall (15 s) – jungtis laikoma nutrūkusia (TCP pats to gali nepastebėti minutėmis).
	// Nauja jungtis (< YoungBytes) – jau po YoungStall (4 s): užšalusi po pirmų kelių dešimčių KB (Config).
	if got == 0 {
		h.stitch.start()
	}
	ok = got > 0
	stall, young := h.cfg.Stall, h.cfg.YoungStall
	if c.stall > 0 {
		stall, young = c.stall, c.stall
	}
	watchdog := time.AfterFunc(stall, c.cancel)
	defer watchdog.Stop()
	buf := make([]byte, 16<<10)
	for {
		n, err := c.rd.Read(buf)
		if n > 0 {
			got += n
			if got < h.cfg.YoungBytes {
				watchdog.Reset(young)
			} else {
				watchdog.Reset(stall)
			}
			nw := h.write(buf[:n])
			h.mu.Lock()
			h.cur.Got += n
			h.cur.New += nw
			h.mu.Unlock()
			if !ok {
				ok = true
				h.mu.Lock()
				h.cur.Wait = max(1, time.Since(at).Milliseconds()) // 0 – nežinoma
				h.mu.Unlock()
				h.live()
			}
		}
		if err != nil {
			nw := h.writeRaw(h.stitch.flush())
			h.mu.Lock()
			h.cur.New += nw
			h.mu.Unlock()
			if c.ctx.Err() != nil && h.ctx.Err() == nil {
				if got > 0 && got < h.cfg.YoungBytes && c.stall == 0 {
					err = fmt.Errorf("%w po %d KB", errYoungFreeze, got>>10)
				} else {
					err = fmt.Errorf("stotis nesiunčia duomenų %v", stall)
				}
			}
			return ok, err
		}
	}
}

func (h *Hub) setFormat(ct, icyBr string) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if ct == "" || strings.Contains(strings.ToLower(ct), "octet-stream") {
		switch strings.ToUpper(h.st.Codec) {
		case "AAC", "AAC+":
			ct = "audio/aac"
		default:
			ct = "audio/mpeg"
		}
	}
	h.contentType = ct
	h.kind = KindFromContentType(ct)
	if br, err := strconv.Atoi(strings.SplitN(icyBr, ",", 2)[0]); err == nil && br > 0 && br <= 640 {
		h.headerKbps = br
	}
}

func (h *Hub) setTitle(raw string) {
	t := CleanTitle(raw, h.st.Name)
	h.mu.Lock()
	if t == h.title {
		h.mu.Unlock()
		return
	}
	h.title, h.titleAt = t, time.Now()
	h.mu.Unlock()
	if t == "" && strings.TrimSpace(raw) != "" { // ko išmokti: kokias šiukšles siunčia stotys (docs/server.md)
		if r := []rune(raw); len(r) > 160 {
			raw = string(r[:160]) + "…"
		}
		h.log.Info("groja (pavadinimas praleistas)", "gauta", raw)
	} else {
		h.log.Info("groja", "daina", t)
		if h.cfg.OnTitle != nil {
			h.cfg.OnTitle(h.id, t)
		}
	}
	h.publish(h.NowPlaying())
}

func (h *Hub) setState(s string, err error) {
	h.mu.Lock()
	changed := s != h.state
	h.state, h.err = s, err
	h.mu.Unlock()
	if changed {
		h.publish(h.NowPlaying())
	}
}

// finish – hub'as baigtas (sustabdytas ar stotis neveikia); laukiantys klausytojai paleidžiami.
func (h *Hub) finish(err error) {
	h.mu.Lock()
	first := h.state != "failed" && h.state != "stopped"
	if first {
		if h.ctx.Err() != nil {
			h.state = "stopped"
		} else {
			h.state, h.err = "failed", err
			h.log.Info("stotis neveikia", "klaida", err)
		}
	}
	dead := first && h.state == "failed" && !errors.Is(err, ErrHLS) // nepalaikomas HLS formatas – ne „neveikia“
	byWarm, used := h.byWarm, h.used
	h.mu.Unlock()
	if dead {
		h.observe(func(o Observer) { o.Dead(h.st, err) })
	}
	if first && errors.Is(err, ErrHLS) && h.onNoHLS != nil {
		h.onNoHLS(true)
	}
	if first && byWarm {
		h.observe(func(o Observer) { o.Warmed(h.st, used) })
	}
	h.once.Do(func() { close(h.ready) })
	h.cancel()
	if first {
		h.publish(h.NowPlaying())
	}
}

// warmOnly – sukurtas šildymui ir dar niekas neklausė.
func (h *Hub) warmOnly() bool {
	h.mu.Lock()
	defer h.mu.Unlock()
	return h.byWarm && !h.used
}

// Station – stotis, kurią laiko šis hub'as (pavadinimas ir šalis – statistikai).
func (h *Hub) Station() stations.Station { return h.st }

func (h *Hub) Stop()         { h.cancel() }
func (h *Hub) stopped() bool { return h.ctx.Err() != nil }

// ------------------------------------------------------------------ būsena

func (h *Hub) NowPlaying() NowPlaying {
	tail, head := h.ring.Bounds()
	bps := h.bytesPerSec()
	h.mu.Lock()
	defer h.mu.Unlock()
	return NowPlaying{
		ID: h.id, Name: h.st.Name, State: h.state, Title: h.title, TitleAt: h.titleAt,
		Listeners: h.listeners, Warm: time.Now().Before(h.warmUntil),
		Kbps: int(bps / 125), Buffered: float64(head-tail) / bps,
	}
}

func (h *Hub) warm(until time.Time) {
	h.mu.Lock()
	if until.After(h.warmUntil) {
		h.warmUntil = until
	}
	h.mu.Unlock()
}

// idle – niekas neklauso ilgiau nei [Config.Idle] ir stotis nešildoma.
func (h *Hub) idle(now time.Time) bool {
	h.mu.Lock()
	defer h.mu.Unlock()
	return h.listeners == 0 && now.Sub(h.lastUse) > h.cfg.Idle && now.After(h.warmUntil)
}
