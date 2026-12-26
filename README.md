# SwipeClean

Clean up your phone gallery one swipe at a time. Native Android (Kotlin), no third-party UI libraries, no internet permission. Photo analysis runs on the phone.

| Gesture | Action |
|---|---|
| Swipe left | Put in the bin |
| Swipe right | Keep |
| Swipe up | Keep and mark as favourite |
| Tap a video, or the sound button | Sound on / off |
| Pinch, or double tap a photo | Zoom (up to 5x), drag to move around |

## Features
- Photos and videos shown in random order (or largest, newest, oldest first)
- Filters: photos, videos, screenshots, WhatsApp, month
- Undo
- Share to WhatsApp or any other app
- Bin review before anything is removed, with "move to trash" or "delete forever"
- Storage freed counter
- Smart piles (on-device ML Kit): documents and receipts, blurry photos, food, animals, vehicles, scenery
- Duplicate finder: identical files (SHA-256) and similar photos (difference hash)

## Requirements
Android 11 or newer.

## Get the APK with GitHub Actions (no Android Studio needed)
1. Create an empty repository on GitHub.
2. In the unzipped `SwipeClean` folder run:
   ```
   git init -b main
   git add .
   git commit -m "SwipeClean 1.0"
   git remote add origin https://github.com/YOUR_NAME/SwipeClean.git
   git push -u origin main
   ```
3. Open the **Actions** tab, wait for **Build APK** to finish, then download `SwipeClean-apk`.
4. Unzip it, copy `app-debug.apk` to your phone, open it and allow installing from that source.

## Or build in Android Studio
Open the folder, let Gradle sync, connect your phone and press **Run**.

## Notes
- Favourites are written to the gallery from the bin screen (Android asks you to confirm).
- Trashed files still use space until the phone empties its trash. "Delete forever" frees space at once.
- This debug APK is for personal use. Publishing to a store needs a signed release build.
