# Wi-fi Walkie
CSE 310 Team 6

## Team Members
Travis Newbry

Christopher Rubio

John Arthur

## Software Description
An Android app that transmits audio over WAN.
## Architecture
App will be programmed in Kotlin.

Kotlin 2.4,
JDK 25,
Gradle 9

See [DESIGN.md](DESIGN.md) for the full design.

## How It Works
Like a walkie-talkie: everyone on the same Wi-Fi who picks the same **channel** (1 to 48) hears everyone else. Each device lists who's on the channel, who's talking, and each one's ping. Several people can talk at once and their voices are mixed. Turn on **half duplex** in settings to hear nothing while you transmit, like a real walkie.

Devices on the same channel find each other by themselves on most networks. Some (many campus networks among them) block that; then one person reads out their **join code** (shown under Join Code) and the other types it in. The code holds their address and channel, and everyone else is then found through them.

Channels keep groups apart (each channel's traffic is encrypted with its own key), but they aren't private: anyone with the app could listen on every channel.

## Running the Desktop Program
Hold the big button (or Space) to talk. Flip its **Morse** switch to send Morse instead: everyone hears a beep while you key, and your letters show on your card on their screens.

You only need Java 17 or newer installed. The first run downloads JDK 25 and Kotlin automatically, so it takes a few minutes.

```
./gradlew -q --console=plain :desktop:run        (Linux / macOS)
./gradlew.bat -q --console=plain :desktop:run      (Windows)
```

Or download a release (no build needed):
* **Windows:** unzip `wifi-walkie-<version>-windows.zip` and double-click `Wi-Fi Walkie.exe` in the `Wi-Fi Walkie` folder. It carries its own Java, so nothing else needs installing, and it opens without a terminal. (`./gradlew :desktop:windowsZip` builds it.)
* **Ubuntu:** `tar -xf wifi-walkie-<version>-ubuntu.tar`, then run `wifi-walkie-<version>/bin/wifi-walkie`. Install Java with `sudo apt install openjdk-17-jre` if needed.

1. The window opens on the channel you used last (channel 1 the first time), with your computer's name as your callsign. Click the callsign to change it, and **Connect** to go on the air.
2. Use + and − to pick a channel. Everyone on the same Wi-Fi and channel shows up on the right. If they don't, use **Join Code** to read out your code or type in someone else's.
3. Hold Space (or the big button) to talk. Close the window or press Ctrl+C to leave.

**Use headphones** when two devices are in the same room, or one's speaker feeds back into the other's microphone. A computer without a microphone or speaker still runs: it prints a warning, and Morse still works.

Every device uses UDP port 31771, so run one copy per computer. If others don't show up:
* Make sure your firewall allows the program (or UDP port 31771). Windows asks the first time.
* Try a join code. Campus Wi-Fi may block automatic discovery, or block devices from reaching each other at all; a phone hotspot avoids both.

To run the tests: `./gradlew test`

## Running on Android
The Android app needs Android 13 or newer, and works with the desktop program and other phones. It opens on the channel you used last (tap **Connect** to go on the air), with the phone's name as your callsign (tap it to change it). It asks once for location, which Android requires before it reveals the Wi-Fi network's name; if you say no, the name just isn't shown. Hold the big button to talk (it asks for the microphone the first time), or flip its **Morse** switch to send Morse. Voices and Morse beeps play through the loudspeaker. Tap someone's Morse in the list to see their history, or hold their row to mute their beep. **Disconnect** is in settings (⚙).

Building it needs the Android SDK (installed with Android Studio). Gradle finds it through `sdk.dir` in `local.properties` or the `ANDROID_HOME` variable. Without it, the build skips the app and still builds the desktop program.

To install on a phone plugged in by USB with USB debugging on:

```
./gradlew :android:installDebug
```

The emulator sits behind its own private network, so other devices can't find it; use a real phone.

## Software Features

* [ ] LAN/CAN connection
* [ ] Audio transmission
* [ ] Screen-off mode

## Stretch Goals

* [ ] iOS port
* [ ] Half-duplex mode
* [ ] Screen-off mode, where transmission is driven by the volume keys
* [ ] Peer-2-peer
* [ ] Vibration transmission for morse code
* [ ] Encode communications for security
* [ ] "Repeat that" feature
* [ ] Morse signal decoder
* [ ] Desktop app and UI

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
|Task B: Desktop Audio               | John                       |
|Task D: Morse Decoder               | Christopher                |
|iOS port                            | Christopher                |

## Reflections
