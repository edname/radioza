package main

import (
	"net/http"
	"strings"
)

// Kalba: web ir Android siunčia „X-Radioza-Lang: lt|en“.
// Be antraštės – pagal Accept-Language, o jei ir jos nėra (senos programos versijos) – lietuviškai, kaip iki šiol.
// Klaidų tekstai (jsonError) ir laiškai – pagal ją; srautai ir techniniai atsakymai nesikeičia.

func reqLang(r *http.Request) string {
	switch strings.ToLower(strings.TrimSpace(r.Header.Get("X-Radioza-Lang"))) {
	case "lt":
		return "lt"
	case "en":
		return "en"
	}
	al := strings.ToLower(strings.TrimSpace(r.Header.Get("Accept-Language")))
	if al == "" || strings.HasPrefix(al, "lt") {
		return "lt"
	}
	return "en"
}

// withLang – kalba atsakymo antraštėje „Content-Language“, kad jsonError ją matytų be užklausos.
func withLang(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/v1/") && !strings.HasPrefix(r.URL.Path, "/v1/stream/") {
			w.Header().Set("Content-Language", reqLang(r))
		}
		next.ServeHTTP(w, r)
	})
}

// enErrors – vartotojui rodomų klaidų vertimai (raktas – lietuviškas tekstas, kaip grąžina accounts / handleriai).
var enErrors = map[string]string{
	"svetima svetainė":                       "request from another site",
	"blogas užklausos formatas":              "invalid request",
	"nepavyko – bandyk vėliau":               "something went wrong – try again later",
	"nepavyko":                               "something went wrong",
	"per daug bandymų – pabandyk po 15 min.": "too many attempts – try again in 15 minutes",
	"neteisingas slaptažodis":                "wrong password",
	"laiškų siuntimas neįjungtas – kreipkis į serverio savininką": "e-mail sending is not set up – contact the server owner",
	"naujos paskyros šiame serveryje nekuriamos":                  "this server does not accept new accounts",
	"blogas formatas":                                "invalid format",
	"blogas bibliotekos formatas":                    "invalid library format",
	"biblioteka per didelė":                          "library is too large",
	"blogas sekamo grojaraščio id":                   "invalid followed playlist id",
	"blogas mėgstamos stoties įrašas":                "invalid favourite station entry",
	"blogas grojaraščio stoties įrašas":              "invalid playlist station entry",
	"blogas klausytos stoties įrašas":                "invalid recently played entry",
	"vardas turi būti 2–30 simbolių, be @":           "name must be 2–30 characters, without @",
	"grojaraštis nerastas arba nebėra viešas":        "playlist not found or no longer public",
	"neteisingas el. pašto adresas":                  "invalid e-mail address",
	"slaptažodis turi būti bent 8 simbolių":          "password must be at least 8 characters",
	"toks el. paštas jau užregistruotas – prisijunk": "this e-mail is already registered – sign in",
	"neteisingas el. paštas arba slaptažodis":        "wrong e-mail or password",
	"nuoroda nebegalioja – paprašyk naujos":          "the link has expired – request a new one",
	"reikia prisijungti":                             "please sign in",
}

func localizeErr(lang, msg string) string {
	if lang != "en" {
		return msg
	}
	if en, ok := enErrors[msg]; ok {
		return en
	}
	if strings.HasPrefix(msg, "per daug stočių (daugiausia ") {
		return "too many stations (max " + strings.TrimSuffix(strings.TrimPrefix(msg, "per daug stočių (daugiausia "), ")") + ")"
	}
	return msg
}
