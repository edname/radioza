package relay

import "strings"

// MP3 (MPEG-1/2/2.5 Layer III) ir AAC ADTS kadrų antraštės – kad klausytojui siunčiamas buferis prasidėtų
// kadro pradžioje (grotuvas iškart groja, be „šnypštimo“). Ta pati logika kaip Android `AudioFrames.kt`.

type Kind int

const (
	KindUnknown Kind = iota
	KindMP3
	KindADTS
)

type Header struct {
	Kind       Kind
	Length     int
	SampleRate int
	Channels   int
}

var (
	mp3BrV1 = [16]int{0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, -1}
	mp3BrV2 = [16]int{0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, -1}
	mp3Sr   = [4][3]int{{11025, 12000, 8000}, {}, {22050, 24000, 16000}, {44100, 48000, 32000}}
	adtsSr  = []int{96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350}
)

// ParseHeader – antraštė pozicijoje i arba ok == false. Reikia bent 7 baitų.
func ParseHeader(b []byte, i int, prefer Kind) (h Header, ok bool) {
	if len(b)-i < 7 || b[i] != 0xFF {
		return h, false
	}
	b1 := int(b[i+1])
	if prefer != KindMP3 && b1&0xF6 == 0xF0 { // ADTS: 12 bitų sinchronizacija, layer 00
		b2, b3, b4, b5 := int(b[i+2]), int(b[i+3]), int(b[i+4]), int(b[i+5])
		sfi := (b2 >> 2) & 0xF
		if sfi >= len(adtsSr) {
			return h, false
		}
		ch := ((b2 & 1) << 2) | (b3 >> 6)
		length := ((b3 & 3) << 11) | (b4 << 3) | (b5 >> 5)
		headerLen := 9
		if b1&1 == 1 {
			headerLen = 7
		}
		if length <= headerLen || ch == 0 {
			return h, false
		}
		return Header{KindADTS, length, adtsSr[sfi], ch}, true
	}
	if prefer != KindADTS && b1&0xE0 == 0xE0 && (b1>>1)&3 == 1 { // MP3: 11 bitų sinchronizacija, Layer III
		ver := (b1 >> 3) & 3 // 3 = MPEG-1, 2 = MPEG-2, 0 = MPEG-2.5
		if ver == 1 {
			return h, false
		}
		b2 := int(b[i+2])
		bri, sri := b2>>4, (b2>>2)&3
		if bri == 0 || bri == 15 || sri == 3 {
			return h, false
		}
		br := mp3BrV2[bri] * 1000
		coef := 72
		if ver == 3 {
			br = mp3BrV1[bri] * 1000
			coef = 144
		}
		sr := mp3Sr[ver][sri]
		ch := 2
		if int(b[i+3])>>6 == 3 {
			ch = 1
		}
		return Header{KindMP3, coef*br/sr + (b2>>1)&1, sr, ch}, true
	}
	return h, false
}

// Sync – pirmasis patikimas kadras nuo from: antraštė, po kurios eina dar viena tos pačios rūšies ir dažnio
// (kad atsitiktiniai 0xFF baitai nebūtų palaikyti kadru). -1 – nerasta.
func Sync(b []byte, from int, prefer Kind) (int, Header) {
	for i := from; i < len(b)-7; i++ {
		h, ok := ParseHeader(b, i, prefer)
		if !ok {
			continue
		}
		n := i + h.Length
		if n+7 > len(b) {
			return -1, Header{}
		}
		if h2, ok := ParseHeader(b, n, h.Kind); ok && h2.SampleRate == h.SampleRate {
			return i, h
		}
	}
	return -1, Header{}
}

// KindFromContentType – audio/mpeg → MP3, audio/aac(p) → ADTS.
func KindFromContentType(t string) Kind {
	t = strings.ToLower(t)
	switch {
	case strings.Contains(t, "mpeg") && !strings.Contains(t, "url"):
		return KindMP3
	case strings.Contains(t, "aac"):
		return KindADTS
	}
	return KindUnknown
}
