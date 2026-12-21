# Working on RadioZA

Rules for everyone who changes this code, people and AI assistants alike. Start with [README.md](README.md); details are
in [docs/](docs/).

## Where things are

| Path | What |
|---|---|
| `server/cmd/radioza` | Start-up (`main.go`), routes and access (`app.go`), handlers – one file per subject |
| `server/<package>` | One job each, see the code map in [docs/server.md](docs/server.md) |
| `web/src/lib` | State and logic, no markup |
| `web/src/components`, `web/src/views` | Reusable parts; one view per page |
| `android/…/lt/radioza` | `catalog`, `library`, `player`, `auto`, `ui`; one file per screen in `ui` |
| `docs/` | How it works now. History belongs in git |

Dependencies go one way in the app: `ui` and `auto` → `player` and `library` → `catalog`.

## Rules

- **No new dependencies.** The server uses the Go standard library, the app uses the Android framework, the web has only
  Svelte and Vite. Discuss first if you think one is needed.
- **Do not repeat code.** Look for an existing helper before writing one: `server/jsonfile`, `web/src/lib/text.ts`,
  `ui/Elements.kt`, `components/Shelf.svelte`, `components/FormCard.svelte`.
- **Keep files on one subject.** Split a file when it starts doing a second job.
- **Every text in both languages, side by side:** `t('Groti', 'Play')`, `Lang.t("Groti", "Play")`; server errors are
  translated in `lang.go`.
- **Existing comments are in Lithuanian; new ones may be in English.** Explain why, not what.
- **Old apps must keep working.** Fields may be added to the API but not changed or removed.
- **Users' data must survive updates.** Do not rename stored keys, files in `RADIOZA_DATA`, or `applicationId`.
- **radioza.lt is only the default.** Everything must also work on someone else's server and with no server at all.
- **Privacy.** Do not log or store listener ids, e-mail addresses or IP addresses beyond what docs/server.md describes.
- **Never commit** keys, passwords, `local.properties`, `.env`, signing files, or personal notes.

## Before you finish

Run the tests of the part you changed, see [docs/development.md](docs/development.md):

```bash
cd server && gofmt -l . && go vet ./... && go test ./...
```

```bash
cd web && npm run check && npm run build
```

```bash
cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug
```

Then try the change in the browser or on a device, add a test for logic that can break, and update `docs/` if behaviour,
settings or the API changed. In the pull request, say what you tested and what you did not.
