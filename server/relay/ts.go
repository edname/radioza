package relay

import (
	"errors"
)

// MPEG-TS išvyniojimas HLS segmentams (0.9.16). Tyrimas: iš 370 populiarių HLS
// stočių 219 (59 %) – MPEG-TS, visų viduje AAC ADTS (stream type 0x0F; kelios – MP3), LATM nėra.
// Iš TS paketų (188 B) imamas pirmasis garso takelis: PAT → PMT → to PID PES → jų turinys = ištisinis ADTS/MP3,
// lygiai toks, kokį groja relėjus. Vaizdo kanalai (H.264 ir pan.) nepalaikomi – siųstis megabitus dėl garso neverta.

const tsPacket = 188

var (
	errTSNoAudio = errors.New("MPEG-TS be AAC/MP3 garso takelio")
	errTSVideo   = errors.New("MPEG-TS su vaizdu")
)

// isTS – segmentas prasideda MPEG-TS paketais.
func isTS(b []byte) bool {
	return len(b) >= 2*tsPacket && b[0] == 0x47 && b[tsPacket] == 0x47
}

// tsDemux – būsena tarp segmentų (PES gali tęstis kitame segmente; PAT/PMT – paprastai kiekviename).
type tsDemux struct {
	pmtPID   int
	audioPID int
	kind     string // audio/aac, audio/mpeg
	video    bool
	inPES    bool
	rest     []byte // nepilnas paketas iš praeito karto
}

func newTSDemux() *tsDemux { return &tsDemux{pmtPID: -1, audioPID: -1} }

// feed – TS baitai → garso takelio baitai. Klaida – tik kol takelis dar nerastas (žr. ready).
func (d *tsDemux) feed(b []byte) []byte {
	if len(d.rest) > 0 {
		b = append(d.rest, b...)
		d.rest = nil
	}
	var out []byte
	i := 0
	for i+tsPacket <= len(b) {
		if b[i] != 0x47 { // sinchronizacija prarasta – ieškoti kito paketo
			i++
			continue
		}
		out = d.packet(b[i:i+tsPacket], out)
		i += tsPacket
	}
	if i < len(b) {
		d.rest = append([]byte(nil), b[i:]...)
	}
	return out
}

// ready – ar rastas naudojamas garso takelis (nil) ir kodėl ne.
func (d *tsDemux) ready() error {
	switch {
	case d.video:
		return errTSVideo
	case d.audioPID < 0:
		return errTSNoAudio
	}
	return nil
}

func (d *tsDemux) packet(p []byte, out []byte) []byte {
	pid := int(p[1]&0x1f)<<8 | int(p[2])
	pusi := p[1]&0x40 != 0
	afc := (p[3] >> 4) & 3
	o := 4
	if afc&2 != 0 {
		o += 1 + int(p[4])
	}
	if afc&1 == 0 || o >= tsPacket {
		return out // be turinio
	}
	pl := p[o:]
	switch {
	case pid == 0 && pusi:
		d.pat(pl)
	case pid == d.pmtPID && pusi:
		d.pmt(pl)
	case pid == d.audioPID && d.audioPID >= 0:
		if pusi {
			// PES antraštė: 00 00 01 sid, ilgis (2), žymės (2), antraštės duomenų ilgis (1)
			if len(pl) < 9 || pl[0] != 0 || pl[1] != 0 || pl[2] != 1 {
				d.inPES = false
				return out
			}
			h := 9 + int(pl[8])
			if h > len(pl) {
				d.inPES = false
				return out
			}
			pl = pl[h:]
			d.inPES = true
		}
		if d.inPES {
			out = append(out, pl...)
		}
	}
	return out
}

// section – PSI lentelės turinys po pointer_field (tik viename pakete telpančios – PAT/PMT radijui visada telpa).
func section(pl []byte, table byte) ([]byte, bool) {
	if len(pl) < 1 {
		return nil, false
	}
	o := 1 + int(pl[0])
	if o+3 > len(pl) || pl[o] != table {
		return nil, false
	}
	n := int(pl[o+1]&0x0f)<<8 | int(pl[o+2])
	end := o + 3 + n - 4 // be CRC
	if n < 9 || end > len(pl) {
		return nil, false
	}
	return pl[o:end], true
}

func (d *tsDemux) pat(pl []byte) {
	s, ok := section(pl, 0x00)
	if !ok {
		return
	}
	for j := 8; j+4 <= len(s); j += 4 {
		if prog := int(s[j])<<8 | int(s[j+1]); prog != 0 {
			d.pmtPID = int(s[j+2]&0x1f)<<8 | int(s[j+3])
			return
		}
	}
}

func (d *tsDemux) pmt(pl []byte) {
	s, ok := section(pl, 0x02)
	if !ok || len(s) < 12 {
		return
	}
	j := 12 + (int(s[10]&0x0f)<<8 | int(s[11]))
	audio, kind, video := -1, "", false
	for j+5 <= len(s) {
		st := s[j]
		pid := int(s[j+1]&0x1f)<<8 | int(s[j+2])
		switch st {
		case 0x0f: // AAC ADTS
			if audio < 0 {
				audio, kind = pid, "audio/aac"
			}
		case 0x03, 0x04: // MPEG-1/2 Audio (MP3)
			if audio < 0 {
				audio, kind = pid, "audio/mpeg"
			}
		case 0x01, 0x02, 0x10, 0x1b, 0x24, 0x42, 0xea: // MPEG-1/2/4 video, H.264, HEVC, CAVS, VC-1
			video = true
		}
		j += 5 + (int(s[j+3]&0x0f)<<8 | int(s[j+4]))
	}
	if audio != d.audioPID {
		d.inPES = false
	}
	d.audioPID, d.kind, d.video = audio, kind, video
}
