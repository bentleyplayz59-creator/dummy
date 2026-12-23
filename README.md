# Dummy APK Factory

Generate multiple standalone, installable dummy Android APKs directly on your device—completely offline, with zero GitHub Personal Access Tokens (PATs) required.

## Features
- **Dummy Display Name**: Set any custom app launcher name.
- **Dummy Display Logo**: Pick any image from your phone gallery (or use the built-in default icon).
- **Random `com.*` Toggle**: Automatically generate unique randomized `com.<word>.<word>` package names for every APK, or specify a custom base package name.
- **Batch Count (1–50)**: Generate multiple copies of the same dummy app with distinct package names and fresh v1/v2/v3 APK signatures in one tap.
- **Zero-PAT GitHub Actions Release**: Pushing to `main` (or running the workflow manually) builds `app-release.apk` and attaches it directly to your repository's **Releases** tab.

## How to Build on GitHub
1. Push this repository to GitHub (including the `.github/workflows/build-release.yml` file).
2. Open the **Actions** tab and wait for **Build Dummy APK Factory** to complete.
3. Download `app-release.apk` from the **Releases** tab and install it on your Android device.
