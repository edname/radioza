package relay

import (
	"bytes"
	"context"
	"encoding/hex"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"

	"radioza/server/stations"
)

func hx(s string) []byte {
	b, err := hex.DecodeString(strings.ReplaceAll(s, " ", ""))
	if err != nil {
		panic(err)
	}
	return b
}

// ------------------------------------------------------------------ žiedinis buferis

func TestRingReadWrite(t *testing.T) {
	r := NewRing(8)
	r.Write([]byte("abcde"))
	buf := make([]byte, 16)
	n, next, _, err := r.Read(0, buf)
	if err != nil || string(buf[:n]) != "abcde" || next != 5 {
		t.Fatalf("got %q next %d err %v", buf[:n], next, err)
	}
	_, _, wait, _ := r.Read(5, buf)
	if wait == nil {
		t.Fatal("tikėtasi laukimo kanalo")
	}
	r.Write([]byte("fghij")) // persivynioja: telpa „cdefghij“
	select {
	case <-wait:
	default:
		t.Fatal("laukiantis skaitytojas nepažadintas")
	}
	if _, _, _, err := r.Read(1, buf); err != ErrOverrun {
		t.Fatalf("tikėtasi ErrOverrun, gauta %v", err)
	}
	n, _, _, _ = r.Read(2, buf)
	if string(buf[:n]) != "cdefghij" {
		t.Fatalf("got %q", buf[:n])
	}
	if s, b := r.Slice(0, 4); s != 2 || string(b) != "cd" {
		t.Fatalf("slice %d %q", s, b)
	}
	r.Write([]byte("0123456789xyz")) // didesnis už buferį – lieka paskutiniai 8
	tail, head := r.Bounds()
	n, _, _, _ = r.Read(tail, buf)
	if head != 23 || string(buf[:n]) != "56789xyz" {
		t.Fatalf("head %d got %q", head, buf[:n])
	}
}

// ------------------------------------------------------------------ kadrai (tie patys atvejai kaip Android AudioFramesTest)

func TestMP3Header(t *testing.T) {
	h, ok := ParseHeader(hx("fffb906400 0000"), 0, KindUnknown)
	if !ok || h.Kind != KindMP3 || h.Length != 417 || h.SampleRate != 44100 || h.Channels != 2 {
		t.Fatalf("%+v %v", h, ok)
	}
	if h, _ := ParseHeader(hx("fffbb644000000"), 0, KindUnknown); h.Length != 577 {
		t.Fatalf("192 kbps 48 kHz su užpildu: %d", h.Length)
	}
	if _, ok := ParseHeader(hx("fffbf064000000"), 0, KindUnknown); ok {
		t.Fatal("bitrate 15 turi būti atmestas")
	}
}

func TestADTSHeader(t *testing.T) {
	h, ok := ParseHeader(hx("fff150802e7ffc"), 0, KindUnknown)
	if !ok || h.Kind != KindADTS || h.Length != 371 || h.SampleRate != 44100 || h.Channels != 2 {
		t.Fatalf("%+v %v", h, ok)
	}
	if h, _ := ParseHeader(hx("fff15880368214"), 0, KindUnknown); h.SampleRate != 24000 {
		t.Fatalf("HE-AAC 24 kHz: %d", h.SampleRate)
	}
}

func mp3Frame() []byte {
	f := make([]byte, 417)
	copy(f, hx("fffb9064"))
	return f
}

func TestSyncNeedsTwoFrames(t *testing.T) {
	junk := hx("00fffb9064123456ff00")
	data := append(append(append([]byte{}, junk...), mp3Frame()...), mp3Frame()...)
	if i, _ := Sync(data, 0, KindUnknown); i != len(junk) {
		t.Fatalf("sync %d, tikėtasi %d", i, len(junk))
	}
	if i, _ := Sync(mp3Frame(), 0, KindUnknown); i != -1 {
		t.Fatal("vienas kadras – dar nežinia")
	}
}

func TestContentTypes(t *testing.T) {
	if KindFromContentType("audio/mpeg") != KindMP3 || KindFromContentType("audio/aacp") != KindADTS ||
		KindFromContentType("application/vnd.apple.mpegurl") != KindUnknown {
		t.Fatal("content type")
	}
}

