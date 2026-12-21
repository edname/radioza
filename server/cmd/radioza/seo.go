package main

import (
	"bytes"
	"encoding/json"
	"encoding/xml"
	"html/template"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"sort"
	"strconv"
	"strings"
	"time"

	"radioza/server/links"
	"radioza/server/pages"
	"radioza/server/stations"
)

// Puslapių turinys paieškos sistemoms (docs/server.md „Station pages“): stoties ir šalies aprašas įrašomas į
// index.html (<div id="ssr">). Tą patį mato ir lankytojas – web jį perkelia į rodinio apačią (web/src/lib/ssr.svelte.ts).
// Kalba: ?lang=, tada naršyklės (Accept-Language lt / en), kitaip Lietuvos stotims – lietuviškai, kitoms – angliškai.

type seoLink struct{ Path, Name, ID, CC string }

type seoPage struct {
	LT        bool
	Key       string // rodinys, kuriam skirtas aprašas (ssr.svelte.ts): station:<uuid> | country:<CC>
	Name      string
	Heading   string
	CC        string
	Country   string
	CCPath    string
	Tags      string
	Quality   string
	Web, Host string
	Songs     []string
	Stations  []seoLink
	Count     int
	All       bool // visos šalies stotys (Lietuva)
	Countries []seoLink
}

var ssrTpl = template.Must(template.New("ssr").Parse(`{{define "station"}}<div id="ssr" data-for="{{.Key}}"><h1>{{.Heading}}</h1>
{{if .Songs}}<h2>{{if .LT}}Neseniai grojo{{else}}Recently played{{end}}</h2><ul>{{range .Songs}}<li>{{.}}</li>{{end}}</ul>{{end}}
<section class="about" lang="{{if .LT}}lt{{else}}en{{end}}"><h2>{{if .LT}}Apie „{{.Name}}“{{else}}About {{.Name}}{{end}}</h2>
<p>{{if .LT}}Klausyk „{{.Name}}“ gyvai internetu – nemokamai ir be registracijos: naršyklėje, <a href="/android/">Android programoje</a> ar automobilyje per Android Auto.{{else}}Listen to {{.Name}} live online – free and without signing up: in your browser, in the <a href="/android/">Android app</a> or in the car with Android Auto.{{end}}</p>
<dl>{{if .Country}}<dt>{{if .LT}}Šalis{{else}}Country{{end}}</dt><dd>{{if .CCPath}}<a href="{{.CCPath}}" data-cc="{{.CC}}">{{.Country}}</a>{{else}}{{.Country}}{{end}}</dd>{{end}}{{if .Tags}}<dt>{{if .LT}}Žanrai{{else}}Genres{{end}}</dt><dd>{{.Tags}}</dd>{{end}}{{if .Quality}}<dt>{{if .LT}}Kokybė{{else}}Quality{{end}}</dt><dd>{{.Quality}}</dd>{{end}}{{if .Web}}<dt>{{if .LT}}Stoties svetainė{{else}}Station website{{end}}</dt><dd><a href="{{.Web}}" target="_blank" rel="nofollow noopener noreferrer">{{.Host}}</a></dd>{{end}}</dl>
{{if .Stations}}<h3>{{if .LT}}Panašios stotys{{else}}Similar stations{{end}}</h3><ul class="links">{{range .Stations}}<li><a href="{{.Path}}" data-id="{{.ID}}">{{.Name}}</a></li>{{end}}</ul>{{end}}</section></div>{{end}}
{{define "country"}}<div id="ssr" data-for="{{.Key}}"><h1>{{.Heading}}</h1>
<section class="about" lang="{{if .LT}}lt{{else}}en{{end}}"><h2>{{.Heading}}</h2>
<p>{{if .LT}}Klausyk radijo gyvai internetu – nemokamai ir be registracijos: naršyklėje, <a href="/android/">Android programoje</a> ar automobilyje per Android Auto. {{if .All}}Čia – visos {{.Count}} Lietuvos stotys, kurias žinome.{{else if gt .Count 1}}Čia – {{.Count}} klausomiausių šalies stočių, kitos randamos per paiešką.{{end}}{{else}}Listen to radio live online – free and without signing up: in your browser, in the <a href="/android/">Android app</a> or in the car with Android Auto. {{if .All}}Here are all {{.Count}} Lithuanian stations we know of.{{else if gt .Count 1}}These are the {{.Count}} most popular stations; find the others with search.{{end}}{{end}}</p>
<details open><summary>{{if .LT}}Stotys A–Ž{{else}}Stations A–Z{{end}}</summary><ul class="links">{{range .Stations}}<li><a href="{{.Path}}" data-id="{{.ID}}">{{.Name}}</a></li>{{end}}</ul></details>
<details><summary>{{if .LT}}Kitos šalys{{else}}Other countries{{end}}</summary><ul class="links">{{range .Countries}}<li><a href="{{.Path}}" data-cc="{{.CC}}">{{.Name}}</a></li>{{end}}</ul></details></section></div>{{end}}`))

