# Third-Party Notices (`THIRD_PARTY_NOTICES.md`)

**OpalDesk** (`io.github.lengsukq.opaldesk`, `io.github.lengsukq.opaldesk.daemon.OpalDeskDaemon`, and `io.github.lengsukq.opaldesk.mac`) is licensed under the [MIT License](LICENSE).

---

## 1. Upstream Project Attribution

- **[ExtBridge](https://github.com/duppjuzo/ExtBridge)**
  - Copyright (c) 2026 ExtBridge Contributors (`duppjuzo`)
  - License: [MIT License](LICENSE)
  - OpalDesk originated as a fork of `duppjuzo/ExtBridge` (`v3.5.3`) and subsequently diverged into an independent multi-display Android desktop & macOS streaming project with its own package identity, icon system, version line, and runtime namespace.

---

## 2. Bundled Native Executable: `helper/jniLibs/arm64-v8a/libadb.so`

- **Binary Path**: `helper/jniLibs/arm64-v8a/libadb.so`
- **SHA-256**: `47ea035fa5ed57f6149a2b025bbbd4b21584c355c05d0400416804715e4c12de`
- **Upstream Source & Version**:
  - Built from **[termux/android-tools](https://github.com/termux/android-tools)** / **[nmeum/android-tools](https://github.com/nmeum/android-tools)** (`platform-tools 34.0.0`, `Android Debug Bridge version 1.0.41`, `arm64-v8a` Android Bionic target), derived from Google AOSP `packages/modules/adb`.
- **How OpalDesk Uses `libadb.so`**:
  - `libadb.so` is packaged under `jniLibs/arm64-v8a/` solely so Android's package installer extracts it with executable permissions into `nativeLibraryDir`.
  - OpalDesk **never** loads `libadb.so` via `System.loadLibrary` or JNI into its own process address space; `AdbProcessRunner.kt` invokes it strictly as a standalone child CLI executable via `ProcessBuilder` (`adb pair` / `adb connect` / `adb push` / `adb shell` over a private `0700` `localfilesystem:` Unix socket) for optional on-device Wireless Debugging activation.
- **Included Upstream Licenses & Source Availability**:
  - **AOSP `adb` / `base` / `crypto` / `diagnose_usb` / `libcutils`**: **Apache License 2.0** (`Copyright (C) The Android Open Source Project`).
  - **BoringSSL** (`crypto` / `ssl` TLS & SPAKE2): **ISC / OpenSSL / SSLeay-style BSD Licenses** (`Copyright (c) Google Inc.`, `The OpenSSL Project`, `Eric Young`).
  - **Protocol Buffers (`libprotobuf` 21.5)**: **BSD-3-Clause License** (`Copyright 2008 Google Inc.`).
  - **Compression Libraries (`zstd`, `lz4`, `brotli`)**: **BSD-2-Clause / BSD-3-Clause / MIT Licenses**.
  - **`libusb` (`libusb.info`)**: **GNU Lesser General Public License v2.1 (LGPL-2.1-or-later)**.
    - *LGPL-2.1 Compliance & Replacement Note*: `libadb.so` is a separate standalone command-line executable (`ProcessBuilder`), not linked into OpalDesk's Java/Kotlin application code (`classes.dex` or `opaldesk.jar`). Full upstream build recipes and patches for `android-tools` (`34.0.0`) are publicly available at <https://github.com/termux/termux-packages/tree/master/packages/android-tools> and <https://github.com/nmeum/android-tools>. Users may freely replace `helper/jniLibs/arm64-v8a/libadb.so` with any compatible `arm64-v8a` `adb` binary rebuilt from modified `libusb` / `android-tools` sources and re-package the APK via `./gradlew :helper:assembleRelease` (`.\gradlew.bat :helper:assembleRelease` on Windows).

---

## 3. Kotlin / AndroidX / Compose / Shizuku Libraries

1. **AndroidX Activity Compose (`androidx.activity:activity-compose:1.13.0`) & Window (`androidx.window:window:1.5.0`)**
   - Copyright (C) The Android Open Source Project
   - License: [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)
2. **JetBrains Compose Multiplatform (`org.jetbrains.compose.foundation` / `ui` `1.12.0`) & Kotlinx Coroutines (`1.10.2`)**
   - Copyright (C) JetBrains s.r.o. and Contributors
   - License: [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)
3. **Miuix KMP (`top.yukonga.miuix.kmp:miuix-ui` / `miuix-preference` / `miuix-icons` / `miuix-squircle` `0.9.4`)**
   - Copyright (C) YuKongA and Miuix Contributors (<https://github.com/miuix-kotlin-multiplatform/miuix>)
   - License: [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)
4. **Shizuku API (`dev.rikka.shizuku:aidl` / `api` / `provider` `13.1.5`)**
   - Copyright (C) RikkaW and Shizuku Contributors (<https://github.com/RikkaApps/Shizuku-API>)
   - License: [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)
5. **ZXing Core (`com.google.zxing:core:3.5.3`)**
   - ZXing Authors (<https://github.com/zxing/zxing>)
   - License: [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)
   - Used only for local QR decoding; no network service, native library, or camera-frame upload.

## 4. GameStream audio codec

- **libopus 1.6.1**: https://opus-codec.org/downloads/; official source archive SHA-256 `6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1`.
- BSD-3-Clause upstream license retained in `bridge/native/opus-1.6.1/COPYING` and packaged in APK assets. Statically linked into the optional GameStream JNI library; no GPL host implementation is included.

- **Concentus 1.0.2** (`io.github.jaredmdobson:concentus:1.0.2`), a portable Java implementation of Opus.
- Source: [jaredmdobson/concentus](https://github.com/jaredmdobson/concentus); upstream: [lostromb/concentus](https://github.com/lostromb/concentus).
- BSD-style license and copyright notice: [helper/assets/licenses/concentus.txt](helper/assets/licenses/concentus.txt), packaged in the Android APK.
- The dependency is included in the daemon DEX and instantiated only for a GameStream audio session. Existing OpalCast AAC encoding is unchanged.

## 5. GameStream ENet control transport

- **ENet Moonlight fork**: https://github.com/cgutman/enet, revision `dc2b340ad5014bdda041b331a118410569475e04`.
- MIT license, retained at [bridge/native/enet/LICENSE](bridge/native/enet/LICENSE) and packaged in APK assets when distributed.
- Vendored Unix C sources and headers; native compilation is isolated behind the GameStream preview build flag.

## 6. GameStream video FEC

- **nanors**: https://github.com/sleepybishop/nanors, revision `5438d0e7a3740edd3986b3d844a0988113bfa228` (Moonlight client dependency).
- MIT license retained in bridge/native/nanors/LICENSE and helper/assets/licenses/nanors.txt.
