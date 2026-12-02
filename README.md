<div align="center">

<img src="docs/app_icon.png" alt="Self Track Icon" width="128" height="128" />

# Self Track

**Always-On 1-Second Android Device, Battery & Network Telemetry Monitor**

[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Open Source](https://img.shields.io/badge/Open%20Source-GitHub-181717?logo=github)](https://github.com/arc2898/Self-Track)
[![Privacy](https://img.shields.io/badge/Privacy-100%25%20On--Device-06B6D4)](#privacy--zero-cloud-design)

</div>

---

## Overview

**Self Track** is an open-source, privacy-first Android system monitor built for **Android 8.0 Oreo (API 26) and newer**. It runs continuously in the background, sampling battery, network, and device usage telemetry **every 1 second**, storing all historical records locally on-device in SQLite with zero cloud uploads.

Repository: **[https://github.com/arc2898/Self-Track](https://github.com/arc2898/Self-Track)**

---

## Key Features

- **Always-On 1-Second Monitoring**:
  - Persistent `specialUse` foreground service (`SelfTrackMonitorService`) with boot auto-restart (`BootCompletedReceiver`) and live status-bar notification.
- **Battery Charging & Draining Graphs + Health Optimizer**:
  - Real-time 1s graphs (`Live 1s`, `1H`, `24H`, `7D`) for **Battery Level (%)**, **Charge/Drain Current (mA)**, and **Temperature (°C)**.
  - Automatic **Charge & Drain Session** logging (start/end %, duration, average power in Watts, peak temperature, screen-on time).
  - **Battery Health Score (0–100)**, estimated capacity retention (`mAh`), live diagnostic checks, one-tap system optimization shortcuts, and configurable **Smart Charge Limit**, **Overheat**, and **Low Battery** alerts.
- **Simultaneous Wi-Fi + Mobile Data, Wi-Fi-to-Wi-Fi & SIM-to-SIM Separation**:
  - Tracks **Wi-Fi** and **Mobile Data** concurrently at 1-second resolution even when both radios are active simultaneously.
  - **Wi-Fi to Wi-Fi**: Separates cumulative RX/TX bytes, active duration, share percentage, and peak speed for every individual Wi-Fi SSID (`Home_5G`, `Office_WiFi`, etc.).
  - **SIM to SIM**: Separates mobile data per `subscriptionId` and SIM slot (`SIM 1` vs `SIM 2`), displaying carrier name and active radio generation (`5G`, `4G LTE`, `3G`).
  - **Per-App Breakdown**: Shows daily per-app foreground screen time and Wi-Fi vs Mobile consumption via `UsageStatsManager` and `NetworkStatsManager`.
- **Device Telemetry & Customization**:
  - Screen-On / Screen-Off duration, device unlocks, session length, RAM, storage, system uptime, and Deep Sleep %.
  - **Dark Mode** (`System` / `Light` / `Dark`), **6 Accent Color Presets** (`Cyan`, `Ocean`, `Emerald`, `Violet`, `Amber`, `Rose`), Plain-Text Report Export, **Privacy Policy**, **Terms & Conditions**, and **About** pages.

---

## How Self Track Works

### 1. Continuous 1-Second Telemetry Loop (`SelfTrackEngine`)
- `SelfTrackMonitorService` keeps `SelfTrackEngine` alive in the background across Android 8.0–16+ (`minSdk = 26`, `targetSdk = 37`).
- Every **1,000 ms**, the engine collects synchronized snapshots from:
  1. `BatteryCollector` — reads `Intent.ACTION_BATTERY_CHANGED` + `BatteryManager` hardware properties (`BATTERY_PROPERTY_CURRENT_NOW`, `CHARGE_COUNTER`, `EXTRA_VOLTAGE`, `EXTRA_TEMPERATURE`, `computeChargeTimeRemaining()` on API 28+), normalizing OEM µA/mA sign conventions.
  2. `NetworkCollector` — computes 1-second traffic deltas and maps them to active network identities.
  3. `DeviceStatsCollector` — reads `PowerManager.isInteractive`, `ActivityManager.MemoryInfo`, `StatFs`, `SystemClock.uptimeMillis()`, and `elapsedRealtime()`.
- Samples are kept in a **300-point (5-minute) in-memory ring buffer** for instant 1-second UI updates and batched every 5–10 seconds into SQLite (`SelfTrackDatabaseHelper`) with automatic 7-day retention pruning.

### 2. Simultaneous Wi-Fi-to-Wi-Fi & SIM-to-SIM Isolation
Android's `TrafficStats` exposes total device bytes (`getTotalRxBytes` / `getTotalTxBytes`) and mobile-only bytes (`getMobileRxBytes` / `getMobileTxBytes`), even when both Wi-Fi and Cellular interfaces are up simultaneously:

```text
mobileDelta = currentMobileBytes - previousMobileBytes
totalDelta  = currentTotalBytes  - previousTotalBytes
wifiDelta   = max(0, totalDelta - mobileDelta)   // when Wi-Fi transport is active
```

- **Wi-Fi-to-Wi-Fi**: `ConnectivityManager.NetworkCallback` (using `FLAG_INCLUDE_LOCATION_INFO` on Android 12+ and `WifiManager.connectionInfo` on Android 8–11) resolves the active SSID/BSSID and credits `wifiDelta` exclusively to that Wi-Fi network's daily row in `wifi_daily_usage`.
- **SIM-to-SIM**: `SubscriptionManager.getActiveDataSubscriptionId()` (API 30+) / `getDefaultDataSubscriptionId()` maps `mobileDelta` to the active SIM slot & subscription ID in `sim_daily_usage`.

### 3. Battery Health Scoring & Optimization
- Estimates real-world battery capacity retention by smoothing `CHARGE_COUNTER / level * 100` against the configured design capacity (`mAh`).
- Evaluates thermal stress minutes (`>= 39.5°C`), OS battery health flags, deep discharge events (`<= 15%`), high-wattage fast-charging duration, and dual-radio overlap to produce a live **0–100 Health Score** with actionable recommendations.

---

## Permissions Explained

| Permission | Purpose | Required? |
|---|---|---|
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Keeps the 1-second monitor active in the background | Yes |
| `POST_NOTIFICATIONS` | Shows live telemetry status & battery health alerts (Android 13+) | Recommended |
| `ACCESS_FINE_LOCATION` | Allows Android OS to reveal connected Wi-Fi SSID names for Wi-Fi-to-Wi-Fi separation (no GPS coordinates are ever stored) | Optional |
| `READ_PHONE_STATE` | Identifies SIM 1 vs SIM 2 subscription & 5G/4G radio type | Optional |
| `PACKAGE_USAGE_STATS` | Enables per-app screen time & Wi-Fi/Mobile usage breakdown | Optional |
| `RECEIVE_BOOT_COMPLETED` | Resumes monitoring automatically after reboot | Optional |

---

## Privacy & Zero-Cloud Design

- **Zero Internet Permission**: Self Track does not declare `android.permission.INTERNET`.
- **Zero Analytics / Zero Ads**: No third-party tracking SDKs, no cloud servers, and no external telemetry uploads.
- All data stays inside your device's private app storage and can be exported or cleared anytime from **Settings**.

---

## Building From Source

1. Clone the repository:
   ```bash
   git clone https://github.com/arc2898/Self-Track.git
   cd Self-Track
   ```
2. Open in **Android Studio** or build via Gradle:
   ```bash
   ./gradlew assembleDebug testDebugUnitTest
   ```

---

## Creator

<img src="docs/arc_pfp.png" alt="arc" width="64" height="64" />

**Created by arc** ([@arc2898](https://github.com/arc2898/Self-Track))
Open-source project released at **[https://github.com/arc2898/Self-Track](https://github.com/arc2898/Self-Track)**.
