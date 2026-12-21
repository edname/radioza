package main

import (
	"encoding/json"
	"errors"
	"net/http"
	"strconv"
	"strings"
	"time"

	"radioza/server/accounts"
)

// Paskyros (docs/accounts.md). Web – sesija slapuke „rzu“ (HttpOnly), programos – žetonas atsakyme ir antraštėje
// „X-Radioza-Session“. Visi kvietimai – tik mūsų klientams (raktas arba web slapukas „rz“).

const userCookie = "rzu"

func (a *app) accountRoutes(m *http.ServeMux) {
	m.HandleFunc("POST /v1/account/register", a.auth(a.limited(a.own(a.register))))
	m.HandleFunc("POST /v1/account/login", a.auth(a.limited(a.own(a.login))))
	m.HandleFunc("POST /v1/account/forgot", a.auth(a.limited(a.own(a.forgot))))
	m.HandleFunc("POST /v1/account/reset", a.auth(a.limited(a.own(a.reset))))
	m.HandleFunc("POST /v1/account/logout", a.auth(a.own(a.logout)))
	m.HandleFunc("POST /v1/account/delete", a.auth(a.limited(a.own(a.deleteAccount))))
	m.HandleFunc("GET /v1/account", a.auth(a.me))
	m.HandleFunc("GET /v1/library", a.auth(a.libraryGet))
	m.HandleFunc("POST /v1/library", a.auth(a.own(a.librarySync)))
	m.HandleFunc("POST /v1/account/name", a.auth(a.own(a.setName)))
	m.HandleFunc("GET /v1/playlists", a.auth(a.publicList))
	m.HandleFunc("GET /v1/playlists/{id}", a.auth(a.publicOne))
}

// profile – paskyros duomenys klientui: el. paštas (tik pačiam), rodomas vardas, viešų grojaraščių id prefiksas.
func profile(u *accounts.User) map[string]any {
	return map[string]any{"email": u.Email, "created": u.Created, "name": u.Name, "pubPrefix": accounts.PublicPrefix(u.ID)}
}

