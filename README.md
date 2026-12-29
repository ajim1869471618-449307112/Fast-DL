# Fast DL (`v2.2.3`)

**Fast DL** is a high-speed Android media, document, and image downloader with a background popup player built in **Pure Java + C++17 NDK** by **MD Azim** (**Powered by Lover AI**).

---

## What's New in `v2.2.3`

- **Website PDF & Image Download Support:** Extracts direct links and webpage PDFs (`.pdf`) as well as high-resolution web images (`.jpg`, `.jpeg`, `.png`, `.webp`, `.gif`, `og:image`, `srcset`/`<img>`) with accurate pre-download file size probing (`HEAD` + byte-range probe). Images save cleanly into `Pictures/FastDL` (`MediaStore.Images`) for instant Gallery visibility, and PDFs save to `Download/FastDL/Documents` with direct **Open** and **Share** controls.
- **Unicode & Emoji Native Crash Eliminated:** Rewrote C++ native filename sanitization to truncate strictly on valid UTF-8 codepoint boundaries and migrated JNI string returns to UTF-16 (`NewString`), preventing Android ART crashes on Bangla, Hindi, Arabic, and emoji titles.
- **Exact Transfer Sizing & Corrupt-File Protection:** Captured final completed file byte counts prior to staging cleanup (fixing `0 B` history entries), enforced strict unexpected-EOF and total-size verification on both segmented and single HTTP streams, and fixed adaptive parallel video+audio MB double-counting with fail-fast sibling cancellation.
- **Playback & Background Service Hardening:** Promoted an immediate `MediaSessionService` foreground notification before asynchronous playlist resolution (preventing Android 12–16 `ForegroundServiceDidNotStartInTimeException` crashes), replaced background `startService()` close/pause calls with safe in-process control, and added ProGuard/R8 keep rules + `@SerializedName` annotations for release resume state.
- **Faster Analysis & Zero ANR:** Moved engine auto-updates off the extraction path, enabled lazy extractor initialization for playlist fallback, prioritized `Original` audio tracks over dubbed tracks across extractors, and moved file/`ContentResolver` deletions onto background disk threads.

---

## Key Features

- **Package & SDK:** `com.azim.fast.dl` • `minSdk 26` (Android 8.0) • `compileSdk / targetSdk 37` (Android 17) • `arm64-v8a` 64-bit native C++17 NDK (`16 KB` page-aligned).
- **Clean Storage Organization:**
  - **Audio:** `Internal Storage / Fast DL / Audio`
  - **Video:** `Internal Storage / Fast DL / Video`
  - **Images:** `Pictures / FastDL` (`MediaStore.Images`)
  - **Documents (PDF):** `Download / FastDL / Documents` (`MediaStore.Downloads`)
- **Universal Play & Popup Player:** Floating Media3 overlay player (`Play/Pause`, `-10s`, `+10s`, `Previous`, `Next`, `Download`, `Close`) with screen-off playback, lock-screen controls, Recents auto-close, and wired/Bluetooth headset button support.
- **YouTube Playlist Batch Downloader:** `Select All`, per-track checkboxes, global quality presets, per-track quality overrides, and live combined **Total MB** preview.
- **Personalization:** Network mode (`Wi-Fi only` / `Mobile Data only` / `Both`), Queue concurrency (`Auto` / `1` / `2` / `3`), 4 Themes (White, Black, Blue, Red), and 11 UI Languages.

---

## Download & Installation

1. Download the signed Release APK: [**Fast-DL-v2.2.3-release.apk**](https://github.com/ajim1869471618-449307112/Fast-DL/releases/latest) (or [direct download](https://github.com/ajim1869471618-449307112/Fast-DL/raw/main/release/Fast-DL-v2.2.3-release.apk)).
2. Signed with APK Signature Schemes **v2 + v3 + v4** (`59,420,603` bytes, **arm64-v8a** ONLY).
   - **SHA-256:** `c996e37b433a6d027dfb8003456e950fe94834c332a53de7632ed062c61786d4`
3. Allow **Install unknown apps** when prompted, then grant Storage/Media and Notification permissions on first launch.

---

## Developer & Support

- **Developer:** MD Azim
- **Powered by:** Lover AI
- **Email:** `ajim1869471618@gmail.com`
- **In-App Support:** Use the **WhatsApp** or **Write Email** buttons inside the **About** screen.