// ------------------------------------------------------------------ ICY

func TestIcyReader(t *testing.T) {
	meta := []byte("StreamTitle='Queen - Bohemian Rhapsody';")
	pad := make([]byte, (len(meta)+15)/16*16)
	copy(pad, meta)
	var in bytes.Buffer
	in.WriteString("AAAA")
	in.WriteByte(byte(len(pad) / 16))
	in.Write(pad)
	in.WriteString("BBBB")
	in.WriteByte(0) // tušti metaduomenys
	in.WriteString("CC")
	var titles []string
	out, err := io.ReadAll(newIcyReader(&in, 4, func(s string) { titles = append(titles, s) }))
	if err != nil || string(out) != "AAAABBBBCC" {
		t.Fatalf("garsas %q err %v", out, err)
	}
	if len(titles) != 1 || titles[0] != "Queen - Bohemian Rhapsody" {
		t.Fatalf("titles %q", titles)
	}
	if s, _ := StreamTitle([]byte("StreamTitle='Bj\xf6rk - Joga';\x00\x00")); s != "Björk - Joga" {
		t.Fatalf("latin-1: %q", s)
	}
}

// ------------------------------------------------------------------ visas relėjus su netikra stotimi

type fakeRes struct{ url string }

func (f fakeRes) Station(ctx context.Context, id string) (stations.Station, error) {
	if id == "00000000-0000-0000-0000-00000000dead" {
		return stations.Station{}, stations.ErrNotFound
	}
	return stations.Station{UUID: id, Name: "Bandomoji", URL: f.url, Codec: "MP3", Bitrate: 128}, nil
}

// fakeStation – 128 kbps MP3 su ICY metaduomenimis; „realiu laiku“ (~16 KB/s), pradžioje – 2 s greitai.
func fakeStation(t *testing.T, title string) *httptest.Server {
	return httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		metaint := 0
		if r.Header.Get("Icy-MetaData") == "1" {
			metaint = 8192
			w.Header().Set("icy-metaint", "8192")
		}
		w.Header().Set("Content-Type", "audio/mpeg")
		w.Header().Set("icy-br", "128")
		frame := mp3Frame()
		left := metaint
		write := func(b []byte) error {
			for len(b) > 0 {
				if metaint > 0 && left == 0 {
					m := []byte(fmt.Sprintf("StreamTitle='%s';", title))
					p := make([]byte, (len(m)+15)/16*16)
					copy(p, m)
					if _, err := w.Write(append([]byte{byte(len(p) / 16)}, p...)); err != nil {
						return err
					}
					left = metaint
				}
				n := len(b)
				if metaint > 0 {
					n = min(n, left)
				}
				if _, err := w.Write(b[:n]); err != nil {
					return err
				}
				b, left = b[n:], left-n
			}
			return nil
		}
		for i := 0; ; i++ {
			if write(frame) != nil {
				return
			}
			w.(http.Flusher).Flush()
			if i > 75 { // ~2 s greitai, toliau ~38 kadrai/s
				select {
				case <-r.Context().Done():
					return
				case <-time.After(26 * time.Millisecond):
				}
			}
		}
	}))
}

