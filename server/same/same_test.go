package same

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"net/http/httptest"
	"net/url"
	"path/filepath"
	"reflect"
	"testing"
	"time"

	"radioza/server/stations"
)

func st(id, name, u string, clicks int) stations.Station {
	return stations.Station{UUID: id, Name: name, URL: u, Clicks: clicks}
}

func fin(u, name string, redirected bool) Final {
	p, _ := url.Parse(u)
	return Final{URL: p, Name: name, Redirected: redirected}
}

func scan(t *testing.T, all []stations.Station, probes map[string]Final) [][]string {
	t.Helper()
	f := filepath.Join(t.TempDir(), "same.json")
	cfg := Config{File: f,
		Catalog: func(_ context.Context, each func(stations.Station)) error {
			for _, s := range all {
				each(s)
			}
			return nil
		},
		Probe: func(_ context.Context, u string) (Final, error) {
			if r, ok := probes[u]; ok {
				return r, nil
			}
			return Final{}, errors.New("neatsako")
		}}
	if err := New(cfg).Scan(context.Background()); err != nil {
		t.Fatal(err)
	}
	s := New(cfg) // iš failo
	if err := s.Load(); err != nil {
		t.Fatal(err)
	}
	return s.Data().Groups
}

// BreakZ: kiti vardai, kiti serveriai, laikini raktai – viena grupė, pirmas tikrasis vardas; vienišas to paties domeno
// adresas (radio.breakz.fm) randamas antru ratu.
func TestBreakz(t *testing.T) {
	all := []stations.Station{
		st("a", "# TOP 100 DJ CHARTS", "https://breakz-high.rautemusik.fm/?ref=1", 900),
		st("b", "BreakZ.FM - Charts & Remixe", "https://breakz-high.rautemusik.fm/?ref=2", 5),
		st("c", "#CLUB RADIO", "https://stream.breakz.fm/?ref=1", 50),
		st("d", "NICHT EINSCHALTEN", "https://stream.breakz.fm/?ref=2", 60),
		st("e", "CLUB CHARTS", "https://radio.breakz.fm/", 1),
		st("f", "ChartHits", "https://charthits.rautemusik.fm/?ref=1", 70),
	}
	p := map[string]Final{}
	for i, s := range all {
		p[s.URL] = fin(fmt.Sprintf("https://rautemusik.stream%d.radiohost.de/breakz?ref=%d&upd-meta&_art=x%d", 30+i, i, i), "Breakz.FM", true)
	}
	p[all[5].URL] = fin("https://rautemusik.stream30.radiohost.de/charthits?ref=1", "ChartHits.FM", true)
	if g := scan(t, all, p); !reflect.DeepEqual(g, [][]string{{"b", "a", "d", "c", "e"}}) {
		t.Fatal(g)
	}
}

func TestNotMerged(t *testing.T) {
	all := []stations.Station{
		st("a", "Ambient", "https://eilo.org/streamer.php?ch=ambient", 1), // „?…“ skiria stotis
		st("b", "Dubstep", "https://eilo.org/streamer.php?ch=dubstep", 1),
		st("c", "Viena", "http://x.lt/go?ref=1", 1), // skirtingi serveriai, vardo nėra
		st("d", "Kita", "http://x.lt/go?ref=2&s=2", 1),
		st("e", "Neatsako 1", "http://y.lt/live?id=1", 1),
		st("f", "Neatsako 2", "http://y.lt/live?id=2", 1),
	}
	p := map[string]Final{
		all[0].URL: fin(all[0].URL, "EILO", false),
		all[1].URL: fin(all[1].URL, "EILO", false),
		all[2].URL: fin("http://s1.cdn.lt/live", "no name", true),
		all[3].URL: fin("http://s2.cdn.lt/live", "no name", true),
	}
	if g := scan(t, all, p); len(g) != 0 {
		t.Fatal(g)
	}
}

// Tas pats adresas (ar tik kita žyma) – ta pati stotis net neatsakius; pirmas – populiariausias.
func TestSameURL(t *testing.T) {
	all := []stations.Station{
		st("a", "Viena", "http://x.lt/live", 1), st("b", "Kita", "https://X.lt/live/", 9), st("c", "Trečia", "https://x.lt/live?utm_source=rb", 5),
		st("d", "Laut", "https://a.stream.laut.fm/a?u=1", 1), st("e", "Laut 2", "https://a.stream.laut.fm/a?u=2", 2),
	}
	if g := scan(t, all, nil); !reflect.DeepEqual(g, [][]string{{"b", "c", "a"}, {"e", "d"}}) {
		t.Fatal(g)
	}
}

func TestProbe(t *testing.T) {
	m := http.NewServeMux()
	m.HandleFunc("/go", func(w http.ResponseWriter, r *http.Request) { http.Redirect(w, r, "/live?_art=1", http.StatusFound) })
	m.HandleFunc("/live", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "audio/mpeg")
		w.Header().Set("icy-name", "Gyva FM")
		w.WriteHeader(200)
		w.(http.Flusher).Flush()
		<-r.Context().Done()
	})
	m.HandleFunc("/geo.mp3", func(w http.ResponseWriter, r *http.Request) { // „jūsų šalyje neveikia“
		w.Header().Set("Content-Type", "audio/mpeg")
		w.Header().Set("Content-Length", "4")
		_, _ = w.Write([]byte("abcd"))
	})
	m.HandleFunc("/page", func(w http.ResponseWriter, r *http.Request) { w.Header().Set("Content-Type", "text/html") })
	srv := httptest.NewServer(m)
	defer srv.Close()
	s := New(Config{Client: stations.Client(true)})
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	f, err := s.probe(ctx, srv.URL+"/go")
	if err != nil || !f.Redirected || f.Name != "Gyva FM" || f.URL.Path != "/live" {
		t.Fatal(f, err)
	}
	for _, p := range []string{"/geo.mp3", "/page", "/nera"} {
		if _, err := s.probe(ctx, srv.URL+p); err == nil {
			t.Fatal(p, "neturi tikti")
		}
	}
}
