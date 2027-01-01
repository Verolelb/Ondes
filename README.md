<a href="https://ko-fi.com/Y1S32DARR7"><img src="https://img.shields.io/badge/Buy%20me%20a%20Ko--fi-FF5E5B?style=for-the-badge&logo=kofi&logoColor=white" alt="Buy me a Ko-fi"></a>

# Ondes — Web Radio for Android and Windows

Ondes is a free, simple radio app. It plays thousands of web radio stations from
the [radio-browser.info](https://www.radio-browser.info/) directory on your
Android phone or your Windows PC. No account, no ads, no trackers.

*(The app interface is in French.)*

## Download and install

All files are on the
[Releases page](https://github.com/Verolelb/Ondes/releases/latest).
Pick the file for your device:

| Your device | File to download |
| --- | --- |
| Android phone (Android 7.0 or newer) | `Ondes-1.0.apk` |
| Windows 10 or 11, 64-bit — classic install | `Ondes-Setup-1.0.exe` |
| Windows 10 or 11, 64-bit — nothing to install | `Ondes-Portable-1.0.exe` |

### On your Android phone

1. Download `Ondes-1.0.apk` (you can also get `Ondes.apk` from this
   repository).
2. Open the downloaded file. If Android asks, allow installation from this
   source (unknown sources).
3. Tap **Install**, then **Open**. Ondes appears in your apps.

### On your Windows PC

**Installer (`Ondes-Setup-1.0.exe`)**

1. Double-click the file.
2. Windows may show a blue warning ("Windows protected your PC") because the
   app is new and not signed. Click **More info**, then **Run anyway**.
3. Follow the setup steps. Ondes gets a Start menu shortcut and a desktop
   shortcut.

**Portable (`Ondes-Portable-1.0.exe`)**

1. Double-click the file. The same Windows warning may appear: click
   **More info**, then **Run anyway**.
2. On the first launch, the file unpacks itself into `%LOCALAPPDATA%\Ondes`
   and starts Ondes. The next launches start at once.

The Windows app plays MP3, AAC, AAC+, OGG, FLAC and HLS streams.

## Your first steps in Ondes

1. **Find a station.** Type a style, a station name or a country in the search
   box, for example `dub`, `jazz` or `France`. The search is soft: "drum and
   bass" finds DnB, "dub" finds dub, "dubstep" finds dubstep.
2. **Narrow the list** with the filters: style, country, language, codec
   (MP3, AAC, OGG…) and bitrate. You can also change the sort order
   (relevance, popularity, bitrate…).
3. **Play.** Tap or click a station. Ondes tests several stream links at the
   same time and starts the first one that works, within 20 seconds at most.
4. **Keep your favorites.** Tap the star next to a station to add it to your
   favorites. Find it again with one tap.
5. **Control playback.** The mini-player at the bottom shows what is playing.
   On Android, playback continues in the background with controls in the
   notification, even when you leave the app.

## Screenshots

**Android**

<img src="docs/screenshots/1-home.png" width="230" alt="Android home screen"> <img src="docs/screenshots/2-search.png" width="230" alt="Search for dub on Android"> <img src="docs/screenshots/3-playing.png" width="230" alt="Playing King Dub Radio on Android">

**Windows**

<img src="docs/screenshots/1-windows-home.png" width="300" alt="Windows home screen"> <img src="docs/screenshots/2-windows-search.png" width="300" alt="Search for dub on Windows"> <img src="docs/screenshots/3-windows-playing.png" width="300" alt="Playing King Dub Radio on Windows">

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

## Good to know

- **The app is in French.** The README is in English because the code is open
  source.
- **Some stations may not play.** Web radios come and go, and some streams are
  offline or blocked in your country. Try another station.

- **No stations load?** Check your internet connection. The directory
  (radio-browser.info) is run by volunteers and can be slow for a moment.
- **Windows shows a warning?** It is normal for a new, unsigned app. Click
  **More info**, then **Run anyway**.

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
It also downloads FFmpeg `ffmpeg.exe` into `.toolchain/ffmpeg` and includes it
in the Windows app, next to the jar, in the `app` folder.

## How it works

- **Directory and data**: [radio-browser.info](https://www.radio-browser.info/),
  a free and open community database of web radios. No API key is needed.
- **Android playback**: [AndroidX Media3 ExoPlayer](https://developer.android.com/media/media3/exoplayer)
  (MP3, AAC, AAC+, OGG and HLS streams).
- **Windows playback**: [FFmpeg](https://ffmpeg.org/) (bundled with the app)
  decodes MP3, AAC, AAC+, OGG, FLAC and HLS streams, with the same parallel
  stream test and 20-second limit. The sound goes out through Java Sound.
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
    - `DesktopPlayer.java` — playback with FFmpeg, parallel stream probe and
      20-second connection limit.
    - `Picker.java` — filter selection window.
  - `desktop/launcher/OndesLauncher.cs` — launcher for the portable Windows exe.
  - `Station.java`, `RadioApi.java` and `SearchEngine.java` are shared by both
    apps (the Windows build compiles them straight from the Android folder).

## Support

Ondes is free. If you like it, you can buy me a Ko-fi:
[ko-fi.com/Y1S32DARR7](https://ko-fi.com/Y1S32DARR7). Thank you!

## License

Ondes is free software, released under the
[GNU General Public License v3.0](LICENSE) (GPL-3.0). You can use, modify and
share it, and any modified version must stay under the same license.

## Credits

Radio directory data comes from [radio-browser.info](https://www.radio-browser.info/),
built by volunteers. Radio streams belong to their respective stations.
