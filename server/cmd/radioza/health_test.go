package main

import (
	"log/slog"
	"strings"
	"testing"

	"radioza/server/health"
	"radioza/server/same"
)

func TestHealthRoutes(t *testing.T) {
	a := &app{key: "k", sess: newSessions("k"), log: slog.New(slog.DiscardHandler), health: health.New(health.Config{})}
	auth := map[string]string{"Authorization": "Bearer k"}
	id := "11111111-2222-3333-4444-555555555555"
	if w := do(a.routes(), "POST", "/v1/health?id="+id+"&ok=0", "", nil); w.Code != 401 {
		t.Fatalf("be rakto: %d", w.Code)
	}
	if w := do(a.routes(), "POST", "/v1/health?id=bad&ok=0", "", auth); w.Code != 400 {
		t.Fatalf("blogas id: %d", w.Code)
	}
	if w := do(a.routes(), "POST", "/v1/health?id="+id+"&ok=0", "", auth); w.Code != 204 {
		t.Fatalf("pranešimas: %d", w.Code)
	}
	w := do(a.routes(), "GET", "/v1/dead", "", auth)
	if w.Code != 200 || !strings.Contains(w.Body.String(), `"ids":[]`) {
		t.Fatalf("vienas bandymas be laiko tarpo – dar ne: %d %s", w.Code, w.Body.String())
	}
}

func TestSameRoute(t *testing.T) {
	a := &app{key: "k", sess: newSessions("k"), log: slog.New(slog.DiscardHandler), same: same.New(same.Config{})}
	auth := map[string]string{"Authorization": "Bearer k"}
	if w := do(a.routes(), "GET", "/v1/same", "", nil); w.Code != 401 {
		t.Fatalf("be rakto: %d", w.Code)
	}
	w := do(a.routes(), "GET", "/v1/same", "", auth)
	if w.Code != 200 || !strings.Contains(w.Body.String(), `"groups":[]`) {
		t.Fatalf("%d %s", w.Code, w.Body.String())
	}
	auth["If-None-Match"] = w.Header().Get("ETag")
	if w := do(a.routes(), "GET", "/v1/same", "", auth); w.Code != 304 {
		t.Fatalf("ETag: %d", w.Code)
	}
}
