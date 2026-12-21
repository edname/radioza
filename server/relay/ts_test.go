package relay

import (
	"bytes"
	"testing"
)

// muxTS – bandomasis MPEG-TS: PAT, PMT (garsas PID 0x101, [video] – dar H.264 PID 0x100), garsas PES'ais po [perPES]
// baitų, kiekvienas PES – per kelis paketus su adaptation užpildu (kaip tikri koduotuvai).
func muxTS(es []byte, perPES int, video bool) []byte {
	var out []byte
	cc := map[int]byte{}
	pkt := func(pid int, pusi bool, payload []byte) []byte {
		p := make([]byte, tsPacket)
		p[0] = 0x47
		p[1] = byte(pid >> 8 & 0x1f)
		if pusi {
			p[1] |= 0x40
		}
		p[2] = byte(pid)
		room := tsPacket - 4
		if len(payload) >= room {
			p[3] = 0x10 | cc[pid]&0x0f
			copy(p[4:], payload[:room])
		} else { // adaptation užpildas
			p[3] = 0x30 | cc[pid]&0x0f
			af := room - len(payload) - 1
			p[4] = byte(af)
			if af > 0 {
				p[5] = 0
				for i := 6; i < 5+af; i++ {
					p[i] = 0xff
				}
			}
			copy(p[5+af:], payload)
		}
		cc[pid]++
		return p
	}
	psi := func(table byte, body []byte) []byte {
		n := len(body) + 5 + 4 // 5 – ext antraštė, 4 – CRC (netikrinamas)
		s := []byte{0, table, 0xb0 | byte(n>>8), byte(n), 0, 1, 0xc1, 0, 0}
		s = append(s, body...)
		return append(s, 0, 0, 0, 0)
	}
	out = append(out, pkt(0, true, psi(0x00, []byte{0, 1, 0xe1, 0x00}))...) // programa 1 → PMT PID 0x100
	streams := []byte{0x0f, 0xe1, 0x01, 0xf0, 0x00}                         // AAC ADTS PID 0x101
	if video {
		streams = append([]byte{0x1b, 0xe1, 0x02, 0xf0, 0x00}, streams...)
	}
	out = append(out, pkt(0x100, true, psi(0x02, append([]byte{0xe1, 0x01, 0xf0, 0x00}, streams...)))...)
	for len(es) > 0 {
		n := min(perPES, len(es))
		pes := append([]byte{0, 0, 1, 0xc0, 0, 0, 0x80, 0x80, 5, 0x21, 0, 1, 0, 1}, es[:n]...)
		es = es[n:]
		for first := true; len(pes) > 0; first = false {
			m := min(len(pes), tsPacket-4)
			out = append(out, pkt(0x101, first, pes[:m])...)
			pes = pes[m:]
		}
	}
	return out
}

func TestTSDemux(t *testing.T) {
	es := append(adtsSeg(7), adtsSeg(8)...)
	ts := muxTS(es, 1000, false)
	if !isTS(ts) {
		t.Fatal("isTS")
	}
	d := newTSDemux()
	// paduodama dalimis, ne per paketų ribas – kaip iš tinklo
	var got []byte
	for i := 0; i < len(ts); i += 1000 {
		got = append(got, d.feed(ts[i:min(i+1000, len(ts))])...)
	}
	if err := d.ready(); err != nil || d.kind != "audio/aac" {
		t.Fatalf("%v %q", err, d.kind)
	}
	if !bytes.Equal(got, es) {
		t.Fatalf("išimta %d B, tikėtasi %d B (turinys skiriasi)", len(got), len(es))
	}
	// kitas segmentas tęsia tą pačią būseną
	more := d.feed(muxTS(adtsSeg(9), 371, false))
	if !bytes.Equal(more, adtsSeg(9)) {
		t.Fatal("antras segmentas")
	}
	if segmentKind(got) != "audio/aac" {
		t.Fatal("segmentKind")
	}
}

func TestTSVideoUnsupported(t *testing.T) {
	d := newTSDemux()
	d.feed(muxTS(adtsSeg(1), 1000, true))
	if d.ready() != errTSVideo {
		t.Fatal("TS su vaizdu turi būti nepalaikomas")
	}
	d = newTSDemux()
	d.feed(bytes.Repeat(append([]byte{0x47}, make([]byte, tsPacket-1)...), 4))
	if d.ready() != errTSNoAudio {
		t.Fatal("be PAT/PMT – nėra garso")
	}
}
