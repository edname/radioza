package relay

import (
	"bufio"
	"bytes"
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"

	"radioza/server/stations"
)

// HLS (.m3u8) kaip ištisinis srautas (0.9.15; pvz. 红河综合广播 MP3 srautas iš Europos ateina
// 10–18 iš 64 kbps, o ta pati stotis per HLS segmentus parsisiunčia 2,5–8× greičiau nei reikia).
// Grojaraštis skaitomas iš naujo kas ~pusę segmento trukmės, nauji segmentai rašomi vienas po kito – hub'ui tai
// atrodo kaip įprasta stoties jungtis (buferis, klausytojai, „kas groja“ – kaip visada). Palaikomi „packed audio“
// segmentai (ADTS AAC, MP3, su ID3 žyma ar be) ir MPEG-TS su AAC/MP3 garsu (0.9.16, ts.go); TS su vaizdu, fMP4 ir
// šifruoti – ErrHLS (klientas groja tiesiai).

const (
	hlsStartSegs = 3       // pradėti tiek segmentų nuo galo – greitas startas su buferiu
	hlsMaxSeg    = 8 << 20 // vieno segmento riba
	hlsMaxList   = 1 << 20 // grojaraščio riba
	hlsListFails = 4       // tiek nepavykusių grojaraščio atnaujinimų iš eilės – jungtis baigta
)

var errHLSUnsupported = fmt.Errorf("%w (nepalaikomas formatas)", ErrHLS)

type hlsVariant struct {
	url       string
	bandwidth int
	video     bool
}

type hlsPlaylist struct {
	variants []hlsVariant // master grojaraštis
	seq      int64        // pirmo segmento numeris
	target   time.Duration
	segs     []string
	end      bool
	bad      string // nepalaikoma (šifravimas, fMP4) – priežastis
}

// parseM3U8 – HLS grojaraštis; santykiniai adresai (ir „//host/…“) – pagal base.
func parseM3U8(base *url.URL, r io.Reader) (*hlsPlaylist, error) {
	sc := bufio.NewScanner(io.LimitReader(r, hlsMaxList))
	sc.Buffer(make([]byte, 64<<10), 64<<10)
	p := &hlsPlaylist{target: 6 * time.Second}
	var inf *hlsVariant
	seg, first := false, true
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if first {
			first = false
			line = strings.TrimPrefix(line, "\ufeff")
			if line != "#EXTM3U" {
				return nil, errors.New("ne HLS grojaraštis")
			}
			continue
		}
		switch {
		case line == "":
		case strings.HasPrefix(line, "#EXT-X-STREAM-INF:"):
			attrs := strings.TrimPrefix(line, "#EXT-X-STREAM-INF:")
			bw, _ := strconv.Atoi(hlsAttr(attrs, "BANDWIDTH"))
			codecs := strings.ToLower(hlsAttr(attrs, "CODECS"))
			inf = &hlsVariant{bandwidth: bw, video: strings.Contains(codecs, "avc") || strings.Contains(codecs, "hvc") || strings.Contains(codecs, "hev") || hlsAttr(attrs, "RESOLUTION") != ""}
		case strings.HasPrefix(line, "#EXT-X-MEDIA-SEQUENCE:"):
			p.seq, _ = strconv.ParseInt(strings.TrimPrefix(line, "#EXT-X-MEDIA-SEQUENCE:"), 10, 64)
		case strings.HasPrefix(line, "#EXT-X-TARGETDURATION:"):
			if n, err := strconv.ParseFloat(strings.TrimPrefix(line, "#EXT-X-TARGETDURATION:"), 64); err == nil && n > 0 && n <= 60 {
				p.target = time.Duration(n * float64(time.Second))
			}
		case strings.HasPrefix(line, "#EXT-X-KEY:"):
			if m := strings.ToUpper(hlsAttr(strings.TrimPrefix(line, "#EXT-X-KEY:"), "METHOD")); m != "" && m != "NONE" {
				p.bad = "šifruotas (" + m + ")"
			}
		case strings.HasPrefix(line, "#EXT-X-MAP:"):
			p.bad = "fMP4"
		case line == "#EXT-X-ENDLIST":
			p.end = true
		case strings.HasPrefix(line, "#EXTINF:"):
			seg = true
		case strings.HasPrefix(line, "#"):
		default:
			u, err := base.Parse(line)
			if err != nil || (u.Scheme != "http" && u.Scheme != "https") {
				inf, seg = nil, false
				continue
			}
			if inf != nil {
				inf.url = u.String()
				p.variants = append(p.variants, *inf)
				inf = nil
			} else if seg {
				p.segs = append(p.segs, u.String())
			}
			seg = false
		}
	}
	if err := sc.Err(); err != nil {
		return nil, err
	}
	return p, nil
}

