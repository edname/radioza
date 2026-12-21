package same

import (
	"context"
	"errors"
	"strings"
	"sync"
	"time"

	"radioza/server/stations"
)

const (
	workers = 16 // vienu metu
	perHost = 2  // į tą patį domeną
	timeout = 12 * time.Second
)

var errNotStream = errors.New("ne garso srautas")

func (s *Store) probeAll(ctx context.Context, all []stations.Station, idx []int, fin map[int]Final) {
	var (
		mu    sync.Mutex
		wg    sync.WaitGroup
		slots = make(chan struct{}, workers)
	)
	// Kiekvienas domenas – savo eilė, kad vienos platformos stotys neužimtų visų vietų ir ji negautų užklausų pliūpsnio.
	byDom := map[string][]int{}
	for _, i := range idx {
		d := domain(all[i].URL)
		byDom[d] = append(byDom[d], i)
	}
	for _, l := range byDom {
		q := make(chan int, len(l))
		for _, i := range l {
			q <- i
		}
		close(q)
		for range min(perHost, len(l)) {
			wg.Add(1)
			go func() {
				defer wg.Done()
				for i := range q {
					slots <- struct{}{}
					if ctx.Err() == nil {
						c, cancel := context.WithTimeout(ctx, timeout)
						f, err := s.cfg.Probe(c, all[i].URL)
						cancel()
						if err == nil {
							mu.Lock()
							fin[i] = f
							mu.Unlock()
						}
					}
					<-slots
				}
			}()
		}
	}
	wg.Wait()
}

// probe – atidaro srautą ir iškart uždaro. Netinka: klaidos, ne garsas, HLS / grojaraščiai ir baigtinis failas –
// „šioje šalyje neveikia“ įrašas daugybei skirtingų stočių būtų tas pats.
func (s *Store) probe(ctx context.Context, u string) (Final, error) {
	resp, err := stations.Get(ctx, s.cfg.Client, u, nil)
	if err != nil {
		return Final{}, err
	}
	defer resp.Body.Close()
	ct := strings.ToLower(resp.Header.Get("Content-Type"))
	audio := strings.HasPrefix(ct, "audio/") || strings.HasPrefix(ct, "application/ogg")
	file := resp.ContentLength >= 0 && resp.ContentLength < 50<<20
	if resp.StatusCode != 200 || !audio || file || stations.IsPlaylistType(ct) || stations.IsHLS(resp.Request.URL.Path, ct) {
		return Final{}, errNotStream
	}
	return Final{URL: resp.Request.URL, Redirected: resp.Request.URL.String() != u, Name: resp.Header.Get("icy-name")}, nil
}
