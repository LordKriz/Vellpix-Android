# Vellpix

Source code and releases: [github.com/LordKriz/Vellpix-Android](https://github.com/LordKriz/Vellpix-Android).

Vellpix changes your Android home-screen wallpaper from online sources or a folder you choose.

The app has **Home** and **Downloaded** tabs. Home contains wallpaper settings and a live countdown based on the last saved schedule. Editing schedule fields does not change the countdown until you save the schedule. Downloaded shows previews, lets you open or change both folders, and lets you save or unsave images with the star.

## Download and install

Download the [latest Vellpix Android APK](Vellpix-Android.apk) to your Android device and open it. Android may ask you to allow installs from the browser or file manager you used.

This APK is debug-signed for direct testing and sideloading. Publishing on Google Play requires a signed release build made with a private signing key.

## Features

- Picture sources: Wallhaven, Steam game screenshots, NASA, Picsum, a selected picture folder, and random images from your save folder.
- Wallhaven category, style, search, resolution, and API key settings, with Safe, Sketchy, and NSFW purity options that rotate when you select multiple levels. NSFW's Any style rotates through General, Anime, and People categories.
- Schedules by minute, hour, day, selected weekdays, or several times per calendar month.
- Phone and tablet portrait and landscape resolution presets, plus **Any screen size**.
- A live countdown to the next scheduled wallpaper change.
- **Change now** to update the home-screen wallpaper immediately.
- **Stop wallpaper changes** to cancel wallpaper work until you save the schedule again.
- Downloaded online pictures are kept in Vellpix's default pictures folder, up to 30 images by default. The Downloaded tab includes small image previews, **Open folder** controls for both folders, and a configurable limit from 1 to 500. Tapping an unfilled star copies an image to the save folder; tapping the filled star removes that copy. Saved copies are excluded from the download limit.

Android may delay background schedule runs to save battery.

## App updates

Vellpix checks the GitHub Releases page when it opens. A notification icon appears in the top bar only when a newer stable release has an APK attached. Tapping it downloads the APK and opens Android's installer. To publish an update, create a stable release with a version tag such as `v1.1.2` and attach the APK built for that version. Increase `versionCode` in `app/build.gradle.kts` for each update. The APK must use the same signing key as the installed app so Android can install it over the current version.

## Build from source

Open this repository folder in Android Studio and let Gradle sync. The project uses JDK 17 and Android SDK 35. Run the `app` configuration on a connected device or emulator.

You can also build a debug APK from PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug
```

The build output is `app/build/outputs/apk/debug/app-debug.apk`. The checked-in `Vellpix-Android.apk` is a debug-signed build of version 1.1.1; build from source to get the current code as an APK.

## App details

- Application ID: `com.lordkriz.vellpix`
- Minimum Android version: Android 7.0 (API 24)
- Default download storage: app-specific `Pictures/Vellpix`
- Default save storage: app-specific `Pictures/Vellpix/Saved`

The Wallhaven API key is stored in Vellpix's private app settings. Keep your device account protected.
