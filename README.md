# Tycoon City — Android app (branch `game-updates`)

Package: `com.almsaraltaly.tycooncity` · portrait · works offline · uses the phone's system text-to-speech.

## How it works
- The whole game is `android/app/src/main/assets/index.html` inside a tiny WebView app.
- Every push to this branch builds an unsigned APK in GitHub Actions (`unsigned/`); it is then signed with the private key and published to `releases/` (`tycoon-city.apk` + `version.json`).
- The app checks these releases (Settings → App → Check for updates, and automatically at launch), shows a progress bar while downloading, then opens the installer.


## Publishing an update
1. Change `android/app/src/main/assets/index.html` (the game) and/or `android/RELEASE_NOTES.md`, and bump `android/version.properties`.
2. Push to `game-updates`: CI builds the unsigned APK, then it is signed (private key kept off GitHub) and `releases/tycoon-city.apk` + `releases/version.json` are updated. Phones then offer the update.

Latest APK: `releases/tycoon-city.apk` on this branch.
