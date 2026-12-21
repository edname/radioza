# Accounts and playlists

An account is an e-mail address and a password of at least 8 characters. It keeps favourites, playlists and recently
played stations the same on the web and in the app. Listening works without one.

## Merging

Each entry has the time `t` of its last change; the newer version wins. A deletion is also an entry (`del: true`), so
another device does not bring the station back. Signing in merges what is on the device with the account. Signing out
clears the device; the account keeps everything.

## Security

- Passwords: PBKDF2-SHA256 with 600,000 iterations and a random salt.
- Session and password-reset tokens are random; only their SHA-256 is stored. A reset link works once, for one hour.
- More than 10 failed attempts from one address in 15 minutes are refused.
- The web session is an `HttpOnly` cookie, and account requests must come from the server's own site.
- E-mail addresses are not verified at sign-up.

Files are in `<data>/accounts`: `users.json`, `sessions.json` and one library file per user.

## Public playlists

Playlists are private until their owner makes them public. Others see the chosen name, never the e-mail address, and can
follow the playlist. There is no moderation tool: the operator of a server is responsible for what is public on it.

## Deleting an account

Deleting needs the password and removes the account, its library, public playlists, follows and sessions for good.
