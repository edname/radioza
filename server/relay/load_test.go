package relay

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"runtime"
	"strconv"
	"sync"
	"syscall"
	"testing"
	"time"

	"radioza/server/stations"
)

// TestLoad – kiek kainuoja stotys ir klausytojai.
// Paleidžiama tik rankiniu būdu:
//
//	RADIOZA_LOAD=1 HUBS=200 LIS=1 SEC=20 go test -run TestLoad -v ./relay
//
// Netikra stotis (128 kbps, kadras kas 26 ms) ir klausytojai veikia tame pačiame procese – matuojamas CPU apima ir
// juos, todėl relėjaus dalis – maždaug pusė (stoties siuntimas ≈ hub'o skaitymas, klausytojo skaitymas ≈ siuntimas).
// TLS (Caddy) čia nėra – tikrame serveryje klausytojai brangesni.
func TestLoad(t *testing.T) {
	if os.Getenv("RADIOZA_LOAD") == "" {
		t.Skip("RADIOZA_LOAD=1 – apkrovos testas")
	}
	hubsN, lisN, sec := envN("HUBS", 100), envN("LIS", 1), envN("SEC", 20)
	st := fakeStation(t, "Apkrova")
	defer st.Close()
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: hubsN + 10,
		Client: stations.Client(true), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}, fakeRes{st.URL})
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h, err := hubs.Get(r.Context(), r.URL.Path[1:], "")
		if err != nil {
			http.Error(w, err.Error(), 500)
			return
		}
		h.Serve(w, r)
	}))
	defer srv.Close()
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	var got sync.Map
	ids := make([]string, hubsN)
	for i := range ids {
		ids[i] = fmt.Sprintf("%08x-0000-4000-8000-000000000000", i+1)
	}
	ts := make([]Target, len(ids))
	for i, id := range ids {
		ts[i] = Target{ID: id}
	}
	hubs.Warm(ctx, ts, time.Hour)
	tr := &http.Transport{MaxIdleConnsPerHost: 10000, MaxConnsPerHost: 0}
	for _, id := range ids {
		for range lisN {
			go func() {
				req, _ := http.NewRequestWithContext(ctx, "GET", srv.URL+"/"+id, nil)
				resp, err := tr.RoundTrip(req)
				if err != nil {
					return
				}
				defer resp.Body.Close()
				n, _ := io.Copy(io.Discard, resp.Body)
				got.Store(id, n)
			}()
		}
	}
	time.Sleep(5 * time.Second) // burst'ai ir prisijungimai
	r0, t0 := rusage(), time.Now()
	time.Sleep(time.Duration(sec) * time.Second)
	r1, el := rusage(), time.Since(t0)
	var ms runtime.MemStats
	runtime.ReadMemStats(&ms)
	cpu := (r1 - r0).Seconds() / el.Seconds() * 100
	live := 0
	for _, np := range hubs.All() {
		if np.State == "live" {
			live++
		}
	}
	t.Logf("stotys %d (live %d), klausytojų %d: CPU %.1f%% vieno branduolio (relėjus ~%.1f%%), heap %d MB, sys %d MB, gorutinų %d",
		hubsN, live, hubsN*lisN, cpu, cpu/2, ms.HeapAlloc>>20, ms.Sys>>20, runtime.NumGoroutine())
	cancel()
	for _, id := range ids {
		if h := hubs.Peek(id); h != nil {
			h.Stop()
		}
	}
	st.CloseClientConnections()
	t.Logf("vienai stočiai ~%.2f%%, vienam klausytojui (su stotimi) ~%.2f%% branduolio", cpu/2/float64(hubsN), cpu/2/float64(max(1, hubsN*lisN)))
}

func envN(k string, d int) int {
	if n, err := strconv.Atoi(os.Getenv(k)); err == nil && n >= 0 {
		return n
	}
	return d
}

func rusage() time.Duration {
	var r syscall.Rusage
	_ = syscall.Getrusage(syscall.RUSAGE_SELF, &r)
	return time.Duration(r.Utime.Nano() + r.Stime.Nano())
}
