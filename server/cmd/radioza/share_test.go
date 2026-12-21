package main

import (
	"log/slog"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"radioza/server/links"
)

func TestShareHTML(t *testing.T) {
	page := `<head><title>RadioZA – pasaulio radijas</title><meta name="description" content="senas"></head>`
	out := shareHTML(page, "https://radioza.lt", head{Title: `Rock "FM" <1> – RadioZA`, Desc: "Klausyk", Img: "https://x.lt/a.png", Path: "/lt/rock-fm", ID: "abc"})
	for _, want := range []string{`<title>Rock &#34;FM&#34; &lt;1&gt; – RadioZA</title>`, `content="Klausyk">`,
		`og:image" content="https://x.lt/a.png"`, `og:url" content="https://radioza.lt/lt/rock-fm"`,
		`<meta name="rz-station" content="abc">`, `<link rel="canonical" href="https://radioza.lt/lt/rock-fm">`} {
		if !strings.Contains(out, want) {
			t.Fatalf("trūksta %q:\n%s", want, out)
		}
	}
	if strings.Contains(out, "senas") || strings.Count(out, "<title>") != 1 {
		t.Fatalf("senos žymos liko: %s", out)
	}
}

func TestShortLinks(t *testing.T) {
	dir := t.TempDir()
	os.WriteFile(filepath.Join(dir, "index.html"), []byte(`<head><title>x</title></head><div id="app"></div>`), 0o644)
	lk, _ := links.Open("", 0)
	id := "311716b6-a375-4342-81da-3ae2c6fca8ad"
	lk.Assign(id, "LT", "RELAX FM Lietuva")
	a := &app{webRoot: dir, site: "https://radioza.lt", links: lk, log: slog.New(slog.DiscardHandler)}
	w := do(a.routes(), "GET", "/lt/relax-fm-lietuva", "", nil)
	if b := w.Body.String(); w.Code != 200 || !strings.Contains(b, `<meta name="rz-station" content="`+id+`">`) ||
		!strings.Contains(b, `og:url" content="https://radioza.lt/lt/relax-fm-lietuva"`) || !strings.Contains(b, `<div id="app">`) {
		t.Fatalf("trumpa nuoroda: %d %s", w.Code, b)
	}
	for _, old := range []string{"/s/" + id, "/s/relax-fm-lietuva/" + id} {
		if w := do(a.routes(), "GET", old, "", nil); w.Code != 301 || w.Header().Get("Location") != "/lt/relax-fm-lietuva" {
			t.Fatalf("%s: %d %q", old, w.Code, w.Header().Get("Location"))
		}
	}
	for _, bad := range []string{"/lt/nera-tokios", "/s/nera-tokios", "/xyz/a", "/s/a/not-a-uuid"} {
		w := do(a.routes(), "GET", bad, "", nil)
		if w.Code != 404 || !strings.Contains(w.Body.String(), `<div id="app">`) || strings.Contains(w.Body.String(), "rz-station") {
			t.Fatalf("%s: %d %s", bad, w.Code, w.Body.String())
		}
	}
}
