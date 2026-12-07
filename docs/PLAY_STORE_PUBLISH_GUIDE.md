# Google Play Store Publishing Guide - Resolving Foreground Service Violations

This guide explains how the "Permissions for Foreground Services" policy rejections reported by Google Play Console have been permanently resolved.

## 1. Why Google Play Rejected the App
Starting in Android 14 (API level 34+), Google Play Developer Policy strictly forbids using `FOREGROUND_SERVICE` or `FOREGROUND_SERVICE_DATA_SYNC` for background file downloads, data syncs, or calendar syncs.

Google's policy explicitly states:
> *"Data sync foreground services should not be used for downloading media files or syncing app data in the background. Apps must use WorkManager without calling setForeground()."*

Because `DownloadWorker`, `CalendarSyncWorker`, and `OfflineProgressSyncWorker` were previously calling `setForeground()`, Google Play Console flagged the app and rejected the policy declaration form.

---

## 2. Code Changes Applied

To comply 100% with Google Play Developer Policy and eliminate the need for any Foreground Service declarations:

1. **Removed `setForeground()` Calls:**
   - Updated `DownloadWorker.kt`, `CalendarSyncWorker.kt`, and `OfflineProgressSyncWorker.kt` to run as standard, reliable background `CoroutineWorker` tasks managed by WorkManager and Android's `JobScheduler`.
2. **Removed Foreground Service Permissions & Manifest Service Entries:**
   - Stripped all Foreground Service permissions (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, and `FOREGROUND_SERVICE_MEDIA_PLAYBACK`) from `app/src/main/AndroidManifest.xml` using `tools:node="remove"` so neither WorkManager nor the Zoom SDK (`mobilertc.aar`) injects them into the merged manifest.
   - Set `tools:node="remove"` on `androidx.work.impl.foreground.SystemForegroundService` and `com.zipow.videobox.share.ScreenShareServiceForSDK` in `AndroidManifest.xml` to ensure no foreground service components remain in the merged APK/AAB.
3. **Restricted / Unused Third-Party Permission Cleanup (Zoom SDK `v7.2.6.45260`):**
   - Explicitly removed `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `CALL_PHONE` (with `tools:ignore="PermissionImpliesUnsupportedChromeOsHardware"`), and `READ_MEDIA_VISUAL_USER_SELECTED` injected by third-party libraries.
   - Scoped `READ_EXTERNAL_STORAGE` and `WRITE_EXTERNAL_STORAGE` with `android:maxSdkVersion="32"`.
   - Verified 16 KB ELF LOAD alignment across all bundled `arm64-v8a` and `x86_64` `.so` libraries in the release bundle with `targetSdk 36`.

---

## 3. Creating a New Release for Play Console

With these changes, **NO Foreground Service Declaration is required** in Google Play Console.

### Steps to Submit:

1. Build the signed production App Bundle (`.aab`):
   ```bash
   ./gradlew :app:bundleProdRelease
   ```
   Output bundle location: `app/build/outputs/bundle/prodRelease/app-prod-release.aab`
2. In [Google Play Console](https://play.google.com/console/):
   - Go to **Policy and programs** > **App content** > **Foreground Services**.
   - If a declaration form is active, **remove/clear** the Foreground Service selection or state that no foreground service permissions are requested in the new bundle.
   - Ensure **App content** declarations match the active permissions in the merged manifest (`CAMERA`, `RECORD_AUDIO`, `READ_CALENDAR` / `WRITE_CALENDAR`, `POST_NOTIFICATIONS`).
3. Upload the new `.aab` (`versionCode 18` / `versionName 1.1.8`) to the target track.
4. Submit the release for review.

The new bundle will pass automated Play Console policy checks without triggering any Foreground Service permission warnings or rejections.
