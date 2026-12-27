<div align="center">
  <img src="readme-res/logo.png" width="20%" alt="MPLoc logo" />
  <h1>MPLoc</h1>
  <p>
    Offline local music player for Android with a Material 3 Expressive interface — a fork of <a href="https://github.com/MrDemonc/Lune">MrDemonc/Lune</a>.
  </p>
  <p>
    <img src="https://img.shields.io/badge/Android-API%2024%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android API 24+" />
    <img src="https://img.shields.io/badge/Kotlin-100%25-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin 100%" />
    <a href="LICENSE">
      <img src="https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge" alt="License GPL-3.0" />
    </a>
    <a href="https://github.com/MrDemonc/Lune">
      <img src="https://img.shields.io/badge/Upstream-MrDemonc%2FLune-181717?style=for-the-badge&logo=github&logoColor=white" alt="Upstream MrDemonc/Lune" />
    </a>
  </p>
</div>

## 🔒 Privacy & Security

MPLoc inherits Lune's offline-first privacy model:

- **Zero Internet Access**: Does not request the `INTERNET` permission and never connects to any network, server, or external service.
- **No Trackers**: Zero analytics SDKs, telemetry, crash reporters, or ads.
- **100% Offline**: Plays audio strictly from local device storage — no streaming, accounts, or cloud dependencies.
- **No Data Collection**: Everything stays on your device.
- **Open Source**: Licensed under [GPL-3.0](LICENSE) with the full source code available for audit.
- **Minimal Permissions**: Only permissions required for local audio playback and visualization.

## ✨ Features

- **Material 3 Expressive UI**: Built with Jetpack Compose, dynamic color support, light/dark/auto theme switching, and smooth animations.
- **Dark Defocus Widgets**: Home screen widgets powered by `RenderEffect` (Android 12+) with a software blur fallback.
- **Live Lyrics**: Integrated lyrics viewer with synchronized scrolling and smooth animations.
- **Queue & Playlists**: Shuffle, repeat, queue persistence, and custom local playlists.
- **Automix & Crossfade**: 12-second smooth transitions between tracks.
- **Sleep Timer**: Off, 15m, 30m, or 60m playback timer.
- **10-Band Equalizer & Audio DSP**:
  - **Bass Boost**: Hardware low-end enhancement beyond EQ slider values.
  - **Spatial Audio**: Soundstage widening via Android's `Virtualizer` with smooth transitions.
  - **Loudness Enhancer**: Gain boost from 0 to 30 dB via Android's `LoudnessEnhancer`.
  - **Balance**: Real-time left/center/right stereo panorama control preserved across tracks.
  - **Reverb**: `EnvironmentalReverb` (API 31+) with `PresetReverb` fallback (Room, Hall, Plate, Stage, Arena, Cathedral).
  - **Pitch & Speed**: Linked playback speed and pitch control from `0.5x` to `2.0x` via `PlaybackParams`.
  - **Dynamics Processor**: Multi-band compression and limiter with presets (*Light*, *Medium*, *Strong*, *Night*).
- **Visualizer**: Real-time bar visualizer synchronized to playback.
- **HI-FI Audio Format Support**: Built on Android's `MediaPlayer`, supporting MP3, AAC (`.aac`/`.m4a`), FLAC, Vorbis (`.ogg`), Opus, WAV, WV (WavPack), ALAC, AMR, MIDI, and MP2.
- **Localization & Customization**: English and Spanish UI support, plus custom in-app title option.

## 📱 Screenshots

> Screenshots below reflect the upstream Lune UI.

<p align="center">
  <img src="readme-res/1.png" width="140">
  <img src="readme-res/2.png" width="140">
  <img src="readme-res/3.png" width="140">
  <img src="readme-res/4.png" width="140">
  <img src="readme-res/5.png" width="140">
</p>

<p align="center">
  <img src="readme-res/6.png" width="140">
  <img src="readme-res/7.png" width="140">
  <img src="readme-res/8.png" width="140">
  <img src="readme-res/9.png" width="140">
  <img src="readme-res/10.png" width="140">
</p>

<p align="center">
  <img src="readme-res/11.png" width="140">
  <img src="readme-res/12.png" width="140">
  <img src="readme-res/13.png" width="140">
  <img src="readme-res/14.png" width="140">
  <img src="readme-res/15.png" width="140">
</p>

<p align="center">
  <img src="readme-res/16.png" width="140">
  <img src="readme-res/17.png" width="140">
  <img src="readme-res/18.png" width="140">
  <img src="readme-res/19.png" width="140">
  <img src="readme-res/20.png" width="140">
</p>

## 🛠 Build Requirements

- **JDK 17+**: Required for the Gradle build configuration.
- **Android SDK 37**: Targets and compiles against Android API 37.
- **Gradle**: Uses the included Gradle wrapper (`8.x+`).

For signed release builds, create `keystore.properties` in the project root:

```properties
storeFile=key-file.jks
storePassword=password
keyAlias=alias
keyPassword=password
```

## 🚀 How to Build

1. **Clone the repository**:

```bash
git clone https://github.com/windex-paster/MPLoc.git
cd MPLoc
```

2. **Configure the SDK environment**:
   Ensure `ANDROID_HOME` points to your local Android SDK installation.

3. **Build the release APK**:

```bash
./gradlew assembleRelease
```

The output APK is currently written to `app/build/outputs/apk/release/Lune-release.apk` (the Android app ID, package name, and build output have not been renamed yet).

## 📚 Project Docs & Community

- [License (GPL-3.0)](LICENSE)
- [Third-Party Notices](THIRD_PARTY_NOTICES.md)
- [Security Policy](SECURITY.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [Technical Reference](TECHNICAL_REFERENCE.md)

## 🤝 Credits & Attribution

MPLoc is a fork of **[MrDemonc/Lune](https://github.com/MrDemonc/Lune)**, distributed under the terms of the [GNU General Public License v3.0](LICENSE).

- **MrDemonc**: Original Lune Creator & Lead Developer.
- **Desukia**: Design testing and UX feedback for upstream Lune.
