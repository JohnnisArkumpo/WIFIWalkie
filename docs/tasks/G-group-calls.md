# Task G: Group Calls

**Assigned to:** Travis (with Claude)
**Branch:** `group-calls`
**Read first:** [00-overview.md](00-overview.md) (shared contracts), [F-rtp-lite.md](F-rtp-lite.md)
**Rollback point:** tag `pre-group-calls` (the working 1:1 walkie, v0.1.0)
**Ships as:** v0.2.0, debug-signed

## Goal

Any number of people on the same Wi-Fi pick the same **channel**, like walkie-talkies, and hear each other. Nobody types an IP address unless automatic discovery is blocked, and then one person types a short **join code**.

## How it works for the user

1. Open the app. It remembers your **name** and the **channel** you used last; the first time, it's channel 1 and the device's name.
2. Everyone else on that channel on the same network appears in a list within about a second, each with their name, a talking light, and their ping.
3. Hold **Talk** and everyone on the channel hears you. Several people can talk at once; their voices are mixed.
4. Morse works the same way. Decoded letters are labeled by sender ("John: SOS"). On a phone, the vibration is one merged buzz (see Part 6).
5. **If nobody shows up** (the network blocks discovery), one person reads out the join code shown on their screen, such as `KQM-TRB-XAZ`. Typing it in joins their channel and reaches them directly. Everyone else then finds everyone through them.

Channels don't make calls secure: anyone could try all 48. They keep different groups on the same network from hearing each other, like a real walkie.

## Decisions

These were settled in design discussion on 2026-12-11.

| Topic | Decision |
|-------|----------|
| Structure | **Leaderless.** Every device runs the same code and keeps its own list of peers. No host, no election. |
| Transport | **UDP only.** TCP mode is removed. Peers are identified by `sessionId`, not by address. |
| Channels | **48**, numbered 1–48. Each channel number derives an encryption key. A packet that doesn't decrypt is from another channel and is ignored. |
| Discovery | **Multicast `Hello` by default.** Join code (or IP) plus `Peers` gossip as the backup. Gossip is built first, because it works on any network where the 1:1 app works. |
| Liveness | `Hello` (with name) every 1 s, also at once on startup and on rename. A peer is gone after 5 s of silence, or at once on `Bye`. |
| Ping | `Ping`/`Pong` to each peer every 5 s, always on. |
| Audio | One `PlayoutBuffer` per sender, mixed by an `AudioMixer`. `AudioFrame` gains an end-of-transmission flag. |
| One talker at a time | **A local setting**, off by default. No network effect (Part 5). |
| Morse | Decoded per sender. Phone vibration is merged: strength = peers keying ÷ connected peers, as a pure ratio. |
| Join code | 8 letters A–Z encoding IPv4 + channel, plus 1 check letter. Purely a user-facing abstraction (Part 1). |
| Privacy codes | Left out. A possible separate future feature; would not change the join code. |

## Part 1: Channels and join codes (core)

```kotlin
object Channels {
    const val FIRST = 1
    const val LAST = 48
}

object JoinCode {
    /** "KQM-TRB-XAZ": [ipv4] and [channel] as 8 letters plus a check letter. */
    fun encode(ipv4: Inet4Address, channel: Int): String

    /** Ignores case, spaces and dashes. */
    fun decode(text: String): Result

    sealed class Result {
        data class Valid(val ipv4: Inet4Address, val channel: Int) : Result()
        object Typo : Result()        // right length and letters, wrong check letter
        object Invalid : Result()     // wrong length, other characters, or out of range
    }
}
```

**Encoding.**
- One number: `value = ip × 48 + (channel − 1)`, where `ip` is the IPv4 address as an unsigned 32-bit number. It fits in a `Long`.
- Written as 8 base-26 digits (A = 0 … Z = 25), most significant first. 26⁸ ≈ 208.8 billion values, and 2³² × 48 ≈ 206.2 billion, so every address and channel fits. 48 is the most channels that fit in 8 letters.
- **Check letter:** `(Σ digitᵢ × weightᵢ) mod 26` with weights 1, 3, 5, 7, 9, 11, 15, 17. Every weight is coprime with 26, so any single wrong letter is caught, as are most swapped pairs.
- Shown in groups of three: `KQM-TRB-XAZ`.

