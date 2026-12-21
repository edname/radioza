package stations

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math/rand/v2"
	"net"
	"net/http"
	"regexp"
	"strings"
	"sync"
	"time"
	"unicode"
)

// Station – tai, ko reikia relėjui (Radio Browser „station“).
type Station struct {
	UUID     string `json:"stationuuid"`
	Name     string `json:"name"`
	URL      string `json:"url_resolved"`
	RawURL   string `json:"url"`
	Codec    string `json:"codec"`
	Bitrate  int    `json:"bitrate"`
	Country  string `json:"countrycode"`
	Favicon  string `json:"favicon"`
	Clicks   int    `json:"clickcount"`
	Tags     string `json:"tags"`
	Homepage string `json:"homepage"`
}

var ErrNotFound = errors.New("stotis nerasta")

var uuidRe = regexp.MustCompile(`^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$`)

// ValidID – Radio Browser stoties uuid.
func ValidID(id string) bool { return uuidRe.MatchString(id) }

// Resolver – stoties duomenys pagal uuid iš Radio Browser (talpinama atmintyje parai).
type Resolver struct {
	c     *http.Client
	mu    sync.Mutex
	cache map[string]cached
	hosts []string
}

type cached struct {
	st Station
	at time.Time
}

var fallbackHosts = []string{"de1", "nl1", "at1", "de2", "fi1"}

func NewResolver(c *http.Client) *Resolver {
	return &Resolver{c: c, cache: map[string]cached{}}
}

func (r *Resolver) Station(ctx context.Context, id string) (Station, error) {
	if !ValidID(id) {
		return Station{}, ErrNotFound
	}
	id = strings.ToLower(id)
	r.mu.Lock()
	if c, ok := r.cache[id]; ok && time.Since(c.at) < 24*time.Hour {
		r.mu.Unlock()
		return c.st, nil
	}
	r.mu.Unlock()
	var last error
	for _, h := range r.servers() {
		st, err := r.fetch(ctx, h, id)
		if err == nil || errors.Is(err, ErrNotFound) {
			if err == nil {
				r.mu.Lock()
				r.cache[id] = cached{st, time.Now()}
				r.mu.Unlock()
			}
			return st, err
		}
		last = err
	}
	return Station{}, fmt.Errorf("radio browser: %w", last)
}

func (r *Resolver) fetch(ctx context.Context, host, id string) (Station, error) {
	ctx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()
	resp, err := Get(ctx, r.c, "https://"+host+"/json/stations/byuuid/"+id, nil)
	if err != nil {
		return Station{}, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return Station{}, fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	var l []Station
	if err := json.NewDecoder(io.LimitReader(resp.Body, 1<<20)).Decode(&l); err != nil {
		return Station{}, err
	}
	if len(l) == 0 {
		return Station{}, ErrNotFound
	}
	st := l[0]
	if st.URL == "" {
		st.URL = st.RawURL
	}
	if !strings.HasPrefix(st.URL, "http://") && !strings.HasPrefix(st.URL, "https://") {
		return Station{}, ErrNotFound
	}
	return st, nil
}

// servers – kaip prašo Radio Browser: sąrašas iš DNS, atsitiktine tvarka; nepavykus – žinomi serveriai.
func (r *Resolver) servers() []string {
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.hosts == nil {
		var hs []string
		if addrs, err := net.LookupIP("all.api.radio-browser.info"); err == nil {
			seen := map[string]bool{}
			for _, a := range addrs {
				if names, err := net.LookupAddr(a.String()); err == nil && len(names) > 0 {
					n := strings.TrimSuffix(names[0], ".")
					if strings.HasSuffix(n, ".api.radio-browser.info") && !seen[n] {
						seen[n] = true
						hs = append(hs, n)
					}
				}
			}
		}
		if len(hs) == 0 {
			for _, h := range fallbackHosts {
				hs = append(hs, h+".api.radio-browser.info")
			}
		}
		rand.Shuffle(len(hs), func(i, j int) { hs[i], hs[j] = hs[j], hs[i] })
		r.hosts = hs
	}
	return r.hosts
}

// IsPlaylistURL – .pls / .m3u (ne HLS .m3u8).
func IsPlaylistURL(u string) bool {
	p := strings.ToLower(strings.SplitN(u, "?", 2)[0])
	return strings.HasSuffix(p, ".pls") || strings.HasSuffix(p, ".m3u")
}

// IsPlaylistType – serveris atsakė grojaraščiu, ne garsu.
func IsPlaylistType(t string) bool {
	t = strings.ToLower(t)
	return strings.Contains(t, "scpls") || (strings.Contains(t, "mpegurl") && !strings.Contains(t, "vnd.apple"))
}

// IsHLS – HLS (.m3u8): relėjus skaito segmentus (relay/hls.go).
func IsHLS(u, contentType string) bool {
	return strings.Contains(strings.ToLower(u), ".m3u8") || strings.Contains(strings.ToLower(contentType), "vnd.apple.mpegurl")
}

// FirstPlaylistURL – pirmas srauto adresas .pls / .m3u tekste.
func FirstPlaylistURL(r io.Reader) string {
	sc := bufio.NewScanner(io.LimitReader(r, 64<<10))
	for sc.Scan() {
		l := strings.TrimSpace(sc.Text())
		if strings.HasPrefix(strings.ToLower(l), "file") && strings.Contains(l, "=") {
			l = strings.TrimSpace(l[strings.Index(l, "=")+1:])
		}
		if strings.HasPrefix(l, "http://") || strings.HasPrefix(l, "https://") {
			return l
		}
	}
	return ""
}

// Norm – pavadinimas lyginimui: tik raidės ir skaičiai, didžiosiomis.
func Norm(s string) string {
	return strings.Map(func(r rune) rune {
		if unicode.IsLetter(r) || unicode.IsDigit(r) {
			return unicode.ToUpper(r)
		}
		return -1
	}, s)
}
