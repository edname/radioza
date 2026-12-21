package main

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestSessionCookie(t *testing.T) {
	s := newSessions("testkey-1234567890abc")
	now := time.Now()
	v := s.issue(now)
	if _, ok := s.valid(v, now); !ok {
		t.Fatal("ką tik išduotas turi tikti")
	}
	if _, ok := s.valid(v, now.Add(sessionMaxAge+time.Hour)); ok {
		t.Fatal("pasibaigęs neturi tikti")
	}
	if _, ok := newSessions("kitas-raktas-1234567890").valid(v, now); ok {
		t.Fatal("kito serverio rakto parašas neturi tikti")
	}
	bad := []byte(v)
	bad[3] ^= 1
	if _, ok := s.valid(string(bad), now); ok {
		t.Fatal("pakeistas neturi tikti")
	}
}

func TestSessionAuth(t *testing.T) {
	a := &app{key: "testkey-1234567890abc", site: "https://radioza.lt", sess: newSessions("testkey-1234567890abc")}
	h := a.routes()

	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, httptest.NewRequest("GET", "/v1/now?ids=c4077677-dc2f-11e9-a8ba-52543be04c81", nil))
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("be sesijos: %d", rec.Code)
	}

	req := httptest.NewRequest("POST", "/v1/session", nil)
	req.Header.Set("Origin", "https://kita.example")
	rec = httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	if rec.Code != http.StatusForbidden {
		t.Fatalf("svetima svetainė: %d", rec.Code)
	}

	req = httptest.NewRequest("POST", "/v1/session", nil)
	req.Header.Set("Origin", "https://radioza.lt")
	rec = httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	ck := rec.Result().Cookies()
	if rec.Code != 200 || len(ck) != 1 || !ck[0].HttpOnly || !ck[0].Secure || ck[0].SameSite != http.SameSiteLaxMode || !strings.Contains(rec.Body.String(), `"new":true`) {
		t.Fatalf("sesija: %d %v %s", rec.Code, ck, rec.Body)
	}

	stats := httptest.NewRequest("GET", "/v1/stats", nil)
	stats.AddCookie(ck[0])
	rec = httptest.NewRecorder()
	h.ServeHTTP(rec, stats)
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("stats su slapuku turi būti uždrausta: %d", rec.Code)
	}
}
