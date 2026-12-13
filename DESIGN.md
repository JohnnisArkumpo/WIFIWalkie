# Wi-fi Walkie Design

Wi-fi Walkie is push-to-talk communication between devices on the same network, written in Kotlin. Since Task G it works like a walkie-talkie: everyone on the same channel hears everyone else. The end goal is an Android app that sends voice. The first milestone is smaller: two computers on the same local network (LAN), where holding the space bar on one turns the other's screen white. That on/off signal is enough to send Morse code, and it lets us build and test the networking before taking on audio.

## Milestones

| # | Milestone | Done when |
|---|-----------|-----------|
| 1 | **On/off prototype** (desktop, LAN) | Holding space on computer A turns B's window white, and releasing it turns it black. Works in both directions at the same time. |
| 2 | **Make it solid** | Passkey check, a dropped connection is detected and shown, and the window shows connection status. Optional: decode Morse into letters on screen. |
| 3 | **Audio on desktop** | Push-to-talk voice between two computers, using the same connection code. |
| 4 | **Android app** | Same core code on phones. A push-to-talk button, with vibration or a screen flash as the Morse output. |
| 5 | **Group calls** (Task G) | Any number of devices on one of 48 channels find each other and hear each other. Built; see [docs/tasks/G-group-calls.md](docs/tasks/G-group-calls.md). |
| 6 | **Beyond the LAN** | Test across campus. If direct connections are blocked, add a relay server. |

Stretch goals, in no fixed order: screen-off mode using the volume keys, real security (key exchange), "repeat that", and an iOS port. LAN auto-discovery, channel encryption and a half-duplex listening mode came with Task G and 0.3.0.

## Decisions for milestone 1

**Kotlin on the JVM.** The connection and message code is plain Kotlin, so it can move to Android later without changes.

**Use a small window, not only the terminal.** A terminal can't tell when a key is *released*. When you hold space in a terminal it sends one press, pauses about half a second, then sends repeated presses, and it never sends a "released" event. That makes "hold space" impossible to measure reliably in a terminal. A small window can do it: Swing is built into Java and reports real key-pressed and key-released events, and the window can simply fill white or black. We still start the program from the terminal and print logs there.

**Pick TCP or UDP at startup.** The test program supports both so we can compare them on real networks. TCP resends lost data and keeps it in order, but a lost packet holds up everything behind it. UDP sends each packet once, so packets can go missing or arrive out of order. For TCP we turn off Nagle's algorithm (`TCP_NODELAY`) so each message goes out immediately instead of waiting to be batched. The long-term plan is TCP for control messages and UDP for audio.

**No host or joiner.** Each person enters the other computer's IP, and both sides start the same way. Over UDP, each side just sends packets to the other. Over TCP, each side listens *and* connects, giving one connection in each direction. If a connection drops, it reconnects automatically.

**Where to test.** Campus Wi-Fi often blocks devices from connecting to each other, even on the same network (this is called client isolation). For milestone 1, use a home network, a phone hotspot, or Ethernet. Both computers' firewalls must allow port 5000. To develop on one computer, run two copies with swapped ports and enter `127.0.0.1` (see the README).

*The milestone 1 decisions above are kept as history. Since Task G the program is UDP only, peers find each other on a channel instead of typing IPs, and everything uses port 31771.*

## Message format (built)

Every packet carries one `Message` (`core/.../Message.kt`) sealed in an encrypted **envelope** (`ChannelCipher`):

```
'W'  version (1 byte, = 2)  nonce (12 bytes)  ciphertext  tag (16 bytes)
```

- **The key comes from the channel number** (the first 16 bytes of SHA-256 of `"WIFIWalkie channel <n>"`), using AES-128-GCM. A packet that doesn't decrypt is from another channel and is dropped. This keeps channels apart like a real walkie; it isn't real security, since anyone with the app can try all 48.
- **The nonce** is the sender's session ID plus a send counter that never repeats.
- **`W` and the version are in the clear**, but covered by the tag. Version 2 makes old 1:1 copies (version 1) reject these packets at once.
- Every packet is at most 1400 bytes, so the message inside is at most 1370.

