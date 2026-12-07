# Sony ANC Auto-Switch

Local control for the **Sony WH-1000XM6**, without Sony | Sound Connect, a Sony
account, or an `INTERNET` permission: noise control that follows what you are
doing, a real EQ editor, multipoint control, and a live readout of what the
headset is actually doing.

The app speaks the reverse-engineered Sony **MDR v2** protocol over Bluetooth
RFCOMM. It is XM6-only: XM5 support was scrapped after the protocol paths could
not be verified against real hardware.

![version 3.3](https://img.shields.io/badge/version-3.3-blue)

## What it does

- **Auto ANC** — rules bind a trigger to an ordered action list. Defaults:
  playback starts → noise cancelling, playback stops → ambient.
  Triggers include playback, connect/disconnect, put on/taken off, battery low,
  and on-device activity (still / walking / running / vehicle).
- **Full manual control** — NC / Ambient / Off, ambient level 1–20, voice
  passthrough, noise adaptive with Standard / High / Low sensitivity.
- **10-band EQ** — presets plus a draggable curve for Custom and User 1/2.
  Everything shown is read back from the headset.
- **Audio features** — DSEE Extreme, BGM, upmix, speak-to-chat,
  pause-when-taken-off, voice guidance volume, auto power off.
- **Multipoint** — connected sources, active source switching, playback lock
  ("Fix Playback"), unpair, pairing mode.
- **Now playing card** — title, artist, album, album art and a gradient tint
  sampled from the cover. Track names come from the headset's playback
  controller, so it also works when a laptop or another source is playing;
  artwork/colour come from the phone media session when the title matches.
- **Battery** — live level, last-read age and a measured time-to-empty range.
  The 14-day history is bucket-averaged with labelled axes, charging bands,
  tap-to-inspect and per-mode drain. The estimate is recency-weighted,
  context-matched and blended with the previous discharge while a new segment
  is still young.
- **Frame log** — every TX/RX frame with a timestamp and table, reachable from
  the Home menu.

## Architecture

The rewrite separates four concerns instead of putting everything in one
foreground service:

```
app/src/main/java/com/fencewatcher/sonyanc/
├── protocol/          Pure Kotlin: framing, commands, payload codecs. Unit-tested.
├── device/            RFCOMM transport, MdrLink (stop-and-wait), HeadphoneController.
├── rules/             Rule model, JSON store, time/condition evaluation.
├── data/              Settings, battery history, media + activity monitors.
├── service/           Foreground service: lifecycle + notification only.
└── ui/                Jetpack Compose, one snapshot-driven screen per tab.
```

`HeadphoneController` is a process singleton created by `SonyAncApp`. It owns the
socket and publishes one `StateFlow<HeadphoneState>`. The service and the
activity both observe that flow; there is no broadcast-extras protocol to keep
in sync. `MdrLink` serialises every command, because the link is strictly
stop-and-wait, and acknowledges every incoming frame.

## Building

Requires JDK 17 and the Android SDK. On this host:

```bash
./build-local.sh assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio and use *Build → Build APK(s)*.

Unit tests (protocol framing, payload codecs, rule conditions):

```bash
./build-local.sh testDebugUnitTest
```

## Installing

1. Pair the headphones in **Settings → Bluetooth**.
2. Install the APK and open the app.
3. Pick the headphones on **Devices**, grant Bluetooth + notification access.
4. Press **Start service**. The foreground notification is the control surface
   when the app is not open.

The service waits — without opening RFCOMM sockets — when the headphones are
off or out of range, and wakes on the system's ACL-connected broadcast. It only
runs the short retry ladder after a link that was live drops while the headset
is still present. Bluetooth off/on is handled explicitly. The Powered off
action latches the service into waiting until the next real connection.

## Protocol notes

The short version:

- Two command tables, selected by the frame type: `0x0C` (T1, main) and `0x0E`
  (T2, peripheral + wear). Command bytes are shared; type bytes are disjoint.
- Strict stop-and-wait, one shared sequence bit across both tables.
- `reply = request + 1`, which is how replies are matched (SET acknowledgements
  are notifications under the next command byte).
- The XM6 noise-control subtype is `0x19`, not the `0x15`/`0x17` of older models.

`PROTOCOL.md` contains the byte-level reference, a confidence tag on every
claim, and the places where the published headers and the decompiled Sony app
are both wrong. `sony-app-re/` holds the longer reverse-engineering notes.

## Requirements

- Android 8.0+ (API 26)
- A paired Sony WH-1000XM6
- Bluetooth enabled

## What is deliberately absent

- **Firmware updates** — Sony-signed images and a model-specific flasher.
- **360 Reality Audio / immersive personalisation** — server-side, licensed.
- **Auto Play / music-service scenes** — server-delivered catalogue.
- **Cloud settings** — replaced by local prefs; nothing leaves the phone.
- **Analytics / telemetry** — none, by construction.

## Credits

- [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) — original
  Sony protocol reverse engineering.
- [mos9527/SonyHeadphonesClient](https://github.com/mos9527/SonyHeadphonesClient) —
  `libmdr`, the most complete byte layout reference.
- [ruimartins23/xm6-control](https://github.com/ruimartins23/xm6-control) — live
  XM6 capture and a macOS reference implementation.
