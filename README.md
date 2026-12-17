<p align="center"><img src="docs/logo.svg" width="128" alt="N3 Tweaks"></p>

# N3 Tweaks

[Русский](README.ru.md)

Statistics and tweaks for Nothing Phone (3) **without root**: battery, memory, 120 FPS in games and
preinstalled apps. [Shizuku](https://shizuku.rikka.app/) gives it the rights to change settings.

An independent app, not connected with Nothing. It collects nothing and has no internet access.

## What it does

| Tab | What it does |
|---|---|
| **Battery** | Use since the last charge with the screen on and off, what uses the battery, what keeps the phone awake, and tips. Tweaks: 60 Hz screen, turn off Always-on Display, turn off wireless debugging. |
| **Memory** | How much each app takes: in use, in the background, cached, system. Apps you installed can be stopped or limited in the background. |
| **Games** | Lifts the firmware's 60 FPS limit, for all games or one by one. New games are picked up automatically. |
| **System** | Turns off preinstalled apps you do not need (nothing is deleted), prepares apps to start faster without waiting for Android to do it, and undoes everything the app changed with one button. |

The interface is in English and Russian. Colours and the light or dark theme follow the system.

There is no "clean memory" button on purpose: Android unloads cached apps by itself when it needs the memory.

## Installation

1. Install and start Shizuku (the app will help if you do not have it).
2. Install the APK from [releases](../../releases/latest).
3. Open N3 Tweaks and allow access to Shizuku.

Needs Android 13+. Tested only on Nothing Phone (3) (A024, Android 17). On other models the app warns you and
hides the 60 Hz tweak and the list of preinstalled apps, because they are made for the Phone (3) firmware.

120 FPS is off by default. Turn it on in the Games tab.

**Before you uninstall** N3 Tweaks, tap System → Undo: the system settings will not go back by themselves.

## How it works

- **120 FPS** is `cmd game set --fps 120 <package>`, undone with `cmd game reset <package>`. If a game limits
  itself to 60 FPS, this does not change it.
- **New games** are found by a periodic Android job every 15 minutes. Nothing runs all the time.
  Shizuku has to be running.
- **Battery tweaks** remember the previous value and bring it back when you turn them off.
- **Statistics** come from `dumpsys batterystats` and `dumpsys meminfo`. The use per app is Android's own estimate.

## Building

You need JDK 17+ and the Android SDK (platform 35, build-tools 35).

```sh
scripts/build.sh   # tests and build → out/n3-tweaks.apk
```

Your own build is signed with your debug key, so it cannot be installed over a released version: uninstall that one first.

## Development

- Commits follow [Conventional Commits](https://www.conventionalcommits.org/); to check them:
  `git config core.hooksPath .githooks`
- Versions follow [SemVer](https://semver.org/), `appVersion` in `gradle.properties`; `versionCode` is derived
  from it (`1.2.3` → `10203`).
- GitHub Actions runs the tests and the build on every push to `dev` and `main`.

To release: change `appVersion`, add a `[X.Y.Z] - date` section to `CHANGELOG.md`, commit and push the tag
`vX.Y.Z`. Actions checks that the tag matches `appVersion`, builds and signs the APK and publishes the release with
the text from the changelog.

## License

[MIT](LICENSE)
