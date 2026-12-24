# Fast DL (`v1.0.1`)

**Fast DL** is a high-speed, multi-engine Android media downloader developed by **MD Azim** (**Powered by Lover AI**).

> **Note:** This public repository hosts the official signed Release APK, auto-update manifest, and user documentation. Source code is maintained privately.

---

## What's New in `v1.0.1`

- **Universal OEM Device Reliability:** Verified and tuned across **Samsung, Xiaomi (MIUI/HyperOS), Realme, Vivo, Infinix, Tecno, Itel, Oppo, Symphony, and Walton** (`arm64-v8a` & `armeabi-v7a`, IPv4-first cellular DNS, WakeLock + WifiLock, in-app Background Battery Exemption prompt, and 4-tier storage fallback).
- **High-Speed Parallel & Multi-Hour Downloads:** Multi-stream segmented HTTP chunk transfer with resumable checkpoints, 64-bit transfer counters for multi-GB multi-hour videos, and concurrent fragment `yt-dlp` + local `FFmpeg` muxing/transcoding.
- **Refined Format Sorting:** Audio qualities list **MP4 / M4A first**, followed by **MP3**, and then **WEBM / WAV** with file sizes shown; video qualities scale cleanly from `144p 3GP` up to `1080p Full HD` & `4K`.
- **Accessibility & UI Polish:** Fixed TalkBack focus jumping during active downloads, added clear visual icons to every button across all screens, highlighted the developer portrait in **About**, and added **Share App to Friend** (direct APK file or download link).
- **APK Signature Schemes v2 + v3 + v4:** Signed with v2, v3, and v4 schemes and 16 KB page-aligned for modern Android hardware.

---

## Key Features

- **Universal Platform Support:** Download audio and video from **YouTube, Facebook, TikTok, Instagram, X (Twitter), SoundCloud, Vimeo**, and general web media links.
- **Multi-Engine Cascading Extraction:** Automatically fails over across **NewPipeExtractor**, auto-updating **yt-dlp + FFmpeg**, **Native C++ / Direct Platform Parsers**, and **Cloud Relay Fallbacks**.
- **Snaptube-Style Instant Share Overlay:** Tap **Share -> Fast DL** inside YouTube, TikTok, or Facebook to pick your quality without leaving the video app—no splash delay, and tapping **OK** returns you straight back to your video screen.
- **Complete Quality Ladder (Feature Phones to 4K Smartphones):**
  - **Audio / Music:** `M4A / MP4 Audio` (`64k` / `128k` / `256k`), `MP3` (`48k` feature phone friendly, `128k`, `192k`, `320k`), `WEBM / OPUS`, and `WAV`.
  - **Video:** `144p 3GP`, `240p 3GP`, `360p MP4`, `480p MP4`, `720p HD MP4`, `1080p Full HD MP4`, up to `1440p 2K / 2160p 4K`.
- **Clean File Organization:** Saves clean media files directly into `Internal Storage / Fast DL / Audio` and `Internal Storage / Fast DL / Video` (with automatic `MediaStore` fallback on scoped-storage OEMs).
- **Advanced Transfer Manager:**
  - **Completed:** Tap any downloaded track/video to open with Google Files, MX Player, VLC, or your favorite player.
  - **Running:** Real-time percentage (`%`), `MB/GB` progress, transfer speed, **Stop/Pause**, and **Delete** controls without stealing TalkBack focus.
  - **Interrupted:** Resume paused or interrupted downloads from the exact byte offset where they stopped.
- **Personalization & Controls:**
  - **Network Rules:** Wi-Fi only, Mobile Data only, or Wi-Fi & Mobile Data *(default)*.
  - **4 Color Themes:** White, Black, Blue, and Red.
  - **11 UI Languages:** English *(default)*, Bengali (বাংলা), Urdu (اردو), Spanish, Arabic, Russian, Chinese (Simplified), Chinese (Hong Kong), French, Kannada, and Turkish.
- **Mandatory In-App GitHub Auto-Update:** Checks this repository in the background and prompts **New Version Available -> Download -> Package Installer** whenever a newer release is published.

---

## Download & Installation

1. Download the signed Release APK directly: [**Fast-DL-v1.0.1-release.apk**](https://github.com/ajim1869471618-449307112/Fast-DL/raw/main/release/Fast-DL-v1.0.1-release.apk) (or visit [**Releases**](https://github.com/ajim1869471618-449307112/Fast-DL/releases/latest)).
2. Open the APK on your Android device (**Android 8.0 / API 26** through **Android 17 / API 37**; `arm64-v8a` & `armeabi-v7a`).
3. Allow **Install unknown apps** if prompted by Android.
4. Launch **Fast DL**, grant Storage/Media and Notification permissions, and tap **Allow Background Downloads** if shown for Xiaomi/Realme/Vivo/Infinix/Tecno/Oppo devices.

---

## Developer & Support

- **Developer:** MD Azim
- **Powered by:** Lover AI
- **Package ID:** `com.azim.fast.dl`
- **Minimum Android:** API 26 (Android 8.0)
- **Target & Compile SDK:** API 37 (Android 17)
- **Bug Reports & Help:** Use the **WhatsApp** or **Write Email** buttons inside the app's **About** screen, or email `ajim1869471618@gmail.com`.