// setName – rodomas vardas prie viešų grojaraščių.
func (a *app) setName(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	u := a.user(w, r)
	if u == nil {
		return
	}
	var in struct {
		Name string `json:"name"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in); err != nil {
		jsonError(w, http.StatusBadRequest, "blogas formatas")
		return
	}
	if _, err := a.accounts.SetName(u.ID, in.Name); err != nil {
		if errors.Is(err, accounts.ErrName) {
			jsonError(w, http.StatusBadRequest, err.Error())
			return
		}
		a.log.Error("vardas", "klaida", err)
		jsonError(w, http.StatusInternalServerError, "nepavyko")
		return
	}
	writeJSON(w, profile(a.accounts.User(userToken(r), time.Now())))
}

// publicList – vieši grojaraščiai (?q= paieška, ?limit= iki 100).
func (a *app) publicList(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	limit, _ := strconv.Atoi(r.URL.Query().Get("limit"))
	if limit <= 0 || limit > 100 {
		limit = 50
	}
	writeJSON(w, map[string]any{"playlists": a.accounts.PublicList(r.URL.Query().Get("q"), limit)})
}

// publicOne – viešas grojaraštis su stotimis (prisijungusiam – ar jis jo paties).
func (a *app) publicOne(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	var me string
	if u := a.accounts.User(userToken(r), time.Now()); u != nil {
		me = u.ID
	}
	p, err := a.accounts.Public(r.PathValue("id"), me)
	if err != nil {
		jsonError(w, http.StatusNotFound, err.Error())
		return
	}
	writeJSON(w, p)
}

type credentials struct {
	Email    string `json:"email"`
	Password string `json:"password"`
}

func (a *app) register(w http.ResponseWriter, r *http.Request) { a.signIn(w, r, true) }
func (a *app) login(w http.ResponseWriter, r *http.Request)    { a.signIn(w, r, false) }

func (a *app) signIn(w http.ResponseWriter, r *http.Request, create bool) {
	if create && a.noSignup {
		jsonError(w, http.StatusForbidden, "naujos paskyros šiame serveryje nekuriamos")
		return
	}
	var c credentials
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&c); err != nil {
		jsonError(w, http.StatusBadRequest, "blogas užklausos formatas")
		return
	}
	client := "web"
	if a.hasKey(r) || validClient(r.Header.Get("X-Radioza-Client")) {
		client = "app"
	}
	var u *accounts.User
	var tok string
	var err error
	if create {
		u, tok, err = a.accounts.Register(c.Email, c.Password, client, time.Now())
	} else {
		u, tok, err = a.accounts.Login(c.Email, c.Password, client, time.Now())
	}
	switch {
	case errors.Is(err, accounts.ErrEmail), errors.Is(err, accounts.ErrPassword):
		jsonError(w, http.StatusBadRequest, err.Error())
		return
	case errors.Is(err, accounts.ErrTaken):
		jsonError(w, http.StatusConflict, err.Error())
		return
	case errors.Is(err, accounts.ErrLogin):
		a.fail.add(clientIP(r))
		jsonError(w, http.StatusUnauthorized, err.Error())
		return
	case err != nil:
		a.log.Error("paskyra", "klaida", err)
		jsonError(w, http.StatusInternalServerError, "nepavyko – bandyk vėliau")
		return
	}
	a.log.Info("paskyra", "veiksmas", map[bool]string{true: "registracija", false: "prisijungimas"}[create], "klientas", client)
	if create {
		if reqLang(r) == "en" {
			a.sendMail(u.Email, "Welcome to RadioZA", welcomeTextEN(u.Email, a.site))
		} else {
			a.sendMail(u.Email, "Sveiki atvykę į RadioZA", welcomeText(u.Email, a.site))
		}
	}
	a.signedIn(w, r, u, tok, client)
}

// signedIn – sesija klientui: web – slapukas „rzu“, programoms – žetonas atsakyme.
func (a *app) signedIn(w http.ResponseWriter, r *http.Request, u *accounts.User, tok, client string) {
	w.Header().Set("Cache-Control", "no-store")
	out := profile(u)
	if client == "web" {
		http.SetCookie(w, &http.Cookie{Name: userCookie, Value: tok, Path: "/v1", MaxAge: int(accounts.SessionAge.Seconds()),
			HttpOnly: true, Secure: a.secure(r), SameSite: http.SameSiteLaxMode})
	} else {
		out["token"] = tok
	}
	writeJSON(w, out)
}

// forgot – slaptažodžio atkūrimo laiškas. Atsakymas visada tas pats (neatskleidžiama, ar paskyra yra).
func (a *app) forgot(w http.ResponseWriter, r *http.Request) {
	if !a.mail.Enabled() {
		jsonError(w, http.StatusServiceUnavailable, "laiškų siuntimas neįjungtas – kreipkis į serverio savininką")
		return
	}
	var c credentials
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&c); err != nil {
		jsonError(w, http.StatusBadRequest, "blogas užklausos formatas")
		return
	}
	a.fail.add(clientIP(r)) // kiekvienas prašymas skaičiuojamas į IP ribą (laiškų „bombardavimas“)
	u, tok, err := a.accounts.RequestReset(c.Email, time.Now())
	if errors.Is(err, accounts.ErrEmail) {
		jsonError(w, http.StatusBadRequest, err.Error())
		return
	}
	if u != nil {
		a.log.Info("paskyra", "veiksmas", "atkūrimo laiškas")
		if reqLang(r) == "en" {
			a.sendMail(u.Email, "RadioZA password reset", resetTextEN(u.Email, a.site+"/#/reset/"+tok, a.site))
		} else {
			a.sendMail(u.Email, "RadioZA slaptažodžio keitimas", resetText(u.Email, a.site+"/#/reset/"+tok, a.site))
		}
	}
	w.Header().Set("Cache-Control", "no-store")
	writeJSON(w, map[string]any{"ok": true})
}

// reset – naujas slaptažodis pagal laiško nuorodą; atsakymas kaip prisijungus.
func (a *app) reset(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Token    string `json:"token"`
		Password string `json:"password"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&in); err != nil {
		jsonError(w, http.StatusBadRequest, "blogas užklausos formatas")
		return
	}
	client := "web"
	if a.hasKey(r) || validClient(r.Header.Get("X-Radioza-Client")) {
		client = "app"
	}
	u, tok, err := a.accounts.ResetPassword(in.Token, in.Password, client, time.Now())
	switch {
	case errors.Is(err, accounts.ErrPassword):
		jsonError(w, http.StatusBadRequest, err.Error())
		return
	case errors.Is(err, accounts.ErrReset):
		a.fail.add(clientIP(r))
		jsonError(w, http.StatusBadRequest, err.Error())
		return
	case err != nil:
		a.log.Error("paskyra", "klaida", err)
		jsonError(w, http.StatusInternalServerError, "nepavyko – bandyk vėliau")
		return
	}
	a.log.Info("paskyra", "veiksmas", "slaptažodis pakeistas", "klientas", client)
	a.signedIn(w, r, u, tok, client)
}

