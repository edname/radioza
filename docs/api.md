# API

Everything is under `/v1`. `id` is a Radio Browser `stationuuid`. New fields may appear; incompatible changes get `/v2`.

## Access

Open a session first with `POST /v1/session` and send its `rz` cookie with every request. A browser must be on the
server's own site. `/v1/ping`, `/v1/session` and `/v1/top` need no session. The operator's key (`Authorization: Bearer …`)
also works and is required for `/v1/stats` and `/v1/quality`.

After signing in, the web gets the cookie `rzu`; an app that sends `X-Radioza-Client: <random id>` gets a `token` and
returns it as `X-Radioza-Session`. Errors are `{"error": "…"}` in the language of `X-Radioza-Lang: lt|en`.

## Listening

| Request | What |
|---|---|
| `GET /v1/stream/{id}` | Audio. `u` – a certain stream of the station; `epoch`, `pos` – continue after a break |
| `GET /v1/now?ids=a,b` | State and song of stations the server is holding, up to 100 |
| `GET /v1/events?ids=a,b` | The same as server-sent events, one `now` event per change |
| `POST /v1/warm` | `{"min":10,"stations":[{"id","u"}]}` – connect up to 20 stations in advance |
| `GET /v1/songs/{id}` | Up to 20 recent songs, newest first |
| `GET /v1/geek/{id}` | Inside of the relay for one station |

Answers of `/v1/stream`: 200 audio; 400 bad id; 404 unknown station; 409 `hls` – play it directly; 502 the station does
not work; 503 the server is full; 504 the station did not answer in 15 seconds.

To continue after a break, send the `X-Radioza-Epoch` of the last answer as `epoch`, and its `X-Radioza-Pos` plus the
number of bytes received as `pos`. `X-Radioza-Resumed: 1` means the audio continues exactly there.

## Catalogue helpers

| Request | What |
|---|---|
| `GET /v1/top?period=day\|week\|month&limit=50` | Most listened stations on this server |
| `GET /v1/dead` | `ids` of stations that do not work, `hls` of those the relay cannot carry |
| `GET /v1/same` | Groups of entries that are the same radio; ids are the first 13 characters |
| `GET /v1/link/{id}` | Short address of the station page |
| `POST /v1/health?id=…&ok=1\|0` | Report whether a station played |
| `POST /v1/qos?id=…&ev=start\|stall\|lower\|fail\|play` | Report listening quality |

## Accounts

| Request | Body | Answer |
|---|---|---|
| `POST /v1/account/register` | `{"email","password"}` | Profile and session; 409 already registered; 403 sign-ups closed |
| `POST /v1/account/login` | `{"email","password"}` | Profile and session; 401 wrong; 429 too many attempts |
| `POST /v1/account/forgot` | `{"email"}` | Always `{"ok":true}`; 503 e-mail is not set up |
| `POST /v1/account/reset` | `{"token","password"}` | As login |
| `POST /v1/account/logout` | – | `{"ok":true}` |
| `POST /v1/account/delete` | `{"password"}` | `{"ok":true}` |
| `POST /v1/account/name` | `{"name"}` | Name shown on public playlists |
| `GET /v1/account` | – | Profile, or 401 |
| `GET /v1/library`, `POST /v1/library` | Library of the device | Merged library |
| `GET /v1/playlists?q=&limit=50` | – | Public playlists |
| `GET /v1/playlists/{id}` | – | One public playlist with its stations |

The library format:

```json
{"favorites": {"<id>": {"t": 1796385484319, "station": {}}, "<id>": {"t": 1796385490000, "del": true}},
 "playlists": {"u1796": {"t": 1796385484319, "name": "Drum and bass", "public": true, "stations": []}},
 "recent":    {"<id>": {"t": 1796385484319, "station": {}}},
 "follows":   {"3751ec9964-u1": {"t": 1796385484319}}}
```

See [accounts.md](accounts.md) for how libraries are merged.