func TestRelayEndToEnd(t *testing.T) {
	st := fakeStation(t, "Artist - Song")
	defer st.Close()
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: 5,
		Client: stations.Client(true), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}, fakeRes{st.URL})
	const id = "11111111-2222-3333-4444-555555555555"
	sub := hubs.Subscribe([]string{id})

	h, err := hubs.Get(context.Background(), id, "")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := hubs.Get(context.Background(), "00000000-0000-0000-0000-00000000dead", ""); err != stations.ErrNotFound {
		t.Fatalf("nerasta stotis: %v", err)
	}
	time.Sleep(1500 * time.Millisecond) // buferis prisipildo

	srv := httptest.NewServer(http.HandlerFunc(h.Serve))
	defer srv.Close()
	start := time.Now()
	resp, err := http.Get(srv.URL)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if ct := resp.Header.Get("Content-Type"); ct != "audio/mpeg" {
		t.Fatalf("content type %q", ct)
	}
	// burst: buferis atiduodamas iš karto, prasideda kadro pradžioje
	got := make([]byte, 20000)
	if _, err := io.ReadFull(resp.Body, got); err != nil {
		t.Fatal(err)
	}
	if d := time.Since(start); d > 300*time.Millisecond {
		t.Fatalf("burst per lėtas: %v", d)
	}
	if i, _ := Sync(got, 0, KindMP3); i != 0 {
		t.Fatalf("srautas prasideda ne kadro pradžioje: %d", i)
	}
	if bytes.Contains(got, []byte("StreamTitle")) {
		t.Fatal("ICY metaduomenys pateko į garsą")
	}
	// gyvai toliau – kadrai iš eilės
	for pos := 0; pos+417 <= len(got); pos += 417 {
		if !bytes.Equal(got[pos:pos+4], hx("fffb9064")) {
			t.Fatalf("kadras pažeistas ties %d", pos)
		}
	}

	// tęsimas po trūkio: ta pati epocha ir pozicija → tiksliai nuo jos (čia – 10 kadrų toliau nuo pradžios)
	epoch, posHdr := resp.Header.Get("X-Radioza-Epoch"), resp.Header.Get("X-Radioza-Pos")
	var startPos int64
	fmt.Sscan(posHdr, &startPos)
	r2, err := http.Get(fmt.Sprintf("%s?epoch=%s&pos=%d", srv.URL, epoch, startPos+417*10))
	if err != nil {
		t.Fatal(err)
	}
	head := make([]byte, 4)
	_, _ = io.ReadFull(r2.Body, head)
	r2.Body.Close()
	if r2.Header.Get("X-Radioza-Resumed") != "1" || r2.Header.Get("X-Radioza-Pos") != fmt.Sprint(startPos+417*10) || !bytes.Equal(head, hx("fffb9064")) {
		t.Fatalf("tęsimas: %v %v % x", r2.Header.Get("X-Radioza-Resumed"), r2.Header.Get("X-Radioza-Pos"), head)
	}
	r3, _ := http.Get(srv.URL + "?epoch=kita&pos=0")
	r3.Body.Close()
	if r3.Header.Get("X-Radioza-Resumed") != "" {
		t.Fatal("svetima epocha neturi būti tęsiama")
	}
	// kokybės variantai: katalogo adresas – tas pats hub'as, kitas adresas – atskiras
	if h2, _ := hubs.Get(context.Background(), id, st.URL); h2 != h {
		t.Fatal("katalogo adresas turi grąžinti tą patį hub'ą")
	}
	h3, err := hubs.Get(context.Background(), id, st.URL+"/kitas")
	if err != nil || h3 == h || hubs.Peek(id) != h {
		t.Fatalf("variantas: %v", err)
	}
	h3.Stop()

	var np NowPlaying
	deadline := time.After(3 * time.Second)
	for np.Title == "" {
		select {
		case np = <-sub.C:
		case <-deadline:
			t.Fatal("negauta „kas groja“")
		}
	}
	if np.Title != "Artist - Song" || np.State != "live" {
		t.Fatalf("%+v", np)
	}
	waitListeners := func(n int) {
		for i := 0; i < 50 && h.NowPlaying().Listeners != n; i++ {
			time.Sleep(20 * time.Millisecond)
		}
		if now := h.NowPlaying(); now.Listeners != n || now.Buffered < 1 {
			t.Fatalf("tikėtasi %d klausytojų: %+v", n, now)
		}
	}
	waitListeners(1)
	resp.Body.Close()
	waitListeners(0)
	h.Stop()
}

// serveOnce – vienas klausytojas iki atsakymo pabaigos.
func serveOnce(hubs *Hubs) *httptest.ResponseRecorder {
	h, _ := hubs.Get(context.Background(), "11111111-2222-3333-4444-555555555555", "")
	rec := httptest.NewRecorder()
	h.Serve(rec, httptest.NewRequest("GET", "/", nil))
	return rec
}

func TestDeadStation(t *testing.T) {
	st := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.Error(w, "nėra", http.StatusNotFound)
	}))
	defer st.Close()
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: 5,
		Client: stations.Client(true), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}, fakeRes{st.URL})
	rec := serveOnce(hubs)
	if rec.Code != http.StatusBadGateway {
		t.Fatalf("kodas %d", rec.Code)
	}
}

