package main

import (
	"net/http"
	"strconv"
	"strings"
	"time"
	"unicode"

	"radioza/server/quality"
	"radioza/server/relay"
	"radioza/server/stations"
)

// Stočių kokybė (quality paketas, docs/server.md „Statistics and privacy“): relėjaus įvykiai ir klausytojų pranešimai →
// paros sumos; GET /v1/quality – suvestinė (tik su raktu).

// qualityObs – relėjaus įvykiai → quality.Store.
type qualityObs struct{ q *quality.Store }

func (o qualityObs) add(st stations.Station, f func(*quality.Day)) {
	o.q.Add(strings.ToLower(st.UUID), st.Name, st.Country, time.Now(), f)
}

func (o qualityObs) Conn(st stations.Station, e relay.Event) {
	o.add(st, func(d *quality.Day) {
		d.Conns++
		if e.Wait > 0 {
			d.Wait.Add(float64(e.Wait), quality.MsBase)
		}
		switch e.Kind {
		case "fail":
			d.Fails++
		case "grab":
			d.Grabs++
			if e.Gap {
				d.Gaps++
			}
			d.Overlap.Add(float64(e.Overlap)/1024, quality.KBBase)
		case "freeze":
			d.Freezes++
			d.ConnSec += (e.Ms + 500) / 1000
		case "end":
			d.ConnSec += (e.Ms + 500) / 1000
			switch {
			case e.Err == "": // sustabdyta (niekas neklauso) – ne trūkis
			case e.Got == 0:
				d.Fails++
			default:
				d.Drops++
			}
		}
	})
}

func (o qualityObs) Hop(st stations.Station, dur time.Duration) {
	o.add(st, func(d *quality.Day) { d.Hops++; d.HopSec += int64(dur.Round(time.Second) / time.Second) })
}

func (o qualityObs) Dead(st stations.Station, _ error) {
	o.add(st, func(d *quality.Day) { d.Dead++ })
}

func (o qualityObs) Listened(st stations.Station, l relay.Listened) {
	o.add(st, func(d *quality.Day) {
		d.Listeners++
		d.ListenSec += int64(l.Dur.Round(time.Second) / time.Second)
		d.Starved += l.Starved
		d.StarvedMs += l.StarvedMs
		d.Overruns += l.Overruns
		if l.Cold {
			d.Cold++
			d.ColdMs.Add(float64(l.ReadyMs), quality.MsBase)
		}
	})
}

func (o qualityObs) Warmed(st stations.Station, used bool) {
	o.add(st, func(d *quality.Day) {
		d.Warmed++
		if used {
			d.WarmUsed++
		}
	})
}

// POST /v1/qos?id=<uuid>&ev=start|stall|lower|fail|play&ms=&via=r|d&restart=1&sec=&name=&cc= – ką patyrė klausytojas:
//   - start – pradėjo groti po ms (nuo paspaudimo);
//   - stall – strigo ms (restart=1 – ilgiau nei 12 s, jungtasi iš naujo);
//   - lower – sumažinta kokybė; fail – visi srautai nepavyko;
//   - sec – kiek sekundžių grota nuo ankstesnio pranešimo (strigimų dažniui; galima kartu su bet kuriuo ev).
func (a *app) reportQoS(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	id := strings.ToLower(q.Get("id"))
	ev := q.Get("ev")
	ms, errMs := strconv.ParseInt(q.Get("ms"), 10, 64)
	sec, errSec := strconv.ParseInt(q.Get("sec"), 10, 64)
	if q.Get("ms") == "" {
		ms, errMs = 0, nil
	}
	if q.Get("sec") == "" {
		sec, errSec = 0, nil
	}
	switch {
	case !stations.ValidID(id), errMs != nil, errSec != nil, ms < 0, ms > 10*60_000, sec < 0, sec > 15*60:
		http.Error(w, "blogi parametrai", http.StatusBadRequest)
		return
	case ev != "start" && ev != "stall" && ev != "lower" && ev != "fail" && ev != "play":
		http.Error(w, "ev: start|stall|lower|fail|play", http.StatusBadRequest)
		return
	}
	who, _ := a.listener(r)
	now := time.Now()
	if !a.quality.Allow(who, id, now) {
		w.WriteHeader(http.StatusNoContent) // tyliai: klientas nieko nedaro dėl atsakymo
		return
	}
	relayed := q.Get("via") == "r"
	cc := strings.ToUpper(q.Get("cc"))
	if len(cc) != 2 || cc[0] < 'A' || cc[0] > 'Z' || cc[1] < 'A' || cc[1] > 'Z' {
		cc = ""
	}
	name := cleanName(q.Get("name"))
	a.quality.Add(id, "", "", now, func(d *quality.Day) {
		if d.Name == "" { // serverio (katalogo) pavadinimas svarbesnis už kliento
			d.Name, d.Country = name, cc
		}
		d.PlayedSec += sec
		switch ev {
		case "start":
			d.Starts++
			if relayed {
				d.StartsR++
			}
			d.StartMs.Add(float64(ms), quality.MsBase)
		case "stall":
			d.Stalls++
			if relayed {
				d.StallsR++
			}
			d.StallMs.Add(float64(ms), quality.MsBase)
			if q.Get("restart") == "1" {
				d.Restarts++
			}
		case "lower":
			d.Lowered++
		case "fail":
			d.GaveUp++
		}
	})
	w.WriteHeader(http.StatusNoContent)
}

// cleanName – stoties pavadinimas iš kliento (tik suvestinei rodyti): be valdymo simbolių, ≤ 80 simbolių.
func cleanName(s string) string {
	s = strings.Map(func(r rune) rune {
		if unicode.IsControl(r) {
			return -1
		}
		return r
	}, strings.TrimSpace(s))
	if r := []rune(s); len(r) > 80 {
		s = string(r[:80])
	}
	return s
}

// GET /v1/quality?days=1&limit=100 – stočių kokybė per paskutines paras, blogiausios pirmos (tik su raktu).
func (a *app) qualityReport(w http.ResponseWriter, r *http.Request) {
	days, _ := strconv.Atoi(r.URL.Query().Get("days"))
	days = min(max(days, 1), 60)
	limit, _ := strconv.Atoi(r.URL.Query().Get("limit"))
	if limit <= 0 || limit > 1000 {
		limit = 100
	}
	rows := a.quality.Report(days, time.Now())
	total := len(rows)
	if len(rows) > limit {
		rows = rows[:limit]
	}
	w.Header().Set("Cache-Control", "no-store")
	writeJSON(w, map[string]any{"days": days, "total": total, "stations": rows})
}
