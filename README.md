# Fast DL (`v1.0.0.0`)

**Fast DL** is a high-speed, multi-engine Android media downloader developed by **MD Azim** (**Powered by Lover AI**).

> **Note:** This public repository hosts the official signed Release APK, auto-update manifest, and user documentation. Source code is maintained privately.

---

## Key Features

- **Universal Platform Support:** Download audio and video from **YouTube, Facebook, TikTok, Instagram, X (Twitter), SoundCloud, Vimeo**, and general web media links.
- **4-Layer Cascading Extraction Engine:** Automatically fails over across **NewPipeExtractor**, **yt-dlp + FFmpeg**, **Native C++ / Direct Platform Parsers**, and **Cloud Relay Fallbacks** so downloads stay reliable even if one extractor fails.
- **Snaptube-Style Instant Share Overlay:** Tap **Share -> Fast DL** inside YouTube, TikTok, or Facebook to pick your quality without leaving the video app—no splash delay, and tapping **OK** returns you straight back to your video screen.
- **Complete Quality Ladder (Button Phones to 4K Smartphones):**
  - **Audio / Music:** `MP3 48k` (feature phone friendly), `MP3 128k`, `M4A / AAC`, `MP3 192k`, `MP3 320k`, `WEBM / OPUS`, and `WAV Lossless`.
  - **Video:** `144p 3GP`, `240p 3GP`, `360p MP4`, `480p MP4`, `720p HD MP4`, `1080p Full HD MP4`, up to `1440p 2K / 2160p 4K`.
- **Clean File Organization:** Saves clean media files directly into:
  - Audio: `Internal Storage / Fast DL / Audio`
  - Video: `Internal Storage / Fast DL / Video`
  - Zero clutter or sidecar thumbnail/metadata files.
- **Advanced Transfer Manager:**
  - **Completed:** Tap any downloaded track/video to open with Google Files, MX Player, VLC, or your favorite player.
  - **Running:** Real-time percentage (`%`), `MB / MB` progress, transfer speed, **Stop/Pause**, and **Delete** controls.
  - **Interrupted:** Resume paused or interrupted downloads from the exact byte offset where they stopped.
- **Personalization & Controls:**
  - **Network Rules:** Wi-Fi only, Mobile Data only, or Wi-Fi & Mobile Data *(default)*.
  - **4 Color Themes:** White, Black, Blue, and Red.
  - **11 UI Languages:** English *(default)*, Bengali (বাংলা), Urdu (اردو), Spanish, Arabic, Russian, Chinese (Simplified), Chinese (Hong Kong), French, Kannada, and Turkish.
- **Mandatory In-App GitHub Auto-Update:** Checks this repository in the background and prompts **New Version Available -> Download -> Package Installer** whenever a newer release is published.

---

## Download & Installation

1. Download the signed Release APK directly: [**Fast-DL-v1.0.0.0-release.apk**](https://github.com/ajim1869471618-449307112/Fast-DL/raw/main/release/Fast-DL-v1.0.0.0-release.apk) (or visit [**Releases**](https://github.com/ajim1869471618-449307112/Fast-DL/releases/latest)).
2. Open the APK on your Android device (**Android 8.0 / API 26** through **Android 17 / API 37**; `arm64-v8a` & `armeabi-v7a`).
3. Allow **Install unknown apps** if prompted by Android.
4. Launch **Fast DL** and grant Storage/Media and Notification permissions on first start.

---

## How to Use

### Method 1: Instant Share (Recommended)
1. Open YouTube, Facebook, TikTok, or Instagram and tap **Share**.
2. Choose **Fast DL** from the share sheet.
3. Select your desired **Music** or **Video** quality (each option displays exact or estimated file size).
4. Tap **Start Download**, then tap **OK** to stay right inside your original app while Fast DL downloads in the background.

### Method 2: Paste Link Inside Fast DL
1. Copy any supported media link.
2. Open **Fast DL**, tap the **Paste** icon, and tap **Fetch Formats & Download**.
3. Pick your format and track progress inside the **Downloads** tab.

---

## Developer & Support

- **Developer:** MD Azim
- **Powered by:** Lover AI
- **Package ID:** `com.azim.fast.dl`
- **Minimum Android:** API 26 (Android 8.0)
- **Target & Compile SDK:** API 37 (Android 17)
- **Bug Reports & Help:** Use the **WhatsApp** or **Write Email** buttons inside the app's **About** screen, or email `ajim1869471618@gmail.com`.

---

## Publishing Future Updates (Maintainer Guide)

Whenever a new signed release APK (e.g. `v1.0.0.1` or `v2.0.0.0`) is ready:
1. Update the APK inside `release/` (or upload it as an `.apk` asset on a new GitHub Release tag).
2. Update `update.json` on `main` with the new `versionCode`, `versionName`, `apkUrl`, `sha256`, `sizeBytes`, and `changelog`.
3. Existing **Fast DL** installations automatically detect the newer release, enforce the mandatory update gate, download the APK in-app, and launch Android Package Installer.
