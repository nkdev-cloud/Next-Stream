# Next Stream (Android, Kotlin)

Next Stream: a dark, modern video player. Dark, modern UI, English.

## Build the APK (Android Studio)
1. Install Android Studio (Koala or newer) and open this folder (File > Open).
2. Wait for "Gradle sync" to finish (needs internet the first time).
3. Build > Build APK(s).
4. APK: app/build/outputs/apk/debug/app-debug.apk. Copy it to the phone and install.
   Or plug in the phone (USB debugging on) and press Run.

## Features
- Three-dot menu (next to the playlist name): Add link, Play local video/audio (files from your phone, YouTube-style controls: tap to show, double-tap left/right = 10s back/forward, play/pause, seek bar), playlist options
- Paste a YouTube video link to add a class, or a playlist link to import ALL its videos as a new playlist
- Share a link from the YouTube app > Next Stream to add it directly
- Many playlists: create, rename, delete, copy videos between playlists
- Auto-play next video, previous/next, shuffle, repeat (off/all/one), speed 0.75x to 2x
- Resume where you left off (per video), watched marks and progress bar
- Drag to reorder, rename videos, remove with undo, sync imported playlists with YouTube
- Real titles and thumbnails fetched automatically, fullscreen player

- Splash screen: Next Stream logo for 3 seconds on launch

## Notes
- Playlist import works for Public and Unlisted playlists (no API key needed), up to about 200 videos.
- Some videos have embedding disabled by the owner; the app skips them automatically.
- Playback uses the official YouTube embedded player, so it plays while the app is open.
- Data is stored on the phone only.
