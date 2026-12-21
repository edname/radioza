package listens

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

var t0 = time.Date(2026, 12, 4, 10, 0, 0, 0, time.UTC)

func at(min int) time.Time { return t0.Add(time.Duration(min) * time.Minute) }

func top(t *testing.T, s *Stats, p string, now time.Time) []Entry {
	t.Helper()
	s.top = map[string]cached{} // be kešo
	v, err := s.Top(p, 0, now)
	if err != nil {
		t.Fatal(err)
	}
	return v.Stations
}

func TestCountsAfterTenMinutesOncePerDay(t *testing.T) {
	s := New(Config{})
	stop := s.Start("a", "1.1.1.1", "st1", "Stotis 1", "LT", at(0))
	s.Tick(at(9))
	if got := top(t, s, "day", at(9)); len(got) != 0 {
		t.Fatalf("9 min – dar neturi būti klausymo: %+v", got)
	}
	s.Tick(at(10))
	stop(at(30))
	// Tas pats klausytojas vėl tą pačią dieną – neskaičiuojamas antrą kartą.
	s.Start("a", "1.1.1.1", "st1", "Stotis 1", "LT", at(60))(at(90))
	got := top(t, s, "day", at(90))
	if len(got) != 1 || got[0].Listens != 1 || got[0].Name != "Stotis 1" || got[0].Hours != 1 {
		t.Fatalf("laukta 1 klausymo ir 1 val.: %+v", got)
	}
}

func TestSplitConnectionsAddUp(t *testing.T) {
	s := New(Config{})
	s.Start("a", "ip", "st1", "", "", at(0))(at(4))
	s.Start("a", "ip", "st1", "", "", at(20))(at(24))
	if got := top(t, s, "day", at(25)); len(got) != 0 {
		t.Fatalf("8 min – per mažai: %+v", got)
	}
	s.Start("a", "ip", "st1", "", "", at(30))(at(33))
	if got := top(t, s, "day", at(33)); len(got) != 1 || got[0].Listens != 1 {
		t.Fatalf("4+4+3 min turi būti klausymas: %+v", got)
	}
}

// Lygiagrečios jungtys laiko nedaugina: kitaip stotį į viršų iškeltų vienas žmogus, atidaręs ją dešimt kartų.
func TestParallelConnectionsCountOnce(t *testing.T) {
	s := New(Config{})
	first := s.Start("b", "ip", "st1", "", "", at(0))
	for range 40 {
		s.Start("b", "ip", "st1", "", "", at(1))
	}
	short := s.Start("b", "ip", "st1", "", "", at(2))
	short(at(3)) // trumpesnė jungtis neištrina to, ką skaičiuoja kitos
	first(at(4))
	s.Tick(at(9))
	if got := top(t, s, "day", at(9)); len(got) != 0 {
		t.Fatalf("praėjo tik 9 min: %+v", got)
	}
	s.Tick(at(10))
	if got := top(t, s, "day", at(10)); len(got) != 1 || got[0].Listens != 1 || s.days["2026-12-04"]["st1"].Seconds != 600 {
		t.Fatalf("laukta 1 klausymo ir 600 s: %+v", got)
	}
	// Kitas klausytojas ir kita stotis – atskirai.
	s.Start("c", "ip2", "st1", "", "", at(10))
	s.Start("b", "ip", "st2", "", "", at(10))
	s.Tick(at(20))
	if got := top(t, s, "day", at(20)); len(got) != 2 || got[0].Listens != 2 || got[1].Listens != 1 {
		t.Fatalf("%+v", got)
	}
}

func TestPerIPCapAndRanking(t *testing.T) {
	s := New(Config{PerIP: 2})
	for _, l := range []string{"a", "b", "c"} {
		s.Start(l, "same-ip", "st1", "", "", at(0))(at(15))
	}
	s.Start("d", "ip-d", "st2", "", "", at(0))(at(15))
	s.Start("e", "ip-e", "st2", "", "", at(0))(at(15))
	s.Start("f", "ip-f", "st2", "", "", at(0))(at(15))
	got := top(t, s, "week", at(16))
	if len(got) != 2 || got[0].ID != "st2" || got[0].Listens != 3 || got[1].Listens != 2 {
		t.Fatalf("laukta st2=3, st1=2 (IP riba): %+v", got)
	}
}

