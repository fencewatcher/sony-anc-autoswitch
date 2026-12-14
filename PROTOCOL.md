# Sony MDR-v2 protocol — XM6 reference

Byte-level notes for the **WH-1000XM6**, as implemented in `protocol/` and
verified against captures where possible. Sources, in order of trust:

1. **Frames exchanged with a real XM6** (the debug log of this app).
2. [Sound Connect 13.3.1 DEX analysis and unverified additions](XM6-RESEARCH.md).
3. **The decompiled Sony | Sound Connect app v13.2.2** (class names are cited where they are used below).
4. Published open-source headers (`libmdr`, Gadgetbridge) — used only as a hint.

A field name in a header is not evidence about this model. Two field positions
have already been wrong on the XM6 and were caught by reading frames off the
device. Where the sources disagree, the headset wins.

## 1. Framing

```
SOF(0x3E) | TYPE | SEQ | LEN(4, big-endian) | PAYLOAD | CHECKSUM | EOF(0x3C)
```

The body and checksum are escaped: a literal `0x3E`, `0x3C` or `0x3D` is sent
as `0x3D` followed by the byte with bit 4 cleared (`0x2E`, `0x2C`, `0x2D`).
`CHECKSUM` is the sum of all body bytes modulo 256.

| TYPE | Meaning |
|---|---|
| `0x0C` | **T1** — main table |
| `0x0E` | **T2** — peripheral / wear / voice guidance |
| `0x01` | ACK, empty payload |

The sequence is a **single bit shared by both tables**. That is what the Sony
app's own sender does — one byte, passed for every data type inside one
synchronized method. A capture showing T2 `seq=0` followed by T1 `seq=1` is this
shared counter working, not a collision. Both counters reset on connect.

Every non-ACK frame the phone receives must be ACKed with the flipped sequence
bit, or the headset closes the channel. See §14 for how the app now tracks the
sequence from the headset's ACKs.

## 2. The two tables

The same command byte means different things per table. A wrong table is
*silent*: the frame is well-formed, the ACK lands, and the command is ignored.

| Command | T1 (`0x0C`) | T2 (`0x0E`) |
|---|---|---|
| `0x00`, `0x06` | connect / capability | — |
| `0x22`–`0x29` | power (battery, off, auto-off) | power (same) |
| `0x30`–`0x3D` | — | peripheral / multipoint |
| `0x40`–`0x48` | LE Audio | **voice guidance** |
| `0x50`–`0x5B` | **equalizer** | safe listening |
| `0x60`–`0x69` | **noise control / ambient** | LE Audio |
| `0x70`–`0x79` | SENSE | party mode |
| `0x86`–`0x89` | OPT | — |
| `0xA0`–`0xA9` | play / volume | — |
| `0xD0`–`0xD9` | general setting | — |
| `0xE2`–`0xE9` | **audio** | — |
| `0xF2`–`0xF9` | **system** | system (same bytes, different types) |
| `0xFA`–`0xFD` | system extended | system extended |

Each table has its own subtype namespace. T1 type `0x00` is not a wear query;
T2 `0xF2 00` is.

## 3. Stop-and-wait and reply matching

The link is strictly stop-and-wait: one payload out, wait for the answering
frame, ACK it, then send the next. A 30-frame burst loses everything past the
first handful, silently. Fixed delays are a guess; waiting is the protocol.

Every request/reply pair satisfies **reply = request + 1**:

```
0x12→0x13  0x22→0x23  0x56→0x57  0x58→0x59
0x66→0x67  0x68→0x69  0xE2→0xE3  0xE6→0xE7  0xE8→0xE9
0xF2→0xF3  0xF6→0xF7  0xF8→0xF9  0xFA→0xFB  0xFC→0xFD
```

SET commands are acknowledged with a NTFY under the next command byte, so the
same rule applies. Matching additionally checks the table, because the tables
share command bytes. An unsolicited notification can therefore not satisfy a
pending request on the other table. System status GET, system and audio parameter
requests, extended system parameters and playback control also check subtype.

## 4. Noise control / ambient — T1, subtype `0x19`

`66 19` is the query, `68 19` the set, `67 19`/`69 19` the replies.

**The XM6 subtype is `0x19`** (`MODE_NC_ASM_DUAL_NC_MODE_SWITCH_AND_ASM_SEAMLESS_NA`,
25). Older models use `0x15`/`0x17`; sending those here is ignored.

