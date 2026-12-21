// Package accounts – vartotojų paskyros (el. paštas + slaptažodis), prisijungimo sesijos ir bibliotekos
// (mėgstamos, grojaraščiai, neseniai klausytos) sinchronizacija tarp web ir programų (docs/accounts.md).
//
// Saugoma JSON failuose (Dir): users.json, sessions.json, lib/<id>.json – vartotojų nedaug, išorinių paketų nereikia.
package accounts

import (
	"crypto/pbkdf2"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/hex"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"radioza/server/jsonfile"
)

var (
	ErrEmail    = errors.New("neteisingas el. pašto adresas")
	ErrPassword = errors.New("slaptažodis turi būti bent 8 simbolių")
	ErrTaken    = errors.New("toks el. paštas jau užregistruotas – prisijunk")
	ErrLogin    = errors.New("neteisingas el. paštas arba slaptažodis")
	ErrReset    = errors.New("nuoroda nebegalioja – paprašyk naujos")
	ErrSession  = errors.New("reikia prisijungti")
)

const (
	iterations = 600_000 // PBKDF2-HMAC-SHA256 (OWASP rekomendacija)
	SessionAge = 400 * 24 * time.Hour
)

type User struct {
	ID      string    `json:"id"`
	Email   string    `json:"email"`
	Salt    string    `json:"salt"`
	Hash    string    `json:"hash"`
	Iter    int       `json:"iter"`
	Created time.Time `json:"created"`
	Name    string    `json:"name,omitempty"` // rodomas vardas prie viešų grojaraščių (public.go); el. paštas niekada nerodomas
}

type session struct {
	User     string    `json:"user"`
	Created  time.Time `json:"created"`
	LastSeen time.Time `json:"lastSeen"`
	Client   string    `json:"client"` // „web“ arba „android“
}

type Store struct {
	dir      string
	mu       sync.Mutex
	users    map[string]*User    // id → vartotojas
	byEmail  map[string]string   // el. paštas → id
	sessions map[string]*session // sha256(žetonas) → sesija
	libMu    sync.Mutex
	hashing  chan struct{}      // kiek slaptažodžių skaičiuojama vienu metu (CPU apsauga)
	mem      map[string]Library // be Dir (testai)
	resets   map[string]*reset  // sha256(atkūrimo žetonas) → (tik atmintyje, galioja 1 val.)
	pub      publicIndex        // vieši grojaraščiai ir sekėjai (public.go), saugoma libMu
}

type reset struct {
	user    string
	expires time.Time
}

const (
	ResetAge   = time.Hour
	resetEvery = 2 * time.Minute // tam pačiam naudotojui ne dažniau
)

func Open(dir string) (*Store, error) {
	s := &Store{dir: dir, users: map[string]*User{}, byEmail: map[string]string{}, sessions: map[string]*session{},
		hashing: make(chan struct{}, 2), resets: map[string]*reset{}}
	if dir == "" {
		return s, nil
	}
	var users []*User
	if err := jsonfile.ReadJSON(filepath.Join(dir, "users.json"), &users); err != nil && !errors.Is(err, os.ErrNotExist) {
		return nil, err
	}
	for _, u := range users {
		s.users[u.ID] = u
		s.byEmail[u.Email] = u.ID
	}
	if err := jsonfile.ReadJSON(filepath.Join(dir, "sessions.json"), &s.sessions); err != nil && !errors.Is(err, os.ErrNotExist) {
		return nil, err
	}
	if s.sessions == nil {
		s.sessions = map[string]*session{}
	}
	if err := s.buildIndex(); err != nil {
		return nil, err
	}
	return s, nil
}

// NormEmail – mažosiomis, be tarpų; paprastas patikrinimas (adresas nepatvirtinamas).
func NormEmail(e string) (string, error) {
	e = strings.ToLower(strings.TrimSpace(e))
	at := strings.LastIndexByte(e, '@')
	if len(e) > 254 || at < 1 || at == len(e)-1 || !strings.Contains(e[at:], ".") || strings.ContainsAny(e, " \t\r\n<>\"") {
		return "", ErrEmail
	}
	return e, nil
}

// CheckPassword – vartotojo taisyklė: bent 8 simboliai, jokių kitų reikalavimų („čia ne banking app“).
func CheckPassword(p string) error {
	if n := len([]rune(p)); n < 8 || len(p) > 256 {
		return ErrPassword
	}
	return nil
}

func (s *Store) hash(password string, salt []byte, iter int) []byte {
	s.hashing <- struct{}{}
	defer func() { <-s.hashing }()
	k, _ := pbkdf2.Key(sha256.New, password, salt, iter, 32)
	return k
}

