package main

import (
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func TestListenerIdentity(t *testing.T) {
	a := &app{key: "0123456789abcdef0123", sess: newSessions("0123456789abcdef0123")}

	// Per Caddy (iš 127.0.0.1): IP iš X-Forwarded-For; be slapuko ir rakto – IP + naršyklė.
	r := httptest.NewRequest("GET", "/v1/stream/x", nil)
	r.RemoteAddr = "127.0.0.1:5555"
	r.Header.Set("X-Forwarded-For", "198.51.100.7")
	r.Header.Set("User-Agent", "UA")
	if who, ip := a.listener(r); ip != "198.51.100.7" || who != "ip:198.51.100.7|UA" {
		t.Fatalf("gauta %q %q", who, ip)
	}
	// Ne iš vietinio adreso – X-Forwarded-For nepasitikima.
	r.RemoteAddr = "203.0.113.9:1234"
	if _, ip := a.listener(r); ip != "203.0.113.9" {
		t.Fatalf("netikras X-Forwarded-For priimtas: %q", ip)
	}
	// Programos įrenginio id – tik su raktu arba sesija.
	r.Header.Set("X-Radioza-Client", "device-1234")
	if who, _ := a.listener(r); who[:3] == "c:d" {
		t.Fatal("įrenginio id be rakto neturi būti priimtas")
	}
	r.Header.Set("Authorization", "Bearer "+a.key)
	if who, _ := a.listener(r); who != "c:device-1234" {
		t.Fatalf("gauta %q", who)
	}
	// Programa be įrašyto rakto (0.37) – sesija ir įrenginio id.
	r.Header.Del("Authorization")
	r.AddCookie(&http.Cookie{Name: sessionCookie, Value: a.sess.issue(time.Now())})
	if who, _ := a.listener(r); who != "c:device-1234" {
		t.Fatalf("gauta %q", who)
	}
	// Web – tik slapukas.
	r.Header.Del("X-Radioza-Client")
	if who, _ := a.listener(r); who[:2] != "w:" {
		t.Fatalf("slapukas neatpažintas: %q", who)
	}
	if validClient("bad id!") || validClient("short") {
		t.Fatal("blogas įrenginio id priimtas")
	}
}
