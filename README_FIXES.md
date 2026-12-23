# Dummy APK Factory — Logo & Auto-Install Fix Patch

## What Was Fixed

1. **Custom Logos Not Applying (`ApkIconPatcher.kt`)**
   - **Root Cause:** Generated dummy APKs retained `res/mipmap-anydpi-v26/ic_launcher.xml` (Adaptive Icon XML) and/or `resources.arsc` entries pointing to default vector/placeholder drawables, causing Android 8+ launchers to display the default blue/green X-box placeholder icon instead of the selected PNG logo.
   - **Fix:** `ApkIconPatcher.applyLogoToUnsignedApk()` scales the chosen `Bitmap` to all standard densities (`mdpi` through `xxxhdpi`), replaces `ic_launcher.png` and `ic_launcher_round.png`, strips `mipmap-anydpi-v26/ic_launcher*.xml` overrides, and removes stale `META-INF` signatures before re-signing.

2. **"Install Unknown Apps" Settings Prompt (`InstallHelper.kt` & `AndroidManifest.xml`)**
   - Added `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />` to `AndroidManifest.xml`.
   - Added `InstallHelper.requestUnknownSourcesPermission()`, which checks `packageManager.canRequestPackageInstalls()` on Android 8.0+ (API 26+) and opens `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` scoped directly to your app's package.

3. **Automatic Install Prompt After Building (`InstallHelper.triggerApkInstall`)**
   - Configured `androidx.core.content.FileProvider` (`@xml/file_paths`) so generated APKs in `cache/apks/` can be shared safely via `content://` URIs on Android 7.0+ without `FileUriExposedException`.
   - As soon as APK generation + signing finishes, `InstallHelper.triggerApkInstall()` fires `Intent.ACTION_VIEW` with `application/vnd.android.package-archive` and `FLAG_GRANT_READ_URI_PERMISSION` to immediately bring up Android's system install confirmation dialog.
   - If the user had not granted unknown-source permission yet, it opens Settings first and automatically resumes the install prompt via `ActivityResultLauncher` as soon as they return.
