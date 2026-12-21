// radioza – stočių relėjus su buferiu ir „kas groja“ (docs/server.md, docs/api.md).
package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"syscall"
	"time"
	_ "time/tzdata"

	"radioza/server/accounts"
	"radioza/server/health"
	"radioza/server/links"
	"radioza/server/listens"
	"radioza/server/mail"
	"radioza/server/pages"
	"radioza/server/quality"
	"radioza/server/relay"
	"radioza/server/same"
	"radioza/server/songs"
	"radioza/server/stations"
)

var version = "dev"

func mailer() *mail.Mailer {
	return mail.New(mail.Config{
		Host:     os.Getenv("RADIOZA_SMTP_HOST"),
		Port:     envInt("RADIOZA_SMTP_PORT", 587),
		User:     env("RADIOZA_SMTP_USER", "noreply@radioza.lt"),
		PassFile: env("RADIOZA_SMTP_PASSWORD_FILE", "/etc/radioza/smtp-password"),
		From:     env("RADIOZA_MAIL_FROM", "noreply@radioza.lt"),
		FromName: "RadioZA",
		ReplyTo:  env("RADIOZA_MAIL_REPLY_TO", "info@radioza.lt"),
		DevDir:   os.Getenv("RADIOZA_MAIL_DEV_DIR"),
	})
}

