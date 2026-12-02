# Drainly

Drainly is an on-device Android battery-drain monitor. It records battery measurements, calculates rolling consumption rates, and warns when a configurable limit is exceeded.

## Features

- Configurable monitoring slots with independent intervals, thresholds, units, and charging behavior.
- Consumption in percentage points per hour or mAh per hour.
- Foreground monitoring, persistent status notification, home-screen widget, and restart recovery.
- Battery history with a readable OLED-friendly chart and charging periods.
- CSV and PNG export, plus settings export and import.
- Theme, retention, sampling, alert text, cooldown, and diagnostics settings.
- Local-only storage: battery history and settings remain on the device.

## Requirements

- Android 8.0 (API 26) or newer.
- Android Studio with JDK 21 and Android SDK 36 to build from source.

## Build

Open the project in Android Studio and run the `app` configuration, or execute:

```powershell
.\gradlew.bat :app:assembleDebug
```

For uninterrupted monitoring, allow notifications and exclude Drainly from battery optimization when the app asks.
