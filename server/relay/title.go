package relay

import (
	"html"
	"regexp"
	"strings"
	"unicode"
)

// CleanTitle – „kas groja“ be šiukšlių. Stotys vietoj
// dainos siunčia: visą XML (Rádio Comercial Kids), „Unknown“, „-“, reklamas („Radio Art - Upgrade to Premium“),
// savo pavadinimą („M1“, „LIETUS“, „Kiss Türk“), „X - X“, pavadinimą su svetaine. Tokie grąžinami tušti – klientai
// tada rodo stoties informaciją, o paspaudus nebus ko kopijuoti. Tikros dainos nekeičiamos (išskyrus tarpus).
// Sąmoningai nešalinama: „Stotis - tikra daina“ („Make Some Noise Kids - Sinterklaas“) ir šūkiai
// („LIETUS - VISOS LIETUVOS MUZIKA“) – juos atskirti nuo dainų per rizikinga.
func CleanTitle(raw, station string) string {
	s := strings.TrimSpace(raw)
	if strings.HasPrefix(s, "<") {
		s = fromXML(s)
	}
	if k, ok := fromIHeart(s); ok {
		s = k
	}
	if i := strings.Index(s, " ||"); i > 0 { // Hotmix: „Atlikėjas - Daina ||  || S || <uuid>“
		s = s[:i]
	}
	s = strings.Join(strings.FieldsFunc(s, func(r rune) bool { return unicode.IsSpace(r) || unicode.IsControl(r) }), " ")
	if r := []rune(s); len(r) > 200 {
		s = string(r[:200])
	}
	// „Unknown - Daina“ / „Atlikėjas - Unknown“ – lieka žinoma dalis; „Bruno Mars; ; - 24K Magic“ – be skyriklių
	if a, b, ok := halves(s); ok {
		a, b = strings.Trim(a, seps), strings.Trim(b, seps)
		s = a + " - " + b
		switch {
		case a == "":
			s = b
		case b == "":
			s = a
		case junkWord(norm(a)):
			s = b
		case junkWord(norm(b)):
			s = a
		}
	}
	n, st := norm(s), norm(station)
	letters := 0
	for _, r := range s {
		if unicode.IsLetter(r) {
			letters++
		}
	}
	switch {
	case letters < 2, junkWord(n), adPhrase(n), strings.HasPrefix(n, "advert"):
		return ""
	case st != "" && (n == st || strings.Contains(st, n)): // „M1“, „LIETUS“, „Kiss Türk“
		return ""
	}
	if a, b, ok := halves(s); ok {
		na, nb := norm(a), norm(b)
		rel := func(x, raw string) bool {
			return x != "" && (st != "" && (strings.Contains(st, x) || strings.Contains(x, st)) || domain.MatchString(raw))
		}
		if na == nb || rel(na, a) && rel(nb, b) { // „Listen.FM - Listen.FM“, „Radio Swiss Jazz - www.radioswissjazz.ch“
			return ""
		}
	}
	return s
}

var (
	xmlTag = func(tags ...string) []*regexp.Regexp {
		out := make([]*regexp.Regexp, len(tags))
		for i, t := range tags {
			out[i] = regexp.MustCompile(`(?is)<` + t + `>\s*(.*?)\s*</` + t + `>`)
		}
		return out
	}
	xmlArtist = xmlTag("DB_DALET_ARTIST_NAME", "DB_LEAD_ARTIST_NAME", "artist", "ARTIST_NAME")
	xmlSong   = xmlTag("DB_DALET_TITLE_NAME", "DB_SONG_NAME", "title", "SONG_NAME")
	domain    = regexp.MustCompile(`(?i)(www\.|https?://|\.(com|net|org|fm|lt|ch|de|ru|uk|nl|fr|es|it|pl|info|radio)\b)`)
	junk      = map[string]bool{"unknown": true, "unknownunknown": true, "na": true, "null": true, "undefined": true,
		"untitled": true, "notitle": true, "none": true, "nowplaying": true, "advert": true, "advertisement": true,
		"commercial": true, "commercialbreak": true, "adbreak": true, "reklama": true, "jingle": true, "id": true}
	ads = []string{"upgradetopremium", "downloadourfree", "mobileapplication", "downloadtheapp", "advertisewithus",
		"advertisement", "afterthisbreak"}
	seps = " ;,|~"
	// iHeart: „Atlikėjas - text="Daina" song_spot="M" …“ (T – ne muzika: įrašai, šūkiai) ir
	// „title="Daina",artist="ATLIKĖJAS",url="…“ (be atlikėjo – šūkis, „KDJE-FM-LINER“)
	ihText  = regexp.MustCompile(`^(.*?)\s*-?\s*text="([^"]*)"`)
	ihSpot  = regexp.MustCompile(`song_spot="([A-Z])"`)
	ihTitle = regexp.MustCompile(`^title="([^"]*)",\s*artist="([^"]*)"`)
)

func fromXML(s string) string {
	pick := func(rs []*regexp.Regexp) string {
		for _, r := range rs {
			if m := r.FindStringSubmatch(s); m != nil && strings.TrimSpace(m[1]) != "" {
				return html.UnescapeString(strings.TrimSpace(m[1]))
			}
		}
		return ""
	}
	a, t := pick(xmlArtist), pick(xmlSong)
	switch {
	case a != "" && t != "":
		return a + " - " + t
	case t != "":
		return t
	}
	return ""
}

// fromIHeart – iHeart metaduomenys; ok=false – ne toks formatas. Ne muzika – tuščia.
func fromIHeart(s string) (string, bool) {
	if m := ihTitle.FindStringSubmatch(s); m != nil {
		if strings.TrimSpace(m[2]) == "" {
			return "", true
		}
		return strings.TrimSpace(m[2]) + " - " + strings.TrimSpace(m[1]), true
	}
	m := ihText.FindStringSubmatch(s)
	if m == nil {
		return "", false
	}
	if sp := ihSpot.FindStringSubmatch(s); sp != nil && sp[1] != "M" {
		return "", true
	}
	a, t := strings.TrimSpace(m[1]), strings.TrimSpace(m[2])
	if a == "" {
		return t, true
	}
	return a + " - " + t, true
}

// halves – „Atlikėjas - Daina“ dalys (pirmas „ - “).
func halves(s string) (string, string, bool) {
	a, b, ok := strings.Cut(s, " - ")
	a, b = strings.TrimSpace(a), strings.TrimSpace(b)
	return a, b, ok && a != "" && b != ""
}

// norm – tik raidės ir skaitmenys mažosiomis („M-1 Plius“ → „m1plius“).
func norm(s string) string {
	var b strings.Builder
	for _, r := range strings.ToLower(s) {
		if unicode.IsLetter(r) || unicode.IsDigit(r) {
			b.WriteRune(r)
		}
	}
	return b.String()
}

func junkWord(n string) bool { return junk[n] }

func adPhrase(n string) bool {
	for _, a := range ads {
		if strings.Contains(n, a) {
			return true
		}
	}
	return false
}