Nine-byte payload, verified against a live XM6 and the decompiled
`rf0/g.java` serialiser:

| Index | Field | Values |
|---|---|---|
| 0 | command | `68` set / `67`, `69` reply |
| 1 | inquired type | `0x19` |
| 2 | `ValueChangeStatus` | `0x01` in app-originated sets |
| 3 | `NcAsmOnOffValue` | `0` off, `1` on |
| 4 | `NcAsmMode` | `0` NC, `1` ASM |
| 5 | `AmbientSoundMode` | `0` normal, `1` voice |
| 6 | ambient level | 1–20 |
| 7 | noise adaptive on/off | `0`/`1` |
| 8 | `NoiseAdaptiveSensitivity` | `0` standard, `1` high, `2` low |

Byte 8 is exposed in the UI as **Noise adaptive sensitivity**; the setting is
sent with every mode change, so switching modes does not reset it.

Decoding the effective mode:

- `[3] == 0` → **Off**
- `[3] == 1`, `[4] == 1` → **Ambient**, level `[6]`
- `[3] == 1`, `[4] == 0` → **Noise cancelling**

Captured replies:

```
69 19 01 01 00 00 14 00 00   # NC, level byte retained at 20
69 19 00 00 01 00 14 00 00   # Off, ASM mode retained at 20
```

The app's verified set frames match this layout byte-for-byte:

```
68 19 01 01 00 00 14 00 00   # NC, level 20
68 19 01 01 01 01 0c 00 00   # Ambient 12, voice passthrough
68 19 01 00 00 00 14 00 00   # Off
```

## 5. Equalizer — T1

Query: `56 00` → `57 00 <preset> <count> <bands…>`.
The same query with subtype `56 04` is also answered on the XM6; captures show
both forms. The app uses `56 00`.

Bands are stored with a **+6 offset**, 10 bands, range −6…+6.

Set preset: `58 00 <presetId> 00` — verified in a capture
(`58 00 33 00` → `59 04 33 0a …`). The app then re-queries `56 00`.

Set custom bands: `58 00 <profileId> <count> <bands…>`. Profile ids:
`0xA0` Custom, `0xA1` User 1, `0xA2` User 2. The XM6 has no further user
profiles; older models' `0xA3`–`0xA5` do not exist here.

> Historical note: an earlier version of this file claimed the XM6 **only**
> answered subtype `0x04` and that `56 00` was ignored. A live capture shows
> `56 00` answered normally, and the app has always used it. The claim was
> wrong; it is left here so the next reader does not "fix" working code.

## 6. Power — T1

| Request | Reply | Meaning |
|---|---|---|
| `22 00` | `23 00 <level> <charging>` | battery; level 1–100, charging 0–2 |
| `24 03 01` | `25 …` | power off now |
| `26 05` | `27 05 <mode> 00` | get auto power-off |
| `28 05 <mode> 00` | `29 05 …` | set auto power-off |

`<mode>`: `0x10` when taken off, `0x11` never. The XM6 rejects the timed
values of older models by re-announcing the old value.

Battery shape gate: `0x25` is also a short peripheral notification
(`25 02 01`). A frame with fewer than four bytes, a level outside 1–100 or a
charging flag outside 0–2 is not a battery reading.

## 7. System family — T1 (and some T2)

`F2/F3` status, `F6/F7` param, `F8/F9` set/notify, `FA/FB` ext get,
`FC/FD` ext set/notify. Disambiguate by the type byte at `[1]`.

| Type | Feature | Enable semantics |
|---|---|---|
| `0x01` | pause when taken off | inverted (`0x00` = on) |
| `0x0C` | speak-to-chat | inverted |
| `0x0D` | Quick Access | `0x00` = enabled |
| `0x0F` | head gestures (T1) | status and preference separate, both inverted |
| `0x10` | head-gesture training (T1) | notification observed near don/doff |
| `0x00` (T2) | wear status | `00` both worn, `04` off head |

Quick Access is two requests:

```
F2 0D                  -> F3 0D <enable>
F6 0D                  -> F7 0D <count> <function…>
F8 0D <count> <fn…>     -> F9 0D <count> <fn…>
```

