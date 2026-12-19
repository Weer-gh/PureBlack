English · [Русский](README.ru.md)

![SONIQ](docs/logo.svg)

# SONIQ

Offline music player for Android 9+ and macOS 13+. Listen to your own music without an account.

**[Android APK](https://github.com/Weer-gh/SONIQ/releases/download/v1.15/SONIQ-1.15-release.apk) · [macOS ZIP](https://github.com/Weer-gh/SONIQ/releases/download/v1.15/SONIQ-1.15-macOS.zip)** · Version 1.15

## macOS · Apple Silicon and Intel

![SONIQ on macOS with a sample library](screenshots/macOS.png)

Unzip the archive and move SONIQ to Applications. This build is ad hoc signed and has not been notarized by Apple. macOS may block the first launch.

Press ⌘O to import files or a music folder and ⌘F to search. Open an album and click a track to play it. Right-click a track to create a playlist. Switch between English and Russian in Settings → Language.

To build from source with Xcode installed, run `./macOS/build.sh`. The app and ZIP are written to `macOS/build/`.

## Android

[Roadmap](docs/roadmap.md)

## Library and playback

English is the default language. Choose English or Русский in **Settings → Language**.

<img src="screenshots/library.png" width="23%" alt="library">
<img src="screenshots/album.png" width="23%" alt="album">
<img src="screenshots/player.png" width="23%" alt="player">
<img src="screenshots/queue.png" width="23%" alt="queue">

Grant audio access to scan your collection, or open a single track from Settings. Refresh the library after moving files. Browse by album, artist or genre, search for tracks and manage the playback queue.

The track details panel shows source quality, player PCM output and the active route. Bluetooth transmission may differ from the displayed PCM format. For compatible USB DACs on Android 14+, SONIQ requests bit-perfect playback when sample rate, PCM encoding and channel layout match. Support depends on the device and firmware.

## Build

Open the project in Android Studio with JDK 17, Android SDK 35 and Build Tools 35.0.0. Configure the SDK in Android Studio or set ANDROID_HOME. The first build downloads dependencies.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

On Windows use gradlew.bat. Find the APK in `app/build/outputs/apk/debug/`. To sign your own release, use Android Studio’s Generate Signed App Bundle or APK wizard.

Built with Kotlin, Jetpack Compose, Material 3, Media3, Room, DataStore and Coil. [Architecture](docs/architecture.md) · [Tests and checksum](checks/README.md)

Copyright 2026 weer · [GPL-3.0-only](LICENSE)
