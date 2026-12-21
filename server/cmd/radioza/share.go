package main

import (
	"context"
	"errors"
	"html"
	"net/http"
	"regexp"
	"strings"
	"time"

	"radioza/server/pages"
	"radioza/server/stations"
)

// Stoties nuoroda https://radioza.lt/<šalis>/<pavadinimas> (links paketas; stotis be šalies – /s/<pavadinimas>):
// web grotuvo adreso juosta ir „Dalintis“. Atiduodamas tas pats index.html su stoties pavadinimu ir logotipu
// antraštėse (Messenger, WhatsApp, paieškos sistemos) ir <meta name="rz-station"> – web iš jo žino stoties uuid.
// Senos nuorodos /s/<uuid> ir /s/<pavadinimas>/<uuid> – 301 į trumpą.

var (
	titleRe = regexp.MustCompile(`<title>[^<]*</title>`)
	descRe  = regexp.MustCompile(`<meta name="description" content="[^"]*">`)
	ssrRe   = regexp.MustCompile(`(?s)<!--ssr-->.*?<!--/ssr-->`)
	ccRe    = regexp.MustCompile(`^[a-z]{2}$`)
)

// GET /{cc}/{name} – trumpa nuoroda (Caddy perduoda tik /<2 raidės>/…).
func (a *app) linkPage(w http.ResponseWriter, r *http.Request) {
	cc := strings.ToLower(r.PathValue("cc"))
	if !ccRe.MatchString(cc) {
		a.page(w, r, http.StatusNotFound, "", "")
		return
	}
	a.byPath(w, r, cc+"/"+r.PathValue("name"))
}

// GET /s/{id} – stotis be šalies (/s/<pavadinimas>) arba sena nuoroda /s/<uuid>.
func (a *app) sPage(w http.ResponseWriter, r *http.Request) {
	id := strings.ToLower(r.PathValue("id"))
	if stations.ValidID(id) {
		a.redirectOld(w, r, id)
		return
	}
	a.byPath(w, r, "s/"+id)
}

// GET /s/{slug}/{id} – sena nuoroda (2026-12-04, 0.7.1).
func (a *app) sOldPage(w http.ResponseWriter, r *http.Request) {
	id := strings.ToLower(r.PathValue("id"))
	if !stations.ValidID(id) {
		a.page(w, r, http.StatusNotFound, "", "")
		return
	}
	a.redirectOld(w, r, id)
}

func (a *app) byPath(w http.ResponseWriter, r *http.Request, path string) {
	if id, ok := a.links.Lookup(path); ok {
		a.page(w, r, http.StatusOK, id, "/"+strings.ToLower(path))
		return
	}
	a.page(w, r, http.StatusNotFound, "", "")
}

func (a *app) redirectOld(w http.ResponseWriter, r *http.Request, id string) {
	ctx, cancel := context.WithTimeout(r.Context(), 3*time.Second)
	p, err := a.linkFor(ctx, id)
	cancel()
	if err != nil { // Radio Browser nepasiekiamas – bent puslapis su stotimi
		a.page(w, r, http.StatusOK, id, "/s/"+id)
		return
	}
	http.Redirect(w, r, "/"+p, http.StatusMovedPermanently)
}

// linkFor – stoties trumpas kelias („lt/relax-fm-lietuva“); pirmą kartą – pagal Radio Browser pavadinimą ir šalį.
func (a *app) linkFor(ctx context.Context, id string) (string, error) {
	if p, ok := a.links.Get(id); ok {
		return p, nil
	}
	if a.resolver == nil {
		return "", stations.ErrNotFound
	}
	st, err := a.resolver.Station(ctx, id)
	if err != nil {
		return "", err
	}
	if strings.TrimSpace(st.Name) == "" {
		return "", stations.ErrNotFound
	}
	return a.links.Assign(id, st.Country, st.Name)
}

