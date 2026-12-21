package relay

import (
	"bytes"
	"math/rand"
	"testing"
)

func TestStitcher(t *testing.T) {
	src := make([]byte, 400<<10)
	rand.New(rand.NewSource(1)).Read(src)
	var s stitcher
	var out []byte
	feed := func(from, to int, chunk int) {
		s.start()
		for i := from; i < to; i += chunk {
			out = append(out, s.feed(src[i:min(i+chunk, to)])...)
		}
		out = append(out, s.flush()...)
	}
	// kaip užšąlančios jungtys: po 34 KB, kiekviena prasideda ~10 KB anksčiau nei baigėsi ankstesnė
	pos := 0
	for pos+34000 < 300<<10 {
		feed(pos, pos+34000, 3000)
		pos += 24000
	}
	if !bytes.Equal(out, src[:len(out)]) || len(out) < 250<<10 {
		t.Fatalf("susiūta neteisingai: %d B", len(out))
	}
	// tikras trūkis: nauja jungtis po tarpo – rašoma kaip yra
	n := len(out)
	feed(n+50000, n+60000, 4096)
	if !bytes.Equal(out[n:], src[n+50000:n+60000]) {
		t.Fatal("po trūkio turėjo būti rašoma kaip yra")
	}
	// visiškai sena jungtis (viskas jau buvo) – nieko naujo
	g := n + 50000 // istorijos gale – src[g:g+10000]
	n = len(out)
	feed(g+1000, g+9000, 4096)
	if len(out) != n {
		t.Fatalf("pasikartojimas pateko: %d B", len(out)-n)
	}
	// persidengia (4000 B) ir tęsia toliau – tik nauja dalis
	feed(g+6000, g+20000, 5000)
	if !bytes.Equal(out[n:], src[g+10000:g+20000]) {
		t.Fatalf("tęsinys: %d B", len(out)-n)
	}
	// persidengimas trumpesnis už raktą (1000 B)
	n = len(out)
	feed(g+19000, g+30000, 4096)
	if !bytes.Equal(out[n:], src[g+20000:g+30000]) {
		t.Fatalf("trumpas persidengimas: %d B", len(out)-n)
	}
}
