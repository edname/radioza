// Package jsonfile – mažų JSON failų skaitymas ir atomiškas įrašymas (laikinas failas + pervadinimas), kad nutrūkus
// įrašymui liktų senas sveikas failas.
package jsonfile

import (
	"encoding/json"
	"os"
	"path/filepath"
)

// Prieigos teisės: Shared – statistika ir rodyklės, Private – paskyros (tik serverio naudotojui).
const (
	Shared  os.FileMode = 0o640
	Private os.FileMode = 0o600
)

// Write – įrašo failą; aplankas sukuriamas, jei jo nėra.
func Write(path string, b []byte, perm os.FileMode) error {
	dir := os.FileMode(0o750)
	if perm == Private {
		dir = 0o700
	}
	if err := os.MkdirAll(filepath.Dir(path), dir); err != nil {
		return err
	}
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, b, perm); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

func WriteJSON(path string, v any, perm os.FileMode) error {
	b, err := json.Marshal(v)
	if err != nil {
		return err
	}
	return Write(path, b, perm)
}

func ReadJSON(path string, v any) error {
	b, err := os.ReadFile(path)
	if err != nil {
		return err
	}
	return json.Unmarshal(b, v)
}

// Batch – failai, paruošti laikant užraktą ir įrašomi jį atleidus (diskas neturi stabdyti užklausų).
type Batch []struct {
	path string
	data []byte
}

// Add – v paverčiamas JSON iškart, todėl vėliau gali keistis.
func (b *Batch) Add(path string, v any) {
	if data, err := json.Marshal(v); err == nil {
		*b = append(*b, struct {
			path string
			data []byte
		}{path, data})
	}
}

// Write – įrašo visus; nepavykusius praneša failed.
func (b Batch) Write(perm os.FileMode, failed func(path string, err error)) {
	for _, f := range b {
		if err := Write(f.path, f.data, perm); err != nil {
			failed(f.path, err)
		}
	}
}
