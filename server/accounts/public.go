package accounts

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"unicode"
	"unicode/utf8"

	"radioza/server/jsonfile"
)

// Vieši grojaraščiai.
// Grojaraštis bibliotekoje pažymimas Public; serveris laiko visų viešų rodyklę
// atmintyje (sudaroma paleidus iš lib/*.json, atnaujinama po kiekvieno Sync). Kitų grojaraščius galima sekti
// (Library.Follows) – sekėjų skaičius rodomas. Autorius – rodomas vardas (User.Name), ne el. paštas.

var (
	ErrName       = errors.New("vardas turi būti 2–30 simbolių, be @")
	ErrNoPlaylist = errors.New("grojaraštis nerastas arba nebėra viešas")
)

// Anonymous – autorius, kol rodomas vardas nepasirinktas.
const Anonymous = "RadioZA klausytojas"

// PublicPlaylist – viešas grojaraštis, kaip jį mato kiti.
type PublicPlaylist struct {
	ID        string            `json:"id"`
	Name      string            `json:"name"`
	Author    string            `json:"author"`
	Created   int64             `json:"created"`
	T         int64             `json:"t"` // paskutinis pakeitimas
	Count     int               `json:"count"`
	Followers int               `json:"followers"`
	Stations  []json.RawMessage `json:"stations,omitempty"`
	Mine      bool              `json:"mine,omitempty"`
	owner     string
	text      string // paieškai: pavadinimas, autorius, stotys (mažosiomis)
}

type publicIndex struct {
	lists   map[string]*PublicPlaylist // PublicID →
	follows map[string]map[string]bool // naudotojas → sekami PublicID
}

var plID = regexp.MustCompile(`^[A-Za-z0-9_-]{1,64}$`)

// PublicPrefix – naudotojo viešų grojaraščių id pradžia (nuo id neatsekama, todėl naudotojo id neatskleidžiamas).
func PublicPrefix(user string) string {
	h := sha256.Sum256([]byte("radioza-public:" + user))
	return hex.EncodeToString(h[:5])
}

// PublicID – viešo grojaraščio id: naudotojo prefiksas + bibliotekos id (pastarieji unikalūs tik naudotojo viduje).
func PublicID(user, playlist string) string { return PublicPrefix(user) + "-" + playlist }

// NormName – rodomo vardo tvarkymas: tarpai suspaudžiami, 2–30 simbolių, be valdymo simbolių ir be @ (kad
// netyčia nebūtų parodytas el. paštas).
func NormName(n string) (string, error) {
	n = strings.Join(strings.Fields(n), " ")
	if c := utf8.RuneCountInString(n); c < 2 || c > 30 || strings.ContainsRune(n, '@') {
		return "", ErrName
	}
	for _, r := range n {
		if unicode.IsControl(r) || r == '<' || r == '>' {
			return "", ErrName
		}
	}
	return n, nil
}

// SetName – rodomas vardas; viešų grojaraščių autorius atnaujinamas iškart.
func (s *Store) SetName(user, name string) (string, error) {
	n, err := NormName(name)
	if err != nil {
		return "", err
	}
	s.mu.Lock()
	u := s.users[user]
	if u == nil {
		s.mu.Unlock()
		return "", ErrSession
	}
	u.Name = n
	err = s.saveUsers()
	s.mu.Unlock()
	if err != nil {
		return "", err
	}
	s.libMu.Lock()
	for _, p := range s.pub.lists {
		if p.owner == user {
			p.Author = n
			p.text = searchText(p.Name, n, p.Stations)
		}
	}
	s.libMu.Unlock()
	return n, nil
}

func (s *Store) author(user string) string {
	s.mu.Lock()
	defer s.mu.Unlock()
	if u := s.users[user]; u != nil && u.Name != "" {
		return u.Name
	}
	return Anonymous
}

// buildIndex – paleidus: visų bibliotekų vieši grojaraščiai ir sekimai.
func (s *Store) buildIndex() error {
	files, err := filepath.Glob(filepath.Join(s.dir, "lib", "*.json"))
	if err != nil {
		return err
	}
	s.libMu.Lock()
	defer s.libMu.Unlock()
	for _, f := range files {
		var l Library
		if err := jsonfile.ReadJSON(f, &l); err != nil {
			if errors.Is(err, os.ErrNotExist) {
				continue
			}
			return err
		}
		s.indexUser(strings.TrimSuffix(filepath.Base(f), ".json"), l)
	}
	return nil
}

