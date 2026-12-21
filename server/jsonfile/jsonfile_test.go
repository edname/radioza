package jsonfile

import (
	"os"
	"path/filepath"
	"testing"
)

func TestWriteAndRead(t *testing.T) {
	path := filepath.Join(t.TempDir(), "a", "b.json")
	for _, want := range []int{1, 2} { // antras kartas – perrašymas
		if err := WriteJSON(path, map[string]int{"n": want}, Private); err != nil {
			t.Fatal(err)
		}
		var got map[string]int
		if err := ReadJSON(path, &got); err != nil || got["n"] != want {
			t.Fatal(got, err)
		}
	}
	st, _ := os.Stat(path)
	dir, _ := os.Stat(filepath.Dir(path))
	if st.Mode().Perm() != 0o600 || dir.Mode().Perm() != 0o700 {
		t.Fatal(st.Mode(), dir.Mode())
	}
	if _, err := os.Stat(path + ".tmp"); !os.IsNotExist(err) {
		t.Fatal("laikinas failas liko")
	}
	if err := ReadJSON(path+"x", &struct{}{}); !os.IsNotExist(err) {
		t.Fatal(err)
	}
}
