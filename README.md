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
> **Test before any live show** – see the hardware status below.

## About this project

StageDeck is a **small hobby project, built for my own theatre setup**. It is only developed
**every now and then**, so expect slow replies. Ideas, bug reports and pull requests are welcome.

**Want to take it over?** If you would like to run this project yourself, I am happy to hand it over
(repository, releases, everything) – just open an issue and let's talk. Contributing regularly is
also welcome; no formalities.

## Features (v0.2)

**Simple by default** – make a button, pick channels (`1,2-5,7`), tap it. **Powerful when needed:**

- Auto-discovery of the console (UDP broadcast) or manual IP; live state from the desk (changes on the console show up immediately)
- Pages of buttons; **drag & drop** to arrange, resizable (wide) buttons; edit mode is separate from play mode
- **Mute** any set of channels / DCAs / busses together (toggle, always mute, always unmute); several actions per button (macros)
- **Fader levels**: set a channel to a stored level (taken live from the console), optionally **faded** over 1–10 s.
  Two buttons for the same channel work like a switch (e.g. two people sharing a mic) and show which level is active
- **Level steps**: +/- dB buttons (e.g. main fader); hold to repeat
- **Long press = second action**, or **hold-to-fire** protection for risky buttons (scene recall, "mute all")
- **Fader tile**: a wide tile with a live level bar and dB readout. Drag sideways to move the fader *relatively* (it never jumps), it clicks at 0 dB, double-tap returns to 0 dB (max. ~25 updates/s)
- **Wait** action (sequences such as fade down → wait 3 s → mute) and **take levels from console**: records the current levels of chosen channels as a one-tap look
- **Page switch** button (e.g. a "Home" button, or jump to act 2), **duplicate** button, **channel picker** by name instead of typing numbers
- Scene recall (project + scene file name)
- English UI with German translation (follows the device language); About screen with version, license and AI note
- **Mixer mode**: classic channel strips (channels, DCAs, busses) with name, fader and mute next to the **Dashboard** of shortcut pages
- **Diagnostics** (About): saves the console's full parameter list and recorded parameter changes to a file, to add EQ / FX / aux-send support based on real names
- Keeps Wi-Fi in low-latency mode while the app runs
- **Lock** (show mode): hides Edit and Disconnect so nobody rebuilds a page mid-show; long-press the lock to unlock
- Backup / restore all pages as a file
- Demo mode (simulated console) to try the UI without a mixer

Planned: EQ / FX views, copying the main mix to in-ear (aux) mixes, meters. These need parameter names from a real console – use *About → Diagnostics*.

> **Hardware status:** basic connection and muting were tested by the author on a StudioLive 32SC.
> Levels, fades, steps, the fader tile and scene recall are newer and **not yet verified on hardware** – test before a show.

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
