package accounts

import (
	"encoding/json"
	"testing"
)

func TestNormName(t *testing.T) {
	for in, want := range map[string]string{"  Ed  ": "Ed", "DnB   mėgėjas": "DnB mėgėjas"} {
		if got, err := NormName(in); err != nil || got != want {
			t.Fatalf("%q → %q, %v", in, got, err)
		}
	}
	for _, bad := range []string{"", "a", "ed@example.com", "<b>x</b>", "x\u0007y", "123456789012345678901234567890X"} {
		if _, err := NormName(bad); err != ErrName {
			t.Fatalf("%q turėjo būti atmestas: %v", bad, err)
		}
	}
}

func TestPublicPlaylists(t *testing.T) {
	dir := t.TempDir()
	s, _ := Open(dir)
	a, _, _ := s.Register("a@example.com", "slaptazodis", "web", now)
	b, _, _ := s.Register("b@example.com", "slaptazodis", "web", now)

	lib := Library{Playlists: map[string]Playlist{
		"u1": {T: 1, Name: "Liquid vakarui", Created: 1, Public: true, Stations: []json.RawMessage{st("x1"), st("dnb2")}},
		"u2": {T: 1, Name: "Privatus", Created: 1, Stations: []json.RawMessage{st("x3")}},
		"u3": {T: 1, Name: "Tuščias", Created: 1, Public: true},
	}}
	if _, err := s.Sync(a.ID, lib); err != nil {
		t.Fatal(err)
	}
	l := s.PublicList("", 0)
	if len(l) != 1 || l[0].Name != "Liquid vakarui" || l[0].Author != Anonymous || l[0].Count != 2 {
		t.Fatalf("viešų sąrašas: %+v", l)
	}
	id := l[0].ID
	if id != PublicID(a.ID, "u1") || len(PublicPrefix(a.ID)) != 10 {
		t.Fatalf("id %q", id)
	}
	if _, err := s.SetName(a.ID, "Ed"); err != nil {
		t.Fatal(err)
	}
	if p, _ := s.Public(id, a.ID); p.Author != "Ed" || !p.Mine || len(p.Stations) != 2 {
		t.Fatalf("savas: %+v", p)
	}
	if p, _ := s.Public(id, b.ID); p.Mine {
		t.Fatal("svetimas pažymėtas kaip savas")
	}
	if got := s.PublicList("S DNB2", 0); len(got) != 1 { // paieška ir pagal stotį
		t.Fatalf("paieška pagal stotį: %d", len(got))
	}
	if got := s.PublicList("ed", 0); len(got) != 1 {
		t.Fatalf("paieška pagal autorių: %d", len(got))
	}
	if got := s.PublicList("privatus", 0); len(got) != 0 {
		t.Fatal("privatus rastas")
	}

	// b seka; a seka savo – neskaičiuojama
	if _, err := s.Sync(b.ID, Library{Follows: map[string]Follow{id: {T: 5}}}); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Sync(a.ID, Library{Follows: map[string]Follow{id: {T: 5}}}); err != nil {
		t.Fatal(err)
	}
	if p, _ := s.Public(id, ""); p.Followers != 1 {
		t.Fatalf("sekėjų %d, laukta 1", p.Followers)
	}
	// atidarius iš naujo rodyklė atkuriama iš diskų
	s2, err := Open(dir)
	if err != nil {
		t.Fatal(err)
	}
	if p, err := s2.Public(id, ""); err != nil || p.Followers != 1 || p.Author != "Ed" {
		t.Fatalf("po atidarymo: %+v %v", p, err)
	}
	// a padaro privatų – dingsta; vėl viešas – sekėjas lieka
	pl := lib.Playlists["u1"]
	pl.T, pl.Public = 10, false
	s.Sync(a.ID, Library{Playlists: map[string]Playlist{"u1": pl}})
	if _, err := s.Public(id, ""); err != ErrNoPlaylist {
		t.Fatalf("privatus vis dar matomas: %v", err)
	}
	pl.T, pl.Public = 11, true
	s.Sync(a.ID, Library{Playlists: map[string]Playlist{"u1": pl}})
	if p, _ := s.Public(id, ""); p.Followers != 1 {
		t.Fatalf("vėl paskelbus sekėjų %d", p.Followers)
	}
	// b nebeseka
	s.Sync(b.ID, Library{Follows: map[string]Follow{id: {T: 6, Del: true}}})
	if p, _ := s.Public(id, ""); p.Followers != 0 {
		t.Fatalf("nustojus sekti %d", p.Followers)
	}
	// senas klientas (be follows ir public laukų) nieko nenuima
	got, _ := s.Sync(b.ID, Library{Favorites: map[string]Fav{"x1": {T: 7, Station: st("x1")}}})
	if len(got.Follows) != 1 || !got.Follows[id].Del {
		t.Fatalf("sekimai po seno kliento: %+v", got.Follows)
	}
}
