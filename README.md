# PitWatch for Android

**Direct, local-first Android control for Big Green Egg owners with EGG Genius — zero cloud accounts, zero lag, and Overnight Guard protection for low-and-slow backyard BBQ.**

- **Launch Website:** [https://gmascagni.github.io/PitWatch/](https://gmascagni.github.io/PitWatch/)
- **Direct Signed APK (`v1.1.1`, 1.7 MB):** [`docs/downloads/PitWatch-v1.1.1.apk`](docs/downloads/PitWatch-v1.1.1.apk)
- **APK SHA-256:** `D0C7F8B6D71A63270595E4FC6287B292B7C908B45859D4F381E0EEC8DDF66056`

## Highlights
- **Direct Bluetooth & Home Wi-Fi Control:** Pairs cleanly with your EGG Genius on your home network with instant failover and automatic reconnection.
- **Overnight Guard & Slide-to-Silence Alarms:** Sleep-resilient foreground watchdogs, battery exemption checks, silent-bypass emergency audio, and accidental-dismiss-proof lock-screen alerts.
- **Smooth Cook Graphs & Summary Cards:** Live target Halo Dial, real-time fan speed bar, custom probe names, smooth curves with a pit Sweet-Spot comfort band, dedicated Airflow strip, live endpoint pills, floating scrub card, Saved Cook Overlays, 1-tap Shareable Summary Card PNG, and spreadsheet export.
- **12 Big Green Egg Guides & Dinner Time Planner:** Brisket, Pork Butt, St. Louis & Baby Back Ribs, Pork Belly, Spatchcock Chicken & Turkey, Prime Rib, Tri-Tip, Turkey Breast, Chuck Roast, and Reverse-Sear Ribeye with `convEGGtor` setups and light-the-charcoal timing.
- **Night Smoke & Daylight Outdoor Themes:** Warm cast-iron dark mode and high-contrast sunlit limestone mode across phones, foldables, and tablets.

## Installing on Android (Sideload)
1. Download [`PitWatch-v1.1.1.apk`](docs/downloads/PitWatch-v1.1.1.apk) on your Android 8.0+ device.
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
