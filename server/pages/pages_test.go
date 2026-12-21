package pages

import (
	"fmt"
	"path/filepath"
	"testing"

	"radioza/server/stations"
)

func st(n int, name, cc string, clicks int) stations.Station {
	return stations.Station{UUID: fmt.Sprintf("%08d-0000-0000-0000-000000000000", n), Name: name, Country: cc, Clicks: clicks, Tags: "pop, Pop,rock"}
}

func TestBuild(t *testing.T) {
	var all []stations.Station
	for i := 0; i < 80; i++ { // Lietuva – visos, Vokietija – 50
		all = append(all, st(i, fmt.Sprint("LT ", i), "LT", 0), st(100+i, fmt.Sprint("DE ", i), "de", 100-i))
	}
	for i := 0; i < 9; i++ { // retai klausoma šalis – 5
		all = append(all, st(300+i, fmt.Sprint("IS ", i), "IS", 1))
	}
	all = append(all, st(400, "TOP 100 CHARTS", "FR", 500), st(401, "BreakZ.FM", "FR", 3), st(402, "breakz fm", "FR", 2), st(403, "Be šalies", "", 900), st(404, "?", "FR", 900))
	x := Build(all, [][]string{{Short(all[len(all)-4].UUID), Short(all[len(all)-5].UUID)}}, 1)
	for cc, n := range map[string]int{"LT": 80, "DE": 50, "IS": 5, "FR": 1, "": 0} {
		if got := len(x.Country(cc)); got != n {
			t.Errorf("%s: %d, laukta %d", cc, got, n)
		}
	}
	bz := x.Country("fr")[0]
	if bz.Name != "BreakZ.FM" || x.Canonical("00000400-0000-0000-0000-000000000000") != bz.ID || x.Canonical(bz.ID) != "" {
		t.Fatalf("dublis: %+v %v", bz, x.Alias)
	}
	if len(bz.Tags) != 2 {
		t.Fatalf("žymos: %v", bz.Tags)
	}
	f := filepath.Join(t.TempDir(), "p.json")
	if err := x.Save(f); err != nil {
		t.Fatal(err)
	}
	y, err := Load(f)
	if err != nil || len(y.Items) != len(x.Items) || y.Get(bz.ID) == nil || len(y.Similar(*x.Country("LT")[0], 7)) != 7 || y.Countries()[0] != "LT" {
		t.Fatal(err, len(y.Items), y.Countries())
	}
	var none *Index // dar nesudaryta
	if none.Get("a") != nil || none.Country("LT") != nil || none.Canonical("a") != "" || none.Countries() != nil || none.Similar(Item{}, 5) != nil {
		t.Fatal("nil rodyklė")
	}
}