// hlsAttr – atributo reikšmė iš „A=1,B="x,y",C=z“.
func hlsAttr(s, key string) string {
	for s != "" {
		eq := strings.IndexByte(s, '=')
		if eq < 0 {
			return ""
		}
		k := strings.TrimSpace(s[:eq])
		s = s[eq+1:]
		var v string
		if strings.HasPrefix(s, `"`) {
			end := strings.IndexByte(s[1:], '"')
			if end < 0 {
				return ""
			}
			v, s = s[1:end+1], s[end+2:]
		} else if c := strings.IndexByte(s, ','); c >= 0 {
			v, s = s[:c], s[c:]
		} else {
			v, s = s, ""
		}
		s = strings.TrimPrefix(s, ",")
		if strings.EqualFold(k, key) {
			return v
		}
	}
	return ""
}

// pickVariant – radijui: be vaizdo, didžiausias pralaidumas iki 320 kbps (kitaip – mažiausias).
func pickVariant(vs []hlsVariant) hlsVariant {
	var audio []hlsVariant
	for _, v := range vs {
		if !v.video {
			audio = append(audio, v)
		}
	}
	if len(audio) == 0 {
		audio = vs
	}
	best, low := -1, 0
	for i, v := range audio {
		if v.bandwidth <= 320_000 && (best < 0 || v.bandwidth > audio[best].bandwidth) {
			best = i
		}
		if v.bandwidth < audio[low].bandwidth {
			low = i
		}
	}
	if best < 0 {
		best = low
	}
	return audio[best]
}

// segmentKind – segmento (ar iš TS išimto) garso formatas (ID3 žyma pradžioje jau nuimta); "" – nepalaikomas.
func segmentKind(b []byte) string {
	i, h := Sync(b, 0, KindUnknown)
	if i < 0 || i > 4096 {
		return ""
	}
	if h.Kind == KindADTS {
		return "audio/aac"
	}
	return "audio/mpeg"
}

// stripID3 – HLS „packed audio“ segmentai dažnai prasideda ID3 žyma (laiko žymė) – grotuvams jos srauto viduryje nereikia.
func stripID3(b []byte) []byte {
	for len(b) >= 10 && bytes.Equal(b[:3], []byte("ID3")) {
		n := 10 + (int(b[6]&0x7f)<<21 | int(b[7]&0x7f)<<14 | int(b[8]&0x7f)<<7 | int(b[9]&0x7f))
		if b[5]&0x10 != 0 {
			n += 10 // poraštė
		}
		if n > len(b) {
			return nil
		}
		b = b[n:]
	}
	return b
}

// hlsClient – be Referer peradresuojant: kai kurie CDN (emgsound.ru, 2026-12-11) sesiją (hlssid) sieja su užklausos
// duomenimis, o Go klientas peradresavimui prideda Referer → kitas grojaraštis „user info mismatch“, HTTP 400.
func (h *Hub) hlsClient() *http.Client {
	c := *h.cfg.Client
	prev := c.CheckRedirect
	c.CheckRedirect = func(r *http.Request, via []*http.Request) error {
		r.Header.Del("Referer")
		if prev != nil {
			return prev(r, via)
		}
		if len(via) >= 5 {
			return errors.New("per daug peradresavimų")
		}
		return nil
	}
	return &c
}

