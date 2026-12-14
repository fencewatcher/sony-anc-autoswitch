# XM6 controls and hardware checks

## Starting point

At `dc49dc0` (4.2.0) the app already handled playback-driven ANC, ambient
level and voice focus, adaptive sensitivity, activity and wear routines,
10-band EQ, battery history, codec reporting, multipoint, Quick Access,
power, voice volume, DSEE and cinema upmix. It could toggle Speak-to-Chat
and background music, display metadata and relay play/pause. It already
asked for conversation parameters but offered no editor. Background music
always wrote a fixed room byte. The gesture-related notification was used
only as a reason to check wear.

The additions below come from static analysis. **The first LE Audio capture shows an unchanged preference. Successful switching remains unverified.** The app retains the existing noise writes,
playback filters, wear query, default rules and polling cadence. It probes
advertised settings and gesture status after connection routines and on manual refresh. Other new
traffic is driven by user edits or skips. There are no new permissions.

## Sources and method

[The Sony XM6 guide](https://helpguide.sony.net/mdr/2984/v1/en/contents/TP1001856857.html)
identifies user-facing settings. The [full guide](https://helpguide.sony.net/mdr/2984/v1/en/print.html)
describes call gestures and Speak-to-Chat. The public
[omarchy-headphones protocol notes](https://github.com/ncr/omarchy-headphones/blob/main/PROTOCOL.md)
support the MDR v2 framing approach on XM5. The model-specific starting
point here is the repository's [XM6 capture notes](PROTOCOL.md). Other
models' command values were not imported.

Sony Sound Connect 13.3.1, bundle build 130315109. Extract
`base.apk` from the supplied APKM, then `classes3.dex` and `classes4.dex` from the base. The
SDK's `dexdump -d classes4.dex` exposes the enum constructors, byteCode
accessors, serializers and parsers used below. Follow the byte argument,
which can differ from an enum's ordinal. The base has six DEX files. This
was a targeted review of the protocol paths, not an audit of every split.
The Sony files and disassembly are excluded from the project.

| Input | SHA-256 |
|---|---|
| APKM | `5d6a310c067b51c9a1917051fd65e9c2bb7d28064d542acff31a7d97699f34eb` |
| base.apk | `b30b5268bc8a3f553163ece84bd00c9586f6a5b73852b8589616ffba72ab8fbd` |
| wh-1000xm6-3.1.5.bin | `6bbc6f61d98d7e15a23763fbc88a3644a2f434321c77242541aa8336ec4c4f65` |

### Command evidence

All payloads here are T1. Class names below refer to
`com.sony.songpal.tandemfamily.message.mdr.v2` or to short DEX class names
specific to this build.

| Feature | Evidence | Expected behavior |
|---|---|---|
| Head gestures | `table1.system.param.SystemInquiredType`, `u20.a/b`, `eo0.z1$b.i`, `eo0.v1$b`, `OnOffSettingValue`, `EnableDisable` | `F2 0F` queries availability, `F6 0F` reads preference. Both flags use 00 for affirmative. `F8 0F 00/01` turns gestures on/off. Status is independent of preference. Subtype 10 is training. |
| Speak-to-Chat | `fo0.e` type 2 parser/writer, `DetectSensitivity`, `ModeOutTime` | `FA 0C` → `FB 0C s t`. `FC 0C s t` → `FD 0C s t`. Sensitivity 00/01/02 is auto/high/low. Timeout 00/01/02/03 is fast/mid/slow/none. Type 1 has a different layout. Exact seconds per choice are unconfirmed. |
| Background music | `AudioInquiredType.BGM_MODE_AND_ERRORCODE`, `gn0.a1$b`, `gn0.d`, `gn0.h0`, `RoomSize` | `E6 09` → `E7 09 flag room`, `E8 09 flag room` → `E9 09 flag room`. 00 is on. Sizes 00/01/02 are small/medium/large. The old fixture's 04 is outside the enum. It can only be echoed on a toggle when read back, never selected as a size. |
| Skip | `table1.playback.param.PlaybackControl`, `xn0.f0$b` and the existing XM6 play/pause envelope | `A4 01 01 02` next, `A4 01 01 03` previous. One attempt per tap, followed by a metadata read. Players can restart a track on previous or ignore skip. |

Room and conversation edits serialize reads and writes per setting. If a
fresh read fails or a field is unfamiliar, the app skips the write except
for the documented 04 toggle. This also applies to the BGM routine action.
Probes and ordinary notifications update the UI through the same decoder.
The UI waits for reported values for the new settings. A lost reply can
leave the previous value displayed until refresh.

### Touch panel and sidetone

The [packet table](PROTOCOL.md#16-optional-controls-in-430) describes the
wire layout. In classes4.dex, `jn0.l` reads function IDs at 3 + 2i and
the extra bytes at 4 + 2i. `FunctionType` maps D1–D4 to general slots.
`mn0.a$a.f` writes slot and display language. `mn0.i$b` and `nn0.a` validate
two counted strings after the setting type and title format. `s20.b.a`
requires ENUM_NAME and resolves the title with `GsTitleTitle.fromTitle`.
`GeneralSettingScreenMetaDataMap` connects `TOUCH_PANEL_SETTING` to the
touch sensor panel. `SIDETONE_SETTING` is recognized separately. Neither
title is assumed to exist on every XM6. The app skips duplicate titles,
raw strings, unrecognized names, list settings and incomplete data.

`mn0.n/g` supply status, `mn0.l/e` supply Boolean values, and
`mn0.p$b.h` writes the setting type and value through `mn0.o$b`.
The app queries the title and availability again before writing. Some
Sony UI strings mention reconnecting or changes to assigned controls.
The exact side effects on the XM6 need testing.

### Classic and LE Audio (historical)

The following notes describe 4.3.0 and the 4.3.1 diagnostic build.
Both immediate and delayed readbacks on the test XM6 showed Sound quality
and LDAC after a switch request. Version 4.3.2 removes the Codec section,
its phone probes and all automatic connection-priority requests.

Function E7 advertises `CONNECTION_MODE_CLASSIC_AUDIO_LE_AUDIO`. The app
parses the supported priorities via `gn0.z` and reads the selected one via
`gn0.i0`. `hn0.a` validates two status flags. `s10.c` maps byte 2 to
`q10.a.c()`, which the settings fragment uses for availability. The
secondary flag's purpose remains uncertain. Neither flag proves an active
LE link. This corrects the previous LE indicator.

In classes3.dex, `connectionmode.h.j` passes true to the interactive
priority sender. In classes4.dex, `s10.e.b` and `gn0.c1$b.h` write PriorMode
then EnableDisable, so the interactive payload ends in 00. Another path,
`ww.f`, passes false. We have not established all effects of that flag.
`QualityPriorValue` maps 02 to low latency beta. `gn0.u` decodes a different
last field on notifications, SwitchingStream. Writes require a listed
current mode and target, enabled status and fresh matching readback. The
app asks before entering or leaving low latency and sends one SET. It has
no BLE replacement for the Classic RFCOMM control path. An LE-only
connection may leave it unable to switch back.

### 4.3.0 headset capture and 4.3.1 diagnostic build

The user’s XM6 answered `E2 05` with `E3 05 00 00` and `E6 05` with
`E7 05 00`. The app sent `E8 05 02 00`. The reply 49 ms later was
`E9 05 00 00` (Quality, no stream switch). A query returned `E7 05 00`
88 ms after the SET. `13 02 10` confirmed LDAC. Subsequent wear and
playback replies show that the control channel was still open. The
capture does not identify why the change failed or rule out later changes.

The diagnostic build checks Android LE Audio support where available,
waits 1.5 seconds before a final preference check when changing transports,
and reports mismatches in Codec and the log. It never retries the SET.
The wait is a heuristic. Sony's connectionmode.h$d handles pairing guidance
and h$e handles stream changes. The screenshot does not establish that
re-pairing alone will help. Avoid forgetting a working Classic pairing
until low latency is actually selected.

## Read-only firmware inspection

Run from the checkout with Python 3 and the original file beside it.

```sh
python3 tools/inspect_xm6.py ../artifacts/wh-1000xm6-3.1.5.bin
```

The sample is 7,674,752 bytes. Six little-endian tag/length records start
at 0x100. Tag 11 contains two prefix bytes followed by a candidate offset
0x1000 and length 0x750B80 that sum exactly to the file size. Tag 13 says
`verion_string` literally. Tags 20 and 21 say `MT2833_Headset` and
`main_app`. The version 3.1.5 is from the filename.

Tag 12 holds a count of 14 and fourteen 12-byte triples. Interpreting the
first two words as start and length gives contiguous ranges ending at
0xB54000, beyond physical EOF 0x751B80. They may describe an expanded
image. The third word is unconfirmed. Tag 14 contains a matching count
and fourteen 32-byte blocks. A direct SHA-256 comparison of the first
eight complete on-disk ranges produced no matches. The payload's Shannon
entropy is 7.999980 bits per byte. Compression and encryption are both
possible. The 479,416 aligned 16-byte payload blocks are all distinct.
Each full 64 KiB window has at least 7.9965 bits/byte of entropy.
Literal ASCII searches for the two setting titles, LE_AUDIO, WH-1000XM6
and 3.1.5 produced no hits. No command handler or feature availability was established from
the payload. Nothing was flashed, executed or modified.

## Test on a headset

1. Note the original settings in Sound Connect, then close it so only one
   controller uses the headset. Use a test phone or profile with a compatible
   signing key. A debug APK cannot replace a differently signed install.
   Preserve existing routines and history before changing installations.
2. Install the signed 4.3.2 APK.
   Open it normally, allow Bluetooth, connect the XM6 and start the service.
   For a prior demo session, force-stop the app first and relaunch without
   demo extras. Check **Home → menu → frame log**. No raw sends are needed.
3. With default routines enabled, start music and check NC. Pause and check
   Ambient. Try removing and replacing the headphones. Confirm normal wear
   readback (`F3 00` or `F5 00` on T2) and repeat after reconnecting.
4. In **Sound → Conversation**, enable Speak-to-Chat. Choose High then Long
   in quick succession. Look for a final `FD 0C 01 02` or matching `FB`.
   Speak, then stop. Compare Short and Long. Off means no automatic timeout.
5. Check gesture availability (`F3 0F 00`) and preference (`F7 0F xx`).
   Toggle once, confirm `F9 0F xx` or a fresh read and use a test call to
   try nodding to answer or shaking to decline. The switch is hidden without
   both reports and disabled when the feature is unavailable.
6. In **Sound → Audio**, enable background music, choose Large, toggle off
   and back on, and check that room 02 survives. Repeat via an existing BGM
   routine if available. If no sizes appear, record the exact E7/E9 reply.
7. Test next and previous with a phone player, then a multipoint laptop
   playing a differently named track. Phone controls follow Android session
   capabilities. Only the headset path should send A4. Check for one skip,
   updated metadata and no unintended ANC transition during continuous play.
8. In **Sound → Headset controls**, check for recognized titles after
   `07 00`. Try the touch panel off and on and test a swipe after each
   change. Check sidetone on a nonessential call if offered. Expect
   `D9 slot 00 value` or `D7` with the same slot. Missing controls are
   useful evidence too. Record the support list and D1/D3/D7 replies.
9. Reconnect and verify settings, then stop the service before comparing
   with Sound Connect. Restore the original values. If reporting a mismatch,
   include firmware version, source, requested change and relevant payloads.
   Remove addresses, device names, track names and unrelated frames.