Wire function values seen/recovered: `0x00` none, `0x01` Spotify, `0x02`
Endel, `0x03` Amazon Music, `0x0C` YouTube Music, `0x04`/`0x07` Tencent
services (no-op in the EU). The write is whole-array; unknown values in the
readback must be carried through, not replaced with "None".

Speak-to-chat config rides the ext family:

```
FA 0C                   -> FB 0C <sensitivity> <timeout>
FC 0C <sensitivity> <timeout>
```

Wear (`T2`):

```
F2 00                   -> F3 00 <code>
```

`00` both worn · `02` left not worn · `03` right not worn · `04` both not worn.
The XM6 reports all-or-nothing in practice. A T1 head-gesture notify (`F5 10`)
arrives near a don/doff; re-ask T2 instead of interpreting it.

## 8. Audio family — T1

| Request | Reply | Meaning |
|---|---|---|
| `E6 01` / `E8 01 <v>` | `E7 01 …` | DSEE Extreme; **plain** flag, `1` = on |
| `E6 04` / `E8 04 <v>` | `E7 04 …` | upmix / cinema; inverted |
| `E6 09` / `E8 09 <v> <room>` | `E7 09 …` | BGM; inverted |
| `E6 02` / `E8 02 <prior>` | `E7 02 …` | connection priority |
| `E2 05` | `E3 05 <enabled> <secondary>` | priority setting availability, inverted flags |
| `12 02` | `13 02 <codec>` | active codec |
| `12 03` | `13 03 <effect> <status>` | upscaling variant |

Connection priority is `PriorMode`, not a codec switch: `0x00` sound quality,
`0x01` connection stability. The active codec is negotiated with the phone and
is read-only.

Do **not** derive LDAC from the `E3 02` byte. On the XM6 it reports inactive
while `13 02` simultaneously reports LDAC (`0x10`). Derive it from the codec.

Codec ids: `0x01` SBC, `0x02` AAC, `0x10` LDAC, `0x20` aptX, `0x21` aptX HD,
`0x30` LC3.

Upscaling effect: `0` DSEE HX, `1` DSEE, `2` DSEE HX AI, `3` DSEE Ultimate.
Status `1`/`2` describes selectability, not a fault; show the variant name.

## 9. Peripheral / multipoint — T2 only

| Request | Reply | Meaning |
|---|---|---|
| `30 02` | `31 02 …` | peripheral capability |
| `36 02` | `37 02 <count> <entries…> <playbackStatus>` | paired device list |
| `36 01` | `37 01 <value>` | source-switch control |
| `38 01 <value>` | `39 01 <value> <result>` | lock playback |
| `3C 01 <17-byte MAC>` | `3D 01 <result> <MAC>` | switch active source |
| `3C 02 <action> <17-byte MAC>` | `3D 02 …` | connect/disconnect/unpair |
| `32 02` | `33 02 <mode> <enabled>` | pairing mode |
| `34 02 <mode> 01` | `35 02 …` | enter/leave pairing mode |

Device list entry: 17-byte ASCII MAC, connected status, optional 3-byte class
of device (subtype `0x02` only), name length, UTF-8 name. The trailing
`playbackStatus` byte marks the active source: an entry is active when its
connected status equals that byte.

Playback lock is inverted: the wire value is *source-switch control enabled*,
the negation of *playback fixed*. Locking writes `0x00`. Sending `0x01` returns
success while locking nothing.

Pairing mode is exactly `btMode == INQUIRY_SCAN && enableDisable == ENABLE`.

## 10. Playback controller — T1

The headset relays the **active AVRCP source's** metadata. This is the only
source that follows a laptop/tablet when the phone is silent.

| Request | Reply | Meaning |
|---|---|---|
| `A2 <type>` | `A3 <type> …` | playback status |
| `A6 <type>` | `A7 <type> …` | four name chunks |
| `A4 <type> 01 <control>` | `A3 …` | play/pause and track changes through the headset |
| `A9 <type> …` | — | metadata notification |

`<type>` is `1`–`3`; the XM6 uses **`1`**
(`PLAYBACK_CONTROL_WITH_CALL_VOLUME_ADJUSTMENT`). Type `2` (the function-change
variant) is ignored by this unit; hardware capture on 2026-12-04 showed `A6 02`,
`A2 02` and `A4 02` all going unanswered.