**Decoding** rejects values whose IP part is 2³² or more (codes that no device could produce).

The join code always means **port 31771**, the one port every copy uses. The desktop's join prompt also accepts a plain IP address.

## Part 2: Messages and the channel envelope (core)

### The envelope

Every UDP packet is one encrypted message:

```
'W'  version (1 byte, = 2)  nonce (12 bytes)  ciphertext  tag (16 bytes)
```

- **Cipher:** AES-128-GCM (`javax.crypto`, available on desktop Java and Android).
- **Key:** the first 16 bytes of SHA-256 of `"WIFIWalkie channel <n>"`, so the same channel gives the same key everywhere.
- **Nonce:** the sender's `sessionId` (4 bytes) + a send counter (8 bytes) that never repeats within a session. A packet sent to several peers is encrypted once and the same bytes go to each.
- **The `W` and version byte are sent in the clear** and covered by the tag as associated data. Version 2 lets old v0.1.0 copies reject these packets at once (their second byte must be `H`, `S`, `A` or `B`), and lets later versions recognize each other without decrypting.
- **Failure to decrypt = another channel** (or garbage): drop silently.
- Overhead is 30 bytes; the largest message inside an envelope is `MAX_SIZE − 30` = 1370 bytes.

`ChannelCipher(channel)` does `seal(message bytes, sessionId, counter)` and `open(packet): ByteArray?`. It's added to the `core` rules as allowed (`javax.crypto`, `java.security`).

### Message types

The inner format is unchanged: `W`, a type byte, then the fields. `PROTOCOL_VERSION` becomes 2 and moves to the envelope.

