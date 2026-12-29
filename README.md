<div align="center">

<br/>

<img src="Logo.png" alt="PeerZap app icon" width="160" />

# PeerZap

### File sharing with the phone next to you

<br/>

[![Latest release](https://img.shields.io/github/v/release/SwitchToWork/PeerZap?style=for-the-badge&labelColor=0d1117)](https://github.com/SwitchToWork/PeerZap/releases)
[![Downloads](https://img.shields.io/github/downloads/SwitchToWork/PeerZap/total?style=for-the-badge&labelColor=0d1117)](https://github.com/SwitchToWork/PeerZap/releases)
[![License](https://img.shields.io/github/license/SwitchToWork/PeerZap?style=for-the-badge&labelColor=0d1117)](https://github.com/SwitchToWork/PeerZap/blob/main/LICENSE)

<br/>

[**About**](#about) · [**Features**](#features) · [**What's new**](#whats-new) · [**Screenshots**](#screenshots) · [**Install**](#install) · [**Build**](#build) · [**Credits**](#credits)

---

</div>

## About

**PeerZap** is a free, open-source Android app for sending files to nearby phones — over
Wi-Fi, Wi-Fi Direct, Bluetooth and the Quick Share protocol. It is written in Kotlin with
Jetpack Compose, in the [Pebble](https://github.com/SwitchToWork/Auris) design language.

No account, no ads, no tracking of its own: two phones find each other, one offers the
file, the other accepts, and the bytes go straight across.

- **Author** — BonkerUnkil (Bonki), owned by MockUpToAlive · [Telegram](https://t.me/MockUpToAlive)
- **Design language** — Convx Project · [SwitchToWork/Auris](https://github.com/SwitchToWork/Auris)
- **Licence** — GPL-3.0 · [License](LICENSE)

## Features

- **Send to a device** — pick files, choose a nearby phone, the other side accepts, and the
  file streams with live progress, speed and ETA.
- **Four ways to reach it** — Wi-Fi on the same network, Wi-Fi Direct when you are not on
  one, Bluetooth as a fallback (a switch in Settings, off by default), and the Quick Share
  wire protocol for stock Android phones.
- **The panel** — a Material 3 expressive sheet: cookie tiles that spring in, a ring that
  fills as the file moves, drag down to dismiss, and it pops up on its own when a file arrives.
- **A file manager** — twelve categories with live counts, search, folders, and Open, Send or
  Share for anything you tap.
- **Transfers that finish** — a foreground service keeps a transfer alive after the screen
  closes; history and notifications tell you how it went.
- **A design of its own** — Pebble's design language: OneGitSans, the sage palette in light,
  dark and pitch black, and six launcher icon variants.

## What's new

| | |
|---|---|
| **New** | The app rebuilt natively — Kotlin and Jetpack Compose, in Pebble's design language |
| | The whole engine ported: UDP discovery, the TCP offer / accept / stream transfer, the file manager and the Quick Share protocol |
| | Wi-Fi Direct group upgrade — the receiver creates a group, the sender joins it, and the file goes over Wi-Fi |
| | Bluetooth transfer over RFCOMM, as a switch in Settings, off by default |
| | The panel: cookie tiles, a spring-drawn progress ring and a bar |
| | Six launcher icons — Light, Snow, Vivid, Carbon, Midnight and Black |
| | About, What's new and Update pages, with the developer, the channel and the changelog in the app |
| **Better** | Swipe a device row left to send; live pending files; diagnostics log with Copy log |

## Screenshots

| Share | Devices | Transfers | Files |
| --- | --- | --- | --- |
| ![Share](docs/screenshots/share.png) | ![Devices](docs/screenshots/devices.png) | ![Transfers](docs/screenshots/transfers.png) | ![Files](docs/screenshots/files.png) |

| Panel | Settings | About | What's new |
| --- | --- | --- | --- |
| ![Panel](docs/screenshots/panel.png) | ![Settings](docs/screenshots/settings.png) | ![About](docs/screenshots/about.png) | ![What's new](docs/screenshots/whats-new.png) |

| Update | Launcher icon |
| --- | --- |
| ![Update](docs/screenshots/update.png) | ![Launcher icon variants](docs/screenshots/icon-variants.png) |

## Install

Download the APK from the [releases page](https://github.com/SwitchToWork/PeerZap/releases) and
open it. Android will ask you to allow installs from this source the first time.

Coming from the old 1.92 build? Uninstall it once — the signature changed.

## Build

JDK 17+, the Android SDK, then:

```sh
./gradlew :app:assembleRelease
```

The APK lands at `app/build/outputs/apk/release/app-release.apk`. GitHub Actions builds it on
every push (`.github/workflows/build-apk.yml`) and uploads it as the `PeerZap-apk` artifact.

## Layout

| Path | What is there |
|---|---|
| `app/src/main/java/com/peerzap/PeerZap.kt` | The state holder: engine lifecycle, observable state, every action the screens call |
| `app/src/main/java/com/peerzap/ui/` | Compose UI: theme, components, the four screens and the panel |
| `app/src/main/java/com/peerzap/qs/` | The Quick Share wire protocol (frames, crypto, sender, receiver) |

## Credits

**PeerZap** — by **BonkerUnkil (Bonki)**, age 20. Prompt engineering, Android debugging, UI/UX
design. Owned by **MockUpToAlive**. Telegram: [@MockUpToAlive](https://t.me/MockUpToAlive),
support group [@WorkFluentlySupport](https://t.me/WorkFluentlySupport).

**Pebble** — the design language (palette, type scale, components), from
[PebbleTube](https://github.com/SwitchToWork/PebbleTube) and
[Auris](https://github.com/SwitchToWork/Auris) by **Convx Project**.

**OneGit Sans** — the typeface, bundled with Pebble.

**Material Symbols** — the icon set, by **Google LLC**
([material-design-icons](https://github.com/google/material-design-icons)).

All of it is free software; this is too. See [License](LICENSE).
