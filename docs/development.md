# Building and testing

## Server

Go 1.24 or later.

```bash
cd server && go vet ./... && go test ./...
```

```bash
cd server && RADIOZA_KEY=local-test-key-123 RADIOZA_ADDR=127.0.0.1:8091 RADIOZA_DATA=/tmp/radioza RADIOZA_SITE=http://localhost:5174 go run ./cmd/radioza
```

## Web

Node 22. The development server passes `/v1` to the address in `RADIOZA_API`.

```bash
cd web && npm ci && RADIOZA_API=http://127.0.0.1:8091 npm run dev
```

```bash
cd web && npm run check && npm run build
```

Texts are written in pairs: `t('Groti', 'Play')`.

## Android

JDK 21 and the Android SDK (platform 36). Put the SDK path in `android/local.properties` as `sdk.dir=…`.

```bash
cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug
```

- The app contains no key: it opens a session with the server, like a browser.
- `-Pradioza.base=https://radio.example.com` changes the default server of your build.
- Your build is signed with your own key, so it cannot update an app installed from our releases. Uninstall that first, or
  change `applicationId`. If you publish your own version, change it in any case.

### Releases

Every version is a [GitHub release](https://github.com/edname/radioza/releases) with a tag (`v0.38`), notes and one APK,
built from the tagged commit. Raise `versionCode` and `versionName` in `android/app/build.gradle.kts` and
`RadioBrowser.USER_AGENT` first. GitHub is the only place the app is published; Obtainium
reads the same releases. `https://radioza.lt/android/latest.json` only tells installed apps that a new version exists.

Android Auto can be tried on an emulator without a car:

```bash
adb shell am start -n lt.androidaz.worldradio/lt.radioza.auto.AutoProbeActivity --es node root
```

Icons are Lucide SVG files converted with `tools/lucide-to-vector.py`.
