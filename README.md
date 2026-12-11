<div align="center">

<img src="docs/icon.png" alt="FT-track Icon" width="128" height="128" />

# FT-track

**Always-On 1-Second Android Device, Battery, Network & App Telemetry Monitor**

[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Open Source](https://img.shields.io/badge/Open%20Source-GitHub-181717?logo=github)](https://github.com/arc2898/Self-Track)
[![Version](https://img.shields.io/badge/Version-3.2-E2E2E2)](#key-features)
[![Privacy](https://img.shields.io/badge/Privacy-100%25%20On--Device-06B6D4)](#privacy--zero-cloud-design)

</div>

---

## Overview

**FT-track** is an open-source, privacy-first Android system monitor built for **Android 8.0 Oreo (API 26) and newer**. It runs continuously in the background, sampling battery, network, storage, and app usage telemetry **every 1 second**, storing all historical records locally on-device with zero-knowledge AES-256-GCM encryption and zero cloud uploads.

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
- **Floating Liquid Glass Dock & Swipable Pages**:
  - `HorizontalPager` supporting smooth finger-swipe gestures across pages.
  - Floating, icon-only liquid glass bottom dock with live mini badges for battery % and Wi-Fi speed, plus a sliding selection indicator pill tracking finger drags in real time.
- **Pure Black & Shining Silver (#E2E2E2) Theme**:
  - High-contrast, minimalist design with Pure Black (`#000000`), Dark Gray (`#121212`), and **Shining Silver (`#E2E2E2`)** outlines.
- **Apps Section & Detailed App Analytics Flyout**:
  - Replaces traditional tabs with a dedicated **Apps** tab.
  - Top **Screen Time Telemetry Card** displaying today's screen time, 2-month accumulated screen hours, and top used apps.
  - Tapping any app opens a modal flyout with 2-month run time, battery used (mAh), storage occupied, and Wi-Fi vs Mobile SIM 1 / SIM 2 data breakdown with interactive trend charts.
- **Battery Charging & Draining Graphs + Health Optimizer**:
  - Real-time 1s graphs (`Live 1s`, `1H`, `24H`, `7D`) for **Battery Level (%)**, **Charge/Drain Current (mA)**, and **Temperature (°C)**.
  - Automatic **Charge & Drain Session** logging with average power (W), peak temp, and screen-on time.
  - **Battery Health Score (0–100)**, capacity retention (`mAh`), live diagnostic checks, and smart alerts.
- **Simultaneous Wi-Fi + Mobile Data, Wi-Fi-to-Wi-Fi & SIM-to-SIM Separation**:
  - **NetMonster Core-inspired** radio classification for precise 5G SA vs 4G LTE detection.
  - Isolates Wi-Fi SSIDs and SIM slot profiles (`SIM 1` vs `SIM 2`) independently.
- **Real-Time Storage Telemetry**:
  - Live storage usage donut chart with Used space aligned on the right side and Free space on the left side.
- **Top-Right Settings Flyout & Permissions Sub-Page**:
  - Gear icon button in screen header opens Settings as a smooth modal flyout.
  - Dedicated **Device Permissions** sub-page inside Settings for Location, Phone State, Notifications, Battery Optimization, and Usage Access.
- **Zero-Knowledge Encryption & Real-Time Sync**:
  - AES-256-GCM local storage encryption backed by Android Keystore.
  - Encrypted WebSocket cross-platform real-time sync connector.

---

## How FT-track Works

### 1. Continuous 1-Second Telemetry Loop
- `SelfTrackMonitorService` keeps `SelfTrackEngine` alive in the background across Android 8.0–16+ (`minSdk = 26`, `targetSdk = 37`).
- Every **1,000 ms**, the engine collects synchronized snapshots from:
  1. `BatteryCollector` — reads `Intent.ACTION_BATTERY_CHANGED` + `BatteryManager` hardware properties.
  2. `NetworkCollector` — computes 1-second traffic deltas, isolates Wi-Fi vs Cellular, and detects 5G SA vs 4G LTE.
  3. `StorageCollector` — reads `StatFs` and `Environment.getDataDirectory()` for real-time storage telemetry.
  4. `DeviceStatsCollector` — reads RAM, screen state, uptime, and deep sleep %.

### 2. Simultaneous Wi-Fi & SIM Traffic Isolation
```text
mobileDelta = currentMobileBytes - previousMobileBytes
totalDelta  = currentTotalBytes  - previousTotalBytes
wifiDelta   = max(0, totalDelta - mobileDelta)   // when Wi-Fi is active & enabled
```

---

## Privacy & Zero-Cloud Design

- **Zero Internet Permission**: FT-track does not declare `android.permission.INTERNET`.
- **Zero Analytics / Zero Ads**: No third-party tracking SDKs, no cloud servers, and no external telemetry uploads.
- All data stays inside your device's encrypted private storage and can be exported or cleared anytime from **Settings**.

---

## Building From Source

1. Clone the repository:
   ```bash
   git clone https://github.com/arc2898/Self-Track.git
   cd Self-Track
   ```
2. Open in **Android Studio** or build via Gradle:
   ```bash
   ./gradlew assembleDebug
   ```
