package main

import (
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"radioza/server/mail"
	"strings"
	"testing"
	"time"

	"radioza/server/accounts"
	"radioza/server/listens"
)

func testApp(t *testing.T) (*app, http.Handler) {
	t.Helper()
	acc, _ := accounts.Open(t.TempDir())
	a := &app{key: "0123456789abcdef0123", site: "https://radioza.lt", sess: newSessions("0123456789abcdef0123"), accounts: acc,
		listens: listens.New(listens.Config{}), log: slog.New(slog.DiscardHandler), started: time.Now()}
	return a, a.routes()
}

func do(h http.Handler, method, path, body string, hdr map[string]string, cookies ...*http.Cookie) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, path, strings.NewReader(body))
	for k, v := range hdr {
		r.Header.Set(k, v)
	}
	for _, c := range cookies {
		r.AddCookie(c)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func TestWebAccountFlow(t *testing.T) {
	a, h := testApp(t)
	web := &http.Cookie{Name: sessionCookie, Value: a.sess.issue(time.Now())}
	origin := map[string]string{"Origin": "https://radioza.lt"}

	// Be web sesijos ar rakto – negalima.
	if w := do(h, "POST", "/v1/account/register", `{"email":"a@b.lt","password":"12345678"}`, origin); w.Code != 401 {
		t.Fatalf("be sesijos: %d", w.Code)
	}
	// Svetima svetainė.
	if w := do(h, "POST", "/v1/account/register", `{"email":"a@b.lt","password":"12345678"}`, map[string]string{"Origin": "https://evil.example"}, web); w.Code != 403 {
		t.Fatalf("svetima svetainė: %d", w.Code)
	}
	w := do(h, "POST", "/v1/account/register", `{"email":"a@b.lt","password":"12345678"}`, origin, web)
	if w.Code != 200 || strings.Contains(w.Body.String(), "token") {
		t.Fatalf("registracija web: %d %s", w.Code, w.Body)
	}
	var user *http.Cookie
	for _, c := range w.Result().Cookies() {
		if c.Name == userCookie {
			user = c
		}
	}
	if user == nil || !user.HttpOnly || !user.Secure {
		t.Fatal("turi būti HttpOnly Secure slapukas")
	}
	if w := do(h, "GET", "/v1/account", "", nil, web, user); w.Code != 200 || !strings.Contains(w.Body.String(), "a@b.lt") {
		t.Fatalf("paskyra: %d %s", w.Code, w.Body)
	}
	lib := `{"favorites":{"A":{"t":1,"station":{"stationuuid":"A","name":"A"}}}}`
	if w := do(h, "POST", "/v1/library", lib, origin, web, user); w.Code != 200 || !strings.Contains(w.Body.String(), `"A"`) {
		t.Fatalf("sinchronizacija: %d %s", w.Code, w.Body)
	}
	if w := do(h, "POST", "/v1/account/logout", "", origin, web, user); w.Code != 200 {
		t.Fatalf("atsijungimas: %d", w.Code)
	}
	if w := do(h, "GET", "/v1/library", "", nil, web, user); w.Code != 401 {
		t.Fatalf("po atsijungimo: %d", w.Code)
	}
}

func TestAppAccountFlowAndLimit(t *testing.T) {
	a, h := testApp(t)
	key := map[string]string{"Authorization": "Bearer " + a.key}
	do(h, "POST", "/v1/account/register", `{"email":"a@b.lt","password":"12345678"}`, key)
	w := do(h, "POST", "/v1/account/login", `{"email":"a@b.lt","password":"12345678"}`, key)
	var resp struct{ Token string }
	_ = json.NewDecoder(w.Body).Decode(&resp)
	if w.Code != 200 || len(resp.Token) != 64 {
		t.Fatalf("programa gauna žetoną: %d %+v", w.Code, resp)
	}
	hdr := map[string]string{"Authorization": "Bearer " + a.key, "X-Radioza-Session": resp.Token}
	w = do(h, "POST", "/v1/library", `{"playlists":{"p1":{"t":2,"name":"DnB","stations":[{"stationuuid":"C"}]}}}`, hdr)
	b, _ := io.ReadAll(w.Body)
	if w.Code != 200 || !strings.Contains(string(b), "DnB") {
		t.Fatalf("programos sinchronizacija: %d %s", w.Code, b)
	}
	// Bandymų riba: 10 nepavykusių → 429 (net su teisingu slaptažodžiu).
	for i := 0; i < 10; i++ {
		do(h, "POST", "/v1/account/login", `{"email":"a@b.lt","password":"blogas123"}`, key)
	}
	if w := do(h, "POST", "/v1/account/login", `{"email":"a@b.lt","password":"12345678"}`, key); w.Code != 429 {
		t.Fatalf("riba: %d", w.Code)
	}
}

func TestForgotAndReset(t *testing.T) {
	a, h := testApp(t)
	key := map[string]string{"Authorization": "Bearer " + a.key}
	// Be SMTP slaptažodžio – 503 (aiškiai, kad laiškai neišeina).
	a.mail = mail.New(mail.Config{PassFile: filepath.Join(t.TempDir(), "nera")})
	if w := do(h, "POST", "/v1/account/forgot", `{"email":"a@b.lt"}`, key); w.Code != 503 {
		t.Fatalf("be slaptažodžio: %d", w.Code)
	}
	do(h, "POST", "/v1/account/register", `{"email":"a@b.lt","password":"12345678"}`, key)
	_, tok, _ := a.accounts.RequestReset("a@b.lt", time.Now())
	if w := do(h, "POST", "/v1/account/reset", `{"token":"`+strings.Repeat("0", 64)+`","password":"naujas-123"}`, key); w.Code != 400 {
		t.Fatalf("blogas žetonas: %d", w.Code)
	}
	w := do(h, "POST", "/v1/account/reset", `{"token":"`+tok+`","password":"naujas-123"}`, key)
	var resp struct{ Token, Email string }
	_ = json.NewDecoder(w.Body).Decode(&resp)
	if w.Code != 200 || len(resp.Token) != 64 || resp.Email != "a@b.lt" {
		t.Fatalf("keitimas: %d %+v", w.Code, resp)
	}
	if w := do(h, "POST", "/v1/account/login", `{"email":"a@b.lt","password":"naujas-123"}`, key); w.Code != 200 {
		t.Fatalf("naujas slaptažodis: %d", w.Code)
	}
	// Web be teisingo Origin – 403.
	web := &http.Cookie{Name: sessionCookie, Value: a.sess.issue(time.Now())}
	if w := do(h, "POST", "/v1/account/reset", `{}`, map[string]string{"Origin": "https://evil.example"}, web); w.Code != 403 {
		t.Fatalf("svetimas origin: %d", w.Code)
	}
}

// Paskyros ištrynimas (Google Play / BDAR): blogas slaptažodis – 401; teisingas – dingsta paskyra, sesijos,
// biblioteka ir viešas grojaraštis; tuo pačiu el. paštu galima vėl registruotis.
func TestDeleteAccount(t *testing.T) {
	a, h := testApp(t)
	key := map[string]string{"Authorization": "Bearer " + a.key}
	w := do(h, "POST", "/v1/account/register", `{"email":"d@b.lt","password":"12345678"}`, key)
	var resp struct{ Token string }
	_ = json.NewDecoder(w.Body).Decode(&resp)
	hdr := map[string]string{"Authorization": "Bearer " + a.key, "X-Radioza-Session": resp.Token}
	do(h, "POST", "/v1/library", `{"playlists":{"p1":{"t":2,"name":"Viešas","public":true,"stations":[{"stationuuid":"C"}]}}}`, hdr)
	if w := do(h, "GET", "/v1/playlists?q=viešas", "", key); !strings.Contains(w.Body.String(), "Viešas") {
		t.Fatalf("viešas grojaraštis turi būti matomas: %s", w.Body)
	}
	if w := do(h, "POST", "/v1/account/delete", `{"password":"blogas123"}`, hdr); w.Code != 401 {
		t.Fatalf("blogas slaptažodis: %d", w.Code)
	}
	if w := do(h, "POST", "/v1/account/delete", `{"password":"12345678"}`, key); w.Code != 401 {
		t.Fatalf("be sesijos: %d", w.Code)
	}
	if w := do(h, "POST", "/v1/account/delete", `{"password":"12345678"}`, hdr); w.Code != 200 {
		t.Fatalf("ištrynimas: %d %s", w.Code, w.Body)
	}
	if w := do(h, "GET", "/v1/account", "", hdr); w.Code != 401 {
		t.Fatalf("sesija turi nebegalioti: %d", w.Code)
	}
	if w := do(h, "POST", "/v1/account/login", `{"email":"d@b.lt","password":"12345678"}`, key); w.Code != 401 {
		t.Fatalf("prisijungti nebegalima: %d", w.Code)
	}
	if w := do(h, "GET", "/v1/playlists?q=viešas", "", key); strings.Contains(w.Body.String(), "Viešas") {
		t.Fatalf("viešas grojaraštis turi dingti: %s", w.Body)
	}
	if n := a.accounts.Count(); n["users"] != 0 {
		t.Fatalf("paskyrų: %+v", n)
	}
	w = do(h, "POST", "/v1/account/register", `{"email":"d@b.lt","password":"kitas1234"}`, key)
	_ = json.NewDecoder(w.Body).Decode(&resp)
	hdr["X-Radioza-Session"] = resp.Token
	if w := do(h, "GET", "/v1/library", "", hdr); w.Code != 200 || strings.Contains(w.Body.String(), "Viešas") {
		t.Fatalf("nauja paskyra – tuščia biblioteka: %d %s", w.Code, w.Body)
	}
}
