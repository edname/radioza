package main

import (
	"net/http"
	"strconv"
	"strings"
	"time"

	"radioza/server/stations"
)

// POST /v1/health?id=<uuid>&ok=1|0 – programos galutinis bandymo rezultatas: stotis pradėjo groti (ok=1) arba
// išbandyti visi jos srautai ir pasiduota (ok=0). Žr. health paketą.
func (a *app) reportHealth(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	id := strings.ToLower(q.Get("id"))
	ok := q.Get("ok")
	if !stations.ValidID(id) || (ok != "0" && ok != "1") {
		http.Error(w, "reikia id ir ok=0|1", http.StatusBadRequest)
		return
	}
	who, _ := a.listener(r)
	a.health.Report(who, id, ok == "1", time.Now())
	w.WriteHeader(http.StatusNoContent)
}

// GET /v1/dead – šiuo metu neveikiančios stotys; programos jų nerodo sąrašuose. „hls“ – stotys, kurių HLS formato
// serveris nemoka (MPEG-TS ir pan.): jos veikia, bet tik grotuvuose, kurie HLS groja patys (Android, Safari).
func (a *app) dead(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "private, max-age=300")
	hls := []string{}
	if a.hubs != nil {
		hls = a.hubs.NoHLS(time.Now())
	}
	writeJSON(w, map[string]any{"ids": a.health.Dead(time.Now()), "hls": hls})
}

// GET /v1/same – ta pati radija kataloge skirtingais pavadinimais: grupės, pirmas id – tas, kurį rodyti (same paketas).
func (a *app) sameStations(w http.ResponseWriter, r *http.Request) {
	d := a.same.Data()
	etag := `"` + strconv.FormatInt(d.At, 36) + `"`
	w.Header().Set("Cache-Control", "private, max-age=3600")
	w.Header().Set("ETag", etag)
	if r.Header.Get("If-None-Match") == etag {
		w.WriteHeader(http.StatusNotModified)
		return
	}
	writeJSON(w, d)
}