// userToken – sesijos žetonas: programų antraštė arba web slapukas.
func userToken(r *http.Request) string {
	if t := r.Header.Get("X-Radioza-Session"); t != "" {
		return t
	}
	if c, err := r.Cookie(userCookie); err == nil {
		return c.Value
	}
	return ""
}

func (a *app) user(w http.ResponseWriter, r *http.Request) *accounts.User {
	u := a.accounts.User(userToken(r), time.Now())
	if u == nil {
		jsonError(w, http.StatusUnauthorized, accounts.ErrSession.Error())
	}
	return u
}

func (a *app) logout(w http.ResponseWriter, r *http.Request) {
	a.accounts.Logout(userToken(r))
	http.SetCookie(w, &http.Cookie{Name: userCookie, Value: "", Path: "/v1", MaxAge: -1, HttpOnly: true, Secure: a.secure(r), SameSite: http.SameSiteLaxMode})
	writeJSON(w, map[string]any{"ok": true})
}

// deleteAccount – POST /v1/account/delete {"password"}: paskyra ištrinama visam laikui (docs/accounts.md).
func (a *app) deleteAccount(w http.ResponseWriter, r *http.Request) {
	u := a.user(w, r)
	if u == nil {
		return
	}
	var c credentials
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&c); err != nil {
		jsonError(w, http.StatusBadRequest, "blogas užklausos formatas")
		return
	}
	switch err := a.accounts.Delete(u.ID, c.Password); {
	case errors.Is(err, accounts.ErrLogin):
		a.fail.add(clientIP(r))
		jsonError(w, http.StatusUnauthorized, "neteisingas slaptažodis")
		return
	case err != nil:
		a.log.Error("paskyra: ištrinti", "klaida", err)
		jsonError(w, http.StatusInternalServerError, "nepavyko – bandyk vėliau")
		return
	}
	a.log.Info("paskyra", "veiksmas", "ištrinta")
	http.SetCookie(w, &http.Cookie{Name: userCookie, Value: "", Path: "/v1", MaxAge: -1, HttpOnly: true, Secure: a.secure(r), SameSite: http.SameSiteLaxMode})
	w.Header().Set("Cache-Control", "no-store")
	writeJSON(w, map[string]any{"ok": true})
}

func (a *app) me(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	if u := a.user(w, r); u != nil {
		writeJSON(w, profile(u))
	}
}

func (a *app) libraryGet(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	u := a.user(w, r)
	if u == nil {
		return
	}
	l, err := a.accounts.Get(u.ID)
	if err != nil {
		a.log.Error("biblioteka", "klaida", err)
		jsonError(w, http.StatusInternalServerError, "nepavyko")
		return
	}
	writeJSON(w, l)
}

// librarySync – POST įrenginio biblioteka → sujungta su paskyros (įrenginys perima atsakymą).
func (a *app) librarySync(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	u := a.user(w, r)
	if u == nil {
		return
	}
	var in accounts.Library
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 8<<20)).Decode(&in); err != nil {
		jsonError(w, http.StatusBadRequest, "blogas bibliotekos formatas")
		return
	}
	out, err := a.accounts.Sync(u.ID, in)
	if err != nil {
		status := http.StatusInternalServerError
		if errors.Is(err, accounts.ErrTooBig) || strings.HasPrefix(err.Error(), "blogas") {
			status = http.StatusBadRequest
		}
		jsonError(w, status, err.Error())
		return
	}
	writeJSON(w, out)
}

func jsonError(w http.ResponseWriter, status int, msg string) {
	msg = localizeErr(w.Header().Get("Content-Language"), msg)
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(map[string]string{"error": msg})
}
