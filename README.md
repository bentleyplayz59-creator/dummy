# Dummy APK Factory

An Android application that generates and signs standalone dummy APKs directly on your phone—without needing a PC, server, or GitHub PATs.

## Features
- **Dummy Display Name**: Set any custom app label shown on the Android launcher.
- **Dummy Display Logo**: Pick any image from your phone's gallery to use as the app icon.
- **Random `com.*` Package Names Toggle**: Automatically generate unique `com.<word>.<word><id>` package names, or specify a custom base package name.
- **Batch Count**: Generate 1 to 50 distinct dummy APKs in one tap, each individually signed with Android v1/v2/v3 signatures so you can install or share them immediately.

## How to Build the APK via GitHub Actions (No PATs Needed)
1. Create a new repository on GitHub and upload all files from this ZIP.
2. GitHub Actions will automatically trigger on push (or you can trigger **Build Dummy APK Factory** manually under the **Actions** tab).
3. The workflow uses GitHub's built-in automatic `GITHUB_TOKEN` (`permissions: contents: write`)—no Personal Access Tokens required.
4. Once finished, open the **Releases** tab in your repository to download `app-release.apk`.
