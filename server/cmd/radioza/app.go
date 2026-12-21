package main

import (
	"crypto/subtle"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"strings"
	"sync/atomic"
	"time"

	"radioza/server/accounts"
	"radioza/server/health"
	"radioza/server/links"
	"radioza/server/listens"
	"radioza/server/mail"
	"radioza/server/pages"
	"radioza/server/quality"
	"radioza/server/relay"
	"radioza/server/same"
	"radioza/server/songs"
	"radioza/server/stations"
)

type app struct {
	hubs      *relay.Hubs
	listens   *listens.Stats
	health    *health.Health
	quality   *quality.Store
	songs     *songs.Store
	links     *links.Store
	same      *same.Store                 // ta pati radija skirtingais pavadinimais
	pages     atomic.Pointer[pages.Index] // stotys su puslapiais paieškai (seo.go)
	pagesFile string
	accounts  *accounts.Store
	mail      *mail.Mailer
	site      string // nuorodoms laiškuose (https://radioza.lt)
	webRoot   string // web grotuvo failai (index.html dalinimosi nuorodoms)
	resolver  *stations.Resolver
	fail      limiter
	key       string
	noSignup  bool // RADIOZA_SIGNUP=0 – naujos paskyros nekuriamos
	sess      *sessions
	started   time.Time
	log       *slog.Logger
}

func (a *app) routes() http.Handler {
	m := http.NewServeMux()
	m.HandleFunc("GET /v1/ping", func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, map[string]any{"ok": true, "version": version})
	})
	m.HandleFunc("POST /v1/session", a.session)
	m.HandleFunc("GET /v1/stream/{id}", a.auth(a.stream))
	m.HandleFunc("GET /v1/now", a.auth(a.now))
	m.HandleFunc("GET /v1/songs/{id}", a.auth(a.songHistory))
	m.HandleFunc("GET /v1/geek/{id}", a.auth(a.geek))
	m.HandleFunc("GET /v1/events", a.auth(a.events))
	m.HandleFunc("POST /v1/warm", a.auth(a.warm))
	m.HandleFunc("GET /v1/stats", a.authKey(a.stats))
	m.HandleFunc("POST /v1/health", a.auth(a.reportHealth))
	m.HandleFunc("GET /v1/dead", a.auth(a.dead))
	m.HandleFunc("GET /v1/same", a.auth(a.sameStations))
	m.HandleFunc("POST /v1/qos", a.auth(a.reportQoS))
	m.HandleFunc("GET /v1/quality", a.authKey(a.qualityReport))
	m.HandleFunc("GET /v1/top", a.top) // viešas: populiariausios RadioZA stotys
	m.HandleFunc("GET /v1/link/{id}", a.auth(a.link))
	m.HandleFunc("GET /sitemap.xml", a.sitemap)  // viešas: puslapiai paieškos sistemoms (seo.go)
	m.HandleFunc("GET /{cc}", a.countryPage)     // viešas: šalies radijo stotys /lt
	m.HandleFunc("GET /{cc}/{$}", a.countryPage) // /lt/
	m.HandleFunc("GET /{cc}/{name}", a.linkPage) // viešas: trumpa stoties nuoroda /lt/relax-fm-lietuva (share.go)
	m.HandleFunc("GET /s/{id}", a.sPage)         // viešas: stotis be šalies arba sena /s/<uuid>
	m.HandleFunc("GET /s/{slug}/{id}", a.sOldPage)
	a.accountRoutes(m)
	return m
}

// auth – programų raktas („Authorization: Bearer …“ arba ?k=) arba web sesijos slapukas (session.go).
func (a *app) auth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !a.hasKey(r) {
			if _, ok := a.sess.fromRequest(r); !ok {
				http.Error(w, "reikia rakto arba sesijos", http.StatusUnauthorized)
				return
			}
		}
		next(w, r)
	}
}

// authKey – tik su raktu (serverio būsena).
func (a *app) authKey(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !a.hasKey(r) {
			http.Error(w, "neteisingas raktas", http.StatusUnauthorized)
			return
		}
		next(w, r)
	}
}

func (a *app) hasKey(r *http.Request) bool {
	k := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
	if k == "" {
		k = r.URL.Query().Get("k")
	}
	return subtle.ConstantTimeCompare([]byte(k), []byte(a.key)) == 1
}

// listener – kas klauso (statistikai): web slapukas, programos įrenginio id (X-Radioza-Client, su raktu arba sesija)
// arba IP + User-Agent. Diske neišsaugoma (listens paketas laiko tik paros maišas).
func (a *app) listener(r *http.Request) (who, ip string) {
	ip = clientIP(r)
	id, sess := a.sess.fromRequest(r)
	if c := r.Header.Get("X-Radioza-Client"); validClient(c) && (sess || a.hasKey(r)) {
		return "c:" + c, ip // programa be įrašyto rakto (0.37) – su sesija
	}
	if sess {
		return "w:" + id, ip
	}
	return "ip:" + ip + "|" + r.UserAgent(), ip
}

func validClient(c string) bool {
	if len(c) < 8 || len(c) > 64 {
		return false
	}
	for _, ch := range c {
		if !(ch == '-' || ch == '_' || ch >= '0' && ch <= '9' || ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z') {
			return false
		}
	}
	return true
}

// trustProxy – RADIOZA_TRUST_PROXY=1: Caddy kitame konteineryje (privatus adresas), ne tik 127.0.0.1.
var trustProxy bool

// clientIP – X-Forwarded-For paskutinis įrašas tik tada, kai užklausa atėjo iš savo Caddy.
func clientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	if ip := net.ParseIP(host); ip != nil && (ip.IsLoopback() || trustProxy && ip.IsPrivate()) {
		if x := r.Header.Get("X-Forwarded-For"); x != "" {
			parts := strings.Split(x, ",")
			return strings.TrimSpace(parts[len(parts)-1])
		}
	}
	return host
}

func idsParam(r *http.Request, limit int) ([]string, error) {
	var out []string
	seen := map[string]bool{}
	for _, id := range strings.Split(r.URL.Query().Get("ids"), ",") {
		id = strings.ToLower(strings.TrimSpace(id))
		if id == "" || seen[id] {
			continue
		}
		if !stations.ValidID(id) {
			return nil, fmt.Errorf("blogas stoties id: %q", id)
		}
		seen[id] = true
		out = append(out, id)
	}
	if len(out) == 0 {
		return nil, errors.New("nenurodyta ids")
	}
	if len(out) > limit {
		return nil, fmt.Errorf("per daug stočių (daugiausia %d)", limit)
	}
	return out, nil
}

func writeJSON(w http.ResponseWriter, v any) {
	if w.Header().Get("Content-Type") == "" {
		w.Header().Set("Content-Type", "application/json; charset=utf-8")
	}
	_ = json.NewEncoder(w).Encode(v)
}
