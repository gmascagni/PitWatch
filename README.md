# PitWatch for Android

**Direct, local-first Android control for EGG Genius smoker controllers — zero cloud accounts, zero lag, and Overnight Guard protection for 14+ hour backyard smokes.**

- **Launch Website:** [https://gmascagni.github.io/PitWatch/](https://gmascagni.github.io/PitWatch/)
- **Direct Signed APK (`v1.0.0`, 1.7 MB):** [`docs/downloads/PitWatch-v1.0.0.apk`](docs/downloads/PitWatch-v1.0.0.apk)
- **APK SHA-256:** `21CBB5FB050C21F90F78047DD6FAC38D55F02318A288989963CAAF0BE1761518`

## Highlights
- **Direct Bluetooth & Home Wi-Fi Control:** Pairs cleanly with your EGG Genius controller on your home network with instant failover and automatic reconnection.
- **Overnight Guard & Slide-to-Silence Alarms:** Doze-resistant foreground watchdogs, battery exemption checks, silent-bypass emergency audio, and accidental-dismiss-proof lock-screen alerts.
- **Live Cockpits & Temperature Curves:** Live target Halo Dial, real-time fan speed bar, custom probe names reflected across charts, 18+ hour zoomable curves, time-stamped cook notes, CSV export, and Past Cook Ghost Overlays.
- **3-Stage Cook Programs & Carryover Rest Timer:** Automated multi-step smoke/ramp/hold schedules, weight-scaled brisket and pork butt guides, and one-tap rest countdowns.
- **Night Smoke & Daylight Outdoor Themes:** High-contrast outdoor daylight mode plus phone, foldable, and tablet layouts.

## Installing on Android (Sideload)
1. Download [`PitWatch-v1.0.0.apk`](docs/downloads/PitWatch-v1.0.0.apk) on your Android 8.0+ device.
2. Open the APK from Downloads / Files and confirm *Install unknown apps* if prompted.
3. *Samsung Galaxy users:* If blocked by **Auto Blocker**, temporarily disable *Settings -> Security and privacy -> Auto Blocker*, install PitWatch, then re-enable Auto Blocker.

## Building from Source
Open `pitwatch-android` in Android Studio (AGP / Kotlin / Compose, `compileSdk = 35`, `minSdk = 26`) or run from PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

---

*Another fine app by Digital Trail Labs LLC*  
*Independent companion app compatible with EGG Genius controllers; not affiliated with or endorsed by Big Green Egg.*
