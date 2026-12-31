# Vellpix

Vellpix changes your Android home-screen wallpaper from online sources or a folder you choose.

## Download and install

Download the [latest Vellpix Android APK](Vellpix-Android.apk) to your Android device and open it. Android may ask you to allow installs from the browser or file manager you used.

This APK is debug-signed for direct testing and sideloading. Publishing on Google Play requires a signed release build made with a private signing key.

## Features

- Picture sources: Wallhaven, Steam game screenshots, NASA, Picsum, a selected picture folder, and a direct image link.
- Wallhaven category, style, search, resolution, and API key settings, with Safe, Sketchy, and NSFW purity options that rotate when you select multiple levels. NSFW's Any style rotates through General, Anime, and People categories.
- Schedules by minute, hour, day, selected weekdays, or several times per calendar month.
- Phone and tablet portrait and landscape resolution presets.
- **Change now** to update the home-screen wallpaper immediately.
- Downloaded online pictures are kept in the app's private `Pictures/Vellpix` folder, up to 30 images.

Android may delay background schedule runs to save battery.

## Build from source

Open this repository folder in Android Studio and let Gradle sync. The project uses JDK 17 and Android SDK 35. Run the `app` configuration on a connected device or emulator.

You can also build a debug APK from PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug
```

The build output is `app/build/outputs/apk/debug/app-debug.apk`. The repository's `Vellpix-Android.apk` is the latest debug build (version 1.1.1).

## App details

- Application ID: `com.lordkriz.vellpix`
- Minimum Android version: Android 7.0 (API 24)
- Download storage: app-specific `Pictures/Vellpix`

The Wallhaven API key is stored in Vellpix's private app settings. Keep your device account protected.