// Register – nauja paskyra ir jos sesija; grąžina sesijos žetoną.
func (s *Store) Register(email, password, client string, now time.Time) (*User, string, error) {
	email, err := NormEmail(email)
	if err != nil {
		return nil, "", err
	}
	if err := CheckPassword(password); err != nil {
		return nil, "", err
	}
	s.mu.Lock()
	_, taken := s.byEmail[email]
	s.mu.Unlock()
	if taken {
		return nil, "", ErrTaken
	}
	salt := randBytes(16)
	h := s.hash(password, salt, iterations)
	u := &User{ID: hex.EncodeToString(randBytes(8)), Email: email, Salt: hex.EncodeToString(salt), Hash: hex.EncodeToString(h),
		Iter: iterations, Created: now.UTC()}
	s.mu.Lock()
	if _, taken := s.byEmail[email]; taken { // tuo pat metu užregistravo kitas
		s.mu.Unlock()
		return nil, "", ErrTaken
	}
	s.users[u.ID] = u
	s.byEmail[email] = u.ID
	err = s.saveUsers()
	s.mu.Unlock()
	if err != nil {
		return nil, "", err
	}
	tok, err := s.newSession(u.ID, client, now)
	return u, tok, err
}

// Login – teisingas slaptažodis → nauja sesija.
func (s *Store) Login(email, password, client string, now time.Time) (*User, string, error) {
	email, err := NormEmail(email)
	if err != nil {
		return nil, "", ErrLogin
	}
	s.mu.Lock()
	u := s.users[s.byEmail[email]]
	s.mu.Unlock()
	if u == nil {
		s.hash(password, []byte("radioza-no-user"), iterations) // tas pats laikas – neatskleidžia, ar paskyra yra
		return nil, "", ErrLogin
	}
	salt, _ := hex.DecodeString(u.Salt)
	want, _ := hex.DecodeString(u.Hash)
	if subtle.ConstantTimeCompare(s.hash(password, salt, u.Iter), want) != 1 {
		return nil, "", ErrLogin
	}
	tok, err := s.newSession(u.ID, client, now)
	return u, tok, err
}

func (s *Store) newSession(user, client string, now time.Time) (string, error) {
	tok := hex.EncodeToString(randBytes(32))
	s.mu.Lock()
	defer s.mu.Unlock()
	s.sessions[tokenKey(tok)] = &session{User: user, Created: now.UTC(), LastSeen: now.UTC(), Client: client}
	return tok, s.saveSessions()
}

// User – sesijos žetonas → vartotojas (nil – nėra ar pasibaigusi).
func (s *Store) User(token string, now time.Time) *User {
	if len(token) != 64 {
		return nil
	}
	k := tokenKey(token)
	s.mu.Lock()
	defer s.mu.Unlock()
	ss := s.sessions[k]
	if ss == nil || now.Sub(ss.LastSeen) > SessionAge {
		return nil
	}
	if now.Sub(ss.LastSeen) > 24*time.Hour { // naudojama sesija pratęsiama (įrašoma retai)
		ss.LastSeen = now.UTC()
		_ = s.saveSessions()
	}
	if u := s.users[ss.User]; u != nil {
		c := *u // kopija – vardas (SetName) gali keistis kitoje gijoje
		return &c
	}
	return nil
}

func (s *Store) Logout(token string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if _, ok := s.sessions[tokenKey(token)]; ok {
		delete(s.sessions, tokenKey(token))
		_ = s.saveSessions()
	}
}

