package songs

import (
	"path/filepath"
	"testing"
	"time"
)

func TestAddGetSave(t *testing.T) {
	f := filepath.Join(t.TempDir(), "songs.json")
	s := New(Config{File: f, PerStation: 3, Stations: 10})
	t0 := time.Date(2026, 12, 7, 18, 0, 0, 0, time.UTC)
	s.Add("a", "A - 1", t0)
	s.Add("a", "A - 1", t0.Add(time.Minute)) // hub'as persijungė – ta pati daina nekartojama
	s.Add("a", "", t0.Add(2*time.Minute))    // tuščias – praleidžiamas
	s.Add("a", "A - 2", t0.Add(4*time.Minute))
	s.Add("a", "A - 3", t0.Add(8*time.Minute))
	s.Add("a", "A - 4", t0.Add(12*time.Minute)) // daugiau nei 3 – seniausia išmetama
	s.Add("a", "A - 4", t0.Add(40*time.Minute)) // po 20 min. ta pati – vėl (pakartota)
	got := s.Get("a")
	want := []string{"A - 4", "A - 4", "A - 3"}
	if len(got) != 3 {
		t.Fatalf("%+v", got)
	}
	for i, w := range want {
		if got[i].Title != w {
			t.Fatalf("%d: %q, laukta %q (%+v)", i, got[i].Title, w, got)
		}
	}
	if got[0].T != t0.Add(40*time.Minute).UnixMilli() {
		t.Fatal("naujausia turi būti pirma")
	}
	if len(s.Get("nėra")) != 0 {
		t.Fatal("nežinoma stotis")
	}
	s.Save()
	s2 := New(Config{File: f})
	if err := s2.Load(); err != nil || len(s2.Get("a")) != 3 {
		t.Fatalf("po perkrovimo: %v %+v", err, s2.Get("a"))
	}
}

func TestPrune(t *testing.T) {
	s := New(Config{Stations: 10})
	t0 := time.Now()
	for i := range 11 {
		s.Add(string(rune('a'+i)), "x", t0.Add(time.Duration(i)*time.Minute))
	}
	if len(s.m) != 9 || len(s.Get("a")) != 0 || len(s.Get("k")) != 1 {
		t.Fatalf("liko %d stočių", len(s.m))
	}
}