// indexUser – naudotojo viešų grojaraščių ir sekimų atnaujinimas (kviečiama su libMu).
func (s *Store) indexUser(user string, l Library) {
	if s.pub.lists == nil {
		s.pub.lists, s.pub.follows = map[string]*PublicPlaylist{}, map[string]map[string]bool{}
	}
	prefix := PublicPrefix(user) + "-"
	followers := map[string]int{}
	for id, p := range s.pub.lists {
		if strings.HasPrefix(id, prefix) {
			followers[id] = p.Followers
			delete(s.pub.lists, id)
		}
	}
	author := s.author(user)
	for id, p := range l.Playlists {
		if !p.Public || p.Del || !plID.MatchString(id) {
			continue
		}
		name := p.Name
		if name == "" {
			name = "Grojaraštis"
		}
		pid := prefix + id
		s.pub.lists[pid] = &PublicPlaylist{ID: pid, Name: name, Author: author, Created: p.Created, T: p.T, Count: len(p.Stations),
			Followers: followers[pid], Stations: p.Stations, owner: user, text: searchText(name, author, p.Stations)}
	}
	// sekimai: seni nuimami, nauji pridedami (savo grojaraščio sekimas neskaičiuojamas)
	for id := range s.pub.follows[user] {
		if p := s.pub.lists[id]; p != nil && p.Followers > 0 {
			p.Followers--
		}
	}
	now := map[string]bool{}
	for id, f := range l.Follows {
		if !f.Del && !strings.HasPrefix(id, prefix) {
			now[id] = true
			if p := s.pub.lists[id]; p != nil {
				p.Followers++
			}
		}
	}
	s.pub.follows[user] = now
	// iš naujo paskelbtų grojaraščių sekėjai – pagal visų sekimus
	for id, p := range s.pub.lists {
		if strings.HasPrefix(id, prefix) {
			n := 0
			for u, fs := range s.pub.follows {
				if u != user && fs[id] {
					n++
				}
			}
			p.Followers = n
		}
	}
}

func searchText(name, author string, stations []json.RawMessage) string {
	var b strings.Builder
	b.WriteString(strings.ToLower(name + "\n" + author))
	for _, raw := range stations {
		var st struct {
			Name string `json:"name"`
			Tags string `json:"tags"`
		}
		if json.Unmarshal(raw, &st) == nil {
			b.WriteString("\n" + strings.ToLower(st.Name+" "+st.Tags))
		}
	}
	return b.String()
}

// PublicList – vieši grojaraščiai (be stočių, tik 4 viršeliams): q – paieška pavadinime, autoriuje, stotyse;
// tvarka – daugiausia sekėjų, tada naujausi. Tušti grojaraščiai nerodomi.
func (s *Store) PublicList(q string, limit int) []PublicPlaylist {
	q = strings.ToLower(strings.TrimSpace(q))
	s.libMu.Lock()
	out := make([]PublicPlaylist, 0, len(s.pub.lists))
	for _, p := range s.pub.lists {
		if p.Count == 0 || (q != "" && !strings.Contains(p.text, q)) {
			continue
		}
		c := *p
		if len(c.Stations) > 4 {
			c.Stations = c.Stations[:4]
		}
		out = append(out, c)
	}
	s.libMu.Unlock()
	sort.Slice(out, func(i, j int) bool {
		if out[i].Followers != out[j].Followers {
			return out[i].Followers > out[j].Followers
		}
		return out[i].T > out[j].T
	})
	if limit > 0 && len(out) > limit {
		out = out[:limit]
	}
	return out
}

// Public – vienas viešas grojaraštis su visomis stotimis; user – kas klausia (Mine), gali būti tuščias.
func (s *Store) Public(id, user string) (PublicPlaylist, error) {
	s.libMu.Lock()
	defer s.libMu.Unlock()
	p := s.pub.lists[id]
	if p == nil {
		return PublicPlaylist{}, ErrNoPlaylist
	}
	c := *p
	c.Mine = user != "" && p.owner == user
	return c, nil
}