func TestPrivateAddressBlocked(t *testing.T) {
	st := fakeStation(t, "x")
	defer st.Close()
	resp, err := stations.Get(context.Background(), stations.Client(false), st.URL, nil)
	if err == nil {
		resp.Body.Close()
		t.Fatal("127.0.0.1 turėjo būti užblokuotas")
	}
}

// TestYoungFreeze – kaip Liquid DnB Station iš duomenų centro (2026-12-04): pirmos jungtys po ~34 KB „užšąla“,
// trečia veikia. Hub'as turi tai pastebėti po YoungStall (ne po Stall) ir rasti veikiančią jungtį.
func TestYoungFreeze(t *testing.T) {
	var mu sync.Mutex
	conns := 0
	st := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		conns++
		n := conns
		mu.Unlock()
		w.Header().Set("Content-Type", "audio/mpeg")
		frame := mp3Frame()
		for i := 0; ; i++ {
			if _, err := w.Write(frame); err != nil {
				return
			}
			w.(http.Flusher).Flush()
			if n < 3 && i*len(frame) > 34000 {
				<-r.Context().Done() // užšalo: jungtis atvira, duomenų nebėra
				return
			}
			if i > 75 {
				select {
				case <-r.Context().Done():
					return
				case <-time.After(26 * time.Millisecond):
				}
			}
		}
	}))
	defer st.Close()
	obs := &testObs{}
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: 5,
		Stall: 10 * time.Second, YoungStall: 300 * time.Millisecond, YoungBytes: 200 << 10,
		Client: stations.Client(true), Log: slog.New(slog.NewTextHandler(io.Discard, nil)), Observer: obs}, fakeRes{st.URL})
	h, err := hubs.Get(context.Background(), "11111111-2222-3333-4444-555555555555", "")
	if err != nil {
		t.Fatal(err)
	}
	defer h.Stop()
	// 2 užšalusios jungtys (po ~0,3 s) → šokinėjimas; trečia neužšąla – ja grojama įprastai, naujų jungčių nebėra.
	deadline := time.Now().Add(8 * time.Second)
	for time.Now().Before(deadline) {
		mu.Lock()
		n := conns
		mu.Unlock()
		if n >= 3 && h.NowPlaying().State == "live" {
			time.Sleep(2500 * time.Millisecond)
			mu.Lock()
			n1 := conns
			mu.Unlock()
			time.Sleep(2 * time.Second)
			mu.Lock()
			n2 := conns
			mu.Unlock()
			if n2 != n1 || h.NowPlaying().State != "live" {
				t.Fatalf("po veikiančios jungties vis dar jungiamasi: %d → %d, %+v", n1, n2, h.NowPlaying())
			}
			if m := h.Geek("").Mode; m != "normal" {
				t.Fatalf("geek režimas %q, laukta normal", m)
			}
			// kokybės suvestinei: 2 užšalimai su atsakymo laiku, šokinėjimas baigtas (rasta neužšąlanti jungtis)
			obs.mu.Lock()
			defer obs.mu.Unlock()
			if obs.kinds["freeze"] != 2 || obs.hops != 1 || obs.waits < 2 {
				t.Fatalf("stebėtojas: %+v", obs)
			}
			return
		}
		time.Sleep(50 * time.Millisecond)
	}
	t.Fatalf("veikianti jungtis nerasta laiku: %d jungtys, %+v", conns, h.NowPlaying())
}

