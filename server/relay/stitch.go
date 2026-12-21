package relay

import "bytes"

// stitcher – „siuvimas“ persijungiant: nauja stoties jungtis (Icecast burst) prasideda garsu, kurį jau turime.
// Pirmus keyLen naujos jungties baitų randame paskutinių [histMax] baitų istorijoje ir praleidžiame persidengimą –
// klausytojas negirdi kartojimo. Nerasta (tikras trūkis ar kita stotis) – baitai rašomi kaip yra.
// Ypač svarbu „užšąlančioms“ stotims (Hub.hop): kas ~1,5 s nauja jungtis atsiunčia ~34 KB, persidengiančių ~10 KB.
type stitcher struct {
	hist    []byte
	pending []byte
	aligned bool
	skip    int
	gap     bool // paskutinė jungtis nesusiūta (pradžia nerasta istorijoje)
}

const (
	keyLen  = 2048
	histMax = 128 << 10
)

// start – prasideda nauja jungtis.
func (s *stitcher) start() {
	s.pending, s.aligned, s.skip, s.gap = s.pending[:0], len(s.hist) == 0, 0, false
}

// feed – naujos jungties baitai; grąžina tuos, kurių dar nebuvo (gali būti nil – laukiama rakto).
func (s *stitcher) feed(b []byte) []byte {
	var out []byte
	if !s.aligned {
		s.pending = append(s.pending, b...)
		if len(s.pending) < keyLen {
			return nil
		}
		b = s.align()
	}
	if s.skip > 0 {
		n := min(s.skip, len(b))
		b, s.skip = b[n:], s.skip-n
	}
	out = b
	s.remember(out)
	return out
}

// flush – jungtis baigėsi nesukaupus rakto: likutis rašomas, jei jo pradžios nėra istorijoje.
func (s *stitcher) flush() []byte {
	if s.aligned || len(s.pending) == 0 {
		return nil
	}
	p := s.pending
	s.pending = s.pending[:0]
	s.aligned = true
	if len(p) >= 1024 && bytes.Contains(s.hist, p[:1024]) {
		return nil // per trumpa, greičiausiai jau turėtas garsas
	}
	out := append([]byte(nil), p...)
	s.remember(out)
	return out
}

func (s *stitcher) align() []byte {
	p := s.pending
	s.aligned = true
	s.pending = s.pending[:0]
	i := bytes.LastIndex(s.hist, p[:keyLen])
	if i < 0 {
		// persidengimas trumpesnis už raktą: istorijos galas = naujos jungties pradžia?
		for k := keyLen - 1; k >= 512; k-- {
			if bytes.HasSuffix(s.hist, p[:k]) {
				return append([]byte(nil), p[k:]...)
			}
		}
		s.gap = true
		return append([]byte(nil), p...)
	}
	overlap := len(s.hist) - i
	if overlap >= len(p) {
		s.skip = overlap - len(p)
		return nil
	}
	return append([]byte(nil), p[overlap:]...)
}

func (s *stitcher) remember(b []byte) {
	if len(b) == 0 {
		return
	}
	s.hist = append(s.hist, b...)
	if len(s.hist) > histMax {
		s.hist = append(s.hist[:0], s.hist[len(s.hist)-histMax/2:]...)
	}
}
