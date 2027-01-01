# Ondes — Web Radio for Android

Ondes is a simple, fast Android app for listening to web radio stations from the
[radio-browser.info](https://www.radio-browser.info/) directory.

<img src="docs/screenshots/1-home.png" width="260" alt="Home screen"> <img src="docs/screenshots/2-search.png" width="260" alt="Search for dub"> <img src="docs/screenshots/3-playing.png" width="260" alt="Playing King Dub Radio">

*(The app interface is in French.)*

## Features

- **Soft search** across thousands of radio stations: type a style, a station
  name or a country. "drum and bass" finds DnB, "dub" finds dub, "dubstep"
  finds dubstep.
- **Filters**: style, country, language, codec (MP3, AAC, OGG…) and bitrate,
  plus several sort orders (relevance, popularity, bitrate…).
- **Favorites**: star a station and find it again with one tap.
- **Fast connection**: candidate stream URLs are tested in parallel and the
  first working link wins, with a hard 20-second limit.
- **Background playback**: a foreground service with media controls in the
  notification keeps the radio playing when you leave the app.
- **Lightweight**: pure Java, Android framework UI, no trackers, no ads, no
  account needed.

## Install

Download `Ondes.apk` from this repository and open it on your Android phone
(Android 7.0 or newer). You may need to allow installation from unknown
sources.

## Build from source

Requirements: JDK 17, Android SDK 34, Gradle 8.7.

```bash
gradle assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`.
The release build is signed with the local debug keystore
(`~/.android/debug.keystore`), which is enough to sideload the app on a phone.

The `build-apk.sh` script is a helper that uses the local, untracked toolchain
of the development machine and copies the result to `Ondes.apk`.

## How it works

- **Directory and data**: [radio-browser.info](https://www.radio-browser.info/),
  a free and open community database of web radios. No API key is needed.
- **Playback**: [AndroidX Media3 ExoPlayer](https://developer.android.com/media/media3/exoplayer)
  (MP3, AAC, AAC+, OGG and HLS streams).
- **Code**: `app/src/main/java/com/ondes/radio/`
  - `RadioApi.java` — talks to the radio-browser mirrors.
  - `SearchEngine.java` — soft genre and parameter search.
  - `PlayerService.java` — foreground playback service, parallel stream probe
    and 20-second connection limit.
  - `MainActivity.java` — interface, filters, favorites and mini-player.

## Credits

Radio directory data comes from [radio-browser.info](https://www.radio-browser.info/),
built by volunteers. Radio streams belong to their respective stations.
