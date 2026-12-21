# Run your own RadioZA server

RadioZA has a default server, radioza.lt, but nothing ties you to it. Run this one, open **Settings → Server → Your own
server** in the Android app (0.37 or later) and type its address. The web player comes with the server.

What the server does: keeps a buffer of every station being played (fast start, no dropouts), shows song titles, stores
accounts, favourites and playlists. The station catalogue comes from [Radio Browser](https://www.radio-browser.info).

You need Docker and this repository. The server is one small Go program with no database.

## At home

```bash
docker compose up -d --build
```

Open `http://<address of that computer>:8090`. In the app type the same address, e.g. `192.168.1.5:8090`.
The app allows plain http only for local addresses.

## On the internet

Point a domain at the server, open ports 80 and 443, and put this in a file named `.env`:

```
DOMAIN=radio.example.com
RADIOZA_SITE=https://radio.example.com
RADIOZA_BIND=127.0.0.1
RADIOZA_TRUST_PROXY=1
```

```bash
docker compose --profile https up -d --build
```

Caddy gets the HTTPS certificate by itself. In the app type `radio.example.com`.

**Create your account first, then set `RADIOZA_SIGNUP=0`** and run the command again – otherwise anyone can sign up.
Listening does not need an account, so anyone who knows the address can still play stations through your server.

## Settings

| Variable | Default | Meaning |
|---|---|---|
| `RADIOZA_SITE` | `http://localhost:8090` | Public address, used in links and e-mails |
| `RADIOZA_SIGNUP` | `1` | `0` – no new accounts |
| `RADIOZA_MAX_STATIONS` | `300` | Stations buffered at once (about 1 MB of memory each) |
| `RADIOZA_TRUST_PROXY` | `0` | `1` only behind your own reverse proxy: take the visitor's address from `X-Forwarded-For` |
| `RADIOZA_TZ` | `UTC` | Time zone for daily statistics |
| `RADIOZA_KEY` | created on first start | Admin key for `/v1/stats` and `/v1/quality`, kept in `/data/key` |

Password-reset e-mails are off until you set `RADIOZA_SMTP_HOST`, `RADIOZA_SMTP_PORT`, `RADIOZA_SMTP_USER`,
`RADIOZA_SMTP_PASSWORD_FILE`, `RADIOZA_MAIL_FROM` and `RADIOZA_MAIL_REPLY_TO` for the `radioza` service.

## Traffic, updates, backup

- One listener uses as much traffic as the station's stream: 128 kbps is about 58 MB an hour, in and out.
- Update: `git pull`, then the same `docker compose … up -d --build`.
- Everything worth keeping is in the `radioza` volume (`/data`).
- Moving from another server: change the server in the app and sign in there – favourites and playlists on the phone
  are copied to the new account.