func (h *Hub) hlsGet(ctx context.Context, u string, limit int64, timeout time.Duration) ([]byte, *url.URL, error) {
	ctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	resp, err := stations.Get(ctx, h.hlsClient(), u, nil)
	if err != nil {
		return nil, nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, nil, fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	b, err := io.ReadAll(io.LimitReader(resp.Body, limit+1))
	if err != nil {
		return nil, nil, err
	}
	if int64(len(b)) > limit {
		return nil, nil, errors.New("per didelis")
	}
	return b, resp.Request.URL, nil
}

// hlsList – media grojaraštis (master – pasirenkamas variantas, iki 2 lygių) ir jo galutinis adresas.
func (h *Hub) hlsList(ctx context.Context, u string) (*hlsPlaylist, string, int, error) {
	bw := 0
	for depth := 0; depth < 3; depth++ {
		b, final, err := h.hlsGet(ctx, u, hlsMaxList, 10*time.Second)
		if err != nil {
			return nil, "", 0, err
		}
		p, err := parseM3U8(final, bytes.NewReader(b))
		if err != nil {
			return nil, "", 0, err
		}
		if len(p.variants) == 0 {
			return p, final.String(), bw, nil
		}
		v := pickVariant(p.variants)
		u, bw = v.url, v.bandwidth
		h.log.Info("HLS variantas", "url", u, "kbps", bw/1000)
	}
	return nil, "", 0, errors.New("HLS: per daug grojaraščių lygių")
}

// openHLS – HLS kaip viena „jungtis“: pirmas segmentas parsisiunčiamas iš karto (formatas, greitas startas),
// toliau – fone per io.Pipe. Klaida (grojaraštis dingo, segmentas neparsisiunčia) baigia jungtį – Hub.run jungiasi iš naujo.
func (h *Hub) openHLS(parent context.Context, u string) (*conn, error) {
	ctx, cancel := context.WithCancel(parent)
	fail := func(err error) (*conn, error) { cancel(); return nil, err }
	p, listURL, bw, err := h.hlsList(ctx, u)
	if err != nil {
		return fail(err)
	}
	if p.bad != "" {
		return fail(fmt.Errorf("%w: %s", errHLSUnsupported, p.bad))
	}
	if len(p.segs) == 0 {
		return fail(errors.New("HLS: grojaraštyje nėra segmentų"))
	}
	start := max(0, len(p.segs)-hlsStartSegs)
	if p.end {
		start = 0
	}
	segTimeout := max(2*p.target, 10*time.Second)
	first, _, err := h.hlsGet(ctx, p.segs[start], hlsMaxSeg, segTimeout)
	if err != nil {
		return fail(fmt.Errorf("HLS segmentas: %w", err))
	}
	first = stripID3(first)
	var ts *tsDemux
	if isTS(first) {
		ts = newTSDemux()
		first = ts.feed(first)
		if err := ts.ready(); err != nil {
			return fail(fmt.Errorf("%w: %v", errHLSUnsupported, err))
		}
	}
	ct := segmentKind(first)
	if ct == "" {
		return fail(fmt.Errorf("%w: segmentai ne ADTS/MP3/MPEG-TS", errHLSUnsupported))
	}
	br := ""
	if bw > 0 {
		br = strconv.Itoa(bw / 1000)
	}
	h.setFormat(ct, br)
	if h.onNoHLS != nil {
		h.onNoHLS(false)
	}

	pr, pw := io.Pipe()
	go func() {
		defer cancel()
		write := func(b []byte) bool {
			if len(b) == 0 {
				return true
			}
			_, err := pw.Write(b)
			return err == nil
		}
		if !write(first) {
			return
		}
		next := p.seq + int64(start) + 1
		listFails := 0
		for {
			for i, s := range p.segs {
				n := p.seq + int64(i)
				if n < next {
					continue
				}
				b, _, err := h.hlsGet(ctx, s, hlsMaxSeg, segTimeout)
				if err != nil {
					pw.CloseWithError(fmt.Errorf("HLS segmentas: %w", err))
					return
				}
				b = stripID3(b)
				if ts != nil {
					b = ts.feed(b)
					if ts.video { // kanalas pridėjo vaizdą – baigti (kitą kartą bus atpažinta iš karto)
						pw.CloseWithError(fmt.Errorf("%w: %v", errHLSUnsupported, errTSVideo))
						return
					}
				}
				if !write(b) {
					return
				}
				next = n + 1
			}
			if p.end {
				pw.CloseWithError(io.EOF)
				return
			}
			select {
			case <-ctx.Done():
				pw.CloseWithError(ctx.Err())
				return
			case <-time.After(min(max(p.target/2, time.Second), 5*time.Second)):
			}
			np, _, _, err := h.hlsList(ctx, listURL)
			if err != nil {
				if listFails++; listFails >= hlsListFails {
					pw.CloseWithError(fmt.Errorf("HLS grojaraštis: %w", err))
					return
				}
				continue
			}
			listFails = 0
			if np.seq > next {
				h.log.Info("HLS: atsilikta – praleisti segmentai", "kiek", np.seq-next)
				next = np.seq
			}
			p = np
		}
	}()
	// Tarp segmentų būna tylu iki ~segmento trukmės – „užšalimo“ tikrinimas pagal ją (Hub.pump).
	return &conn{rd: pr, body: pr, ctx: ctx, cancel: cancel, stall: max(h.cfg.Stall, 3*p.target)}, nil
}