// TestHopStitch – visos jungtys užšąla po ~34 KB (kaip Liquid DnB Station iš duomenų centro), Icecast burst – paskutiniai
// 64 KB. Hub'as turi šokinėti ir susiūti ištisinį srautą: kadrų numeriai klausytojui – iš eilės, be tarpų ir kartojimų.
func TestHopStitch(t *testing.T) {
	const fps = 38
	t0 := time.Now()
	frame := func(i int) []byte {
		f := mp3Frame()
		f[4], f[5], f[6], f[7] = byte(i>>24), byte(i>>16), byte(i>>8), byte(i)
		return f
	}
	var mu sync.Mutex
	conns := 0
	st := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		conns++
		mu.Unlock()
		w.Header().Set("Content-Type", "audio/mpeg")
		now := int(time.Since(t0).Seconds()*fps) + 200 // „gyva“ pozicija; +200 – kad būtų iš ko burst'ui
		sent := 0
		for i := now - (64<<10)/417; sent < 34000; i++ {
			if _, err := w.Write(frame(i)); err != nil {
				return
			}
			sent += 417
		}
		w.(http.Flusher).Flush()
		<-r.Context().Done() // užšalo
	}))
	defer st.Close()
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 2, Idle: time.Minute, MaxHubs: 5,
		YoungStall: 300 * time.Millisecond, HopEvery: 500 * time.Millisecond, HopQuiet: 200 * time.Millisecond,
		Client: stations.Client(true), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}, fakeRes{st.URL})
	h, err := hubs.Get(context.Background(), "11111111-2222-3333-4444-555555555555", "")
	if err != nil {
		t.Fatal(err)
	}
	defer h.Stop()
	time.Sleep(6 * time.Second)
	tail, head := h.ring.Bounds()
	_, data := h.ring.Slice(tail, head)
	start, _ := Sync(data, 0, KindMP3)
	if start < 0 {
		t.Fatal("nėra kadrų")
	}
	prev, frames, jumps := -1, 0, 0
	for p := start; p+417 <= len(data); p += 417 {
		if !bytes.Equal(data[p:p+4], hx("fffb9064")) {
			t.Fatalf("kadras pažeistas ties %d", p)
		}
		i := int(data[p+4])<<24 | int(data[p+5])<<16 | int(data[p+6])<<8 | int(data[p+7])
		if prev >= 0 && i != prev+1 {
			jumps++
		}
		prev = i
		frames++
	}
	mu.Lock()
	n := conns
	mu.Unlock()
	// pirmos 2 jungtys – dar be šokinėjimo (tarp jų – tikras tarpas), toliau – ištisai
	if frames < 200 || jumps > 2 || n < 8 {
		t.Fatalf("kadrų %d, šuolių %d, jungčių %d", frames, jumps, n)
	}
	g := h.Geek("")
	grabs, overlap := 0, 0
	var pg *Event
	for i, e := range g.Events {
		if e.Kind == "grab" {
			grabs++
			overlap += e.Overlap
			// gabalų vietos buferyje – vienas po kito (pagal jas web rodo „čia girdi“)
			if pg != nil && e.Pos != pg.Pos+int64(pg.New) {
				t.Fatalf("gabalo vieta %d, laukta %d", e.Pos, pg.Pos+int64(pg.New))
			}
			pg = &g.Events[i]
		}
	}
	if g.Mode != "hop" || grabs < 5 || overlap == 0 || g.ConnPerMin < 8 {
		t.Fatalf("geek: režimas %s, gabalų %d, persidengė %d B, jungčių/min %d", g.Mode, grabs, overlap, g.ConnPerMin)
	}
}

type testObs struct {
	mu     sync.Mutex
	kinds  map[string]int
	waits  int
	hops   int
	dead   int
	lis    []Listened
	warmed map[bool]int
}

func (o *testObs) Conn(_ stations.Station, e Event) {
	o.mu.Lock()
	defer o.mu.Unlock()
	if o.kinds == nil {
		o.kinds = map[string]int{}
	}
	o.kinds[e.Kind]++
	if e.Wait > 0 {
		o.waits++
	}
}
func (o *testObs) Hop(stations.Station, time.Duration) { o.mu.Lock(); o.hops++; o.mu.Unlock() }
func (o *testObs) Dead(stations.Station, error)        { o.mu.Lock(); o.dead++; o.mu.Unlock() }
func (o *testObs) Warmed(_ stations.Station, used bool) {
	o.mu.Lock()
	if o.warmed == nil {
		o.warmed = map[bool]int{}
	}
	o.warmed[used]++
	o.mu.Unlock()
}
func (o *testObs) Listened(_ stations.Station, l Listened) {
	o.mu.Lock()
	o.lis = append(o.lis, l)
	o.mu.Unlock()
}
