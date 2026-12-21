package main

import (
	"encoding/json"
	"log/slog"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
	"time"

	"radioza/server/links"
	"radioza/server/songs"
	"radioza/server/stations"
)

func seoApp(t *testing.T) *app {
	t.Helper()
	dir := t.TempDir()
	page := `<!doctype html><html lang="lt"><head><title>x</title><meta name="description" content="y"></head><body><div id="app"></div><!--ssr--><div id="ssr">pradžia</div><!--/ssr--></body></html>`
	if err := os.WriteFile(filepath.Join(dir, "index.html"), []byte(page), 0o644); err != nil {
		t.Fatal(err)
	}
	lk, _ := links.Open("", 0)
	a := &app{webRoot: dir, site: "https://radioza.lt", links: lk, log: slog.New(slog.DiscardHandler), songs: songs.New(songs.Config{})}
	a.catalogDone([]stations.Station{
		{UUID: "11111111-0000-0000-0000-000000000001", Name: `Rock "FM" </script><b>`, Country: "LT", Codec: "MP3", Bitrate: 128, Tags: "rock,pop", Homepage: "https://www.rockfm.lt/", Clicks: 9},
		{UUID: "11111112-0000-0000-0000-000000000002", Name: "ZipFM", Country: "LT", Tags: "pop", Homepage: "javascript:alert(1)", Clicks: 20},
		{UUID: "11111113-0000-0000-0000-000000000003", Name: "BreakZ.FM", Country: "DE", Clicks: 20},
		{UUID: "11111114-0000-0000-0000-000000000004", Name: "TOP 100", Country: "DE", Clicks: 90},
	}, [][]string{{"11111113-0000", "11111114-0000"}})
	a.songs.Add("11111112-0000-0000-0000-000000000002", "ABBA - Waterloo", time.Now())
	a.songs.Add("11111112-0000-0000-0000-000000000002", "Queen - Innuendo", time.Now())
	a.songs.Add("11111112-0000-0000-0000-000000000002", "ABBA - Waterloo", time.Now())
	return a
}

func TestSEOStation(t *testing.T) {
	a := seoApp(t)
	b := do(a.routes(), "GET", "/lt/zipfm", "", nil).Body.String()
	for _, want := range []string{`<html lang="lt" data-lang="lt">`, `<title>ZipFM – klausyk gyvai internetu | RadioZA</title>`, `<h1>ZipFM – klausyk gyvai internetu</h1>`,
		"ABBA - Waterloo", `data-for="station:11111112-0000-0000-0000-000000000002"`, `<a href="/lt" data-cc="LT">Lietuva</a>`, "Panašios stotys",
		`<link rel="canonical" href="https://radioza.lt/lt/zipfm">`, `"@type":"BreadcrumbList"`} {
		if !strings.Contains(b, want) {
			t.Errorf("trūksta %q", want)
		}
	}
	if strings.Count(b, "ABBA - Waterloo") != 1 {
		t.Error("ta pati daina kartojasi")
	}
	if strings.Contains(b, "pradžia") || strings.Contains(b, "javascript:") {
		t.Fatal(b)
	}
	en := do(a.routes(), "GET", "/lt/zipfm", "", map[string]string{"Accept-Language": "en-US,en;q=0.9,lt;q=0.5"}).Body.String()
	if !strings.Contains(en, `<html lang="en">`) || !strings.Contains(en, "ZipFM – listen live online") || !strings.Contains(en, "Lithuania") {
		t.Fatal(en)
	}
	if l := do(a.routes(), "GET", "/lt/zipfm?lang=lt", "", map[string]string{"Accept-Language": "en"}).Body.String(); !strings.Contains(l, `<html lang="lt">`) || !strings.Contains(l, "klausyk gyvai") {
		t.Fatal(l)
	}
	if de := do(a.routes(), "GET", "/de/breakz-fm", "", nil).Body.String(); !strings.Contains(de, "<title>BreakZ.FM (Germany) – listen live online | RadioZA</title>") {
		t.Fatal(de)
	}
	// Vardas iš katalogo – bet kieno įrašytas: negali išeiti iš žymos ar JSON.
	x := do(a.routes(), "GET", "/lt/rock-fm-script-b", "", nil).Body.String()
	if strings.Contains(x, "<b>") || strings.Count(x, "</script>") != 2 || !strings.Contains(x, ">rockfm.lt</a>") {
		t.Fatal(x)
	}
	for _, m := range regexp.MustCompile(`(?s)<script type="application/ld\+json">(.*?)</script>`).FindAllStringSubmatch(x, -1) {
		if !json.Valid([]byte(m[1])) {
			t.Fatal(m[1])
		}
	}
	// Dublis: puslapis veikia, bet tikrasis – kitas.
	p, _ := a.links.Assign("11111114-0000-0000-0000-000000000004", "DE", "TOP 100")
	a.resolver = nil
	if c := a.index().Canonical("11111114-0000-0000-0000-000000000004"); c != "11111113-0000-0000-0000-000000000003" || p != "de/top-100" {
		t.Fatal(c, p)
	}
}

func TestSEOCountryAndSitemap(t *testing.T) {
	a := seoApp(t)
	b := do(a.routes(), "GET", "/lt", "", nil).Body.String()
	for _, want := range []string{"<title>Lietuvos radijo stotys internetu – klausyk gyvai | RadioZA</title>", `<meta name="rz-country" content="LT">`,
		`<a href="/lt/zipfm" data-id="11111112-0000-0000-0000-000000000002">ZipFM</a>`, `<a href="/de" data-cc="DE">Vokietija</a>`} {
		if !strings.Contains(b, want) {
			t.Errorf("trūksta %q", want)
		}
	}
	for _, p := range []string{"/LT", "/lt/"} {
		if w := do(a.routes(), "GET", p, "", nil); w.Code != 301 || w.Header().Get("Location") != "/lt" {
			t.Errorf("%s: %d %s", p, w.Code, w.Header().Get("Location"))
		}
	}
	for _, p := range []string{"/zz", "/fr", "/abc"} { // ne šalis, be stočių
		if w := do(a.routes(), "GET", p, "", nil); w.Code != 404 || strings.Contains(w.Body.String(), "rz-country") {
			t.Errorf("%s: %d", p, w.Code)
		}
	}
	m := do(a.routes(), "GET", "/sitemap.xml", "", nil).Body.String()
	if strings.Count(m, "<url>") != 7 || !strings.Contains(m, "<loc>https://radioza.lt/de/breakz-fm</loc>") || strings.Contains(m, "top-100") {
		t.Fatal(m)
	}
}
