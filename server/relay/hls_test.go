package relay

import (
	"context"
	"encoding/binary"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
	"time"

	"radioza/server/stations"
)

func TestParseM3U8(t *testing.T) {
	base, _ := url.Parse("https://ls.example.cn/live/4033.m3u8")
	p, err := parseM3U8(base, strings.NewReader(`#EXTM3U
#EXT-X-VERSION:3
#EXT-X-MEDIA-SEQUENCE:11358201
#EXT-X-TARGETDURATION:8
#EXTINF:7.01, no desc
//ls-ot.example.cn/live/4033/64k/1.aac
#EXTINF:7.01, no desc
64k/2.aac
#EXTINF:7.01,
/abs/3.aac
`))
	if err != nil {
		t.Fatal(err)
	}
	want := []string{"https://ls-ot.example.cn/live/4033/64k/1.aac", "https://ls.example.cn/live/64k/2.aac", "https://ls.example.cn/abs/3.aac"}
	if p.seq != 11358201 || p.target != 8*time.Second || fmt.Sprint(p.segs) != fmt.Sprint(want) || p.end || p.bad != "" {
		t.Fatalf("%+v", p)
	}

	m, err := parseM3U8(base, strings.NewReader(`#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,CODECS="avc1.4d401f,mp4a.40.2"
video.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=48000,CODECS="mp4a.40.5"
low.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=128000,CODECS="mp4a.40.2"
hi.m3u8
`))
	if err != nil || len(m.variants) != 3 {
		t.Fatalf("%+v %v", m, err)
	}
	if v := pickVariant(m.variants); v.url != "https://ls.example.cn/live/hi.m3u8" {
		t.Fatalf("variantas %s", v.url)
	}
	if v := pickVariant([]hlsVariant{{url: "a", bandwidth: 500_000}, {url: "b", bandwidth: 400_000}}); v.url != "b" {
		t.Fatalf("visi > 320 kbps – mažiausias: %s", v.url)
	}

	k, _ := parseM3U8(base, strings.NewReader("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:6,\na.aac\n"))
	if k.bad == "" {
		t.Fatal("šifruotas turi būti nepalaikomas")
	}
	if _, err := parseM3U8(base, strings.NewReader("<html>")); err == nil {
		t.Fatal("ne HLS turi būti klaida")
	}
	if hlsAttr(`A=1,CODECS="x,y",B=2`, "b") != "2" || hlsAttr(`CODECS="x,y"`, "CODECS") != "x,y" {
		t.Fatal("hlsAttr")
	}
}

func TestStripID3(t *testing.T) {
	id3 := append([]byte("ID3\x04\x00\x00\x00\x00\x00\x05"), "12345"...)
	b := append(id3, hx("fff150802e7ffc")...)
	if got := stripID3(b); len(got) != 7 || got[0] != 0xff {
		t.Fatalf("% x", got)
	}
}

// adtsSeg – segmentas iš 4 ADTS kadrų (44,1 kHz, 371 B); po antraštės – segmento numeris (tvarkai tikrinti).
func adtsSeg(seq int64) []byte {
	var out []byte
	for range 4 {
		f := make([]byte, 371)
		copy(f, hx("fff150802e7ffc"))
		binary.BigEndian.PutUint64(f[7:], uint64(seq))
		out = append(out, f...)
	}
	return out
}