// RequestReset – slaptažodžio atkūrimo žetonas (siunčiamas laišku). Nežinomas el. paštas arba per dažnas prašymas –
// nil be klaidos (kvietėjui atsakoma vienodai – neatskleidžiama, ar paskyra yra).
func (s *Store) RequestReset(email string, now time.Time) (*User, string, error) {
	email, err := NormEmail(email)
	if err != nil {
		return nil, "", err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	u := s.users[s.byEmail[email]]
	if u == nil {
		return nil, "", nil
	}
	for k, r := range s.resets {
		if now.After(r.expires) {
			delete(s.resets, k)
		} else if r.user == u.ID && r.expires.Sub(now) > ResetAge-resetEvery {
			return nil, "", nil
		}
	}
	tok := hex.EncodeToString(randBytes(32))
	s.resets[tokenKey(tok)] = &reset{user: u.ID, expires: now.Add(ResetAge)}
	return u, tok, nil
}

// ResetPassword – naujas slaptažodis pagal laiško žetoną: visos senos sesijos ir atkūrimo nuorodos panaikinamos,
// grąžinama nauja sesija (žmogus iškart prisijungęs).
func (s *Store) ResetPassword(token, password, client string, now time.Time) (*User, string, error) {
	if err := CheckPassword(password); err != nil {
		return nil, "", err
	}
	if len(token) != 64 {
		return nil, "", ErrReset
	}
	s.mu.Lock()
	r := s.resets[tokenKey(token)]
	s.mu.Unlock()
	if r == nil || now.After(r.expires) {
		return nil, "", ErrReset
	}
	salt := randBytes(16)
	h := s.hash(password, salt, iterations)
	s.mu.Lock()
	u := s.users[r.user]
	if u == nil || s.resets[tokenKey(token)] == nil { // tuo pat metu panaudota
		s.mu.Unlock()
		return nil, "", ErrReset
	}
	nu := *u
	nu.Salt, nu.Hash, nu.Iter = hex.EncodeToString(salt), hex.EncodeToString(h), iterations
	s.users[u.ID] = &nu
	for k, x := range s.resets {
		if x.user == u.ID {
			delete(s.resets, k)
		}
	}
	for k, ss := range s.sessions {
		if ss.User == u.ID {
			delete(s.sessions, k)
		}
	}
	err := s.saveUsers()
	if err == nil {
		err = s.saveSessions()
	}
	s.mu.Unlock()
	if err != nil {
		return nil, "", err
	}
	tok, err := s.newSession(u.ID, client, now)
	return &nu, tok, err
}

// Delete – paskyra ištrinama visam laikui (Google Play reikalavimas ir BDAR):
// patvirtinama slaptažodžiu; dingsta vartotojas, visos sesijos ir atkūrimo nuorodos, biblioteka, vieši grojaraščiai
// ir sekimai. Neteisingas slaptažodis – ErrLogin.
func (s *Store) Delete(user, password string) error {
	s.mu.Lock()
	u := s.users[user]
	s.mu.Unlock()
	if u == nil {
		return ErrSession
	}
	salt, _ := hex.DecodeString(u.Salt)
	want, _ := hex.DecodeString(u.Hash)
	if subtle.ConstantTimeCompare(s.hash(password, salt, u.Iter), want) != 1 {
		return ErrLogin
	}
	s.mu.Lock()
	delete(s.users, user)
	if s.byEmail[u.Email] == user {
		delete(s.byEmail, u.Email)
	}
	for k, ss := range s.sessions {
		if ss.User == user {
			delete(s.sessions, k)
		}
	}
	for k, r := range s.resets {
		if r.user == user {
			delete(s.resets, k)
		}
	}
	err := s.saveUsers()
	if err == nil {
		err = s.saveSessions()
	}
	s.mu.Unlock()
	if err != nil {
		return err
	}
	s.libMu.Lock()
	defer s.libMu.Unlock()
	s.indexUser(user, Library{}) // vieši grojaraščiai ir sekimai nuimami
	delete(s.pub.follows, user)
	if s.dir != "" {
		if err := os.Remove(filepath.Join(s.dir, "lib", user+".json")); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
	} else {
		delete(s.mem, user)
	}
	return nil
}

// Count – paskyrų ir sesijų skaičius (/v1/stats).
func (s *Store) Count() map[string]int {
	s.mu.Lock()
	defer s.mu.Unlock()
	return map[string]int{"users": len(s.users), "sessions": len(s.sessions)}
}

func tokenKey(tok string) string {
	h := sha256.Sum256([]byte(tok))
	return hex.EncodeToString(h[:])
}

// Su s.mu.
func (s *Store) saveUsers() error {
	l := make([]*User, 0, len(s.users))
	for _, u := range s.users {
		l = append(l, u)
	}
	return s.write("users.json", l)
}

// Su s.mu; pasibaigusios sesijos išmetamos.
func (s *Store) saveSessions() error {
	now := time.Now()
	for k, ss := range s.sessions {
		if now.Sub(ss.LastSeen) > SessionAge {
			delete(s.sessions, k)
		}
	}
	return s.write("sessions.json", s.sessions)
}

func (s *Store) write(name string, v any) error {
	if s.dir == "" {
		if l, ok := v.(Library); ok {
			if s.mem == nil {
				s.mem = map[string]Library{}
			}
			s.mem[strings.TrimSuffix(filepath.Base(name), ".json")] = l
		}
		return nil
	}
	return jsonfile.WriteJSON(filepath.Join(s.dir, name), v, jsonfile.Private)
}

func randBytes(n int) []byte {
	b := make([]byte, n)
	_, _ = rand.Read(b)
	return b
}