The XM6 answers `A6 01` with **`A7 01`** and `A2 01` with `A3 01`; `A4 01`
is acknowledged by `A5 01`. Unsolicited changes also arrive as `A9 01`
(metadata) and `A5 01` (status). The reply matcher accepts both forms.

Status reply, type 1 (five bytes): `A5 01 <enable> <playbackStatus> <callStatus>`
— captured `A5 01 00 01 00` for playing. Type 2 adds a function-change byte
before the call status (`A3 02 01 <status> 00 01`). `playbackStatus`: `0`
unsettled, `1` play, `2` pause, `3` stop; it is byte 3 in both layouts.

Metadata reply/notification: `A7/A9 <type>` followed by **four** chunks in this
order: track, album, artist, genre. Each chunk is `status` (one byte), `length`
(one byte, ≤128), then UTF-8 bytes. Status: `0` unsettled, `1` nothing, `2`
settled. Sony's own mini player reads exactly these four strings; when
`track` is `NOTHING` it shows "Unknown track/artist".

There is no artwork in this family. Album art, source package and colour remain
phone-side; the app only pairs phone art with headset names when the titles
match.

## 11. Voice guidance — T2 only

```
46 20                   -> 47 20 <value>
48 20 <value> 00        -> 47 20 <value>
```

`<value>` is a **signed Int8** −2…+2. Reading it unsigned turns −1 into 255.

On T1, `0x40`–`0x48` is LE Audio, not voice guidance.

## 12. Confidence and known-wrong claims

| Claim | Confidence |
|---|---|
| Framing, escaping, checksum, ACK rule | hardware-verified |
| Two tables and separate type enums | hardware-verified + decompile |
| Shared sequence bit | decompile (`ie0/c.java`) |
| Noise `0x19` layout | hardware-verified + decompile |
| EQ read/write, +6 offset | hardware-verified |
| Battery shape, auto power values | hardware-verified |
| Quick Access array and EU ids | hardware-verified |
| Wear on T2, per-ear codes | hardware-verified (`00`/`04` only) |
| Voice guidance signed scale | decompile, one hardware read |
| LE Audio priority SET | APK-derived, gated by support and confirmation, hardware unverified |
| Custom EQ subtype `00` vs `04` | `00` used by the app; both read forms answer |
| Peripheral device-list subtype `0x02` | hardware-verified |
| Playback names `A6/A7`, status `A2/A3`, control `A4` | hardware-verified (2026-12-04) |

Claims that were wrong in earlier documentation, retained as warnings:

- "Sequence counters are per table." — **No.** One shared bit.
- "EQ subtype `0x00` is ignored; only `0x04` answers." — **No.** Both answer.
- "XM6 noise subtype is `0x15`." — **No.** `0x19`.
- "Notifications are never request+1." — **False for SET commands.** `F8→F9`
  is a notify, which is why requests must also match the table.

New call gestures, conversation parameters, room sizes and track changes
are [APK-derived and awaiting XM6 testing](XM6-RESEARCH.md).

## 13. Open

- The meaning of the second byte of each supported-function record remains open.
- LE Audio switching, reconnection and the secondary status flag need XM6 captures.
- The exact trigger for the headset closing the channel was never isolated.
- Other models are out of scope; this app refuses an XM5 by name.

## 14. Changes in 4.0

Everything in this section comes from reading other implementations
(Gadgetbridge, `libmdr`, xm6-control) and from the app's own notes, plus unit
tests against a fake headset. **None of it has been run against a real XM6 yet**;
the tags say so.

**Sequence tracking (`MdrLink`).** The sender adopts the sequence bit from the
ACK it receives; an ACK whose bit equals the local one is stale and ignored.
If neither an ACK nor the reply arrives within 700 ms the frame is resent with
the *same* sequence bit; once an ACK has arrived only the reply is awaited, so a
SET is never duplicated. If a reply arrives with no ACK at all, the link falls
back to the old behaviour of toggling locally. Tag: *research + unit-tested,
hardware-unverified*. Gadgetbridge does not retransmit at all.

**Decoder.** The receive buffer is bounded (`MAX_PAYLOAD = 2048`). A bad
checksum, implausible length or unknown type drops the frame and resynchronises
on the next `0x3E`. ACK frames are surfaced to the link instead of discarded.

**Handshake.** The session starts with protocol-info (`00 00`, T1) and the
supported-functions query before anything else, as `libmdr` requires. Tag:
*research, hardware-unverified*.

