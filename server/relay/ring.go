package relay

import (
	"errors"
	"sync"
)

// ErrOverrun – skaitytojas atsiliko daugiau nei telpa buferyje (tie baitai jau perrašyti).
var ErrOverrun = errors.New("skaitytojas atsiliko nuo buferio")

// Ring – žiedinis baitų buferis: vienas rašytojas (stoties srautas), daug skaitytojų (klausytojai).
// Pozicijos – absoliutūs baitų numeriai nuo stoties prisijungimo pradžios, todėl skaitytojas pats žino, kur yra.
type Ring struct {
	mu     sync.Mutex
	buf    []byte
	head   int64         // kiek baitų iš viso įrašyta
	notify chan struct{} // uždaromas po kiekvieno įrašymo – laukiantys skaitytojai pabunda
}

func NewRing(size int) *Ring {
	return &Ring{buf: make([]byte, size), notify: make(chan struct{})}
}

func (r *Ring) Write(p []byte) {
	r.mu.Lock()
	size := int64(len(r.buf))
	if int64(len(p)) > size { // telpa tik paskutinė dalis
		r.head += int64(len(p)) - size
		p = p[int64(len(p))-size:]
	}
	for len(p) > 0 {
		off := int(r.head % size)
		n := copy(r.buf[off:], p)
		p = p[n:]
		r.head += int64(n)
	}
	close(r.notify)
	r.notify = make(chan struct{})
	r.mu.Unlock()
}

// Bounds – seniausia dar turima ir naujausia (išskirtinai) pozicijos.
func (r *Ring) Bounds() (tail, head int64) {
	r.mu.Lock()
	defer r.mu.Unlock()
	return r.tail(), r.head
}

func (r *Ring) tail() int64 { return max(0, r.head-int64(len(r.buf))) }

// Read nukopijuoja duomenis nuo [pos] į [p]. Jei naujų duomenų dar nėra – n == 0 ir [wait] pranešs apie kitą įrašymą.
func (r *Ring) Read(pos int64, p []byte) (n int, next int64, wait <-chan struct{}, err error) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if pos < r.tail() {
		return 0, pos, nil, ErrOverrun
	}
	if pos >= r.head {
		return 0, pos, r.notify, nil
	}
	size := int64(len(r.buf))
	avail := min(int64(len(p)), r.head-pos)
	for n < int(avail) {
		off := (pos + int64(n)) % size
		end := min(size, off+avail-int64(n))
		n += copy(p[n:], r.buf[off:end])
	}
	return n, pos + int64(n), nil, nil
}

// Slice – kopija intervale [from, to) (kadro pradžios paieškai). Nepasiekiama dalis apkerpama.
func (r *Ring) Slice(from, to int64) (start int64, b []byte) {
	r.mu.Lock()
	defer r.mu.Unlock()
	from = max(from, r.tail())
	to = min(to, r.head)
	if to <= from {
		return from, nil
	}
	b = make([]byte, to-from)
	size := int64(len(r.buf))
	for n := int64(0); n < to-from; {
		off := (from + n) % size
		end := min(size, off+(to-from-n))
		n += int64(copy(b[n:], r.buf[off:end]))
	}
	return from, b
}