func main() {
	log := slog.New(slog.NewTextHandler(os.Stderr, &slog.HandlerOptions{Level: slog.LevelInfo}))
	// `radioza mailtest <adresas>` – bandomasis laiškas (SMTP slaptažodžio patikrinimas).
	if len(os.Args) == 3 && os.Args[1] == "mailtest" {
		err := mailer().Send(os.Args[2], "RadioZA bandomasis laiškas",
			"Sveiki,\n\ntai RadioZA serverio bandomasis laiškas – laiškų siuntimas veikia.\n\nRadioZA · https://radioza.lt\n")
		if err != nil {
			log.Error("laiškas neišsiųstas", "klaida", err)
			os.Exit(1)
		}
		log.Info("laiškas išsiųstas", "kam", os.Args[2])
		return
	}
	// `radioza samescan <failas>` – vienkartinė dublių peržiūra į failą (bandymui, serverio neliečia).
	if len(os.Args) == 3 && os.Args[1] == "samescan" {
		c := stations.Client(false)
		if err := same.New(same.Config{File: os.Args[2], Client: c, Catalog: stations.NewResolver(c).Catalog, Log: log}).Scan(context.Background()); err != nil {
			log.Error("dubliai", "klaida", err)
			os.Exit(1)
		}
		return
	}
	data := env("RADIOZA_DATA", "/var/lib/radioza")
	key, err := loadKey(data)
	if err != nil {
		log.Error("raktas", "klaida", err)
		os.Exit(2)
	}
	trustProxy = os.Getenv("RADIOZA_TRUST_PROXY") == "1"
	addr := env("RADIOZA_ADDR", "127.0.0.1:8090")
	idle, err := time.ParseDuration(env("RADIOZA_IDLE", "20m"))
	if err != nil {
		log.Error("RADIOZA_IDLE", "klaida", err)
		os.Exit(2)
	}
	client := stations.Client(os.Getenv("RADIOZA_ALLOW_PRIVATE") == "1")
	loc, err := time.LoadLocation(env("RADIOZA_TZ", "Europe/Vilnius"))
	if err != nil {
		log.Error("laiko juosta", "klaida", err)
		os.Exit(2)
	}
	stats := listens.New(listens.Config{
		Dir: data + "/listens",
		Min: time.Duration(envInt("RADIOZA_LISTEN_MIN", 10)) * time.Minute,
		Loc: loc, Log: log,
	})
	if err := stats.Load(time.Now()); err != nil {
		log.Error("statistika", "klaida", err)
	}
	acc, err := accounts.Open(data + "/accounts")
	if err != nil {
		log.Error("paskyros", "klaida", err)
		os.Exit(2)
	}
	resolver := stations.NewResolver(stations.Client(false))
	lk, err := links.Open(data+"/links.json", 500_000)
	if err != nil {
		log.Error("nuorodos", "klaida", err)
		os.Exit(2)
	}
	hl := health.New(health.Config{File: data + "/health.json", Log: log})
	if err := hl.Load(); err != nil {
		log.Error("stočių būklė", "klaida", err)
	}
	var a *app
	sm := same.New(same.Config{File: data + "/same.json", Client: stations.Client(false), Catalog: resolver.Catalog, Log: log,
		Done: func(all []stations.Station, g [][]string) { a.catalogDone(all, g) }, Need: func() bool { return a.index() == nil }})
	if err := sm.Load(); err != nil {
		log.Error("dubliai", "klaida", err)
	}
	sg := songs.New(songs.Config{File: data + "/songs.json", Log: log})
	if err := sg.Load(); err != nil {
		log.Error("dainų istorija", "klaida", err)
	}
	qs := quality.New(quality.Config{Dir: data + "/quality", Loc: loc, Log: log})
	if err := qs.Load(time.Now()); err != nil {
		log.Error("stočių kokybė", "klaida", err)
	}
	a = &app{
		key: key, sess: newSessions(key), started: time.Now(), log: log, listens: stats, accounts: acc, health: hl, links: lk, quality: qs, same: sm, pagesFile: data + "/pages.json",
		songs: sg,
		mail:  mailer(), site: strings.TrimSuffix(env("RADIOZA_SITE", "https://radioza.lt"), "/"),
		noSignup: os.Getenv("RADIOZA_SIGNUP") == "0",
		webRoot:  env("RADIOZA_WEB", "/var/www/radioza"), resolver: resolver,
		hubs: relay.NewHubs(relay.Config{
			BufferSec: envInt("RADIOZA_BUFFER", 30),
			BurstSec:  envInt("RADIOZA_BURST", 12),
			Idle:      idle,
			MaxHubs:   envInt("RADIOZA_MAX_STATIONS", 300), // ~0,6–1 MB stočiai
			Client:    client,
			Log:       log,
			Observer:  qualityObs{qs},
			OnTitle:   func(id, title string) { sg.Add(id, title, time.Now()) },
		}, resolver),
	}

	if x, err := pages.Load(a.pagesFile); err == nil {
		a.pages.Store(x)
	} else if !os.IsNotExist(err) {
		log.Error("puslapių rodyklė", "klaida", err)
	}

	h := withLang(a.routes())
	if os.Getenv("RADIOZA_SERVE_WEB") == "1" {
		h = a.serveWeb(h)
	}
	srv := &http.Server{Addr: addr, Handler: h, ReadHeaderTimeout: 10 * time.Second, IdleTimeout: 2 * time.Minute}
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()
	go func() {
		<-ctx.Done()
		sctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_ = srv.Shutdown(sctx)
	}()
	go func() {
		t := time.NewTicker(30 * time.Second)
		defer t.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case now := <-t.C:
				stats.Tick(now)
				hl.Tick(now)
				qs.Save()
				sg.Save()
			}
		}
	}()
	go sm.Run(ctx)
	log.Info("radioza paleistas", "versija", version, "adresas", addr)
	err = srv.ListenAndServe()
	stats.Close(time.Now())
	hl.Save()
	qs.Save()
	sg.Save()
	if err != nil && !errors.Is(err, http.ErrServerClosed) {
		log.Error("serveris", "klaida", err)
		os.Exit(1)
	}
}

func env(k, def string) string {
	if v := os.Getenv(k); v != "" {
		return v
	}
	return def
}

func envInt(k string, def int) int { return atoi(os.Getenv(k), def) }

func atoi(s string, def int) int {
	if n, err := strconv.Atoi(s); err == nil && n > 0 {
		return n
	}
	return def
}
