package relay

import (
	"io"
	"strings"
	"unicode/utf8"
)

// icyReader išima Shoutcast / Icecast metaduomenis (kas [metaint] garso baitų) ir grąžina tik garsą.
// Pasikeitus „StreamTitle“ kviečiamas onTitle – tai „kas groja“.
type icyReader struct {
	r       io.Reader
	metaint int
	left    int
	onTitle func(string)
	meta    []byte
}

func newIcyReader(r io.Reader, metaint int, onTitle func(string)) io.Reader {
	if metaint <= 0 {
		return r
	}
	return &icyReader{r: r, metaint: metaint, left: metaint, onTitle: onTitle}
}

func (x *icyReader) Read(p []byte) (int, error) {
	if x.left == 0 {
		var l [1]byte
		if _, err := io.ReadFull(x.r, l[:]); err != nil {
			return 0, err
		}
		if n := int(l[0]) * 16; n > 0 {
			if cap(x.meta) < n {
				x.meta = make([]byte, n)
			}
			m := x.meta[:n]
			if _, err := io.ReadFull(x.r, m); err != nil {
				return 0, err
			}
			if t, ok := StreamTitle(m); ok && x.onTitle != nil {
				x.onTitle(t)
			}
		}
		x.left = x.metaint
	}
	if len(p) > x.left {
		p = p[:x.left]
	}
	n, err := x.r.Read(p)
	x.left -= n
	return n, err
}

// StreamTitle iš „StreamTitle='Atlikėjas - Daina';StreamUrl=”;“. Ne UTF-8 laikomas Latin-1.
func StreamTitle(meta []byte) (string, bool) {
	s := strings.TrimRight(string(meta), "\x00")
	i := strings.Index(s, "StreamTitle='")
	if i < 0 {
		return "", false
	}
	s = s[i+len("StreamTitle='"):]
	if j := strings.Index(s, "';"); j >= 0 {
		s = s[:j]
	} else {
		s = strings.TrimSuffix(s, "'")
	}
	if !utf8.ValidString(s) {
		r := make([]rune, 0, len(s))
		for _, c := range []byte(s) {
			r = append(r, rune(c))
		}
		s = string(r)
	}
	return strings.TrimSpace(s), true
}