func TestPeriodsAndNewDay(t *testing.T) {
	s := New(Config{})
	// Prieš 10 dienų, vakar ir šiandien.
	for _, d := range []int{-10, -1, 0} {
		base := t0.AddDate(0, 0, d)
		s.Start("a", "ip", "st1", "", "", base)(base.Add(12 * time.Minute))
	}
	now := t0.Add(time.Hour)
	if n := top(t, s, "day", now)[0].Listens; n != 1 {
		t.Fatalf("diena: %d", n)
	}
	if n := top(t, s, "week", now)[0].Listens; n != 2 {
		t.Fatalf("savaitė (tas pats klausytojas kitą dieną skaičiuojamas): %d", n)
	}
	if n := top(t, s, "month", now)[0].Listens; n != 3 {
		t.Fatalf("mėnuo: %d", n)
	}
	if _, err := s.Top("year", 0, now); err == nil {
		t.Fatal("neleistinas laikotarpis turi grąžinti klaidą")
	}
}

func TestPersistence(t *testing.T) {
	dir := t.TempDir()
	s := New(Config{Dir: dir})
	if err := s.Load(at(0)); err != nil {
		t.Fatal(err)
	}
	s.Start("a", "ip", "st1", "Stotis", "LT", at(0))(at(6))
	s.Start("b", "ip2", "st1", "Stotis", "LT", at(0))(at(11))
	s.Close(at(11))

	// Paleidus iš naujo tą pačią dieną: a turi 6 min ir dar 4 min užbaigia klausymą; b – nebeskaičiuojamas.
	s2 := New(Config{Dir: dir})
	if err := s2.Load(at(20)); err != nil {
		t.Fatal(err)
	}
	s2.Start("a", "ip", "st1", "", "", at(20))(at(24))
	s2.Start("b", "ip2", "st1", "", "", at(20))(at(40))
	got := top(t, s2, "day", at(40))
	if len(got) != 1 || got[0].Listens != 2 || got[0].Name != "Stotis" {
		t.Fatalf("po paleidimo iš naujo laukta 2 klausymų: %+v", got)
	}
	s2.Close(at(40))

	// Kitą dieną druska nauja – vakarykštės maišos nebelieka.
	s3 := New(Config{Dir: dir})
	if err := s3.Load(t0.AddDate(0, 0, 1)); err != nil {
		t.Fatal(err)
	}
	if len(s3.cur.Acc) != 0 || string(s3.cur.Salt) == string(s2.cur.Salt) {
		t.Fatal("nauja diena turi prasidėti su nauja druska ir be maišų")
	}
	if n := top(t, s3, "week", t0.AddDate(0, 0, 1))[0].Listens; n != 2 {
		t.Fatalf("vakarykštė diena turi likti savaitės sąraše: %d", n)
	}
}

func TestPeople(t *testing.T) {
	dir := t.TempDir()
	s := New(Config{Dir: dir})
	s.Start("w:a", "ip", "st1", "", "", at(0))(t0.Add(40 * time.Second)) // 40 + 30 s per dvi stotis – vienas klausytojas
	if p := s.People(1, at(1)); len(p) != 0 {
		t.Fatalf("40 s – per mažai: %+v", p)
	}
	s.Start("w:a", "ip", "st2", "", "", at(2))(at(2).Add(30 * time.Second))
	s.Start("w:a", "ip", "st1", "", "", at(5))(at(50))
	s.Start("c:b", "ip", "st1", "", "", at(5))(at(9))
	s.Start("ip:1.1.1.1|VLC", "ip", "st1", "", "", at(5))(at(9))
	want := People{Web: 1, App: 1, Other: 1}
	if p := s.People(1, at(60))["2026-12-04"]; p != want {
		t.Fatalf("%+v", p)
	}
	s.Save()
	s = New(Config{Dir: dir}) // paleidus iš naujo – neskaičiuojama antrą kartą
	if err := s.Load(at(60)); err != nil {
		t.Fatal(err)
	}
	s.Start("w:a", "ip", "st1", "", "", at(61))(at(70))
	if p := s.People(1, at(70))["2026-12-04"]; p != want {
		t.Fatalf("po paleidimo iš naujo: %+v", p)
	}
	next := at(24 * 60)
	s.Start("w:a", "ip", "st1", "", "", next)(next.Add(2 * time.Minute)) // kita para
	if p := s.People(7, next); len(p) != 2 || p["2026-12-05"] != (People{Web: 1}) {
		t.Fatalf("kita para: %+v", p)
	}
	b, err := os.ReadFile(filepath.Join(dir, "people.json"))
	if err != nil || strings.Contains(string(b), "ip") {
		t.Fatalf("faile tik skaičiai: %s %v", b, err)
	}
}