// index – puslapių rodyklė (nil – dar nesudaryta).
func (a *app) index() *pages.Index { return a.pages.Load() }

// catalogDone – same peržiūra baigta: iš to paties katalogo sudaroma puslapių rodyklė ir stotims priskiriami keliai.
func (a *app) catalogDone(all []stations.Station, groups [][]string) {
	x := pages.Build(all, groups, time.Now().Unix())
	var l []links.New
	for _, it := range x.Items {
		l = append(l, links.New{ID: it.ID, Country: it.Country, Name: it.Name})
	}
	if err := a.links.AssignAll(l); err != nil {
		a.log.Error("puslapiai: nuorodos", "klaida", err)
	}
	if a.pagesFile != "" {
		if err := x.Save(a.pagesFile); err != nil {
			a.log.Error("puslapiai: įrašyti nepavyko", "klaida", err)
		}
	}
	a.pages.Store(x)
	a.log.Info("puslapiai paieškai", "stočių", len(x.Items), "šalių", len(x.Countries()))
}

func pageLang(r *http.Request, cc string) string {
	if l := r.URL.Query().Get("lang"); l == "lt" || l == "en" { // web, kai sąsajos kalba kita (ssr.svelte.ts)
		return l
	}
	for _, p := range strings.Split(r.Header.Get("Accept-Language"), ",") {
		switch t := strings.ToLower(strings.TrimSpace(p)); {
		case strings.HasPrefix(t, "lt"):
			return "lt"
		case strings.HasPrefix(t, "en"):
			return "en"
		}
	}
	if strings.EqualFold(cc, "LT") {
		return "lt"
	}
	return "en"
}

func pick(lt bool, l, e string) string {
	if lt {
		return l
	}
	return e
}

// clip – stoties vardas antraštei: kai kurie įrašai – 200 ženklų raktažodžių virtinė.
func clip(s string, n int) string {
	r := []rune(s)
	if len(r) <= n {
		return s
	}
	c := string(r[:n])
	if i := strings.LastIndex(c, " "); i > n/2 {
		c = c[:i]
	}
	return strings.TrimRight(c, " -–|,/&*") + "…"
}

func (a *app) stationLinks(l []*pages.Item) []seoLink {
	out := make([]seoLink, 0, len(l))
	for _, it := range l {
		if p, ok := a.links.Get(it.ID); ok {
			out = append(out, seoLink{Path: "/" + p, Name: clip(it.Name, 60), ID: it.ID})
		}
	}
	return out
}

