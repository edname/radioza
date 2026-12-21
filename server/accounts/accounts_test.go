package accounts

import (
	"encoding/json"
	"testing"
	"time"
)

var now = time.Date(2026, 12, 4, 12, 0, 0, 0, time.UTC)

func st(uuid string) json.RawMessage {
	return json.RawMessage(`{"stationuuid":"` + uuid + `","name":"S ` + uuid + `"}`)
}

func TestRegisterLoginSessions(t *testing.T) {
	dir := t.TempDir()
	s, _ := Open(dir)
	if _, _, err := s.Register("blogas", "12345678", "web", now); err != ErrEmail {
		t.Fatalf("blogas el. paštas: %v", err)
	}
	if _, _, err := s.Register("a@b.lt", "1234567", "web", now); err != ErrPassword {
		t.Fatalf("7 simboliai: %v", err)
	}
	u, tok, err := s.Register(" Ed@Example.COM ", "paprastas", "web", now) // 8 simboliai, be specialių – tinka
	if err != nil || u.Email != "ed@example.com" || len(tok) != 64 {
		t.Fatalf("registracija: %v %+v", err, u)
	}
	if _, _, err := s.Register("ed@example.com", "kitas123", "web", now); err != ErrTaken {
		t.Fatalf("pakartotinė: %v", err)
	}
	if _, _, err := s.Login("ed@example.com", "neteisingas", "app", now); err != ErrLogin {
		t.Fatalf("blogas slaptažodis: %v", err)
	}
	if _, _, err := s.Login("nera@example.com", "paprastas", "app", now); err != ErrLogin {
		t.Fatalf("nėra paskyros: %v", err)
	}
	_, tok2, err := s.Login("ED@example.com", "paprastas", "app", now)
	if err != nil {
		t.Fatal(err)
	}
	if s.User(tok, now) == nil || s.User(tok2, now).ID != u.ID {
		t.Fatal("abi sesijos turi veikti")
	}
	s.Logout(tok)
	if s.User(tok, now) != nil || s.User(tok2, now) == nil {
		t.Fatal("atsijungus nutraukiama tik ta sesija")
	}
	if s.User(tok2, now.Add(SessionAge+time.Hour)) != nil {
		t.Fatal("pasibaigusi sesija")
	}
	// Iš disko.
	s2, err := Open(dir)
	if err != nil || s2.User(tok2, now) == nil {
		t.Fatalf("po paleidimo iš naujo: %v", err)
	}
	if _, _, err := s2.Login("ed@example.com", "paprastas", "web", now); err != nil {
		t.Fatal(err)
	}
}

func TestMergeFirstLoginAndDeletes(t *testing.T) {
	s, _ := Open("")
	// Web (be paskyros) turėjo A ir B; telefonas – B ir C bei grojaraštį.
	web := Library{Favorites: map[string]Fav{"A": {T: 10, Station: st("A")}, "B": {T: 11, Station: st("B")}}}
	phone := Library{
		Favorites: map[string]Fav{"B": {T: 5, Station: st("B")}, "C": {T: 6, Station: st("C")}},
		Playlists: map[string]Playlist{"p1": {T: 7, Name: "Drum and bass", Stations: []json.RawMessage{st("C")}}},
		Recent:    map[string]Recent{"C": {T: 8, Station: st("C")}},
	}
	if _, err := s.Sync("u", web); err != nil {
		t.Fatal(err)
	}
	out, err := s.Sync("u", phone)
	if err != nil {
		t.Fatal(err)
	}
	if len(out.Favorites) != 3 || out.Playlists["p1"].Name != "Drum and bass" || len(out.Recent) != 1 {
		t.Fatalf("viskas turi susijungti: %+v", out)
	}
	// Telefone A ištrinta vėliau – web ją turi seną → ištrinta lieka.
	out, _ = s.Sync("u", Library{Favorites: map[string]Fav{"A": {T: 20, Del: true}}})
	out, _ = s.Sync("u", web)
	if !out.Favorites["A"].Del {
		t.Fatal("senas įrašas neturi sugrąžinti ištrintos")
	}
	// Vėl pridėta dar vėliau – grįžta.
	out, _ = s.Sync("u", Library{Favorites: map[string]Fav{"A": {T: 30, Station: st("A")}}})
	if out.Favorites["A"].Del {
		t.Fatal("naujesnis pridėjimas turi laimėti")
	}
}