// fakeHLS – gyvas HLS: master → audio variantas, kas 300 ms naujas segmentas, grojaraštyje paskutiniai 5.
// [ts]: "" – ADTS segmentai, "audio" – MPEG-TS su AAC, "video" – MPEG-TS su H.264 ir AAC.
func fakeHLS(t *testing.T, ts string) *httptest.Server {
	t0 := time.Now()
	var srv *httptest.Server
	srv = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		newest := 100 + int64(time.Since(t0)/(300*time.Millisecond))
		switch {
		case r.URL.Path == "/master.m3u8":
			fmt.Fprint(w, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS=\"mp4a.40.2\"\naudio/live.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360\nvideo.m3u8\n")
		case r.URL.Path == "/audio/live.m3u8":
			w.Header().Set("Content-Type", "application/vnd.apple.mpegurl")
			fmt.Fprintf(w, "#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXT-X-MEDIA-SEQUENCE:%d\n", newest-4)
			host := strings.TrimPrefix(srv.URL, "http:")
			for n := newest - 4; n <= newest; n++ {
				fmt.Fprintf(w, "#EXTINF:0.3,\n%s/seg/%d.aac\n", host, n) // „//host/…“ kaip qtfm
			}
		case strings.HasPrefix(r.URL.Path, "/seg/"):
			var n int64
			fmt.Sscanf(r.URL.Path, "/seg/%d.aac", &n)
			w.Header().Set("Content-Type", "application/octet-stream")
			if ts != "" {
				w.Write(muxTS(adtsSeg(n), 700, ts == "video"))
				return
			}
			if n%2 == 0 { // pusė segmentų su ID3 laiko žyme
				w.Write([]byte("ID3\x04\x00\x00\x00\x00\x00\x03abc"))
			}
			w.Write(adtsSeg(n))
		default:
			http.NotFound(w, r)
		}
	}))
	return srv
}

func TestHLSEndToEnd(t *testing.T) {
	for _, mode := range []string{"", "audio"} {
		t.Run("ts="+mode, func(t *testing.T) { hlsEndToEnd(t, mode) })
	}
}

func hlsEndToEnd(t *testing.T, mode string) {
	st := fakeHLS(t, mode)
	defer st.Close()
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: 5,
		Client: stations.Client(true), Log: quietLog()}, fakeRes{st.URL + "/master.m3u8"})
	h, err := hubs.Get(context.Background(), "11111111-2222-3333-4444-555555555555", "")
	if err != nil {
		t.Fatal(err)
	}
	defer h.Stop()
	srv := httptest.NewServer(http.HandlerFunc(h.Serve))
	defer srv.Close()
	resp, err := http.Get(srv.URL)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 || resp.Header.Get("Content-Type") != "audio/aac" {
		t.Fatalf("%d %q", resp.StatusCode, resp.Header.Get("Content-Type"))
	}
	// ~2,5 s: pradžia (3 segmentai nuo galo) + gyvi segmentai; kadrai sveiki, segmentai iš eilės, be kartojimų
	go func() { time.Sleep(2500 * time.Millisecond); resp.Body.Close() }()
	data, _ := io.ReadAll(resp.Body)
	if len(data) < 371*4*8 {
		t.Fatalf("per mažai duomenų: %d B", len(data))
	}
	var prev int64 = -1
	segs := 0
	for pos := 0; pos+371 <= len(data); pos += 371 {
		f := data[pos : pos+371]
		if hd, ok := ParseHeader(f, 0, KindADTS); !ok || hd.Length != 371 {
			t.Fatalf("kadras pažeistas ties %d (ID3 ar trūkis?)", pos)
		}
		seq := int64(binary.BigEndian.Uint64(f[7:]))
		if seq != prev {
			if prev >= 0 && seq != prev+1 {
				t.Fatalf("segmentai ne iš eilės: %d po %d", seq, prev)
			}
			prev, segs = seq, segs+1
		}
	}
	if segs < 8 {
		t.Fatalf("tik %d segmentai – gyvi negauti", segs)
	}
	if ids := hubs.NoHLS(time.Now()); len(ids) != 0 {
		t.Fatalf("veikiantis HLS pažymėtas nepalaikomu: %v", ids)
	}
	if np := h.NowPlaying(); np.State != "live" {
		t.Fatalf("%+v", np)
	}
}

func TestHLSTransportStreamUnsupported(t *testing.T) {
	st := fakeHLS(t, "video")
	defer st.Close()
	hubs := NewHubs(Config{BufferSec: 30, BurstSec: 12, Idle: time.Minute, MaxHubs: 5,
		Client: stations.Client(true), Log: quietLog()}, fakeRes{st.URL + "/audio/live.m3u8"})
	rec := serveOnce(hubs)
	if rec.Code != http.StatusConflict {
		t.Fatalf("MPEG-TS su vaizdu: tikėtasi 409 (klientas groja tiesiai), gauta %d", rec.Code)
	}
	if ids := hubs.NoHLS(time.Now()); len(ids) != 1 || ids[0] != "11111111-2222-3333-4444-555555555555" {
		t.Fatalf("nepalaikomas HLS turi būti prisimintas: %v", ids)
	}
}
