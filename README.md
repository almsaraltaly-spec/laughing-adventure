# Tycoon City — Android app (branch `game-updates`)

Package: `com.almsaraltaly.tycooncity` · portrait · works offline · uses the phone's system text-to-speech.

## How it works
- The whole game is `android/app/src/main/assets/index.html` inside a tiny WebView app.
- Every push to this branch runs **build-apk** (GitHub Actions) which builds a signed APK and publishes a GitHub Release tagged `game-v<N>` containing `tycoon-city.apk`.
- The app checks these releases (Settings → App → Check for updates, and automatically at launch), shows a progress bar while downloading, then opens the installer.

## One-time setup (signing key)
Add two repository secrets (Settings → Secrets and variables → Actions):
- `KEYSTORE_B64` — contents of `KEYSTORE_B64.txt`
- `KEYSTORE_PASSWORD` — contents of `KEYSTORE_PASSWORD.txt`

Without them the workflow still builds, but only a TEST apk (artifact) and no release.
Never commit the `.jks` file. Keep a backup: if the key is lost, installed apps can no longer be updated.

## Publishing an update
1. Change `android/app/src/main/assets/index.html` (the game) and/or edit `android/RELEASE_NOTES.md` (shown in the update dialog).
2. Push to `game-updates`. The new release appears in a few minutes and phones will offer it.

## Local build
`cd android && gradle assembleRelease -PvCode=1 -PvName=1.0.0` (needs Android SDK + JDK 17).
