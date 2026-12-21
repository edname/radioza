package main

import (
	"context"
	"encoding/json"
	"log/slog"
	"testing"
	"time"

	"radioza/server/quality"
	"radioza/server/relay"
	"radioza/server/stations"
)

func TestQualityRoutes(t *testing.T) {
	a := &app{key: "k", sess: newSessions("k"), log: slog.New(slog.DiscardHandler), quality: quality.New(quality.Config{})}
	h := a.routes()
	auth := map[string]string{"Authorization": "Bearer k"}
	id := "11111111-2222-3333-4444-555555555555"
	if w := do(h, "POST", "/v1/qos?id="+id+"&ev=stall&ms=900", "", nil); w.Code != 401 {
		t.Fatalf("be rakto ar sesijos: %d", w.Code)
	}
	for _, bad := range []string{"id=bad&ev=stall", "id=" + id + "&ev=boom", "id=" + id + "&ev=stall&ms=-1", "id=" + id + "&ev=play&sec=99999"} {
		if w := do(h, "POST", "/v1/qos?"+bad, "", auth); w.Code != 400 {
			t.Fatalf("%s: %d", bad, w.Code)
		}
	}
	for _, q := range []string{"ev=start&ms=800&via=r&name=Liquid%00DnB&cc=ru", "ev=stall&ms=3000&via=r&sec=600", "ev=stall&ms=14000&restart=1", "ev=lower", "ev=play&sec=600", "ev=play&sec=600"} {
		if w := do(h, "POST", "/v1/qos?id="+id+"&"+q, "", auth); w.Code != 204 {
			t.Fatalf("%s: %d", q, w.Code)
		}
	}
	// relėjaus įvykiai
	obs := qualityObs{a.quality}
	st := stations.Station{UUID: id, Name: "Liquid DnB Station", Country: "RU"}
	obs.Conn(st, relay.Event{Kind: "freeze", Ms: 4000, Got: 33 << 10, Wait: 300})
	obs.Conn(st, relay.Event{Kind: "grab", Got: 34 << 10, New: 20 << 10, Overlap: 14 << 10, Gap: true, Wait: 400})
	obs.Conn(st, relay.Event{Kind: "end", Ms: 60000, Got: 1 << 20})   // sustabdyta – ne trūkis
	obs.Conn(st, relay.Event{Kind: "end", Ms: 1000, Err: "HTTP 500"}) // be garso – nepavyko
	obs.Hop(st, 90*time.Second)
	obs.Listened(st, relay.Listened{Dur: time.Minute, Starved: 1, StarvedMs: 4000})

	if w := do(h, "GET", "/v1/quality", "", nil); w.Code != 401 {
		t.Fatalf("suvestinė be rakto: %d", w.Code)
	}
	w := do(h, "GET", "/v1/quality?days=7", "", auth)
	var got struct {
		Stations []quality.Row `json:"stations"`
	}
	if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil || len(got.Stations) != 1 {
		t.Fatalf("%d %s", w.Code, w.Body.String())
	}
	r := got.Stations[0]
	if r.Name != "Liquid DnB Station" || r.Country != "RU" || r.Starts != 1 || r.StartsR != 1 || r.Stalls != 2 || r.StallsR != 1 ||
		r.Restarts != 1 || r.Lowered != 1 || r.PlayedSec != 1800 || r.Conns != 4 || r.Freezes != 1 || r.Drops != 0 || r.Fails != 1 ||
		r.Grabs != 1 || r.Gaps != 1 || r.Hops != 1 || r.HopSec != 90 || r.Listeners != 1 || r.Starved != 1 || r.StallsPerHour != 4 {
		t.Fatalf("%+v", r)
	}
}

type noStations struct{}

func (noStations) Station(context.Context, string) (stations.Station, error) {
	return stations.Station{}, stations.ErrNotFound
}

func TestWarmRoute(t *testing.T) {
	a := &app{key: "k", sess: newSessions("k"), log: slog.New(slog.DiscardHandler),
		hubs: relay.NewHubs(relay.Config{MaxHubs: 5, Client: stations.Client(false), Log: slog.New(slog.DiscardHandler)}, noStations{})}
	h := a.routes()
	auth := map[string]string{"Authorization": "Bearer k", "Content-Type": "application/json"}
	id := "11111111-2222-3333-4444-555555555555"
	for body, code := range map[string]int{
		`{"stations":[{"id":"` + id + `","u":"https://x.example/hq.mp3"}],"min":10}`: 202,
		`{"stations":[{"id":"` + id + `","u":"file:///etc/passwd"}]}`:                400,
		`{"stations":[{"id":"bad"}]}`:                                                400,
		`nėra json`:                                                                  400,
	} {
		if w := do(h, "POST", "/v1/warm", body, auth); w.Code != code {
			t.Fatalf("%s: %d, laukta %d", body, w.Code, code)
		}
	}
	if w := do(h, "POST", "/v1/warm?ids="+id, "", map[string]string{"Authorization": "Bearer k"}); w.Code != 202 {
		t.Fatalf("senas ?ids=: %d", w.Code)
	}
}