// GET /v1/link/{id} – trumpa stoties nuoroda web adreso juostai ir „Dalintis“: {"path":"/lt/relax-fm-lietuva"}.
func (a *app) link(w http.ResponseWriter, r *http.Request) {
	id := strings.ToLower(r.PathValue("id"))
	if !stations.ValidID(id) {
		http.Error(w, "blogas stoties id", http.StatusBadRequest)
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 5*time.Second)
	p, err := a.linkFor(ctx, id)
	cancel()
	switch {
	case errors.Is(err, stations.ErrNotFound):
		http.Error(w, "stotis nerasta", http.StatusNotFound)
	case err != nil:
		a.log.Warn("nuoroda", "stotis", id, "klaida", err)
		http.Error(w, "nepavyko", http.StatusServiceUnavailable)
	default:
		w.Header().Set("Cache-Control", "private, max-age=86400")
		writeJSON(w, map[string]string{"path": "/" + p})
	}
}

// page – stoties puslapis: antraštės, aprašas ir uuid į index.html (id "" – bendras puslapis).
func (a *app) page(w http.ResponseWriter, r *http.Request, code int, id, path string) {
	if id == "" {
		a.write(w, code, head{})
		return
	}
	if it := a.index().Get(id); it != nil {
		a.write(w, code, a.stationSEO(r, *it, path))
		return
	}
	h := head{ID: id, Path: path}
	if a.resolver != nil {
		ctx, cancel := context.WithTimeout(r.Context(), 2*time.Second)
		st, err := a.resolver.Station(ctx, id)
		cancel()
		if errors.Is(err, stations.ErrNotFound) {
			code = http.StatusNotFound // išimta iš katalogo; web vis tiek parodo, jei stotis bibliotekoje
		} else if err == nil && strings.TrimSpace(st.Name) != "" {
			h = a.stationSEO(r, pages.FromStation(st), path)
		}
	}
	a.write(w, code, h)
}

// shareHTML – pavadinimas, aprašymas, Open Graph žymos, stoties uuid (ar šalis) ir aprašas (#ssr) į index.html.
func shareHTML(page, site string, h head) string {
	t, d := html.EscapeString(h.Title), html.EscapeString(h.Desc)
	page = titleRe.ReplaceAllLiteralString(page, "<title>"+t+"</title>")
	page = descRe.ReplaceAllLiteralString(page, `<meta name="description" content="`+d+`">`)
	page = ssrRe.ReplaceAllLiteralString(page, h.Body) // pradžios puslapio aprašas čia netinka
	if h.ID == "" && h.CC == "" {
		return page
	}
	if h.Lang != "" {
		l := `<html lang="` + h.Lang + `"`
		if h.Fixed {
			l += ` data-lang="` + h.Lang + `"`
		}
		page = strings.Replace(page, `<html lang="lt"`, l, 1)
	}
	og, kind := "", "website"
	if h.ID != "" {
		og, kind = `<meta name="rz-station" content="`+html.EscapeString(h.ID)+`">`, "music.radio_station"
	} else {
		og = `<meta name="rz-country" content="` + html.EscapeString(h.CC) + `">`
	}
	og += `<meta property="og:type" content="` + kind + `">` +
		`<meta property="og:site_name" content="RadioZA">` +
		`<meta property="og:title" content="` + t + `">` +
		`<meta property="og:description" content="` + d + `">` +
		`<meta name="twitter:card" content="summary">`
	if h.Path != "" {
		c := h.Path
		if h.Canonical != "" {
			c = h.Canonical
		}
		og += `<meta property="og:url" content="` + html.EscapeString(site+h.Path) + `"><link rel="canonical" href="` + html.EscapeString(site+c) + `">`
	}
	if h.Img != "" {
		og += `<meta property="og:image" content="` + html.EscapeString(h.Img) + `">`
	}
	for _, v := range h.LD {
		og += ldJSON(v)
	}
	return strings.Replace(page, "</head>", og+"</head>", 1)
}
