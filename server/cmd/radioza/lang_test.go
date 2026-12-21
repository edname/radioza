package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestReqLang(t *testing.T) {
	for _, c := range []struct{ hdr, al, want string }{
		{"", "", "lt"},        // senos programos – kaip iki šiol
		{"en", "lt-LT", "en"}, // programos pasirinkimas viršesnis
		{"lt", "en-US", "lt"},
		{"", "lt-LT,lt;q=0.9", "lt"},
		{"", "en-GB,en;q=0.9", "en"},
		{"", "de-DE", "en"},
	} {
		r := httptest.NewRequest("GET", "/v1/me", nil)
		if c.hdr != "" {
			r.Header.Set("X-Radioza-Lang", c.hdr)
		}
		if c.al != "" {
			r.Header.Set("Accept-Language", c.al)
		}
		if got := reqLang(r); got != c.want {
			t.Errorf("X-Radioza-Lang=%q Accept-Language=%q: %q, norėta %q", c.hdr, c.al, got, c.want)
		}
	}
}

func TestJSONErrorLocalized(t *testing.T) {
	h := withLang(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		jsonError(w, http.StatusUnauthorized, "neteisingas el. paštas arba slaptažodis")
	}))
	for lang, want := range map[string]string{"en": "wrong e-mail or password", "lt": "neteisingas el. paštas arba slaptažodis"} {
		r := httptest.NewRequest("POST", "/v1/login", nil)
		r.Header.Set("X-Radioza-Lang", lang)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		var out map[string]string
		_ = json.Unmarshal(w.Body.Bytes(), &out)
		if out["error"] != want {
			t.Errorf("%s: %q, norėta %q", lang, out["error"], want)
		}
	}
	if got := localizeErr("en", "per daug stočių (daugiausia 50)"); got != "too many stations (max 50)" {
		t.Errorf("%q", got)
	}
	// srautui antraštė nededama
	r := httptest.NewRequest("GET", "/v1/stream/x", nil)
	r.Header.Set("X-Radioza-Lang", "en")
	w := httptest.NewRecorder()
	withLang(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {})).ServeHTTP(w, r)
	if w.Header().Get("Content-Language") != "" {
		t.Error("srautui Content-Language neturi būti")
	}
}
