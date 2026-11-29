# CHROLLO LUCIFER — Android starter

This is the first Android app scaffold for Android 9–14 (minSdk 28, targetSdk 34).
It has a dark blue Phantom Troupe-themed screen and requests Android's media permissions.

## Important scope
This starter build only requests permission and counts media visible through MediaStore.
It does **not** upload, transmit, remotely browse, or share any files. The on-device owner
must know what the app does and explicitly approve sharing. Remote transfer and the
Flask control-panel integration are the next development stage.

Android 14 may grant access to selected photos/videos only. The app must respect that
limited selection and must not attempt to bypass it.

## Build
Requires JDK 17 and Android SDK platform 35 / build tools installed.

```bash
gradle assembleDebug
```

APK output:
`app/build/outputs/apk/debug/app-debug.apk`

You can also push this project to a GitHub repository and run the included
GitHub Actions workflow (`Build Android APK`) to produce the debug APK artifact.
