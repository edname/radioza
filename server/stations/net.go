package stations

import (
	"context"
	"errors"
	"net"
	"net/http"
	"syscall"
	"time"
)

// UserAgent – Radio Browser prašo identifikuotis; stotys jį mato kaip klientą.
const UserAgent = "RadioZA/0.1 (+https://radioza.lt)"

var errPrivate = errors.New("vidinis / privatus adresas neleidžiamas")

// Client – HTTP klientas stotims ir Radio Browser. Neleidžia jungtis prie vidinių adresų (127.0.0.1, 10.x,
// 169.254.169.254 – debesies metaduomenys…): stoties adresą įrašo bet kas Radio Browser kataloge, todėl kitaip
// relėjus galėtų būti panaudotas serverio vidui pasiekti. [allowPrivate] – tik testams.
func Client(allowPrivate bool) *http.Client {
	d := &net.Dialer{Timeout: 8 * time.Second, KeepAlive: 30 * time.Second}
	if !allowPrivate {
		d.Control = func(network, address string, _ syscall.RawConn) error {
			host, _, err := net.SplitHostPort(address)
			if err != nil {
				return err
			}
			ip := net.ParseIP(host)
			if ip == nil || ip.IsLoopback() || ip.IsPrivate() || ip.IsLinkLocalUnicast() || ip.IsLinkLocalMulticast() ||
				ip.IsUnspecified() || ip.IsMulticast() || isCGNAT(ip) {
				return errPrivate
			}
			return nil
		}
	}
	tr := &http.Transport{
		DialContext:           d.DialContext,
		ForceAttemptHTTP2:     true,
		TLSHandshakeTimeout:   8 * time.Second,
		ResponseHeaderTimeout: 10 * time.Second,
		MaxIdleConnsPerHost:   2,
		IdleConnTimeout:       60 * time.Second,
	}
	return &http.Client{
		Transport: tr,
		CheckRedirect: func(req *http.Request, via []*http.Request) error {
			if len(via) >= 5 {
				return errors.New("per daug peradresavimų")
			}
			return nil
		},
	}
}

func isCGNAT(ip net.IP) bool { // 100.64.0.0/10
	v4 := ip.To4()
	return v4 != nil && v4[0] == 100 && v4[1]&0xC0 == 64
}

// Get – GET su mūsų User-Agent.
func Get(ctx context.Context, c *http.Client, url string, h map[string]string) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", UserAgent)
	for k, v := range h {
		req.Header.Set(k, v)
	}
	return c.Do(req)
}
