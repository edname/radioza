// Package pages – kurios stotys turi puslapį paieškos sistemoms (docs/server.md „Station pages“).
//
// Kataloge ~70 000 įrašų, bet
// tūkstančiai beveik tuščių puslapių paieškai – šlamštas, todėl į rodyklę patenka visos Lietuvos stotys ir kiekvienos
// šalies populiariausios (be dublių). Rodyklė sudaroma kartu su dublių peržiūra (same paketas) iš to paties katalogo.
package pages

import (
	"sort"
	"strings"

	"radioza/server/jsonfile"
	"radioza/server/stations"
)

const (
	perCountry = 50   // kitų šalių stočių daugiausia
	minClicks  = 10   // … ir tik tiek kartų per parą paleistos (Radio Browser)
	always     = 5    // bet bent tiek iš kiekvienos šalies
	home       = "LT" // visos stotys
)

type Item struct {
	ID       string   `json:"id"`
	Name     string   `json:"name"`
	Country  string   `json:"cc"`
	Codec    string   `json:"codec,omitempty"`
	Bitrate  int      `json:"kbps,omitempty"`
	Tags     []string `json:"tags,omitempty"`
	Homepage string   `json:"web,omitempty"`
	Favicon  string   `json:"icon,omitempty"`
}

// Index – stotys su puslapiais; Items – šalimis, šalyje pagal populiarumą.
type Index struct {
	At    int64             `json:"at"`
	Items []Item            `json:"items"`
	Alias map[string]string `json:"alias"` // dublio uuid pradžia (13 ženklų) → stotis, kurios puslapis tikrasis
	byID  map[string]*Item
	byCC  map[string][]*Item
	order []string // šalys pagal stočių populiarumą
}

// Build – rodyklė iš katalogo; groups – same paketo grupės (uuid pradžios, pirma – geriausias vardas).
func Build(all []stations.Station, groups [][]string, at int64) *Index {
	group := map[string]int{}
	rank := map[string]int{}
	for n, g := range groups {
		for i, id := range g {
			group[id], rank[id] = n, i
		}
	}
	// Grupės atstovas – geriausio vardo narys; jo populiarumas – visos grupės didžiausias.
	rep := map[int]int{}
	clicks := map[int]int{}
	for i, st := range all {
		k := Short(st.UUID)
		n, ok := group[k]
		if !ok {
			continue
		}
		clicks[n] = max(clicks[n], st.Clicks)
		if j, ok := rep[n]; !ok || rank[k] < rank[Short(all[j].UUID)] {
			rep[n] = i
		}
	}
	type cand struct{ i, clicks int }
	by := map[string][]cand{}
	for i, st := range all {
		cc := strings.ToUpper(strings.TrimSpace(st.Country))
		if _, ok := countryNames[cc]; !ok || stations.Norm(st.Name) == "" {
			continue
		}
		c := st.Clicks
		if n, ok := group[Short(st.UUID)]; ok {
			if rep[n] != i {
				continue
			}
			c = clicks[n]
		}
		by[cc] = append(by[cc], cand{i, c})
	}
	x := &Index{At: at, Alias: map[string]string{}}
	ccs := make([]string, 0, len(by))
	for cc := range by {
		ccs = append(ccs, cc)
	}
	sort.Strings(ccs)
	for _, cc := range ccs {
		l := by[cc]
		sort.Slice(l, func(a, b int) bool {
			if l[a].clicks != l[b].clicks {
				return l[a].clicks > l[b].clicks
			}
			return all[l[a].i].UUID < all[l[b].i].UUID
		})
		seen := map[string]bool{} // tas pats vardas toje pačioje šalyje – vieną kartą
		n := 0
		for _, c := range l {
			if cc != home && (n >= perCountry || (c.clicks < minClicks && n >= always)) {
				break
			}
			st := all[c.i]
			k := stations.Norm(st.Name)
			if seen[k] {
				continue
			}
			seen[k] = true
			n++
			x.Items = append(x.Items, FromStation(st))
		}
	}
	x.init()
	for n, i := range rep {
		id := strings.ToLower(all[i].UUID)
		if x.byID[id] == nil {
			continue
		}
		for _, m := range groups[n] {
			if m != Short(id) {
				x.Alias[m] = id
			}
		}
	}
	return x
}

