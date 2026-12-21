package quality

import (
	"testing"
	"time"
)

var day0 = time.Date(2026, 12, 5, 12, 0, 0, 0, time.UTC)

func TestHist(t *testing.T) {
	var h Hist
	for _, v := range []float64{100, 200, 900, 1000, 5000} { // krepšiai: ≤125, ≤250, ≤1000, ≤1000, ≤8000
		h.Add(v, MsBase)
	}
	if got := h.Q(.5, MsBase); got != 1000 {
		t.Fatalf("p50 %v", got)
	}
	if got := h.Q(.9, MsBase); got != 8000 {
		t.Fatalf("p90 %v", got)
	}
	h.Add(1e9, MsBase) // per didelė – paskutinis krepšys
	if h[len(h)-1] != 1 {
		t.Fatalf("paskutinis krepšys: %v", h)
	}
	if (Hist{}).Q(.5, MsBase) != 0 {
		t.Fatal("tuščias")
	}
}

func TestReportAndDisk(t *testing.T) {
	dir := t.TempDir()
	s := New(Config{Dir: dir})
	s.Add("a", "Liquid DnB Station", "RU", day0, func(d *Day) {
		d.ConnSec, d.Freezes, d.Drops = 1800, 3, 1 // 4 per pusvalandį → 8/h
		d.Grabs, d.Gaps = 40, 2
		d.Stalls, d.PlayedSec = 2, 3600
	})
	s.Add("b", "Ramus", "LT", day0, func(d *Day) { d.ConnSec, d.PlayedSec, d.Starts = 3600, 3600, 1 })
	s.Add("a", "", "", day0.Add(-24*time.Hour), func(d *Day) { d.Stalls = 10 }) // vakar
	r := s.Report(1, day0)
	if len(r) != 2 || r[0].ID != "a" || r[0].DropsPerHour != 8 || r[0].GapPct != 5 || r[0].StallsPerHour != 2 || r[0].Name != "Liquid DnB Station" {
		t.Fatalf("šiandien: %+v", r)
	}
	if r := s.Report(2, day0); r[0].Stalls != 12 {
		t.Fatalf("2 paros: %d", r[0].Stalls)
	}
	s.Save()
	s2 := New(Config{Dir: dir})
	if err := s2.Load(day0); err != nil {
		t.Fatal(err)
	}
	if r := s2.Report(2, day0); len(r) != 2 || r[0].Stalls != 12 || r[0].Country != "RU" {
		t.Fatalf("po įkėlimo: %+v", r)
	}
	// senesnės nei KeepDays – išmetamos
	s3 := New(Config{Dir: dir, KeepDays: 1})
	_ = s3.Load(day0.Add(48 * time.Hour))
	if r := s3.Report(10, day0.Add(48*time.Hour)); len(r) != 0 {
		t.Fatalf("senos liko: %+v", r)
	}
}

func TestAllow(t *testing.T) {
	s := New(Config{PerWho: 2})
	if !s.Allow("w", "a", day0) || !s.Allow("w", "a", day0) || s.Allow("w", "a", day0) {
		t.Fatal("riba 2")
	}
	if !s.Allow("w", "b", day0) || !s.Allow("x", "a", day0) {
		t.Fatal("kita stotis / kitas klausytojas")
	}
	if !s.Allow("w", "a", day0.Add(11*time.Minute)) {
		t.Fatal("po 10 min. – vėl galima")
	}
}
