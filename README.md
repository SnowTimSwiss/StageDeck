# StageDeck

A fast, Stream-Deck-style **Android controller for PreSonus StudioLive Series III** mixers
(developed for a StudioLive 32SC), built for theatre use: big buttons that mute/unmute
groups of channels or DCAs in one tap, with state shown live from the console.

> **Unofficial community project.** Not affiliated with, authorised or endorsed by PreSonus / Fender
> Musical Instruments. "PreSonus", "StudioLive" and "Universal Control" are trademarks of their
> respective owners. The network protocol (UCNET) is undocumented and was reverse-engineered by the
> community; use at your own risk.
>
> **Built with heavy AI assistance** – see [AI_DISCLOSURE.md](AI_DISCLOSURE.md).
> **Not yet tested on real hardware.** Test before any live show.

## About this project

StageDeck is a **small hobby project, built for my own theatre setup**. It is only developed
**every now and then**, so expect slow replies. Ideas, bug reports and pull requests are welcome.

**Want to take it over?** If you would like to run this project yourself, I am happy to hand it over
(repository, releases, everything) – just open an issue and let's talk. Contributing regularly is
also welcome; no formalities.

## Status: Phase 1 (MVP)

- Auto-discovery of the console (UDP broadcast, port 47809) and manual IP
- Live mute state and channel names from the console (changes on the desk show up immediately)
- Configurable button grids, several pages; **drag & drop** to arrange and **resizable** (wide) buttons
  - one button = any set of channels/DCAs, e.g. `5, 15, 20-25`
  - toggle / always-mute / always-unmute, several actions per button (macros)
  - recall a scene (project + scene file name)
  - status colour/ring comes from the *real* console state (on / off / partially / unknown)
- Edit mode is separate from play mode, so nothing changes by accident during a show

Planned later: audio presets (Phase 2), full mixer (Phase 3).

## Tech

Kotlin + Jetpack Compose, no cross-platform runtime (small APK, fast on older tablets).

| Module | Contents |
| --- | --- |
| `core` | Pure Kotlin/JVM: UCNET framing, UBJSON/zlib sync parser, state reducer, discovery, TCP client, deck data model, button logic. Unit-tested without Android. |
| `app`  | Compose UI, ViewModel, wiring. |

Min Android 8.0 (API 26). Works on LineageOS.

## Build

```bash
./gradlew test                # protocol, logic and UI tests (no device needed)
./gradlew :app:assembleDebug  # APK in app/build/outputs/apk/debug/
```

Needs JDK 17+ and the Android SDK (`ANDROID_HOME`).

## Releases / signing

Publishing a GitHub release runs `.github/workflows/release.yml`, which builds the APK and attaches it.
To get APKs that can update each other, create a keystore **once** and store it as repository secrets:

```bash
keytool -genkeypair -v -keystore stagedeck.jks -alias stagedeck -keyalg RSA -keysize 4096 -validity 36500
base64 -w0 stagedeck.jks   # -> secret KEYSTORE_BASE64
```

Secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Keep the keystore backed up
and never commit it. Without the secrets the workflow still produces an installable APK, signed with a debug key.

## Network notes

Console and tablet must be in the same network. The app pins itself to Wi-Fi so Android doesn't switch
to mobile data when the mixer network has no internet.

## Credits

Protocol knowledge from [`featherbear/presonus-studiolive-api`](https://github.com/featherbear/presonus-studiolive-api) (its `package.json` declares MIT – verify).
Licensed under the [MIT License](LICENSE). Dependencies (Kotlin, Jetpack Compose, kotlinx, Reorderable) are Apache-2.0.
