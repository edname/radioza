// Package mail – laiškai iš noreply@radioza.lt (registracija, slaptažodžio atkūrimas; docs/accounts.md).
// Siunčiama per SMTP 587 su STARTTLS (25 ir 465 prievadus serverių nuomotojai dažnai blokuoja). Slaptažodis – atskirame faile,
// skaitomas prieš kiekvieną laišką: jį įrašius serverio perkrauti nereikia; failo nėra arba tuščias – laiškai išjungti.
package mail

import (
	"bytes"
	"crypto/rand"
	"crypto/tls"
	"encoding/hex"
	"errors"
	"fmt"
	"mime"
	"mime/quotedprintable"
	"net"
	"net/smtp"
	"os"
	"path/filepath"
	"strings"
	"time"
)

type Config struct {
	Host     string // tuščias – laiškai nesiunčiami
	Port     int    // 587
	User     string // noreply@radioza.lt
	PassFile string // /etc/radioza/smtp-password
	From     string
	FromName string
	ReplyTo  string
	DevDir   string // tik bandymams: laiškai įrašomi į šį katalogą (.eml), o ne siunčiami
}

var ErrDisabled = errors.New("laiškų siuntimas neįjungtas (nėra SMTP slaptažodžio)")

type Mailer struct{ cfg Config }

func New(c Config) *Mailer { return &Mailer{cfg: c} }

func (m *Mailer) password() string {
	b, err := os.ReadFile(m.cfg.PassFile)
	if err != nil {
		return ""
	}
	return strings.TrimRight(string(b), "\r\n")
}

// Enabled – nurodytas pašto serveris ir įrašytas slaptažodis.
func (m *Mailer) Enabled() bool {
	return m != nil && (m.cfg.DevDir != "" || m.cfg.Host != "" && m.password() != "")
}

// Send – vienas laiškas (paprastas tekstas, UTF-8). Blokuoja iki ~30 s.
func (m *Mailer) Send(to, subject, body string) error {
	if m.cfg.DevDir != "" {
		name := filepath.Join(m.cfg.DevDir, time.Now().Format("150405.000")+"-"+to+".eml")
		return os.WriteFile(name, Build(m.cfg, to, subject, body, time.Now()), 0o600)
	}
	pass := m.password()
	if m.cfg.Host == "" || pass == "" {
		return ErrDisabled
	}
	addr := net.JoinHostPort(m.cfg.Host, fmt.Sprint(m.cfg.Port))
	conn, err := net.DialTimeout("tcp", addr, 10*time.Second)
	if err != nil {
		return err
	}
	_ = conn.SetDeadline(time.Now().Add(30 * time.Second))
	c, err := smtp.NewClient(conn, m.cfg.Host)
	if err != nil {
		conn.Close()
		return err
	}
	defer c.Close()
	if err := c.Hello(domain(m.cfg.From)); err != nil {
		return err
	}
	if err := c.StartTLS(&tls.Config{ServerName: m.cfg.Host, MinVersion: tls.VersionTLS12}); err != nil {
		return err
	}
	if err := c.Auth(smtp.PlainAuth("", m.cfg.User, pass, m.cfg.Host)); err != nil {
		return fmt.Errorf("prisijungimas prie SMTP: %w", err)
	}
	if err := c.Mail(m.cfg.From); err != nil {
		return err
	}
	if err := c.Rcpt(to); err != nil {
		return err
	}
	w, err := c.Data()
	if err != nil {
		return err
	}
	if _, err := w.Write(Build(m.cfg, to, subject, body, time.Now())); err != nil {
		return err
	}
	if err := w.Close(); err != nil {
		return err
	}
	return c.Quit()
}

// Build – visas laiškas (antraštės + quoted-printable tekstas).
func Build(c Config, to, subject, body string, now time.Time) []byte {
	var b bytes.Buffer
	h := func(k, v string) { fmt.Fprintf(&b, "%s: %s\r\n", k, v) }
	from := c.From
	if c.FromName != "" {
		from = fmt.Sprintf("%s <%s>", mime.QEncoding.Encode("utf-8", c.FromName), c.From)
	}
	h("From", from)
	h("To", to)
	if c.ReplyTo != "" {
		h("Reply-To", c.ReplyTo)
	}
	h("Subject", mime.QEncoding.Encode("utf-8", subject))
	h("Date", now.Format(time.RFC1123Z))
	h("Message-ID", fmt.Sprintf("<%s@%s>", hex.EncodeToString(randBytes(12)), domain(c.From)))
	h("MIME-Version", "1.0")
	h("Content-Type", "text/plain; charset=utf-8")
	h("Content-Transfer-Encoding", "quoted-printable")
	h("Auto-Submitted", "auto-generated")
	b.WriteString("\r\n")
	qp := quotedprintable.NewWriter(&b)
	_, _ = qp.Write([]byte(strings.ReplaceAll(strings.ReplaceAll(body, "\r\n", "\n"), "\n", "\r\n")))
	_ = qp.Close()
	return b.Bytes()
}

func domain(addr string) string {
	if i := strings.LastIndexByte(addr, '@'); i >= 0 {
		return addr[i+1:]
	}
	return "localhost"
}

func randBytes(n int) []byte {
	b := make([]byte, n)
	_, _ = rand.Read(b)
	return b
}
