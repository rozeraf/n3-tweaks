# n3-tweaks

Android app (Kotlin + Compose) for the user's Nothing Phone (3) (A024, Android 17, no root). Talk to the user in Russian; UI strings live in `values` (English, default) and `values-ru` (polite «вы»); change both.
All privileged work is shell commands run through Shizuku (`Sh.run`); the app must keep working from plain `adb shell` logic.

- `Parse.kt` parses dumpsys output; samples live in `ParseTest`. Change both together when a firmware changes the format.
- `Games.kt`: 120 fps = `cmd game set --fps 120 <pkg>`, undo = `cmd game reset <pkg>`. New games are found by a periodic JobScheduler job
  (15 min, persisted) on purpose: no resident process. It does not touch Shizuku when nothing changed.
- `Tweaks.kt`: battery settings (old value is saved and restored) and the list of packages that are safe to disable.
  The refresh rate follows `global display_refresh_rate_mode` (0 auto, 1 high, 2 standard); writing `peak_refresh_rate` does nothing on this firmware.
- `Changes` journals disabled and limited apps for "undo everything"; any new tweak must be covered by `restoreAll()`.
- The 60 Hz tweak and the junk list are only for Phone (3) (`IS_PHONE3`).
- Design: Material 3 with the system's colours and light/dark, black background in dark; Nothing's character only in the dot font
  (read from the firmware, never bundled) and the dot bar.
- Release key: `~/.android/n3-tweaks.jks` + `.pass`, outside the repo. Never print or commit the password.
- No "free RAM" button: the Memory tab shows states and acts on one app at a time. System apps cannot be stopped from the app.
- Compile to `speed-profile`, not `speed`: cold launches are faster with it on this phone (measured 2026-12-16), and Android does it itself on the charger.
- Open work, including what blocks giving the app to other people, is in `TODO.md` (local, not in git).
- Judge a game's FPS only while the user plays: idle menus render 60.
- `README.md` is English, `README.ru.md` is the same in Russian: change both.
- SemVer, the version lives in `gradle.properties` (`appVersion`). Note user-visible changes under `[Unreleased]` in `CHANGELOG.md`.
- A pushed tag `vX.Y.Z` makes the GitHub release (`.github/workflows/release.yml`); the tag must match `appVersion`. Tag only when the user asks.

## Scripts
- `scripts/build.sh` — run unit tests, build `out/n3-tweaks.apk`
- `scripts/icon.py` — draw the launcher icon and `docs/logo.svg`
