package accounts

import (
	"bytes"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"sort"

	"radioza/server/jsonfile"
)

// Library – vartotojo biblioteka. Kiekvienas įrašas turi pakeitimo laiką T (ms nuo 1970); sujungiant laimi naujesnis,
// todėl ištrynimas (Del) taip pat yra įrašas – kitaip kitas įrenginys jį „sugrąžintų“. Prisijungus pirmą kartą
// įrenginio biblioteka sujungiama su paskyros – niekas nedingsta.
type Library struct {
	Favorites map[string]Fav      `json:"favorites"` // stoties uuid →
	Playlists map[string]Playlist `json:"playlists"` // grojaraščio id →
	Recent    map[string]Recent   `json:"recent"`    // stoties uuid →
	Follows   map[string]Follow   `json:"follows"`   // sekamo viešo grojaraščio id (PublicID) →
}

// Follow – sekamas kito žmogaus viešas grojaraštis (Del – nebesekamas).
type Follow struct {
	T   int64 `json:"t"`
	Del bool  `json:"del,omitempty"`
}

type Fav struct {
	T       int64           `json:"t"`
	Del     bool            `json:"del,omitempty"`
	Station json.RawMessage `json:"station,omitempty"`
}

type Playlist struct {
	T        int64             `json:"t"`
	Del      bool              `json:"del,omitempty"`
	Name     string            `json:"name,omitempty"`
	Created  int64             `json:"created,omitempty"`
	Stations []json.RawMessage `json:"stations,omitempty"`
	Public   bool              `json:"public,omitempty"` // matomas visiems (public.go); numatyta – privatus
}

type Recent struct {
	T       int64           `json:"t"`
	Station json.RawMessage `json:"station"`
}

const (
	maxFavorites = 3000
	maxPlaylists = 300
	maxPerList   = 2000
	maxRecent    = 50
	maxFollows   = 1000
	maxStation   = 8 << 10
)

var ErrTooBig = errors.New("biblioteka per didelė")

// Merge – a ir b sujungimas (naujesnis įrašas laimi; lygūs – b). Neseniai klausytų lieka 50 naujausių.
func Merge(a, b Library) Library {
	out := Library{Favorites: map[string]Fav{}, Playlists: map[string]Playlist{}, Recent: map[string]Recent{}, Follows: map[string]Follow{}}
	for k, v := range a.Favorites {
		out.Favorites[k] = v
	}
	for k, v := range b.Favorites {
		if o, ok := out.Favorites[k]; !ok || v.T >= o.T {
			out.Favorites[k] = v
		}
	}
	for k, v := range a.Playlists {
		out.Playlists[k] = v
	}
	for k, v := range b.Playlists {
		if o, ok := out.Playlists[k]; !ok || v.T >= o.T {
			out.Playlists[k] = v
		}
	}
	for k, v := range a.Follows {
		out.Follows[k] = v
	}
	for k, v := range b.Follows {
		if o, ok := out.Follows[k]; !ok || v.T >= o.T {
			out.Follows[k] = v
		}
	}
	for k, v := range a.Recent {
		out.Recent[k] = v
	}
	for k, v := range b.Recent {
		if o, ok := out.Recent[k]; !ok || v.T >= o.T {
			out.Recent[k] = v
		}
	}
	if len(out.Recent) > maxRecent {
		type kv struct {
			k string
			t int64
		}
		l := make([]kv, 0, len(out.Recent))
		for k, v := range out.Recent {
			l = append(l, kv{k, v.T})
		}
		sort.Slice(l, func(i, j int) bool { return l[i].t > l[j].t })
		for _, x := range l[maxRecent:] {
			delete(out.Recent, x.k)
		}
	}
	return out
}

// Validate – dydžio ribos ir stoties įrašo forma (JSON objektas su „stationuuid“).
func (l Library) Validate() error {
	if len(l.Favorites) > maxFavorites || len(l.Playlists) > maxPlaylists || len(l.Recent) > maxRecent*4 || len(l.Follows) > maxFollows {
		return ErrTooBig
	}
	for k := range l.Follows {
		if len(k) > 96 {
			return errors.New("blogas sekamo grojaraščio id")
		}
	}
	for _, f := range l.Favorites {
		if !f.Del && !station(f.Station) {
			return errors.New("blogas mėgstamos stoties įrašas")
		}
	}
	for _, p := range l.Playlists {
		if len(p.Stations) > maxPerList || len(p.Name) > 200 {
			return ErrTooBig
		}
		for _, s := range p.Stations {
			if !station(s) {
				return errors.New("blogas grojaraščio stoties įrašas")
			}
		}
	}
	for _, r := range l.Recent {
		if !station(r.Station) {
			return errors.New("blogas klausytos stoties įrašas")
		}
	}
	return nil
}

func station(raw json.RawMessage) bool {
	if len(raw) == 0 || len(raw) > maxStation || !bytes.HasPrefix(bytes.TrimSpace(raw), []byte("{")) {
		return false
	}
	var s struct {
		UUID string `json:"stationuuid"`
	}
	return json.Unmarshal(raw, &s) == nil && s.UUID != "" && len(s.UUID) <= 64
}

// Sync – įrenginio biblioteka sujungiama su paskyros, įrašoma, grąžinamas rezultatas (įrenginys jį perima).
func (s *Store) Sync(user string, in Library) (Library, error) {
	if err := in.Validate(); err != nil {
		return Library{}, err
	}
	s.libMu.Lock()
	defer s.libMu.Unlock()
	cur, err := s.load(user)
	if err != nil {
		return Library{}, err
	}
	out := Merge(cur, in)
	if err := s.write(filepath.Join("lib", user+".json"), out); err != nil {
		return Library{}, err
	}
	s.indexUser(user, out)
	return out, nil
}

// Get – paskyros biblioteka.
func (s *Store) Get(user string) (Library, error) {
	s.libMu.Lock()
	defer s.libMu.Unlock()
	return s.load(user)
}

func (s *Store) load(user string) (Library, error) {
	var l Library
	if s.dir != "" {
		if err := jsonfile.ReadJSON(filepath.Join(s.dir, "lib", user+".json"), &l); err != nil && !errors.Is(err, os.ErrNotExist) {
			return Library{}, err
		}
	} else if s.mem != nil {
		l = s.mem[user]
	}
	return Merge(l, Library{}), nil
}
