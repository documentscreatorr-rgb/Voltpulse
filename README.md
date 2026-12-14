# VoltPulse

Lightweight native Android utility (Kotlin, XML Views + ViewBinding) featuring:
- **SuperVOOC Live Charging Animation Overlay** over the lock screen and system UI with live decimal battery progression, charging tier detection, and ETA.
- **Live Status Bar Network Speed Indicator** (`KB/s` → `MB/s` → `GB/s`) via `TrafficStats`, rendered as a position-tunable status bar overlay pill and dynamic notification icon.

## Building an APK on GitHub

1. Push this repository to GitHub (`main` or `master` branch).
2. Open the **Actions** tab in your GitHub repository and select the **Build Android APK** workflow (it runs automatically on push, or click **Run workflow** manually).
3. Once finished, download the **`VoltPulse-debug-apk`** artifact from the workflow summary and install `app-debug.apk` on your Android device (Android 8.0 / API 26+).

## Building Locally

```bash
chmod +x gradlew
./gradlew assembleDebug
```

The generated APK will be located at `app/build/outputs/apk/debug/app-debug.apk`.
