package main

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/binary"
	"net/http"
	"strings"
	"time"
)

// Web lankytojo sesija: naršyklės <audio> ir EventSource rakto antraštėje nesiunčia, o raktas puslapyje būtų viešas.
// Serveris išduoda pasirašytą HttpOnly slapuką „rz“ (atsitiktinis id + išdavimo laikas + HMAC). SameSite=Lax – kitos
// svetainės jo naudoti negali. Tas pats id vėliau – profilio (mėgstamų sinchronizacijos) raktas.

const (
	sessionCookie = "rz"
	sessionMaxAge = 400 * 24 * time.Hour // naršyklės leidžia daugiausia ~400 d.
)

type sessions struct{ secret []byte }

func newSessions(key string) *sessions {
	s := sha256.Sum256([]byte("radioza-web-session|" + key))
	return &sessions{secret: s[:]}
}

func (s *sessions) sign(payload []byte) []byte {
	m := hmac.New(sha256.New, s.secret)
	m.Write(payload)
	return m.Sum(nil)[:16]
}

func (s *sessions) issue(now time.Time) string {
	p := make([]byte, 24)
	_, _ = rand.Read(p[:16])
	binary.BigEndian.PutUint64(p[16:], uint64(now.Unix()))
	enc := base64.RawURLEncoding
	return enc.EncodeToString(p) + "." + enc.EncodeToString(s.sign(p))
}

// valid – slapuko id, jei parašas tinka ir nepasibaigęs.
func (s *sessions) valid(v string, now time.Time) (string, bool) {
	a, b, ok := strings.Cut(v, ".")
	if !ok {
		return "", false
	}
	enc := base64.RawURLEncoding
	p, err1 := enc.DecodeString(a)
	sig, err2 := enc.DecodeString(b)
	if err1 != nil || err2 != nil || len(p) != 24 || !hmac.Equal(sig, s.sign(p)) {
		return "", false
	}
	issued := time.Unix(int64(binary.BigEndian.Uint64(p[16:])), 0)
	if now.Sub(issued) > sessionMaxAge || issued.After(now.Add(time.Hour)) {
		return "", false
	}
	return enc.EncodeToString(p[:16]), true
}

func (s *sessions) fromRequest(r *http.Request) (string, bool) {
	c, err := r.Cookie(sessionCookie)
	if err != nil {
		return "", false
	}
	return s.valid(c.Value, time.Now())
}

// allowedOrigin – tik šio serverio svetainė (ir vietinis kūrimas); be Origin (pvz. tiesioginis atidarymas) – leidžiama.
func (a *app) allowedOrigin(r *http.Request) bool {
	o := r.Header.Get("Origin")
	return o == "" || o == a.site || sameHost(o, r) || strings.HasPrefix(o, "http://localhost:") || strings.HasPrefix(o, "http://127.0.0.1:")
}

// own – keisti paskyrą gali tik programa su raktu arba šio serverio svetainė.
func (a *app) own(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !a.hasKey(r) && !a.allowedOrigin(r) {
			jsonError(w, http.StatusForbidden, "svetima svetainė")
			return
		}
		next(w, r)
	}
}

// session – POST /v1/session: esamas galiojantis slapukas paliekamas, kitaip išduodamas naujas.
func (a *app) session(w http.ResponseWriter, r *http.Request) {
	if !a.allowedOrigin(r) {
		http.Error(w, "svetima svetainė", http.StatusForbidden)
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	if _, ok := a.sess.fromRequest(r); ok {
		writeJSON(w, map[string]any{"ok": true, "new": false})
		return
	}
	http.SetCookie(w, &http.Cookie{
		Name: sessionCookie, Value: a.sess.issue(time.Now()), Path: "/v1",
		MaxAge: int(sessionMaxAge.Seconds()), HttpOnly: true, Secure: a.secure(r), SameSite: http.SameSiteLaxMode,
	})
	writeJSON(w, map[string]any{"ok": true, "new": true})
}
