package main

import (
	"crypto/rand"
	"encoding/hex"
	"errors"
	"io/fs"
	"net/http"
	"net/url"
	"os"
	"path"
	"strings"
)

// Savarankiškas serveris (docs/selfhost.md, RADIOZA_SERVE_WEB=1): vienas procesas duoda ir API, ir web grotuvą –
// be atskirai sukonfigūruoto Caddy. radioza.lt failus duoda Caddy, ten ši dalis išjungta.

const (
	upstream = "https://radioza.lt" // Android programa platinama ten
	csp      = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https: data:; " +
		"media-src 'self' https:; connect-src 'self' https://*.api.radio-browser.info; object-src 'none'; base-uri 'none'; frame-ancestors 'none'"
)

// loadKey – RADIOZA_KEY arba <duomenys>/key (pirmą kartą sukuriamas).
func loadKey(data string) (string, error) {
	if k := os.Getenv("RADIOZA_KEY"); k != "" {
		if len(k) < 16 {
			return "", errors.New("RADIOZA_KEY – bent 16 simbolių")
		}
		return k, nil
	}
	file := data + "/key"
	b, err := os.ReadFile(file)
	if err == nil {
		if k := strings.TrimSpace(string(b)); len(k) >= 16 {
			return k, nil
		}
		return "", errors.New(file + " – per trumpas raktas")
	}
	if !os.IsNotExist(err) {
		return "", err
	}
	r := make([]byte, 24)
	_, _ = rand.Read(r)
	k := hex.EncodeToString(r)
	if err := os.MkdirAll(data, 0o750); err != nil {
		return "", err
	}
	return k, os.WriteFile(file, []byte(k+"\n"), 0o600)
}

// secure – ar slapukas gali būti „Secure“: naršyklės tokio nesaugo atidarius serverį vietiniame tinkle per http.
func (a *app) secure(r *http.Request) bool {
	return strings.HasPrefix(a.site, "https://") || r.TLS != nil || r.Header.Get("X-Forwarded-Proto") == "https"
}

// serveWeb – web grotuvo failai iš webRoot; kitkas (API, stočių ir šalių puslapiai) – next.
func (a *app) serveWeb(next http.Handler) http.Handler {
	root := os.DirFS(a.webRoot)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/v1/") {
			next.ServeHTTP(w, r)
			return
		}
		h := w.Header()
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Referrer-Policy", "no-referrer")
		h.Set("Content-Security-Policy", csp)
		if r.Method != http.MethodGet && r.Method != http.MethodHead {
			next.ServeHTTP(w, r)
			return
		}
		if r.URL.Path == "/robots.txt" {
			h.Set("Content-Type", "text/plain; charset=utf-8")
			_, _ = w.Write([]byte("User-agent: *\nDisallow: /v1/stream/\nDisallow: /v1/events\n\nSitemap: " + a.site + "/sitemap.xml\n"))
			return
		}
		name := strings.TrimPrefix(path.Clean("/"+r.URL.Path), "/")
		if name == "" {
			name = "."
		}
		if st, err := fs.Stat(root, name); err == nil {
			if st.IsDir() {
				name = path.Join(name, "index.html")
				_, err = fs.Stat(root, name)
			}
			if err == nil {
				if strings.HasPrefix(name, "assets/") { // pavadinime – turinio maišas
					h.Set("Cache-Control", "public, max-age=31536000, immutable")
				} else {
					h.Set("Cache-Control", "no-cache")
				}
				http.ServeFileFS(w, r, root, name)
				return
			}
		}
		switch {
		case r.URL.Path == "/android" || strings.HasPrefix(r.URL.Path, "/android/"):
			http.Redirect(w, r, upstream+"/android/", http.StatusFound)
		case strings.HasPrefix(r.URL.Path, "/privatumas"):
			h.Set("Content-Type", "text/plain; charset=utf-8")
			_, _ = w.Write([]byte("Tai savarankiškai paleistas RadioZA serveris. Už čia saugomus duomenis atsako jo savininkas.\n\n" +
				"This is a self-hosted RadioZA server. Its operator is responsible for the data stored here.\n"))
		default:
			next.ServeHTTP(w, r)
		}
	})
}

// sameHost – užklausa iš to paties adreso, kuriuo atidarytas serveris (savas domenas, vietinis IP).
func sameHost(origin string, r *http.Request) bool {
	u, err := url.Parse(origin)
	return err == nil && u.Host != "" && strings.EqualFold(u.Host, r.Host)
}