func TestRecentCapAndValidate(t *testing.T) {
	in := Library{Recent: map[string]Recent{}}
	for i := 0; i < 80; i++ {
		id := string(rune('a'+i%26)) + string(rune('a'+i/26))
		in.Recent[id] = Recent{T: int64(i), Station: st(id)}
	}
	out := Merge(Library{}, in)
	if len(out.Recent) != 50 {
		t.Fatalf("neseniai klausytų – 50: %d", len(out.Recent))
	}
	if _, ok := out.Recent["ac"]; !ok { // i=79 – naujausias
		t.Fatal("turi likti naujausi")
	}
	bad := Library{Favorites: map[string]Fav{"x": {T: 1, Station: json.RawMessage(`"tekstas"`)}}}
	if bad.Validate() == nil {
		t.Fatal("blogas stoties įrašas turi būti atmestas")
	}
	if (Library{Favorites: map[string]Fav{"x": {T: 1, Del: true}}}).Validate() != nil {
		t.Fatal("ištrynimas be stoties – tinka")
	}
}

func TestPasswordReset(t *testing.T) {
	dir := t.TempDir()
	s, _ := Open(dir)
	_, old, _ := s.Register("ed@example.com", "senas-slapt", "web", now)
	if u, tok, err := s.RequestReset("nera@example.com", now); u != nil || tok != "" || err != nil {
		t.Fatalf("nežinomas – tylus nil: %v %q %v", u, tok, err)
	}
	u, tok, err := s.RequestReset("ED@example.com", now)
	if err != nil || u == nil || len(tok) != 64 {
		t.Fatalf("prašymas: %v %v", u, err)
	}
	if u2, _, _ := s.RequestReset("ed@example.com", now.Add(time.Minute)); u2 != nil {
		t.Fatal("per dažnai – turi būti praleista")
	}
	_, tok2, _ := s.RequestReset("ed@example.com", now.Add(3*time.Minute)) // po 2 min – vėl galima
	if len(tok2) != 64 {
		t.Fatal("antras prašymas po 3 min")
	}
	if _, _, err := s.ResetPassword(tok, "trumpas", "web", now); err != ErrPassword {
		t.Fatalf("trumpas: %v", err)
	}
	if _, _, err := s.ResetPassword(tok, "naujas-slapt", "app", now.Add(2*time.Hour)); err != ErrReset {
		t.Fatalf("pasibaigęs: %v", err)
	}
	_, sess, err := s.ResetPassword(tok, "naujas-slapt", "app", now.Add(10*time.Minute))
	if err != nil || s.User(sess, now.Add(10*time.Minute)) == nil {
		t.Fatalf("keitimas: %v", err)
	}
	if s.User(old, now.Add(10*time.Minute)) != nil {
		t.Fatal("senos sesijos turi būti panaikintos")
	}
	if _, _, err := s.ResetPassword(tok2, "dar-kitas1", "app", now.Add(10*time.Minute)); err != ErrReset {
		t.Fatalf("kitos nuorodos panaikintos: %v", err)
	}
	s2, _ := Open(dir) // išliko diske
	if _, _, err := s2.Login("ed@example.com", "naujas-slapt", "web", now); err != nil {
		t.Fatalf("naujas slaptažodis: %v", err)
	}
	if _, _, err := s2.Login("ed@example.com", "senas-slapt", "web", now); err != ErrLogin {
		t.Fatalf("senas slaptažodis: %v", err)
	}
}
