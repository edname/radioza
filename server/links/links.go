// Package links – trumpos, pastovios stočių nuorodos: radioza.lt/<šalis>/<pavadinimas> (pvz. /lt/relax-fm-lietuva).
//
// Trumpos, skaitomos nuorodos vietoj uuid.
// Nuoroda priskiriama pirmą kartą jos paprašius ir nebesikeičia (stoties pavadinimui pasikeitus – irgi): tos pačios
// šalies vienodam pavadinimui antra stotis gauna „-2“, trečia „-3“… Stotys be šalies – /s/<pavadinimas>.
package links

import (
	"encoding/json"
	"errors"
	"os"
	"regexp"
	"strconv"
	"strings"
	"sync"

	"radioza/server/jsonfile"
)

var ErrFull = errors.New("nuorodų registras pilnas")

// Store – uuid ↔ kelias („lt/relax-fm-lietuva“, be pradinio „/“); saugi naudoti iš kelių gijų.
type Store struct {
	file   string
	max    int
	mu     sync.Mutex
	byID   map[string]string
	byPath map[string]string
}

var ccRe = regexp.MustCompile(`^[a-z]{2}$`)

// Open – registras iš failo (nėra – tuščias). file "" – tik atmintyje.
func Open(file string, max int) (*Store, error) {
	s := &Store{file: file, max: max, byID: map[string]string{}, byPath: map[string]string{}}
	if file == "" {
		return s, nil
	}
	b, err := os.ReadFile(file)
	if os.IsNotExist(err) {
		return s, nil
	}
	if err != nil {
		return nil, err
	}
	if err := json.Unmarshal(b, &s.byID); err != nil {
		return nil, err
	}
	for id, p := range s.byID {
		s.byPath[p] = id
	}
	return s, nil
}

// Get – jau priskirtas stoties kelias.
func (s *Store) Get(id string) (string, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	p, ok := s.byID[id]
	return p, ok
}

// Lookup – stotis pagal kelią („lt/relax-fm-lietuva“).
func (s *Store) Lookup(path string) (string, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	id, ok := s.byPath[strings.ToLower(strings.Trim(path, "/"))]
	return id, ok
}

// Assign – stoties kelias; jei dar nėra – sukuriamas ir įrašomas į diską.
func (s *Store) Assign(id, country, name string) (string, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if p, ok := s.byID[id]; ok {
		return p, nil
	}
	p, err := s.assignLocked(id, country, name)
	if err != nil {
		return "", err
	}
	if err := s.save(); err != nil {
		delete(s.byID, id)
		delete(s.byPath, p)
		return "", err
	}
	return p, nil
}

// New – stotis be kelio [AssignAll].
type New struct{ ID, Country, Name string }

// AssignAll – keliai daugeliui stočių iš karto (diskas – vieną kartą); jau turinčios – nekeičiamos.
func (s *Store) AssignAll(l []New) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	n := 0
	for _, x := range l {
		if _, ok := s.byID[x.ID]; ok {
			continue
		}
		if _, err := s.assignLocked(x.ID, x.Country, x.Name); err != nil {
			return err
		}
		n++
	}
	if n == 0 {
		return nil
	}
	return s.save()
}

func (s *Store) assignLocked(id, country, name string) (string, error) {
	if s.max > 0 && len(s.byID) >= s.max {
		return "", ErrFull
	}
	cc := strings.ToLower(country)
	if !ccRe.MatchString(cc) {
		cc = "s"
	}
	base := cc + "/" + Slug(name)
	p := base
	for n := 2; ; n++ {
		if _, taken := s.byPath[p]; !taken {
			break
		}
		p = base + "-" + strconv.Itoa(n)
	}
	s.byID[id], s.byPath[p] = p, id
	return p, nil
}

func (s *Store) Count() int {
	s.mu.Lock()
	defer s.mu.Unlock()
	return len(s.byID)
}

func (s *Store) save() error {
	if s.file == "" {
		return nil
	}
	return jsonfile.WriteJSON(s.file, s.byID, jsonfile.Shared)
}

var slugMap = map[rune]string{
	'а': "a", 'б': "b", 'в': "v", 'г': "g", 'д': "d", 'е': "e", 'ё': "e", 'ж': "zh", 'з': "z", 'и': "i", 'й': "i",
	'к': "k", 'л': "l", 'м': "m", 'н': "n", 'о': "o", 'п': "p", 'р': "r", 'с': "s", 'т': "t", 'у': "u", 'ф': "f",
	'х': "h", 'ц': "c", 'ч': "ch", 'ш': "sh", 'щ': "sch", 'ъ': "", 'ы': "y", 'ь': "", 'э': "e", 'ю': "ju", 'я': "ja",
	'і': "i", 'ї': "i", 'є': "e", 'ґ': "g", 'ł': "l", 'ø': "o", 'æ': "ae", 'œ': "oe", 'ß': "ss", 'đ': "d", 'þ': "th",
	'ą': "a", 'č': "c", 'ę': "e", 'ė': "e", 'į': "i", 'š': "s", 'ų': "u", 'ū': "u", 'ž': "z",
	'á': "a", 'à': "a", 'â': "a", 'ä': "a", 'ã': "a", 'å': "a", 'ç': "c", 'é': "e", 'è': "e", 'ê': "e", 'ë': "e",
	'í': "i", 'ì': "i", 'î': "i", 'ï': "i", 'ñ': "n", 'ó': "o", 'ò': "o", 'ô': "o", 'ö': "o", 'õ': "o", 'ú': "u",
	'ù': "u", 'û': "u", 'ü': "u", 'ý': "y", 'ÿ': "y", 'ś': "s", 'ź': "z", 'ż': "z", 'ć': "c", 'ń': "n", 'ő': "o",
	'ű': "u", 'ř': "r", 'ě': "e", 'ů': "u", 'ď': "d", 'ť': "t", 'ň': "n", 'ğ': "g", 'ş': "s", 'ı': "i", 'ā': "a",
	'ē': "e", 'ī': "i", 'ģ': "g", 'ķ': "k", 'ļ': "l", 'ņ': "n",
}

// Slug – stoties pavadinimas adresui („SomaFM Groove Salad (128k MP3)“ → „somafm-groove-salad-128k-mp3“).
// Tik standartinė biblioteka, todėl diakritikai – lentele (web ir Android naudoja Unicode NFKD; skirtumai nesvarbūs).
func Slug(name string) string {
	var b strings.Builder
	dash := false
	for _, r := range strings.ToLower(name) {
		if t, ok := slugMap[r]; ok {
			if t != "" {
				b.WriteString(t)
				dash = false
			}
			continue
		}
		if (r >= 'a' && r <= 'z') || (r >= '0' && r <= '9') {
			b.WriteRune(r)
			dash = false
		} else if !dash && b.Len() > 0 {
			b.WriteByte('-')
			dash = true
		}
	}
	s := b.String()
	if len(s) > 50 {
		s = s[:50]
	}
	s = strings.Trim(s, "-")
	if s == "" {
		return "stotis"
	}
	return s
}
