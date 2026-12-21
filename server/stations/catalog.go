package stations

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"time"
)

const catalogPage = 10_000

// Catalog – visos veikiančios Radio Browser stotys (~70 000), po puslapį; atmintyje laikoma tik tai, ką pasilieka [each].
func (r *Resolver) Catalog(ctx context.Context, each func(Station)) error {
	seen := map[string]bool{}
	for off := 0; off < 300_000; off += catalogPage {
		var page []Station
		var last error
		for _, h := range r.servers() {
			if page, last = r.page(ctx, h, off); last == nil {
				break
			}
		}
		if last != nil {
			return fmt.Errorf("radio browser katalogas nuo %d: %w", off, last)
		}
		for _, st := range page {
			if st.URL == "" {
				st.URL = st.RawURL
			}
			if ValidID(st.UUID) && !seen[st.UUID] {
				seen[st.UUID] = true
				each(st)
			}
		}
		if len(page) < catalogPage {
			break
		}
	}
	if len(seen) < 1000 {
		return fmt.Errorf("radio browser katalogas per mažas: %d", len(seen))
	}
	return nil
}

func (r *Resolver) page(ctx context.Context, host string, off int) ([]Station, error) {
	ctx, cancel := context.WithTimeout(ctx, 3*time.Minute)
	defer cancel()
	resp, err := Get(ctx, r.c, fmt.Sprintf("https://%s/json/stations/search?hidebroken=true&order=name&limit=%d&offset=%d", host, catalogPage, off), nil)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	var l []Station
	return l, json.NewDecoder(resp.Body).Decode(&l)
}