| Type | Byte | Fields | Sent |
|------|------|--------|------|
| `Hello` | `H` | sessionId, name (1 length byte + UTF-8, ≤ 64 bytes) | Every 1 s, and at once on startup and rename. The passkey is removed; the channel replaces it. |
| `Signal` | `S` | sessionId, sequence, on | On every change; repeated every 100 ms while on, and 5 times (500 ms) after going off. |
| `AudioFrame` | `A` | sessionId, sequence, flags, PCM | 50 per second while talking. **Flags bit 1 = end of transmission** (new; see Part 5). |
| `Bye` | `B` | sessionId | Once, on leaving or changing channel. |
| `Peers` | `P` | sessionId, count (1 byte), then per peer: sessionId, address length (4 or 16), address, port (2 bytes) | To a newly heard peer at once, and to everyone every 10 s. |
| `Ping` | `I` | sessionId, timestamp (8 bytes, the sender's own clock) | To each peer every 5 s. |
| `Pong` | `O` | sessionId, the `Ping`'s timestamp, echoed | At once, to whoever sent the `Ping`. |

Names are limited to **24 characters** in the UI.

## Part 3: The multi-peer session (core)

`Session` keeps its name and becomes multi-peer. Its single `PeerState` becomes a map keyed by `sessionId`.

```kotlin
class Session(
    transport: Transport,
    listener: Listener,
    name: String,
    val sessionId: Int = Random.nextInt(),
    timing: SessionTiming = SessionTiming(),   // tests shorten these
) : Closeable {
    interface Listener {                        // background threads; return quickly
        fun onPeersChanged(peers: List<PeerInfo>)   // full snapshot: joined, left, renamed, new ping
        fun onPeerSignalChanged(peerId: Int, on: Boolean)
        fun onPeerAudio(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray) {}
    }
    fun start()
    fun join(address: InetSocketAddress)        // from a join code or typed IP
    fun setName(name: String)                   // sends Hello at once
    fun setLocalSignal(on: Boolean)
    fun sendAudio(pcm: ByteArray, flags: AudioFlags)
    override fun close()                        // sends Bye
}

data class PeerInfo(val id: Int, val name: String, val address: InetSocketAddress, val pingMs: Int?)

data class SessionTiming(
    val helloMs: Long = 1000, val timeoutMs: Long = 5000,
    val gossipMs: Long = 10_000, val pingMs: Long = 5000,
)
```

`Transport` changes to addressed sends:

```kotlin
interface Transport : Closeable {
    fun start(onMessage: (Message, from: InetSocketAddress) -> Unit)
    fun send(message: Message, to: Collection<InetSocketAddress>)   // encrypted once, sent to each
    fun announce(message: Message)                             // multicast; no-op until Part 4
}
```

`UdpTransport(channel, port = 31771, multicast = true)` implements it, with the envelope inside. `TcpTransport` is deleted. Tests pass port 0 and read `localPort`.

### Where each message goes

- `Hello`: multicast, plus unicast to every known peer, pending join address and gossip candidate.
- `Signal`, `AudioFrame`, `Ping`, `Bye`: unicast to every connected peer.
- `Peers`, `Pong`: unicast to one peer.

### Peer table rules

**Direct vs. gossip.** A peer is **connected** only when we've heard a packet from it ourselves. A `Peers` entry only makes the address a **candidate**: we send it `Hello` each second, and it becomes connected when it answers.

1. **Any directly heard packet** refreshes a peer's liveness and records its source address as its address.
2. **Gossip never refreshes liveness** and never overwrites the address of a directly heard peer.
3. **Only directly heard peers are gossiped.** Hearsay isn't passed on, so a dead peer can't be kept alive by others repeating it.
4. **A candidate expires** after 15 s without being re-gossiped or heard.
5. **Our own `sessionId` is ignored** everywhere (multicast loops our own `Hello` back, and others gossip us).
6. **A pending join address** (from a join code) gets `Hello` every second until something answers from it, then it's dropped; whoever answered is now an ordinary peer.
7. **Timeout:** nothing heard for 5 s means the peer is gone. Its signal turns off and its audio buffer is dropped.
8. **`Bye`** removes a peer at once, and its `sessionId` is ignored for 5 s so that late packets don't bring it back.
9. **A restarted peer** has a new `sessionId`, so it's simply a new peer. The old entry leaves by its `Bye`, or after a crash by the 5 s timeout.
10. **Signals** keep per-peer sequence numbers, so late or reordered `Signal`s are ignored as now.
11. **Ping:** the RTT is "now − the echoed timestamp", on our own clock. Clocks are never compared between devices.

**What this does and doesn't guarantee.** Each device's list is eventually correct: within about a second of a change on a network where everyone can reach everyone. If A can reach B and C, but B and C can't reach each other (some Wi-Fi isolates clients), then B and C each show A but not each other. That's an honest picture of who can hear whom.

**Cost.** With N people and one talking, the talker sends N − 1 copies of each 20 ms frame: about 35 KB/s per listener. For 4 to 6 people that's well within Wi-Fi's capacity. There's no hard cap on group size, but 3–4 devices is what we'll test.

## Part 4: Multicast discovery

- **Group:** `239.255.77.77`, port **31771** (the 239 range is for private, local use).
- The transport's one socket is bound to port 31771 and joins the group, so it receives both unicast and multicast packets. Receivers learn each sender's address from the packet.
- One copy per device. Running several copies on one computer isn't supported.
- **Android:** hold a `WifiManager.MulticastLock` while on the call screen, and add the `CHANGE_WIFI_MULTICAST_STATE` permission. Without the lock, many phones drop multicast.
- If joining the group fails, log it and carry on: join codes and gossip still work.
- **Test on campus Wi-Fi** before relying on it. If it's blocked there, join codes are the way in, and nothing else changes.

## Part 5: Audio

**End of transmission.**
- When Talk is released, `PushToTalk` sends one more `AudioFrame` with no PCM and **flags bit 1** set.
- `PlayoutBuffer` treats it as "nothing follows this sequence": once everything before it has played, the talking light goes off at once instead of after the hangover.
- If it's lost, the existing 150 ms hangover and 200 ms gap rule still apply.
- `AudioFlags(startOfTransmission, endOfTransmission)` replaces the single Boolean in `sendAudio` and `onPeerAudio`.

**Mixing.** `AudioMixer` replaces `AudioPlayback`:

```kotlin
class AudioMixer(
    output: AudioOutput,
    config: PlayoutConfig = PlayoutConfig(),
    onTalkingChanged: (peerId: Int, talking: Boolean) -> Unit = { _, _ -> },
) : Closeable {
    fun push(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray)   // creates the peer's buffer on first use
    fun retainPeers(peerIds: Set<Int>)       // drops the buffers of peers who left
    val anyoneTalking: Boolean               // for disabling Talk in one-talker mode
    var oneTalkerAtATime: Boolean
    fun start()
    override fun close()
}
```

- One output-paced thread pops every peer's buffer each 20 ms, adds the samples, and clamps to 16 bits.
- `PlayoutBuffer` doesn't change apart from the end flag.

**One talker at a time** (local setting, off by default; no network effect):
- **Hearing:** while one peer is playing, other peers' audio is discarded until that transmission ends. If two start in the same 20 ms, the lower `peerId` wins, so the choice is stable.
- **Talking:** while anyone is playing, your Talk button is disabled.
- Two people can still press at the same instant, before either hears the other. Everyone with the setting on then hears only the first.

## Part 6: Desktop and Android

Both stay thin wrappers around `core`. Morse by sender and the buzz strength live in core's `GroupMorse`, and `Names` keeps names within 24 characters and the 64-byte wire limit.

**Desktop.**
- The console asks for **name** and **channel** (both remembered with `java.util.prefs`; press Enter to keep), then an optional **join code or IP**.
- The TCP/UDP prompt and the `--port` and `--peer-port` options are removed. Everything uses port 31771.
- The window shows:
  - the channel and your join code;
  - a peer list (name, talking light, ping);
  - your Morse controls;
  - received Morse as `Name: letters` lines.
- Changing channel means restarting the program.

**Android.**
- **Start screen:** name field, channel picker (1–48 with − / +), your join code, a "Join with code" field, and Start. Name and channel are remembered.
- **Call screen:** channel at the top, the peer list (name, talking light, ping), Talk and Morse hold areas, Morse by sender, and a "One talker at a time" switch. Back leaves the channel (sends `Bye`).
- **Merged Morse vibration:**
  - strength = peers keying ÷ connected peers, as amplitude 1–255;
  - updated on every change;
  - plain on/off where the phone has no amplitude control (`Vibrator.hasAmplitudeControl()`).

## Order of work (sprints)

Each sprint ends with `./gradlew build` passing and a commit on `group-calls`.

| Sprint | Work | Tested by |
|--------|------|-----------|
| G1 | `Channels`, `JoinCode` | Unit tests: round trips, every channel, check letter catches each single error, typo vs. invalid |
| G2 | `ChannelCipher`, new message types, `AudioFlags`, addressed `UdpTransport`; TCP removed | Unit tests: encode/decode each type, wrong channel → null, tampered packet → null, nonces unique |
| G3 | Multi-peer `Session`: peer table, `Hello`/name, `Bye` and tombstones, join addresses, gossip, ping | Unit tests with shortened timing over loopback, 3–4 sessions in one test: join through one peer, timeout, Bye, restart, rename, gossip never revives |
| G4 | `AudioMixer`, end flag, one-talker setting | Unit tests: mixing and clamping, per-peer talking lights, end flag, one-talker rules |
| G5 | Desktop: prompts, peer list, Morse by sender | Carrier + marasov |
| G6 | Android: start and call screens, merged vibration | Fone + Carrier + marasov: three-way call |
| G7 | Multicast discovery | Carrier, marasov and Fone on campus Wi-Fi |
| G8 | Docs (DESIGN.md, README, 00-overview), v0.2.0 debug build and release | Release checklist |

Multicast comes after the apps work: gossip and join codes are the fallback, so build and test them first.

## Done when

- [ ] Three devices (Carrier, marasov, Fone) on one channel all see each other, hear each other, and see each other's pings.
- [ ] Two talking at once are heard mixed; with one-talker on, only the first is heard.
- [ ] A device on another channel hears nothing and isn't listed.
- [ ] Joining by code works when multicast is off.
- [ ] Quitting one device removes it from the others' lists at once; pulling its Wi-Fi removes it within 5 s.
- [ ] Morse shows by sender, and the phone's buzz scales with how many are keying.
- [ ] DESIGN.md, README and 00-overview describe group calls.
- [ ] v0.2.0 (debug-signed) is published as a GitHub release.

## Out of scope

Privacy codes, real security (key exchange, authentication), relays across subnets, Opus compression, echo cancellation, and more than one channel at once.