// stationSEO – stoties puslapio antraštės ir turinys.
func (a *app) stationSEO(r *http.Request, it pages.Item, path string) head {
	lt := pageLang(r, it.Country) == "lt"
	x := a.index()
	name := clip(it.Name, 60)
	country := pages.CountryName(it.Country, pick(lt, "lt", "en"))
	d := seoPage{LT: lt, Key: "station:" + it.ID, Name: name, CC: it.Country, Country: country, Tags: strings.Join(it.Tags, ", "),
		Heading: name + pick(lt, " – klausyk gyvai internetu", " – listen live online"), Stations: a.stationLinks(x.Similar(it, 16))}
	if len(x.Country(it.Country)) > 0 {
		d.CCPath = "/" + strings.ToLower(it.Country)
	}
	q := []string{}
	if it.Codec != "" {
		q = append(q, it.Codec)
	}
	if it.Bitrate > 0 {
		q = append(q, strconv.Itoa(it.Bitrate)+" kbps")
	}
	d.Quality = strings.Join(q, ", ")
	if u, err := url.Parse(it.Homepage); err == nil && u.Host != "" {
		d.Web, d.Host = it.Homepage, strings.TrimPrefix(u.Hostname(), "www.")
	}
	if a.songs != nil {
		for _, s := range a.songs.Get(it.ID) { // naujausia pirma
			if len(d.Songs) < 10 && !slices.Contains(d.Songs, s.Title) {
				d.Songs = append(d.Songs, s.Title)
			}
		}
	}
	h := head{Lang: pick(lt, "lt", "en"), Fixed: r.Header.Get("Accept-Language") == "", ID: it.ID, Path: path, Img: it.Favicon, Title: d.Heading + " | RadioZA"}
	in := ""
	if country != "" {
		in = " (" + country + ")"
	}
	if in != "" && it.Country != "LT" { // tas pats vardas būna keliose šalyse („Magic FM“)
		h.Title = name + in + strings.TrimPrefix(h.Title, name)
	}
	h.Desc = pick(lt, "Klausyk „"+name+"“"+in+" gyvai internetu – nemokamai, naršyklėje, telefone ir Android Auto.",
		"Listen to "+name+in+" live online – free, in your browser, on your phone and in Android Auto.")
	if d.Tags != "" {
		h.Desc += pick(lt, " Žanrai: ", " Genres: ") + d.Tags + "."
	}
	if c := x.Canonical(it.ID); c != "" { // dublis – tikrasis puslapis kitas
		if p, ok := a.links.Get(c); ok {
			h.Canonical = "/" + p
		}
	}
	h.Body = render("station", d)
	st := map[string]any{"@context": "https://schema.org", "@type": "RadioStation", "name": it.Name, "url": a.site + path}
	if it.Favicon != "" {
		st["logo"] = it.Favicon
	}
	if d.Web != "" {
		st["sameAs"] = d.Web
	}
	crumbs := [][2]string{{"RadioZA", "/"}}
	if d.CCPath != "" {
		crumbs = append(crumbs, [2]string{country, d.CCPath})
	}
	h.LD = []any{st, a.breadcrumbs(append(crumbs, [2]string{name, path}))}
	return h
}

func (a *app) breadcrumbs(l [][2]string) any {
	var items []any
	for i, c := range l {
		items = append(items, map[string]any{"@type": "ListItem", "position": i + 1, "name": c[0], "item": a.site + c[1]})
	}
	return map[string]any{"@context": "https://schema.org", "@type": "BreadcrumbList", "itemListElement": items}
}

func render(name string, d seoPage) string {
	var b bytes.Buffer
	if err := ssrTpl.ExecuteTemplate(&b, name, d); err != nil {
		return ""
	}
	return b.String()
}

