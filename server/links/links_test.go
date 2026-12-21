package links

import (
	"path/filepath"
	"testing"
)

func TestSlug(t *testing.T) {
	for in, want := range map[string]string{
		"SomaFM Groove Salad (128k MP3)": "somafm-groove-salad-128k-mp3",
		"RELAX FM Lietuva":               "relax-fm-lietuva",
		"Žinių radijas – Ąžuolas":        "ziniu-radijas-azuolas",
		"Радио Лента":                    "radio-lenta",
		"★★★":                            "stotis",
	} {
		if got := Slug(in); got != want {
			t.Errorf("Slug(%q) = %q, norėta %q", in, got, want)
		}
	}
}

func TestAssignStableAndUnique(t *testing.T) {
	f := filepath.Join(t.TempDir(), "links.json")
	s, _ := Open(f, 0)
	a, _ := s.Assign("id-a", "LT", "Relax FM")
	b, _ := s.Assign("id-b", "LT", "RELAX fm")
	c, _ := s.Assign("id-c", "", "Relax FM")
	again, _ := s.Assign("id-a", "LT", "Kitas pavadinimas")
	if a != "lt/relax-fm" || b != "lt/relax-fm-2" || c != "s/relax-fm" || again != a {
		t.Fatalf("%q %q %q %q", a, b, c, again)
	}
	s2, err := Open(f, 0)
	if err != nil {
		t.Fatal(err)
	}
	if id, ok := s2.Lookup("/LT/relax-fm-2/"); !ok || id != "id-b" {
		t.Fatalf("po įkėlimo: %q %v", id, ok)
	}
}
