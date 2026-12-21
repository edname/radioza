# RadioZA

World radio for the web, Android and Android Auto – with a server you can run yourself.

[radioza.lt](https://radioza.lt) · [Android app](#install-the-android-app) · [Run your own server](docs/selfhost.md)

![RadioZA web player](docs/img/web.jpg)

About 60,000 stations from the open [Radio Browser](https://www.radio-browser.info) catalogue, playlists that follow you
between phone and browser, and the title of the song that is playing. No ads and no third-party trackers.

## What makes it different

Most radio apps connect your phone straight to the station. RadioZA puts a small server in between:

- **Fast start.** The server keeps the last 30 seconds of every station being played and hands over 12 of them at once.
- **Survives bad reception.** After a dropped connection the Android app continues from the exact byte where it stopped.
- **One connection per station,** however many people listen. Audio is passed on as it is, never re-encoded.
- **Repairs difficult streams.** HLS becomes a plain stream; connections that freeze are replaced and stitched together.
- **Hides what does not work.** Dead stations and duplicates of the same radio disappear from the lists.

## Install the Android app

Android 10 or later. The app is published only as [GitHub releases](https://github.com/edname/radioza/releases/latest).

**With [Obtainium](https://github.com/ImranR98/Obtainium) (recommended).** It installs RadioZA straight from GitHub and
tells you about new versions:

1. Install [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest) on your phone.
2. [Add RadioZA to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/edname/radioza), or paste
   `https://github.com/edname/radioza` into **Add app → App source URL**.
3. Open RadioZA in the list and tap **Install**.

**By hand.** Download the APK from the [latest release](https://github.com/edname/radioza/releases/latest) and open it.

If you already have RadioZA, do not remove it: new versions install over the old one, and favourites and playlists stay.

## Choose your server

The app and the website use radioza.lt by default. In the Android app, **Settings → Server** lets you pick:

- **radioza.lt** – the default, nothing to set up;
- **your own server** – one command, see below;
- **no server** – stations play directly; no song titles from the server and no account.

```bash
docker compose up -d --build
```

This starts the server and the web player on port 8090. The [self-hosting guide](docs/selfhost.md) covers home use, a
public domain with HTTPS, and closing sign-ups.

## What is in this repository

| Folder | What | Built with |
|---|---|---|
| `server/` | Relay, accounts, playlists, statistics, station pages | Go, standard library only, no database |
| `web/` | Web player | Svelte 5, Vite |
| `android/` | Phone and Android Auto app | Kotlin, Android framework only, no libraries |

Documentation: [self-hosting](docs/selfhost.md) · [how the server works](docs/server.md) · [accounts and
playlists](docs/accounts.md) · [API](docs/api.md) · [building and testing](docs/development.md)

The user interface is in Lithuanian and English. Most comments in the code are in Lithuanian.

## State of the project

This is one person's fun project and it is offered as it is. Issues and pull requests are welcome, but nobody promises
an answer. If RadioZA stops being maintained, your own server keeps working, and you are free to take the code further.

Want to change something? [AGENTS.md](AGENTS.md) has the layout and the rules, for people and AI assistants alike.

## Licence

[GNU Affero General Public License v3.0](LICENSE). You may use, change and share RadioZA, also commercially. If you let
other people use a changed version, including over a network, you must offer them its source code. In that case, point
`SOURCE_URL` in `web/src/lib/support.ts` to your version.

Icons are from [Lucide](https://lucide.dev) (ISC, partly MIT) – see `android/third_party/lucide/LICENSE`. Station names
and logos belong to the stations.