// Short – uuid pradžia kaip same paketo grupėse.
func Short(id string) string { return strings.ToLower(id[:min(13, len(id))]) }

func FromStation(st stations.Station) Item {
	it := Item{ID: strings.ToLower(st.UUID), Name: strings.Join(strings.Fields(st.Name), " "), Country: strings.ToUpper(st.Country), Bitrate: st.Bitrate}
	if !strings.EqualFold(st.Codec, "UNKNOWN") {
		it.Codec = st.Codec
	}
	seen := map[string]bool{}
	for _, t := range strings.Split(st.Tags, ",") {
		t = strings.ToLower(strings.Trim(strings.TrimSpace(t), "#"))
		if n := len([]rune(t)); n < 2 || n > 24 || seen[t] || len(it.Tags) >= 6 || t == strings.ToLower(countryNames[it.Country][1]) {
			continue
		}
		seen[t] = true
		it.Tags = append(it.Tags, t)
	}
	if h := strings.TrimSpace(st.Homepage); strings.HasPrefix(h, "https://") || strings.HasPrefix(h, "http://") {
		it.Homepage = h
	}
	if strings.HasPrefix(st.Favicon, "https://") {
		it.Favicon = strings.TrimSpace(st.Favicon)
	}
	return it
}

func (x *Index) init() {
	x.byID, x.byCC, x.order = map[string]*Item{}, map[string][]*Item{}, nil
	for i := range x.Items {
		it := &x.Items[i]
		x.byID[it.ID] = it
		if x.byCC[it.Country] == nil {
			x.order = append(x.order, it.Country)
		}
		x.byCC[it.Country] = append(x.byCC[it.Country], it)
	}
	sort.SliceStable(x.order, func(a, b int) bool { return len(x.byCC[x.order[a]]) > len(x.byCC[x.order[b]]) })
	if x.Alias == nil {
		x.Alias = map[string]string{}
	}
}

func (x *Index) Get(id string) *Item {
	if x == nil {
		return nil
	}
	return x.byID[strings.ToLower(id)]
}

// Canonical – dubliui: stotis, kurios puslapis tikrasis ("" – pats).
func (x *Index) Canonical(id string) string {
	if x == nil {
		return ""
	}
	return x.Alias[Short(id)]
}

func (x *Index) Country(cc string) []*Item {
	if x == nil {
		return nil
	}
	return x.byCC[strings.ToUpper(cc)]
}

// Countries – šalys, turinčios puslapį (daugiausia stočių – pirmos).
func (x *Index) Countries() []string {
	if x == nil {
		return nil
	}
	return x.order
}

// Similar – kitos stotys: pirmiau tos pačios šalies su bendru žanru, tada tos šalies populiariausios.
func (x *Index) Similar(it Item, n int) []*Item {
	tags := map[string]bool{}
	for _, t := range it.Tags {
		tags[t] = true
	}
	var same, rest []*Item
	for _, o := range x.Country(it.Country) {
		if o.ID == it.ID {
			continue
		}
		hit := false
		for _, t := range o.Tags {
			hit = hit || tags[t]
		}
		if hit {
			same = append(same, o)
		} else {
			rest = append(rest, o)
		}
	}
	same = append(same, rest...)
	return same[:min(n, len(same))]
}

// CountryName – šalies pavadinimas; "" – ne šalis.
func CountryName(cc, lang string) string {
	n := countryNames[strings.ToUpper(cc)]
	if lang == "lt" {
		return n[0]
	}
	return n[1]
}

// ------------------------------------------------------------------ diskas

func Load(file string) (*Index, error) {
	x := &Index{}
	if err := jsonfile.ReadJSON(file, x); err != nil {
		return nil, err
	}
	x.init()
	return x, nil
}

func (x *Index) Save(file string) error { return jsonfile.WriteJSON(file, x, jsonfile.Shared) }
