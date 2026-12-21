package mail

import (
	"io"
	"mime"
	"mime/quotedprintable"
	"net/mail"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func TestBuild(t *testing.T) {
	c := Config{From: "noreply@radioza.lt", FromName: "RadioZA", ReplyTo: "info@radioza.lt"}
	raw := Build(c, "a@b.lt", "Slaptažodžio keitimas", "Sveiki,\nnuoroda: https://radioza.lt/#/reset/abc\n", time.Now())
	m, err := mail.ReadMessage(strings.NewReader(string(raw)))
	if err != nil {
		t.Fatal(err)
	}
	subj, _ := new(mime.WordDecoder).DecodeHeader(m.Header.Get("Subject"))
	if subj != "Slaptažodžio keitimas" {
		t.Fatalf("subject %q", subj)
	}
	from, err := m.Header.AddressList("From")
	if err != nil || from[0].Address != "noreply@radioza.lt" || from[0].Name != "RadioZA" {
		t.Fatalf("from %v %v", from, err)
	}
	body, _ := io.ReadAll(quotedprintable.NewReader(m.Body))
	if !strings.Contains(string(body), "https://radioza.lt/#/reset/abc") || !strings.Contains(string(body), "\r\n") {
		t.Fatalf("body %q", body)
	}
}

func TestEnabled(t *testing.T) {
	f := filepath.Join(t.TempDir(), "p")
	m := New(Config{Host: "smtp.example.com", PassFile: f})
	if m.Enabled() {
		t.Fatal("be failo – išjungta")
	}
	os.WriteFile(f, []byte("\n"), 0o600)
	if m.Enabled() {
		t.Fatal("tuščias – išjungta")
	}
	os.WriteFile(f, []byte("slaptas\n"), 0o600)
	if !m.Enabled() || m.password() != "slaptas" {
		t.Fatal("įjungta, be eilutės pabaigos")
	}
	if New(Config{PassFile: f}).Enabled() {
		t.Fatal("be pašto serverio – išjungta")
	}
	if err := New(Config{PassFile: f + "x"}).Send("a@b.lt", "x", "y"); err != ErrDisabled {
		t.Fatal(err)
	}
}
