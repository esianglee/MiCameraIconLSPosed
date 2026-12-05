# MiCamera Pixel Icon — LSPosed source project

This is a minimal legacy-Xposed API module source project. It changes only the icon returned for package `com.android.camera` inside Pixel Launcher (`com.google.android.apps.nexuslauncher`). It does not change the camera APK or its activities.

## Build
1. Open this folder in Android Studio (JDK 17; Android SDK Platform 35).
2. Allow Gradle to sync and download dependencies.
3. Build > Build Bundle(s) / APK(s) > Build APK(s).
4. Install the resulting `app-debug.apk`.

## Enable
1. Enable **MiCamera Pixel Icon** in LSPosed.
2. In module scope, select **Pixel Launcher** (`com.google.android.apps.nexuslauncher`) only.
3. Force-stop Pixel Launcher or reboot. If the icon is cached, remove the old home-screen shortcut and add it again.

## Important
- Target package is fixed to `com.android.camera`; the launcher activity confirmed for the camera is `com.android.camera/.Camera`.
- This source uses the legacy Xposed API (`de.robv.android.xposed`). It is intended for LSPosed's legacy API compatibility.
- The hook covers `PackageItemInfo.loadIcon(PackageManager)` and `LauncherActivityInfo.getIcon(int)`. Pixel Launcher versions may use another icon-loading path; if the icon does not change, provide an LSPosed log and launcher version so the hook can be adjusted.
- The icon layers were extracted from Pixel Camera APK version 4.4.020.163412804.
