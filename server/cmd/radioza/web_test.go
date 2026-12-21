package main

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestLoadKey(t *testing.T) {
	t.Setenv("RADIOZA_KEY", "")
	dir := filepath.Join(t.TempDir(), "d")
	a, err := loadKey(dir)
	b, err2 := loadKey(dir)
	if err != nil || err2 != nil || len(a) != 48 || a != b {
		t.Fatal(a, b, err, err2)
	}
	if st, _ := os.Stat(dir + "/key"); st.Mode().Perm() != 0o600 {
		t.Fatal(st.Mode())
	}
	t.Setenv("RADIOZA_KEY", "trumpas")
	if _, err := loadKey(dir); err == nil {
		t.Fatal("trumpas raktas priimtas")
	}
}

func TestServeWeb(t *testing.T) {
	a := seoApp(t)
	a.site, a.sess = "http://192.168.1.5:8090", newSessions("k")
	if err := os.MkdirAll(a.webRoot+"/assets", 0o755); err != nil {
		t.Fatal(err)
	}
	_ = os.WriteFile(a.webRoot+"/assets/x.js", []byte("1"), 0o644)
	_ = os.WriteFile(filepath.Dir(a.webRoot)+"/paslaptis", []byte("slapta"), 0o644)
	h := a.serveWeb(a.routes())
	get := func(p string) *httptest.ResponseRecorder { return do(h, "GET", p, "", nil) }
	if w := get("/"); w.Code != 200 || !strings.Contains(w.Body.String(), `id="app"`) || w.Header().Get("Content-Security-Policy") == "" {
		t.Fatal(w.Code, w.Body)
	}
	if w := get("/assets/x.js"); w.Code != 200 || !strings.Contains(w.Header().Get("Cache-Control"), "immutable") {
		t.Fatal(w.Code, w.Header())
	}
	if w := get("/robots.txt"); !strings.Contains(w.Body.String(), "http://192.168.1.5:8090/sitemap.xml") {
		t.Fatal(w.Body)
	}
	if w := get("/lt/zipfm"); w.Code != 200 || !strings.Contains(w.Body.String(), "ZipFM") {
		t.Fatal(w.Code)
	}
	if w := get("/android/latest.json"); w.Code != 302 || w.Header().Get("Location") != "https://radioza.lt/android/" {
		t.Fatal(w.Code, w.Header())
	}
	for _, p := range []string{"/../paslaptis", "/assets/../../paslaptis", "/%2e%2e/paslaptis", "/assets", "/nera.js"} {
		r := httptest.NewRequest("GET", "/", nil)
		r.URL.Path = strings.ReplaceAll(p, "%2e", ".")
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if w.Code == 200 || strings.Contains(w.Body.String(), "slapta") {
			t.Errorf("%s: %d %s", p, w.Code, w.Body)
		}
	}
	// Vietiniame tinkle per http slapukas – be Secure (kitaip naršyklė jo nesaugotų); savo adreso Origin tinka, svetimas – ne.
	for origin, code := range map[string]int{"http://192.168.1.5:8090": 200, "https://blogas.example": 403} {
		r := httptest.NewRequest("POST", "http://192.168.1.5:8090/v1/session", nil)
		r.Header.Set("Origin", origin)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if w.Code != code || strings.Contains(w.Header().Get("Set-Cookie"), "Secure") {
			t.Errorf("%s: %d %s", origin, w.Code, w.Header())
		}
	}
	a.site = "https://radijas.example"
	if w := do(h, "POST", "/v1/session", "", nil); !strings.Contains(w.Header().Get("Set-Cookie"), "Secure") {
		t.Error("https svetainėje slapukas be Secure")
	}
}

func TestSignupOff(t *testing.T) {
	a := &app{key: "k", sess: newSessions("k"), site: "http://x", noSignup: true}
	w := httptest.NewRecorder()
	a.register(w, httptest.NewRequest("POST", "/v1/account/register", strings.NewReader(`{}`)))
	if w.Code != http.StatusForbidden {
		t.Fatal(w.Code)
	}
}

func TestTrustProxy(t *testing.T) {
	r := httptest.NewRequest("GET", "/", nil)
	r.RemoteAddr = "172.18.0.3:1"
	r.Header.Set("X-Forwarded-For", "1.1.1.1, 198.51.100.7")
	if ip := clientIP(r); ip != "172.18.0.3" {
		t.Fatal(ip)
	}
	trustProxy = true
	defer func() { trustProxy = false }()
	if ip := clientIP(r); ip != "198.51.100.7" {
		t.Fatal(ip)
	}
}
