<div align="center">

<img src="docs/icon.png" alt="FT-track Icon" width="128" height="128" />

# FT-track

**Always-On 1-Second Android Device, Battery, Network & App Telemetry Monitor**

[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Open Source](https://img.shields.io/badge/Open%20Source-GitHub-181717?logo=github)](https://github.com/arc2898/Ft-track)
[![Version](https://img.shields.io/badge/Version-3.3-E2E2E2)](#key-features)
[![Privacy](https://img.shields.io/badge/Privacy-100%25%20On--Device-06B6D4)](#privacy--zero-cloud-design)

</div>

---

## Overview

**FT-track** is an open-source Android system monitor for **Android 8.0 Oreo (API 26) and newer**. While its foreground service is active, it samples live battery and network data approximately once per second. It stores telemetry in app-private SQLite and SharedPreferences, does not request Internet access, and disables Android backup. The SQLite database is not separately encrypted by the app; it relies on Android's app sandbox and device file-based encryption.

---

## Screenshots

<table>
  <tr>
    <td><img src="Screenshots/home.jpg" width="160" alt="Overview"/></td>
    <td><img src="Screenshots/battery.jpg" width="160" alt="Battery"/></td>
    <td><img src="Screenshots/network.jpg" width="160" alt="Network"/></td>
    <td><img src="Screenshots/app-usage.jpg" width="160" alt="App Usage"/></td>
    <td><img src="Screenshots/settings.jpg" width="160" alt="Settings"/></td>
  </tr>
</table>

---

## Key Features

- **Always-On 1-Second Telemetry Monitoring**:
  - Persistent `specialUse` foreground service (`SelfTrackMonitorService`) with boot auto-restart (`BootCompletedReceiver`) and live status-bar notification.
- **System-style Navigation & Appearance**:
  - Swipeable `HorizontalPager` pages with a labelled bottom navigation bar and a top-bar Settings action.
  - iOS-inspired system light/dark surfaces with selectable accent colours.
- **Apps & Screen Time**:
  - Shows Android-reported foreground time and per-app Wi-Fi/cellular traffic for today after the user grants Usage Access.
  - Does not invent per-app battery drain, storage size, multi-month history, or per-SIM traffic when Android does not provide those measurements.
- **Battery Charging & Draining Graphs + Health Optimizer**:
  - Real-time 1s graphs (`Live 1s`, `1H`, `24H`, `7D`) for **Battery Level (%)**, **Charge/Drain Current (mA)**, and **Temperature (°C)**.
  - Automatic **Charge & Drain Session** logging with average power (W), peak temp, and screen-on time.
  - A telemetry-derived battery condition score and live diagnostics. Capacity retention is shown only when the device reports a usable charge-counter value; the score is an estimate, not an OEM battery test.
- **Wi-Fi, Cellular & Hotspot Accounting**:
  - Saves Wi-Fi usage by SSID and shows device-wide aggregate cellular byte counters.
  - Uses Android's `UID_TETHERING` usage bucket for aggregate tethering traffic. On Android 16+ the active Wi-Fi hotspot interface name may also be available.
  - Android does not expose reliable per-client hotspot byte totals through these public APIs, and global cellular counters cannot accurately separate dual-SIM traffic. Radio labels use 5G NR / 4G LTE / 3G / 2G; the app does not claim to detect 5G standalone mode.
- **Real-Time Storage Telemetry**:
  - Live storage usage donut chart with Used space aligned on the right side and Free space on the left side.
- **Top-Right Settings Flyout & Permissions Sub-Page**:
  - Gear icon button in screen header opens Settings as a smooth modal flyout.
  - Dedicated **Device Permissions** sub-page inside Settings for Location, Phone State, Notifications, Battery Optimization, and Usage Access.
- **Local-only Data Handling**:
  - No Internet permission, cloud sync service, analytics SDK, or advertising SDK.
  - Android backup is disabled.

---

## How FT-track Works

### 1. Continuous 1-Second Telemetry Loop
- `SelfTrackMonitorService` keeps `SelfTrackEngine` alive in the background across Android 8.0–16+ (`minSdk = 26`, `targetSdk = 37`).
- The live engine targets approximately **one sample per second** while the foreground service is running. Historical battery/network graph points are persisted every tenth sample, then downsampled for display:
  1. `BatteryCollector` — reads `Intent.ACTION_BATTERY_CHANGED` + `BatteryManager` hardware properties.
  2. `NetworkCollector` — computes 1-second traffic deltas, isolates Wi-Fi vs Cellular, and detects the Android-reported radio generation such as 5G NR or 4G LTE.
  3. `StorageCollector` — reads `StatFs` and `Environment.getDataDirectory()` for real-time storage telemetry.
  4. `DeviceStatsCollector` — reads RAM, screen state, uptime, and suspend-time percentage.

### 2. Wi-Fi and Cellular Counter Attribution
```text
mobileDelta = currentMobileBytes - previousMobileBytes
totalDelta  = currentTotalBytes  - previousTotalBytes
wifiDelta   = max(0, totalDelta - mobileDelta)   // when Wi-Fi is active
```

These are device-wide counters. The displayed mobile subscription is context only; it is not a per-SIM traffic measurement. Hotspot traffic uses Android's system `UID_TETHERING` bucket and may combine Wi-Fi, USB and Bluetooth tethering. Usage Access is required for the tethering counter.

---

## Privacy & Zero-Cloud Design

- **Zero Internet Permission**: FT-track does not declare `android.permission.INTERNET`.
- **Zero Analytics / Zero Ads**: No third-party tracking SDKs, no cloud servers, and no external telemetry uploads.
- Telemetry stays in app-private SQLite and SharedPreferences. Android backup is disabled.
- The app does not add a separate encryption layer to the SQLite database; protection relies on Android's app sandbox and device file-based encryption.
- Data can be exported or cleared at any time from **Settings**.

---

## Building From Source

1. Clone the repository:
   ```bash
   git clone https://github.com/arc2898/Ft-track.git
   cd Ft-track
   ```
2. Open in **Android Studio** or build via Gradle:
   ```bash
   ./gradlew assembleDebug
   ```
