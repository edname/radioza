package main

import (
	"net/http"
	"sync"
	"time"
)

// limiter – nepavykę prisijungimai iš vieno IP: daugiau nei 10 per 15 min → 429.
type limiter struct {
	mu   sync.Mutex
	hits map[string][]time.Time
}

const (
	failWindow = 15 * time.Minute
	failMax    = 10
)

func (l *limiter) recent(ip string, now time.Time) []time.Time {
	var keep []time.Time
	for _, t := range l.hits[ip] {
		if now.Sub(t) < failWindow {
			keep = append(keep, t)
		}
	}
	if len(keep) == 0 {
		delete(l.hits, ip)
	} else {
		l.hits[ip] = keep
	}
	return keep
}

func (l *limiter) add(ip string) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if l.hits == nil {
		l.hits = map[string][]time.Time{}
	}
	now := time.Now()
	l.hits[ip] = append(l.recent(ip, now), now)
}

func (l *limiter) blocked(ip string) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	if l.hits == nil {
		return false
	}
	return len(l.recent(ip, time.Now())) >= failMax
}

func (a *app) limited(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if a.fail.blocked(clientIP(r)) {
			jsonError(w, http.StatusTooManyRequests, "per daug bandymų – pabandyk po 15 min.")
			return
		}
		next(w, r)
	}
}
