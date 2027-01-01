<a href="https://ko-fi.com/Y1S32DARR7"><img src="https://img.shields.io/badge/Buy%20me%20a%20Ko--fi-FF5E5B?style=for-the-badge&logo=kofi&logoColor=white" alt="Buy me a Ko-fi"></a>

# Ondes — Web Radio for Android and Windows

Ondes is a simple, fast radio app for listening to web radio stations from the
[radio-browser.info](https://www.radio-browser.info/) directory.
It runs on Android phones and on Windows PCs.

*(The app interface is in French.)*

## Android

<img src="docs/screenshots/1-home.png" width="230" alt="Android home screen"> <img src="docs/screenshots/2-search.png" width="230" alt="Search for dub on Android"> <img src="docs/screenshots/3-playing.png" width="230" alt="Playing King Dub Radio on Android">

Download `Ondes-1.0.apk` from the
[Releases page](https://github.com/Verolelb/Ondes/releases/latest) (also
available as `Ondes.apk` in this repository) and open it on your Android phone
(Android 7.0 or newer). You may need to allow installation from unknown
sources.

## Windows

<img src="docs/screenshots/1-windows-home.png" width="300" alt="Windows home screen"> <img src="docs/screenshots/2-windows-search.png" width="300" alt="Search for dub on Windows"> <img src="docs/screenshots/3-windows-playing.png" width="300" alt="Playing King Dub Radio on Windows">

Two downloads are on the
[Releases page](https://github.com/Verolelb/Ondes/releases/latest) (Windows 10
or 11, 64-bit):

- `Ondes-Setup-1.0.exe`: the installer. It installs Ondes with a Start menu
  shortcut and a desktop shortcut.
- `Ondes-Portable-1.0.exe`: the portable version, a single file with no
  installation. On the first launch it unpacks itself into
  `%LOCALAPPDATA%\Ondes` and starts Ondes. Next launches start at once.

The Windows app plays MP3 and AAC streams.

## Features

- **Soft search** across thousands of radio stations: type a style, a station
  name or a country. "drum and bass" finds DnB, "dub" finds dub, "dubstep"
  finds dubstep.
- **Filters**: style, country, language, codec (MP3, AAC, OGG…) and bitrate,
  plus several sort orders (relevance, popularity, bitrate…).
- **Favorites**: star a station and find it again with one tap.
- **Fast connection**: candidate stream URLs are tested in parallel and the
  first working link wins, with a hard 20-second limit.
- **Ko-fi button**: a "Buy me a Ko-fi" button opens
  [ko-fi.com/Y1S32DARR7](https://ko-fi.com/Y1S32DARR7) if you want to support
  the app.
- **Android extras**: background playback with media controls in the
  notification, keeps playing when you leave the app.
- **Lightweight**: no trackers, no ads, no account needed.

## Build from source

### Android

Requirements: JDK 17, Android SDK 34, Gradle 8.7.

```bash
gradle assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`.
The release build is signed with the local debug keystore
(`~/.android/debug.keystore`), which is enough to sideload the app on a phone.

The `build-apk.sh` script is a helper that uses the local, untracked toolchain
of the development machine and copies the result to `Ondes.apk`.

### Windows

Requirements: JDK 17 (with `jpackage`), Gradle 8.7 and internet access on the
first build (Gradle downloads JavaFX 17 and org.json from Maven Central).

```bash
gradle -p desktop fatJar
jpackage --type app-image --name Ondes --app-version 1.0 \
  --input desktop/build/libs --main-jar ondes-desktop.jar \
  --main-class com.ondes.desktop.Launcher --icon desktop/icon.ico \
  --dest desktop/dist --add-modules java.base,java.desktop,java.logging,java.xml,java.prefs,jdk.unsupported,jdk.crypto.ec
```

The `build-desktop.sh` script runs these steps and also builds the release
files: `Ondes-Setup-1.0.exe` (installer, needs WiX Toolset 3, downloaded
automatically) and `Ondes-Portable-1.0.exe` (single file: a small .NET
launcher, `desktop/launcher/OndesLauncher.cs`, with the app packed inside).

## How it works

- **Directory and data**: [radio-browser.info](https://www.radio-browser.info/),
  a free and open community database of web radios. No API key is needed.
- **Android playback**: [AndroidX Media3 ExoPlayer](https://developer.android.com/media/media3/exoplayer)
  (MP3, AAC, AAC+, OGG and HLS streams).
- **Windows playback**: [JavaFX Media](https://openjfx.io/) (MP3 and AAC
  streams), with the same parallel stream test and 20-second limit.
- **Code**:
  - `app/src/main/java/com/ondes/radio/` — Android app.
    - `RadioApi.java` — talks to the radio-browser mirrors.
    - `SearchEngine.java` — soft genre and parameter search.
    - `PlayerService.java` — foreground playback service, parallel stream probe
      and 20-second connection limit.
    - `MainActivity.java` — interface, filters, favorites, mini-player and
      Ko-fi button.
  - `desktop/src/main/java/com/ondes/desktop/` — Windows app (JavaFX).
    - `DesktopApp.java` — interface, filters, favorites, mini-player and
      Ko-fi button.
    - `DesktopPlayer.java` — playback, parallel stream probe and 20-second
      connection limit.
    - `Picker.java` — filter selection window.
  - `desktop/launcher/OndesLauncher.cs` — launcher for the portable Windows exe.
  - `Station.java`, `RadioApi.java` and `SearchEngine.java` are shared by both
    apps (the Windows build compiles them straight from the Android folder).

## Support

Ondes is free. If you like it, you can buy me a Ko-fi:
[ko-fi.com/Y1S32DARR7](https://ko-fi.com/Y1S32DARR7). Thank you!

## Credits

Radio directory data comes from [radio-browser.info](https://www.radio-browser.info/),
built by volunteers. Radio streams belong to their respective stations.
