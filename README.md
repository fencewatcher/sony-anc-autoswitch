# Sony ANC Auto-Switch

Local control for the **Sony WH-1000XM6** without Sony | Sound Connect, a Sony
account, or an `INTERNET` permission: noise control that follows what you are
doing, a 10-band EQ editor, multipoint control, and a readout of what the
headset is actually doing. The interface takes its colour from the cover of
whatever is playing.

The app speaks the reverse-engineered Sony **MDR v2** protocol over Bluetooth
RFCOMM. It is XM6-only; an XM5 is refused by name.

![version 4.4](https://img.shields.io/badge/version-4.4-blue)

## 4.4.1

Fixes from a full pass over the app.

- **Reboots and updates:** if the service was running, it starts again by
  itself. Before, it stayed off until the app was opened.
- **Refresh after an error** (on Home) now actually reconnects. Before, it did
  nothing once the connection had failed with an error.
- **Bluetooth permission:** losing the permission while running shows a
  message instead of crashing. Devices explains the missing permission and has
  an **Allow** button, instead of saying no headphones are paired. The paired
  list refreshes each time you open Devices.
- **Frame log:** headset frames are coloured as sent and received again, and a
  **Share** button exports the log as text. Raw sends report "not connected"
  instead of "Sent" when there is no link.
- **Confirmation:** unpairing a multipoint device, powering off from Devices
  and deleting a routine all need a second tap.
- **Routines** can be reordered with up and down arrows. The first match wins,
  so order matters. Leaving the editor with unsaved changes asks first. Tap a
  time to pick it directly; − and + still step by 15 minutes.
- **Quick Access** moved from Routines to Sound, with the other headset
  settings.
- **Battery:** the graph and the Home sparkline no longer zigzag between the
  phone's coarse readings and the headset's exact ones. The sparkline is
  spaced by time. When disconnected, the Home card says how old the level is.
- **Smaller fixes:** Back on Sound, Devices or Routines returns to Home before
  leaving the app. The battery screen no longer goes blank while it closes.
  The notification shows the connection state while automations are paused.

## 4.4.0

**Battery.** The estimate appears from the first reading. At first it uses
the drain measured on earlier charges in the same noise mode, or the XM6's
rated 30 h with noise cancelling and 40 h with it off. Each 1% step during
listening refines it. After about 45 minutes and a 3% drop, it switches to a
fit over the current charge alone. Short runs no longer swing between
extremes. Time when the headset was off or out of range does not count as
listening.

Charges are detected when the headset is charged while disconnected. A
reconnect at a higher level starts a new discharge segment. The app compares
each reading only with the previous reading from the same source, so
alternating system and MDR readings no longer hide a charge. Plugging in or
unplugging at the same level is stored. The Battery screen shows the last
charge and marks inferred charges on the graph. **Reset battery history** at
the bottom of the screen deletes stored readings for the headset after a
second tap.

**Now playing** is one compact row. The cover fills the card's height at the
left, over a blurred background made from the art. Swipe the card left for
the next track and right for the previous one; the buttons are gone to save
space. Screen readers get Next and Previous as actions.

**Connecting** waits 2.5 s after the headset's Bluetooth link appears before
it opens the control channel. A newly started XM6 refuses earlier attempts.
If the channel opens but the headset does not answer, the app closes it and
retries with backoff. The app checks for the headset every 10 s for two
minutes after start or disconnect. A phone that has just rebooted may connect
the headset before the app starts listening for it.

## 4.3.2

The app leaves Bluetooth transport and codec selection to the system.
It no longer requests the Android DUMP permission or reads Bluetooth service dumps.

**Sound → Headset controls** shows touch-panel and sidetone switches when
the headset identifies those settings.

The player adds previous and next for the phone or the active headset source.
Under **Sound**, adjust Speak-to-Chat sensitivity and timeout, switch call
gestures on or off, and choose a background music room size. Options depend
on headset readback. The new MDR commands still need hardware verification.
See [evidence and the XM6 test checklist](XM6-RESEARCH.md).

## What it does

- **Routines** — a rule binds one trigger to an ordered list of actions, with
  optional conditions (time window and days, worn state, battery level). Defaults:
  playback starts → noise cancelling, playback stops → ambient. Triggers:
  playback start/stop, headphones connect, put on / taken off, battery low, and
  on-device activity (still / walking / running / vehicle).
- **Playback source** — choose which apps count as "playback" for the
  start/stop triggers: any app, only the apps you pick (e.g. just Spotify), or
  everything except the apps you pick. Needs notification access, because
  Android only tells a normal app which app is playing through media sessions.
  Limits: apps that don't publish a media session can't be identified, and
  audio from another device on the headphones can't be tied to a phone app.
  *Only these* ignores both; *All but these* still counts audio it can't
  attribute unless a listed app is the one playing. Without access the app
  falls back to counting all audio rather than leaving the headset stuck.
- **Noise control** — NC / Ambient / Off, ambient level 1–20, voice
  passthrough, noise adaptive with Standard / High / Low sensitivity.
- **Equalizer** — presets plus a draggable curve for Custom, User 1 and User 2 (the only editable profiles the XM6 has).
  What you see is read back from the headset.
- **Audio** — DSEE (with the variant name the headset reports), BGM, cinema
  upmix, speak-to-chat, pause when taken off, voice
  guidance volume, auto power off, Quick Access slots.
- **Multipoint** — paired sources, switching, playback lock, unpair, pairing mode.
- **Now playing** — title, artist, album and cover. Names come from the
  headset's playback controller, so a laptop playing through the XM6 shows up;
  artwork and colours come from the phone's media session when the titles match.
- **Battery** — level, a time-to-empty estimate from the first reading, last charge, a reset, and a 24 h / 7 d / 14 d history
  with charging bands, tap-to-inspect and drain per noise mode.
- **Frame log** — every frame in and out, shareable as text, plus a raw-hex sender, under the
  Home menu.

## What 4.0 changed

4.0 is a rewrite of 3.x. The wire bytes that are verified on hardware are
unchanged; everything around them was rebuilt.

**Efficiency**

- The media monitor no longer polls `isMusicActive` every 200 ms on the main
  thread. Playback is event-driven (`AudioPlaybackCallback`, debounced).
- Battery history is an append-only CSV, not a 3000-sample JSON document
  rewritten on every reading. The old `battery_history.json` is imported once.
- The accelerometer runs in a 5 s burst every 15 s (step detector batched), and
  only while an enabled routine uses activity triggers. It used to run
  continuously at game rate.
- The now-playing monitor runs only while the UI is visible, not for the life
  of the process.
- The frame log is a fixed ring of raw bytes formatted on demand, and only wakes
  the UI while the log screen is open.
- The notification is rebuilt only when its content changes.
- One supervisor coroutine owns the connection. Broadcasts only wake it.
- No Material 3, no icon library (`material-icons-extended` alone was ~10 MB),
  and R8 shrinks the app code: the release APK is about 1.1 MB.

**Protocol and robustness** (see `PROTOCOL.md` §14 for detail)

- The link now reads the headset's ACKs and follows its sequence bit, and
  retransmits with the *same* sequence number only when neither ACK nor reply
  arrives. Before, ACKs were discarded, the bit was toggled blindly, and a
  retry could duplicate a SET.
- The decoder's buffer is bounded and resynchronises on the next start byte.
- Battery frames are checked for their subtype; wear changes arrive as a
  notification (`F5 00`) instead of only by polling.
- The voice-guidance SET reply (`0x47`) is accepted, so the value is no longer
  retried and re-read.
- The RFCOMM UUID is chosen from the device's cached SDP record rather than assumed.
- The "is the headset around?" check no longer relies on hidden Bluetooth APIs
  or on `BluetoothManager.getConnectedDevices` (which throws for A2DP/HFP).
- Several rule actions (voice passthrough, noise adaptive, sensitivity,
  ambient level) used to switch the headset into Ambient as a side effect.
  They now keep the current mode.

**Behaviour changes to know about**

- A rule on *Headphones disconnect* can never act — the link is gone when it
  fires — so the trigger is no longer offered. Old rules still load.
- The location permission was dropped; it was never needed.
- The battery-changed receiver is registered at runtime; a manifest receiver
  cannot receive that broadcast on API 26+.
- The RFCOMM channel-scan fallback was removed.

## Layout

```
app/src/main/java/com/fencewatcher/sonyanc/
├── protocol/   Framing, decoder, command builders, payload decoding. Pure Kotlin, unit-tested.
├── device/     RFCOMM, MdrLink (ACK-aware stop-and-wait), Headset (supervisor, rules), HeadsetState.
├── rules/      Rule model, JSON store, condition evaluation.
├── data/       Prefs, battery history + estimator, now-playing, playback and activity monitors, cover colours.
├── service/    Foreground service: lifecycle and notification only.
└── ui/         Jetpack Compose (foundation only): theme, components, one file per screen.
app/src/debug/ A demo headset and canned tracks for exercising the UI on an emulator.
```

`Headset` is a process singleton exposing one `StateFlow<HeadsetState>`; the
service and the activity observe the same flow. `HeadsetState.reduce` is a pure
function of decoded events.

## Building

JDK 17 and the Android SDK are required. `build-local.sh` finds a Homebrew JDK 17
and command-line tools if present:

```bash
./build-local.sh assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./build-local.sh assembleRelease        # unsigned, R8-shrunk
./build-local.sh testDebugUnitTest      # 65 unit tests
```

### Trying the UI without headphones

A debug build can swap in a fake headset and generated covers:

```bash
adb shell am start -S -n com.fencewatcher.sonyanc/.MainActivity \
  --ez demo true --ei track 1 --ei tab 1
# track: 0-2 canned covers, -1 nothing playing; tab: 0 Home 1 Sound 2 Devices 3 Routines
# --es overlay battery|log      --es link waiting|stopped|error
```

The demo code lives in `src/debug` and is not part of release builds.

## Installing

1. Pair the headphones in Android's Bluetooth settings.
2. Install the APK and open the app; allow Bluetooth and notifications.
3. Press **Start service** (or pick the headphones on **Devices**).
4. For cover art and colours, grant notification access when asked. Rules do not need it.

While the headphones are off or away the service waits without opening sockets
and wakes on the system's connection broadcast. *Power off* from the app latches
it into waiting until the next real connection.

## Verification status

- **Unit tests (70):** framing, every payload decoder against the captured
  frames from earlier hardware sessions, the link against a fake headset
  (alternating sequence, same-sequence retransmit, ACK handling, ACK-less
  fallback, table mismatch, close), rules, battery estimator, cover colours.
- **Emulator:** the 4.3.0 debug demo controls and signed release upgrade from
  4.2.0 were exercised on Android 14. Hardware checks remain open for all
  [new XM6 commands](XM6-RESEARCH.md).
- **Not yet run on a real XM6:** the ACK-driven sequence handling, the new
  presence check, the UUID selection and the `F5 00` wear notification. The
  link keeps the old behaviour when it sees no ACKs, but this is the first thing
  to check on hardware — open the frame log and look at the ACK lines.

## What is deliberately absent

Firmware updates, 360 Reality Audio, music-service scenes, cloud settings,
analytics. Nothing leaves the phone.

## Credits

- [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) — original Sony protocol work.
- [mos9527/SonyHeadphonesClient](https://github.com/mos9527/SonyHeadphonesClient) — `libmdr`, the most complete byte layout reference.
- [ruimartins23/xm6-control](https://github.com/ruimartins23/xm6-control) — XM6 capture and a macOS reference implementation.
