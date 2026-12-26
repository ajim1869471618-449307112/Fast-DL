# Fast DL (`v2.1.2`)

**Fast DL** is a high-speed, multi-engine Android media downloader and background popup player written in **Pure Java + C++17 NDK** by **MD Azim** (**Powered by Lover AI**).

---

## What's New in `v2.1.2`

- **YouTube Playlist Batch Downloader:** Paste or share any YouTube playlist link (or open full playlists directly from video links) with **Select All / Deselect All**, individual track checkboxes, a global quality bar (`M4A`, `MP3 128k`, `MP3 320k`, `360p`, `720p HD`, `1080p Full HD`), per-track custom quality/MB selection, and a live **Total MB** counter on the Download button.
- **Universal `Play` & Overlay Popup Mini-Player (AndroidX Media3):** Tap **Play** right above any format or playlist list to stream in an overlay popup box without leaving YouTube, Chrome, or your active app. Supports **Play/Pause, `-10s`, `+10s`, `Previous`, `Next`, `Download` (round-trip to quality picker), `Close`**, lock-screen/notification media controls, screen-off playback, Recents swipe auto-stop (`onTaskRemoved`), and wired/Bluetooth headphone button controls.
- **Expanded Universal Platform Support:** Now supports **Suno AI** (`suno.com`, `suno.ai`), **StarMaker** (`starmakerstudios.com`), **Reddit**, **Pinterest**, and direct web audio/video/HLS streams (`.mp4`, `.mp3`, `.m4a`, `.webm`, `.m3u8`, HTML media tags) alongside **YouTube, Facebook, TikTok, Instagram, X (Twitter), SoundCloud, and Vimeo**.
- **Authentic Formats & Multi-Language Audio:** Shows real extracted stream sizes and multi-language/dubbed audio tracks ordered cleanly (**MP4/M4A -> MP3 48k–320k -> WEBM/OPUS -> WAV**), plus full progressive & adaptive video ladder (**144p 3GP up to 1080p60 / 1440p / 4K HDR**), with **Last-Used Format Auto-Remember**.
- **Zero-Fail Parallel Engine & Unlimited Smart Queue:** Instant single-tap download start, parallel adaptive video+audio downloading, automatic stream URL refresh (`403`/`410` recovery without losing MB progress), `NetworkCallback` auto-resume, unlimited smart FIFO queue (`1–3` configurable concurrent transfers), container-smart lossless muxing, and a **Share** action on every completed download.
- **Lighter 64-Bit Release Build (`arm64-v8a`):** Dedicated 64-bit native build (`~56.7 MB`, down from 97 MB), `1.2s` fast startup, lazy extractor initialization, bounded background thread pool, and 6-hour update check caching.

---

## Key Features

- **Package & SDK:** `com.azim.fast.dl` • `minSdk 26` (Android 8.0) • `compileSdk / targetSdk 37` (Android 17) • `arm64-v8a` native C++17 NDK (`16 KB` page-aligned).
- **Clean Storage Organization:** Audio saves into `Internal Storage / Fast DL / Audio` and video saves into `Internal Storage / Fast DL / Video` with immediate `MediaStore` & gallery/music indexing.
- **Transfer Manager:**
  - **Completed:** `Play` in your device player, `Share` directly to friends/apps, or `Delete`.
  - **Running:** Live `%`, transferred MB/GB, speed or queue status, **Pause**, and **Delete**.
  - **Interrupted:** Seamless byte-range resume right from the exact stopped position.
- **Personalization:** Wi-Fi only / Mobile Data only / Wi-Fi & Mobile Data *(default)*, Configurable Queue Concurrency (`Auto` / `1` / `2` / `3`), 4 Themes (White, Black, Blue, Red), Background Battery optimization shortcut, and 11 UI Languages.
- **Mandatory Auto-Update Gate:** Verifies SHA-256 checksums against GitHub Releases & `update.json` and displays bulleted changelogs before installing via Android PackageInstaller.

---

## Download & Installation

1. Download the signed Release APK: [**Fast-DL-v2.1.2-release.apk**](https://github.com/ajim1869471618-449307112/Fast-DL/releases/latest) (or [direct mirror](https://github.com/ajim1869471618-449307112/Fast-DL/raw/main/release/Fast-DL-v2.1.2-release.apk)).
2. Signed with APK Signature Schemes **v2 + v3 + v4** for **arm64-v8a** Android 8.0–17+ devices.
3. Allow **Install unknown apps** when prompted, then grant Storage/Media and Notification permissions on first launch.

---

## Building from Source

1. Clone this repository and open it in Android Studio or build via Gradle (`compileSdk 37`, JDK 17+).
2. Copy `keystore.properties.example` to `keystore.properties` and provide your own signing keystore details (only needed for `./gradlew assembleRelease`).
3. Build & run tests:
   ```bash
   ./gradlew testDebugUnitTest assembleRelease
   ```

---

## Developer & Support

- **Developer:** MD Azim
- **Powered by:** Lover AI
- **Email:** `ajim1869471618@gmail.com`
- **In-App Support:** Use the **WhatsApp** or **Write Email** buttons inside the **About** screen.
