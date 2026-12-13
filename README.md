# Wi-Fi Walkie
CSE 310 Team 6

## Team Members
Travis Newbry

Christopher Rubio

John Arthur

## Software Description
Wi-Fi Walkie turns phones and computers into walkie-talkies over a local Wi-Fi network: no internet, no accounts, and no server. It runs on Android and on Windows and Linux desktops, which all talk to each other.

Everyone on the same Wi-Fi who picks the same **channel** (1 to 48) hears everyone else. Each device lists who's on the channel, who's talking, and each one's ping. Several people can talk at once and their voices are mixed. Turn on **half duplex** in settings to hear nothing while you transmit, like a real walkie. Flip the talk button's **Morse** switch to key Morse instead of talking: everyone hears a beep while you key, and your decoded letters show next to your name on their screens.

Devices on the same channel find each other by themselves on most networks. Some (many campus networks among them) block that; then one person reads out their **join code** (shown under Join Code) and the other types it in. The code holds their address and channel, and everyone else is then found through them.

Channels keep groups apart (each channel's traffic is encrypted with its own key), but they aren't private: anyone with the app could listen on every channel.

## Architecture
The app is written in Kotlin and built with Gradle, in three parts:

* `core`: all the networking, audio mixing and Morse logic, with its unit tests. It uses only plain Java and Kotlin libraries, so it runs on both Android and desktop.
* `desktop`: the Windows and Linux program, a Swing window on top of `core`.
* `android`: the Android app, a Jetpack Compose screen on top of `core`.

Devices talk to each other directly over UDP (peer to peer, no server), find each other by multicast and broadcast, and encrypt each channel with AES-GCM. See [DESIGN.md](DESIGN.md) for the full design.

## Instructions for Build and Use

Steps to build and/or run the software:

1. Install Java 17 or newer. (Gradle downloads JDK 25 and Kotlin itself the first time, so the first run takes a few minutes.)
2. Clone this repository and open a terminal in it.
3. Run the desktop program:
   ```
   ./gradlew -q --console=plain :desktop:run        (Linux / macOS)
   ./gradlew.bat -q --console=plain :desktop:run      (Windows)
   ```
4. To build the Android app, install the Android SDK (it comes with Android Studio). Gradle finds it through `sdk.dir` in `local.properties` or the `ANDROID_HOME` variable; without it, the build skips the app and still builds the desktop program. To install on a phone plugged in by USB with USB debugging on: `./gradlew :android:installDebug`. Use a real phone: the emulator sits behind its own private network, so other devices can't find it.
5. To run the tests: `./gradlew test`

Or download a [release](https://github.com/JohnnisArkumpo/WIFIWalkie/releases) (no build needed):
* **Windows:** unzip `wifi-walkie-<version>-windows.zip` and double-click `Wi-Fi Walkie.exe` in the `Wi-Fi Walkie` folder. It carries its own Java, so nothing else needs installing, and it opens without a terminal. (`./gradlew :desktop:windowsZip` builds it.)
* **Ubuntu:** `tar -xf wifi-walkie-<version>-ubuntu.tar`, then run `wifi-walkie-<version>/bin/wifi-walkie`. Install Java with `sudo apt install openjdk-17-jre` if needed.
* **Android** (13 or newer): install `wifi-walkie-<version>.apk`.

Instructions for using the software:

1. The app opens on the channel you used last (channel 1 the first time), with your device's name as your callsign. Click or tap the callsign to change it, and press **Connect** to go on the air.
2. Use + and − to pick a channel. Everyone on the same Wi-Fi and channel shows up in the peer list. If they don't, use **Join Code** to read out your code or type in someone else's.
3. Hold the big button to talk (on a computer, Space also works). Flip its **Morse** switch to key Morse instead.
4. Tap or click someone's Morse text to see their history; hold their row (or right-click it) to mute their beep.
5. Settings (⚙) has **Half duplex** and **Disconnect**. Close the window or the app to leave.

On Android the app asks once for location, which Android requires before it reveals the Wi-Fi network's name; if you say no, the name just isn't shown. It asks for the microphone the first time you talk.

**Use headphones** when two devices are in the same room, or one's speaker feeds back into the other's microphone. A computer without a microphone or speaker still runs: it prints a warning, and Morse still works.

Every device uses UDP port 31771, so run one copy per computer. If others don't show up:
* Make sure your firewall allows the program (or UDP port 31771). Windows asks the first time.
* Try a join code. Campus Wi-Fi may block automatic discovery, or block devices from reaching each other at all; a phone hotspot avoids both.

## Development Environment

To recreate the development environment, you need the following software and/or libraries with the specified versions:

* Java 17 or newer to start Gradle; the build itself uses JDK 25 (desktop and core) and JDK 17 (Android), which Gradle downloads as needed
* Gradle 9.8.1 (included as the Gradle wrapper, `gradlew`)
* Kotlin 2.4.21 (downloaded by Gradle)
* Android SDK 36, with Android Gradle Plugin 9.0.1 (the app runs on Android 13, API 33, and newer)
* Jetpack Compose (BOM 2026.03.01) with Material 3, AndroidX Core 1.18.0, Activity Compose 1.13.0 and Lifecycle 2.10.0
* FlatLaf 3.7.2, the desktop program's dark Swing theme
* The fonts DSEG7 Classic (channel display) and Roboto Mono (join codes and Morse), both under the SIL Open Font License and included in the repository
* Any editor; we used Android Studio, IntelliJ IDEA and Visual Studio Code

## Useful Websites to Learn More

We found these websites useful in developing this software:

* [Kotlin documentation](https://kotlinlang.org/docs/home.html)
* [Jetpack Compose](https://developer.android.com/develop/ui/compose)
* [Android AudioRecord](https://developer.android.com/reference/android/media/AudioRecord) and [AudioTrack](https://developer.android.com/reference/android/media/AudioTrack)
* [Java Sound API tutorial](https://docs.oracle.com/javase/tutorial/sound/)
* [Java MulticastSocket](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/MulticastSocket.html)
* [FlatLaf](https://www.formdev.com/flatlaf/)
* [JEP 392: Packaging Tool (jpackage)](https://openjdk.org/jeps/392)
* [ITU-R M.1677: International Morse code](https://www.itu.int/rec/R-REC-M.1677-1-200910-I/)
* [DSEG fonts](https://www.keshikan.net/fonts-e.html) and [Roboto Mono](https://fonts.google.com/specimen/Roboto+Mono)
* [Gradle Kotlin DSL](https://docs.gradle.org/current/userguide/kotlin_dsl.html)

## Software Features

* [x] LAN/CAN connection
* [x] Audio transmission
* [ ] Screen-off mode

Added beyond the original plan:

* [x] Group calls: several people talking at once, mixed together
* [x] 48 channels, each encrypted with its own key
* [x] Automatic discovery of others on the same channel (some networks, such as campus Wi-Fi, block it)
* [x] Join codes, for networks that block automatic discovery
* [x] Morse beeps, with per-person mute and a history of each person's decoded text
* [x] Ping shown for each person
* [x] Windows program that runs without installing Java, and an Ubuntu download

## Stretch Goals

* [ ] iOS port
* [x] Half-duplex mode
* [ ] Screen-off mode, where transmission is driven by the volume keys
* [x] Peer-2-peer
* [ ] Vibration transmission for morse code (tried, then replaced by beeps)
* [x] Encode communications for security
* [ ] "Repeat that" feature
* [x] Morse signal decoder
* [x] Desktop app and UI

## Future Work

The following items we plan to fix, improve, and/or add to this project in the future:

* [ ] Remember peers between runs, so devices on networks that block discovery find each other again without a new join code
* [ ] Adapt the Morse decoder to each sender's speed instead of using one fixed dot length
* [ ] Screen-off mode, with the volume keys as the talk button
* [ ] "Repeat that": replay the last thing someone said
* [ ] iOS port

## Team Communication
Discord server

## Team Responsibility

|Responsibility                      |Team Member(s)              |
|------------------------------------|----------------------------|
|Conducting Meetings                 | Travis                     |
|Maintaining Team Assignment List    | Travis                     |
|Ensuring GitHub is Working          | John                       |
|Maintaining README and Documentation| Travis                     |
|Create & Display Presentations      | Travis                     |
|Submit Team Assignments             | John                       |
|Task A: Networking                  | Travis                     |
|Task B: Desktop Audio               | John, Travis               |
|Task C: Android App                 | Travis                     |
|Task D: Morse Decoder               | Christopher                |
|Task E: Network Testing             | Travis                     |
|Task F: RTP Lite                    | Travis                     |
|Task G: Group Calls                 | Travis                     |
|iOS port                            | Christopher                |

## Reflections
