package relay

import (
	"context"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"radioza/server/stations"
)

func TestRingSize(t *testing.T) {
	for _, c := range []struct{ kbps, want int }{
		{128, 30 * 128 * 125 * 5 / 4}, // 600 KB
		{320, 30 * 320 * 125 * 5 / 4}, // 1,5 MB
		{999, 30 * 320 * 125 * 5 / 4}, // daugiau nei 320 – kaip 320
		{0, 30 * 192 * 125 * 5 / 4},   // nežinomas – 192
		{32, 384 << 10},               // mažiausiai 384 KB
	} {
		if got := ringSize(30, c.kbps); got != c.want {
			t.Fatalf("%d kbps: %d, laukta %d", c.kbps, got, c.want)
		}
	}
}

func quietLog() *slog.Logger { return slog.New(slog.NewTextHandler(io.Discard, nil)) }

// Šildymas užpildžius vietas nieko neišstumia; klausytojas išstumia seniausią neklausomą; šildomas variantas –
// tas pats hub'as, kurį vėliau gauna klausytojas (šiltas startas).
func TestWarmEvictAndVariant(t *testing.T) {
	st := fakeStation(t, "Šilta")
	defer st.Close()
	obs := &testObs{}
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: 2, Client: stations.Client(true),
		Log: quietLog(), Observer: obs}, fakeRes{st.URL})
	ctx := context.Background()
	a, b, c := "11111111-0000-4000-8000-00000000000a", "11111111-0000-4000-8000-00000000000b", "11111111-0000-4000-8000-00000000000c"
	variant := st.URL + "/hq"
	hubs.Warm(ctx, []Target{{ID: a, URL: variant}, {ID: b}}, time.Minute)
	hubs.Warm(ctx, []Target{{ID: c}}, time.Minute) // vietų nebėra – praleidžiama
	if hubs.Peek(c) != nil {
		t.Fatal("šildymas užėmė vietą virš ribos")
	}
	ha, _ := hubs.Get(ctx, a, variant)
	if ha == nil || !ha.byWarm || ha.key != a+"|"+variant {
		t.Fatalf("šildytas variantas nerastas: %+v", ha)
	}
	// klausytojas šiltu hub'u: Cold=false
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { ha.Serve(w, r) }))
	defer srv.Close()
	<-ha.ready
	rctx, cancel := context.WithTimeout(ctx, 500*time.Millisecond)
	req, _ := http.NewRequestWithContext(rctx, "GET", srv.URL, nil)
	if resp, err := http.DefaultClient.Do(req); err == nil {
		_, _ = io.Copy(io.Discard, resp.Body)
		resp.Body.Close()
	}
	cancel()
	// klausytojui reikia vietos – išstumiamas b (neklausomas), a (klausytas) lieka
	time.Sleep(50 * time.Millisecond)
	hc, err := hubs.Get(ctx, c, "")
	if err != nil || hc == nil {
		t.Fatalf("klausytojui vietos nerasta: %v", err)
	}
	if hubs.Peek(b) != nil || hubs.Peek(a) == nil {
		t.Fatal("išstumtas ne tas")
	}
	for _, h := range []*Hub{ha, hc} {
		h.Stop()
	}
	time.Sleep(100 * time.Millisecond)
	obs.mu.Lock()
	defer obs.mu.Unlock()
	if len(obs.lis) != 1 || obs.lis[0].Cold {
		t.Fatalf("klausytojas: %+v", obs.lis)
	}
	if obs.warmed[true] != 1 || obs.warmed[false] != 1 { // a – naudotas, b – ne
		t.Fatalf("šildymai: %+v", obs.warmed)
	}
}

// Tik šildoma užšąlanti stotis sustabdoma ir FrozeFor nebešildoma.
func TestWarmFrozenStops(t *testing.T) {
	st := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "audio/mpeg")
		frame := mp3Frame()
		for i := 0; i*len(frame) < 34000; i++ {
			if _, err := w.Write(frame); err != nil {
				return
			}
		}
		w.(http.Flusher).Flush()
		<-r.Context().Done() // užšalo
	}))
	defer st.Close()
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: 5, YoungStall: 200 * time.Millisecond,
		Client: stations.Client(true), Log: quietLog()}, fakeRes{st.URL})
	id := "11111111-0000-4000-8000-0000000000f0"
	hubs.Warm(context.Background(), []Target{{ID: id}}, time.Minute)
	h := hubs.Peek(id)
	if h == nil {
		t.Fatal("nešildoma")
	}
	deadline := time.Now().Add(5 * time.Second)
	for !h.stopped() && time.Now().Before(deadline) {
		time.Sleep(50 * time.Millisecond)
	}
	if !h.stopped() || h.NowPlaying().State != "stopped" {
		t.Fatalf("užšąlanti šildoma stotis nesustabdyta: %+v", h.NowPlaying())
	}
	hubs.Warm(context.Background(), []Target{{ID: id}}, time.Minute)
	if p := hubs.Peek(id); p != nil {
		t.Fatal("neseniai užšalusi stotis vėl šildoma")
	}
	if _, err := hubs.Get(context.Background(), id, ""); errors.Is(err, ErrBusy) || err != nil {
		t.Fatalf("klausytojui – vis tiek jungiamasi: %v", err)
	}
	if p := hubs.Peek(id); p == nil {
		t.Fatal("klausytojo hub'as nesukurtas")
	} else {
		p.Stop()
	}
}

type brokenRes struct{}

func (brokenRes) Station(context.Context, string) (stations.Station, error) {
	return stations.Station{}, errors.New("radio browser: HTTP 502")
}

// Radio Browser neatsako – su kliento adresu vis tiek šildoma ir grojama; be adreso – klaida.
func TestCatalogDownUsesClientURL(t *testing.T) {
	st := fakeStation(t, "Be katalogo")
	defer st.Close()
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: 5, Client: stations.Client(true),
		Log: quietLog()}, brokenRes{})
	id := "11111111-0000-4000-8000-0000000000c0"
	hubs.Warm(context.Background(), []Target{{ID: id, URL: st.URL}}, time.Minute)
	h := hubs.Peek(id)
	if h == nil {
		t.Fatal("nešildyta, kai katalogas neatsako")
	}
	defer h.Stop()
	if g, _ := hubs.Get(context.Background(), id, st.URL); g != h {
		t.Fatal("klausytojas gavo ne šildytą hub'ą")
	}
	if _, err := hubs.Get(context.Background(), "11111111-0000-4000-8000-0000000000c1", ""); err == nil {
		t.Fatal("be adreso ir be katalogo – turi būti klaida")
	}
}