Inside, a message starts with `W`, then a type byte, then that type's fields in order. Ints are 4 bytes and longs 8 bytes, big-endian. Every type carries the sender's **session ID**, a random number picked when the program starts, which identifies the peer.

| Type | Byte | Fields after the type byte | When it's sent |
|------|------|----------------------------|----------------|
| `Hello` | `H` | session ID, name (1 length byte + up to 64 UTF-8 bytes) | Every 1 s, and at once on startup, rename and meeting a new peer |
| `Signal` | `S` | session ID, sequence, on (1 byte: 0 or 1) | On each Morse key change; repeated every 100 ms while on, and 5 times after |
| `AudioFrame` | `A` | session ID, sequence, flags (1 byte), audio | Every 20 ms while talking, then one empty end frame |
| `Bye` | `B` | session ID | When leaving the channel |
| `Peers` | `P` | session ID, count, then per peer: session ID, address length (4 or 16), address, port | To each new peer, and to everyone every 10 s |
| `Ping` | `I` | session ID, timestamp (the sender's own clock) | To each peer every 5 s |
| `Pong` | `O` | session ID, the `Ping`'s timestamp | In answer to a `Ping` |

In `AudioFrame`'s flags, bit 0 marks the first frame of a push-to-talk press and bit 1 the empty frame sent on release (`AudioFlags`). The other bits are written as 0 and ignored. **`Signal` carries the full current state** ("my key is down"), so a lost one is corrected by the next. `decode` returns `null`, never throws, for anything that isn't exactly one valid message.

## How peers find each other and stay in sync

There's no host. Every device runs the same `Session` rules:

- **Discovery.** `Hello` goes to the multicast group `239.255.77.77:31771` and to the broadcast address of every network the device is on, so devices on the same channel appear by themselves. The networks are looked up again every 5 s, because a phone's Wi-Fi can drop or roam. Some networks (including the campus Wi-Fi) block both between devices; there a **join code** (below) gives one address to say `Hello` to, and gossip finds the rest.
- **Here or gone.** A peer is listed once we hear any packet from it ourselves, and removed after 5 s of silence, or at once on its `Bye` (its session ID is then ignored for 5 s, so late packets can't bring it back).
- **Gossip.** `Peers` lists only the peers we hear directly. A gossiped peer is just a candidate we say `Hello` to; it's listed only when it answers us. Gossip never keeps anyone alive or overrides an address we heard ourselves.
- **Ping.** The round trip is measured on the pinger's own clock; clocks are never compared between devices.

Each device's list is eventually right: within about a second of a change where everyone can reach everyone. If A reaches B and C but they can't reach each other, B and C each list A but not each other, which is an honest picture of who can hear whom.

**Join codes** (`JoinCode`) are only a user-facing shortcut: `ip × 48 + (channel − 1)` written as 8 letters A–Z, plus a check letter that catches any single mistyped letter, shown as `KQM-TRB-XAZ`.

## Classes

### Core (shared by desktop and Android, no UI code)

- **`Message`**, **`AudioFlags`**, **`PeerAddress`**: the messages above, with `encode()` and `Message.decode(bytes)`.
- **`ChannelCipher`**: seals and opens the envelope for one channel.
- **`Transport`** / **`UdpTransport`**: sends a message to a list of addresses (encrypted once), announces to the multicast group, and reports each message with the address it came from.
- **`Session`**: the peer list and the rules above. It reports `onPeersChanged` (a full snapshot: names, addresses, pings), `onPeerSignalChanged` and `onPeerAudio` to a listener, and sends the local Morse signal and audio to everyone.
- **`Channels`**, **`JoinCode`**, **`Names`**: the 48 channels and port 31771, join codes, and keeping names within 24 characters and the wire limit.
- **`MorseDecoder`** and **`GroupMorse`**: Morse timing into letters; `GroupMorse` keeps one decoder per sender, their current message (cleared when they start again after 5 s of quiet) and history, and who's muted.
- **`Walkie`**: the whole walkie-talkie behind both apps: the connection (joining, switching channels, disconnecting), the speaker and microphone, Morse and the beep. The apps only draw its `WalkieState` and pass on button presses.

### Audio

The audio format everywhere is 16 kHz, mono, 16-bit PCM, in 20 ms frames of 640 bytes (`AudioSpec`). Everything except the actual microphone and speaker lives in `core`, so the apps only forward keys and show state.

- **`AudioInput` / `AudioOutput`** (core): the microphone and speaker interfaces. Desktop implements them with Java Sound (`JavaSoundInput`, `JavaSoundOutput`); Android with `AudioRecord` and `AudioTrack`.
- **`PushToTalk`** (core): starts and stops the microphone and sends each frame with `Session.sendAudio`, flagging the first frame of each press and sending an empty end frame on release.
- **`PlayoutBuffer`** (core): smooths out one sender's uneven network timing. Each transmission waits 200 ms before playing, then plays frames in sequence order; duplicates and frames whose turn has passed are dropped, and a missing frame plays as silence. If more than 400 ms piles up after a stall, it skips ahead. Its talking light follows what's actually playing, and goes off right after the last frame when the end frame arrives.
- **`AudioMixer`** (core): one `PlayoutBuffer` per peer, added together and clamped every 20 ms on an output-paced thread. In **half duplex** (a local setting with no network effect), it plays nothing while you transmit, like a real walkie; voices that overlap are always mixed.
- **`BeepPlayer`** (core): the 700 Hz Morse beep, on its own low-latency speaker output in 5 ms slices so it keeps pace with the lights (the voice output keeps a longer cushion). Its volume is the share of unmuted peers keying; your own keying plays it at full volume, and in half duplex others' beeps are silent while you transmit.
- **`Beeper`** (planned): the transmission beeps.

## Changes from the original plan

| Original | Change | Why |
|----------|--------|-----|
| Connection manager | Kept, with a clearer job | Also handles the message format, heartbeat and disconnect detection. |
| Audio stream (start, stop, pop) | Split into `AudioCapture` and the buffer inside `AudioPlayer` | Start and stop belong to the microphone. "Pop" means taking the next frame from the playback buffer. |
| Audio sender, Audio receiver | Removed and replaced by `Session` | Both only passed data to or from the connection manager. `Session` routes all message types, so on/off signals and audio share one path. |
| Transmission beep (listed twice) | One `Beeper` class | It was the same feature in two places. |
| *(missing)* | `Message` | Both sides need an agreed format for what's sent over the connection. |
| *(missing)* | `SignalInput`, `SignalOutput` | Desktop and Android use different keys and outputs, so the same core code needs a common interface for both. |
| *(missing)* | Heartbeat and connection status | Without them, a dropped connection can leave the other side's light stuck on. |

## Project layout

A Gradle project with one module per platform. The `core` module never imports Swing or Android code.

```
core/       Message, ChannelCipher, UdpTransport, Session, JoinCode, PushToTalk, PlayoutBuffer, AudioMixer, morse/
desktop/    Main.kt, Settings, WalkieWindow, ui/ (PeerCard, MorseGuide), KeyHoldInput, JavaSound
android/    the Android app (Android 13+): MainActivity, WalkieViewModel, Screens, AndroidSettings, AndroidAudio, AndroidNetworkInfo
```

To run the desktop program, use `./gradlew -q --console=plain :desktop:run` (more detail in the README).

## Known limitations

- Channels aren't private: anyone with the app can listen on every channel. Real security would need a key exchange.
- One copy of the program per device, since every copy uses port 31771.
- Multicast often doesn't cross routers or campus Wi-Fi; join codes cover that within one network, but there's no relay across networks yet.
- With N people, a talker sends N − 1 copies of each frame (about 35 KB/s per listener), which is fine for a handful of people.
- Network delay can stretch or shrink dots and dashes slightly. On a LAN the difference is a few milliseconds, which is too small to matter.