// GET /{cc} – šalies radijo stotys (/lt).
func (a *app) countryPage(w http.ResponseWriter, r *http.Request) {
	cc := strings.ToUpper(r.PathValue("cc"))
	if r.URL.Path != "/"+strings.ToLower(cc) { // /LT, /lt/
		http.Redirect(w, r, "/"+strings.ToLower(cc), http.StatusMovedPermanently)
		return
	}
	x := a.index()
	list := x.Country(cc)
	if len(cc) != 2 || pages.CountryName(cc, "en") == "" || (x != nil && len(list) == 0) {
		a.write(w, http.StatusNotFound, head{})
		return
	}
	lt := pageLang(r, cc) == "lt"
	lang := pick(lt, "lt", "en")
	name := pages.CountryName(cc, lang)
	d := seoPage{LT: lt, Key: "country:" + cc, CC: cc, Name: name, Count: len(list), Stations: a.stationLinks(list)}
	d.Heading = pick(lt, "Radijo stotys internetu: "+name, name+" radio stations – listen live online")
	if cc == "LT" {
		d.All = true
		d.Heading = pick(lt, "Lietuvos radijo stotys internetu", "Lithuanian radio stations – listen live online")
	}
	byName(d.Stations)
	for _, c := range x.Countries() {
		if c != cc {
			d.Countries = append(d.Countries, seoLink{Path: "/" + strings.ToLower(c), Name: pages.CountryName(c, lang), CC: c})
		}
	}
	byName(d.Countries)
	path := "/" + strings.ToLower(cc)
	top := []string{}
	for _, it := range list[:min(5, len(list))] {
		top = append(top, clip(it.Name, 30))
	}
	h := head{Lang: lang, Fixed: r.Header.Get("Accept-Language") == "", CC: cc, Path: path, Title: d.Heading + pick(lt, " – klausyk gyvai", "") + " | RadioZA", Body: render("country", d)}
	h.Desc = pick(lt, "Klausyk gyvai ir nemokamai: ", "Listen live for free: ") + strings.Join(top, ", ") + pick(lt, " ir kitos stotys", " and more") +
		pick(lt, " – naršyklėje, telefone ir Android Auto.", " – in your browser, on your phone and in Android Auto.")
	h.LD = []any{a.breadcrumbs([][2]string{{"RadioZA", "/"}, {name, path}})}
	a.write(w, http.StatusOK, h)
}

func byName(l []seoLink) {
	key := func(s string) string { return links.Slug(s) }
	sort.SliceStable(l, func(i, j int) bool { return key(l[i].Name) < key(l[j].Name) })
}

// GET /sitemap.xml – pradžia, šalys ir rodyklės stotys (dubliai neįtraukiami).
func (a *app) sitemap(w http.ResponseWriter, _ *http.Request) {
	type loc struct {
		Loc string `xml:"loc"`
	}
	type set struct {
		XMLName xml.Name `xml:"urlset"`
		NS      string   `xml:"xmlns,attr"`
		URL     []loc    `xml:"url"`
	}
	s := set{NS: "http://www.sitemaps.org/schemas/sitemap/0.9", URL: []loc{{a.site + "/"}, {a.site + "/android/"}}}
	if x := a.index(); x != nil {
		for _, cc := range x.Countries() {
			s.URL = append(s.URL, loc{a.site + "/" + strings.ToLower(cc)})
		}
		for _, it := range x.Items {
			if p, ok := a.links.Get(it.ID); ok && len(s.URL) < 50_000 {
				s.URL = append(s.URL, loc{a.site + "/" + p})
			}
		}
	}
	w.Header().Set("Content-Type", "application/xml; charset=utf-8")
	w.Header().Set("Cache-Control", "public, max-age=3600")
	_, _ = w.Write([]byte(xml.Header))
	_ = xml.NewEncoder(w).Encode(s)
}

// ------------------------------------------------------------------ puslapis

// head – kuo index.html skiriasi (tuščias – bendras puslapis).
type head struct {
	Lang, Title, Desc, Img string
	Fixed                  bool   // naršyklė kalbos nenurodė (paieškos robotas) – web irgi laikosi puslapio kalbos
	ID, CC                 string // stotis arba šalis – web iš žymos žino, ką rodyti
	Path, Canonical        string
	Body                   string // #ssr
	LD                     []any  // schema.org
}

func (a *app) write(w http.ResponseWriter, code int, h head) {
	page, err := os.ReadFile(filepath.Join(a.webRoot, "index.html"))
	if err != nil {
		a.log.Error("puslapis", "klaida", err)
		http.Error(w, "puslapis nepasiekiamas", http.StatusInternalServerError)
		return
	}
	if h.Title == "" {
		h.Title, h.Desc = "RadioZA – pasaulio radijas", "Per 60 000 pasaulio radijo stočių naršyklėje, telefone ir Android Auto."
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-cache")
	w.Header().Add("Vary", "Accept-Language")
	w.WriteHeader(code)
	_, _ = w.Write([]byte(shareHTML(string(page), a.site, h)))
}

func ldJSON(v any) string {
	b, err := json.Marshal(v) // json.Marshal pats pakeičia <, >, & – </script> viduje neįmanomas
	if err != nil {
		return ""
	}
	return `<script type="application/ld+json">` + string(b) + `</script>`
}