**RFCOMM UUID.** The service record in the headset's cached SDP data decides
which UUID to open: v2 `956c7b26-d49a-4ba8-b03f-b17d393cb6e2` unless the record
offers only v1 `96cc203e-5068-46ad-b32d-e316f5e069ba`. xm6-control claims the
XM6 uses the v1 UUID, which contradicts the previous app version that works on
hardware with v2; reading the record avoids having to decide. Secure is tried
before insecure; `fetchUuidsWithSdp` runs once if both fail.

**Battery subtype.** `0x22`/`0x23`/`0x25` frames carry a subtype byte:
`0x00` single, `0x01` dual (two values), `0x09` left/right, `0x0A` case. The
old decoder read the level without checking it, so a left/right or case frame
could have been taken for the main reading. Only subtype `0x00` is used.

**Wear notification.** T2 `F5 00 <code>` is sent when the headset is put on or
taken off; the app now decodes it as a wear event instead of relying on the
30-second poll. The poll stays as a fallback.

**Voice-guidance reply.** A SET on T2 `48 20` is answered `47 20 <value>` (the
GET reply, not `49`). The app notes recorded this; the old code waited for
`0x49`, timed out and retried. Both are accepted now.

**Rules and noise state.** Actions that change one noise setting rebuild the
full `68 19 …` payload from the last known state and **keep the current
mode**; before, they forced Ambient.

**Open, still.** The exact trigger
for the headset closing the channel (§13), and everything tagged
hardware-unverified above.

## 15. Former Codec tab (removed in 4.3.2)

- The headset reports only the codec id (`12 02` → `13 02 <codec>`). Gadgetbridge's
  table has no LC3 entry, so an LE Audio codec id may not decode on other
  implementations; this app names `0x30` LC3 from its own captures. No sample
  rate, bit depth or bitrate field was found in any source read.
- No Sony command to *set* the Bluetooth codec was found. Choosing the codec
  on Android is a system-only call (`BluetoothA2dp.setCodecConfigPreference`).
- The phone's negotiated A2DP config is printed by `dumpsys bluetooth_manager`
  in the per-device block `=== A2dpStateMachine for <addr> (Active) ===` as
  `mCodecConfig: {codecName:…,mSampleRate:0x8(96000),mBitsPerSample:0x2(24),
  mChannelMode:0x2(STEREO),mCodecSpecific1:…}`. Masks: sample rate 0x1 44.1,
  0x2 48, 0x4 88.2, 0x8 96, 0x10 176.4, 0x20 192 kHz; bits 0x1 16, 0x2 24,
  0x4 32; channels 0x1 mono, 0x2 stereo. For LDAC, `mCodecSpecific1` is the
  quality mode (1000 = 990 kbps, 1001 = 660, 1002 = 330, 1003 = adaptive; the
  native header uses 0–3). Source: AOSP `BluetoothCodecConfig` /
  `A2dpStateMachine`. **Parser tested against that format only, not against a
  captured dump from a phone with a live link.**

## 16. Optional controls in 4.3.0

The dual-priority commands below are historical. The app stopped querying and writing these settings in 4.3.2.

All new transactions below use T1. The identifiers come from Sound Connect
13.3.1 and are pending real headset verification. See the [class references,
validation rules and test plan](XM6-RESEARCH.md).

| Request | Reply or notification | Meaning |
|---|---|---|
| `06 00` | `07 00 count (id extra)…` | Counted pairs. D1–D4 identify general slots, E7 identifies dual priority. |
| `D0 slot 01` | `D1 slot 00 01 n title[n] m description[m]` | Boolean with an enum title, English requested |
| `D2 slot` | `D3/D5 slot enabled` | 00 available, 01 unavailable |
| `D6 slot` / `D8 slot 00 value` | `D7/D9 slot 00 value` | 00 on, 01 off |
| `E0 05` | `E1 05 n priorities[n] m exclusions[m]` | Options and LDAC exclusions |
| `E6 05` | `E7 05 priority` | 00 quality, 01 stability, 02 low latency |
| `E8 05 priority 00` | `E9 05 priority stream` | 00 enables the interactive change flag. Stream 00 none, 01 LE, 02 Classic. |

Priority is a preference. Use the actual phone route or codec to check the
result. The app does not force a codec, remove a bond or pair a phone.
