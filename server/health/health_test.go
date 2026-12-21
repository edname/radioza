package health

import (
	"path/filepath"
	"testing"
	"time"
)

var t0 = time.Date(2026, 12, 4, 12, 0, 0, 0, time.UTC)

func at(min int) time.Time { return t0.Add(time.Duration(min) * time.Minute) }

const id = "11111111-2222-3333-4444-555555555555"

func TestDeadNeedsFailsOverTime(t *testing.T) {
	h := New(Config{})
	h.Report("a", id, false, at(0))
	h.Report("b", id, false, at(1))
	h.Report("c", id, false, at(2))
	if len(h.Dead(at(2))) != 0 {
		t.Fatal("3 nesėkmės per 2 min – dar ne")
	}
	h.Report("a", id, false, at(40))
	if d := h.Dead(at(42)); len(d) != 1 || d[0] != id {
		t.Fatalf("turėjo būti neveikianti: %v", d)
	}
	h.Report("b", id, true, at(50))
	if len(h.Dead(at(52))) != 0 {
		t.Fatal("pagrojo – vėl rodoma")
	}
}

func TestSameListenerCountedRarely(t *testing.T) {
	h := New(Config{})
	for m := 0; m < 35; m++ {
		h.Report("a", id, false, at(m))
	}
	if r := h.recs[id]; r.Fails != 4 { // 0, 10, 20, 30 min
		t.Fatalf("nesėkmių %d", r.Fails)
	}
}

func TestForgetAndReHide(t *testing.T) {
	h := New(Config{})
	for _, m := range []int{0, 15, 31} {
		h.Report("a", id, false, at(m))
	}
	if len(h.Dead(at(32))) != 1 {
		t.Fatal("turėjo būti paslėpta")
	}
	week := 7 * 24 * 60
	if len(h.Dead(at(31+week+1))) != 0 {
		t.Fatal("po savaitės – vėl rodoma")
	}
	h.Report("b", id, false, at(31+week+2))
	if len(h.Dead(at(31+week+4))) != 1 {
		t.Fatal("vėl nepavyko – vėl paslėpta")
	}
}

func TestPersistence(t *testing.T) {
	f := filepath.Join(t.TempDir(), "health.json")
	h := New(Config{File: f})
	for _, m := range []int{0, 15, 31} {
		h.Report("a", id, false, at(m))
	}
	h.Tick(at(32))
	h2 := New(Config{File: f})
	if err := h2.Load(); err != nil {
		t.Fatal(err)
	}
	if len(h2.Dead(at(33))) != 1 {
		t.Fatal("po įkėlimo turėjo likti")
	}
}
