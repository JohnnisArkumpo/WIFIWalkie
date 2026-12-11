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
Like a walkie-talkie: everyone on the same Wi-Fi who picks the same **channel** (1 to 48) hears everyone else. Each device lists who's on the channel, who's talking, and each one's ping. Several people can talk at once and their voices are mixed, or you can turn on **one talker at a time** to hear only whoever started first.

Devices on the same channel usually find each other by themselves. If a network blocks that, one person reads out their **join code** (like `KQM-TRB-XAZ`, shown on their screen) and the other types it in. The code holds their address and channel, and everyone else is then found through them.

Channels keep groups apart (each channel's traffic is encrypted with its own key), but they aren't private: anyone with the app could listen on every channel.

## Running the Desktop Program
Hold space to talk (push-to-talk), or hold M (or the button) to send Morse, which decodes into letters labeled by sender.

You only need Java 17 or newer installed. The first run downloads JDK 25 and Kotlin automatically, so it takes a few minutes.

```
./gradlew -q --console=plain :desktop:run        (Linux / macOS)
./gradlew.bat -q --console=plain :desktop:run      (Windows)
```

1. The program prints this computer's network name and IP.
2. Enter your name, then optionally a join code or someone's IP (press Enter to skip), then a channel. Your name and channel are remembered for next time.
3. Click the window, then hold space to talk or M for Morse. Close the window or press Ctrl+C to leave.

**Use headphones** when two devices are in the same room, or one's speaker feeds back into the other's microphone. A computer without a microphone or speaker still runs: it prints a warning, and Morse still works.

Every device uses UDP port 31771, so run one copy per computer. If others don't show up:
* Make sure your firewall allows the program (or UDP port 31771). Windows asks the first time.
* Try a join code. Campus Wi-Fi may block automatic discovery, or block devices from reaching each other at all; a phone hotspot avoids both.

To run the tests: `./gradlew test`

## Running on Android
The Android app needs Android 13 or newer, and works with the desktop program and other phones. Pick your name and channel, then tap **Go to channel** (or type a join code first). Hold the green button to talk (it asks for the microphone the first time), or the blue button for Morse. Voices play through the loudspeaker. While anyone sends Morse the screen turns white and the phone buzzes, more strongly the more people are keying. **Leave** (or Back) leaves the channel.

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
