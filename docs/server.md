# How the server works

One Go program without external packages. State lives in memory; accounts, links and daily totals are small files in
`RADIOZA_DATA`.

## Relay (`server/relay`)

- **One hub per station.** The first listener opens the connection; later listeners share it. A hub without listeners
  closes after `RADIOZA_IDLE` (20 minutes).
- **Ring buffer.** About 30 seconds of audio, sized from the station's bitrate. A new listener gets 12 seconds at once,
  starting at an MP3 or AAC frame, then live audio.
- **Resume.** Every response carries `X-Radioza-Epoch` and `X-Radioza-Pos`. A client that sends them back continues from
  the same byte while it is still in the buffer.
- **Reconnects.** 15 seconds without data means a new connection. Listeners stay connected for up to 60 seconds.
- **Freezing stations.** Some stations send a few kilobytes and then stop. The hub then opens a new connection every
  second and joins the pieces where their bytes match (`stitch.go`).
- **HLS.** Segments (AAC, MP3, MPEG-TS) are read one after another and passed on as one stream (`hls.go`, `ts.go`).
- **Warm-up.** Clients ask the server to connect the next stations in the queue, so skipping is quick.

Station addresses that resolve to private networks are refused.

## Song titles

ICY metadata is taken out of the audio. `CleanTitle` drops advertising, station names and broken values. The last titles
of each station are kept as its history (`server/songs`).

## Dead stations

When a client has tried every stream of a station and failed, it reports that. A station that failed at least three times
over 30 minutes is hidden from the lists until it plays for someone, or for 7 days (`server/health`).

## Duplicates

Every 72 hours the server reads the catalogue, opens suspicious entries (headers only) and groups those that lead to the
same stream (`server/same`). The lists then show one of them. The first check starts two minutes after the first launch.

## Station pages

`/<country>` and `/<country>/<station>` are pages with a title, description and links for search engines and previews
(`server/pages`, `server/links`). A link never changes once given. They are listed in `/sitemap.xml`.

## Statistics and privacy

- A listen counts after 10 minutes per day. Several connections of one listener to one station count as one. Only daily
  totals per station are stored.
- Listener ids are kept as hashes with a salt that is replaced every day.
- `POST /v1/qos` collects start times and stalls per station, without listener ids.

## Code map

| Path | What |
|---|---|
| `cmd/radioza` | `main.go` start-up and settings, `app.go` routes and access, then one file per subject |
| `relay` | Hubs, buffers, frames, ICY, HLS, stitching |
| `stations` | Radio Browser lookups, playlists, HTTP client |
| `accounts` | Accounts, sessions, library, public playlists |
| `health`, `same`, `quality`, `listens`, `songs` | Dead stations, duplicates, quality, statistics, history |
| `links`, `pages` | Short links and pages for search |
| `mail` | Sending e-mail |
| `jsonfile` | Safe reading and writing of the data files |

Settings for operators are in [selfhost.md](selfhost.md#settings). For development there are also `RADIOZA_ADDR`,
`RADIOZA_DATA`, `RADIOZA_WEB`, `RADIOZA_SERVE_WEB=1`, `RADIOZA_BUFFER`, `RADIOZA_BURST`, `RADIOZA_IDLE`,
`RADIOZA_ALLOW_PRIVATE=1` (stations on private addresses) and `RADIOZA_MAIL_DEV_DIR` (write e-mails to files).
