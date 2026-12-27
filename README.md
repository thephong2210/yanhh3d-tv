<div align="center">

# 🎬 YanHH3D TV v2.0

**Ứng dụng xem hoạt hình 3D (Donghua) chuẩn rạp chiếu dành riêng cho Android TV & Google TV.**  
Giao diện tối OLED chuẩn **WCAG AA** • Vùng an toàn TV **48dp overscan** • Trình phát **Media3 ExoPlayer 4K + AES-128 Proxy** bản địa • APK siêu nhẹ chỉ **~1.5 MB** • Tối ưu cho TV RAM yếu (~1 GB).

[![Latest Release](https://img.shields.io/github/v/release/thephong2210/yanhh3d-tv?color=BE123C&label=Download%20APK&style=for-the-badge)](https://github.com/thephong2210/yanhh3d-tv/releases/latest)
[![Android CI](https://img.shields.io/github/actions/workflow/status/thephong2210/yanhh3d-tv/ci.yml?branch=main&style=for-the-badge&label=CI)](https://github.com/thephong2210/yanhh3d-tv/actions)
[![Tests](https://img.shields.io/badge/Unit%20Tests-97%2F97%20PASS-10B981?style=for-the-badge)](app/src/test/)
[![Size](https://img.shields.io/badge/APK%20Size-1.51%20MiB-F59E0B?style=for-the-badge)](https://github.com/thephong2210/yanhh3d-tv/releases/latest)
[![License](https://img.shields.io/badge/License-MIT-64748B?style=for-the-badge)](LICENSE)

<br />

<img src="docs/home-preview.png" alt="YanHH3D TV running on real Android TV" width="90%" />

*Ảnh chụp thực tế đang chạy trên Android TV / Google TV (`Smart TV Pro`).*

</div>

---

## ✨ Vì sao YanHH3D TV v2.0 khác biệt?

Hầu hết TV Android giá rẻ (TCL, Casper, Xiaomi, Sony đời cũ) chỉ có **1–1.5 GB RAM**, mở trình duyệt web để xem hoạt hình 3D rất dễ lag, văng app và dính đầy quảng cáo. **YanHH3D TV** được viết thuần Java + Android native để giải quyết triệt để:

| Nhóm tính năng | Điểm nổi bật ở v2.0 |
| :--- | :--- |
| **Giao diện OLED chuẩn TV** | Tương phản **WCAG AA** (`#BE123C` / `#D41645`), vùng an toàn overscan `48dp` ngang / `24–28dp` dọc, cỡ chữ `>= 12sp`, target `>= 44dp`, không vẽ thừa nền root (giảm GPU overdraw). |
| **Điều hướng D-pad không mất focus** | Toàn bộ 4 adapter dùng **`DiffUtil` + stable IDs + payload updates**, khóa focus trong overlay loading và khôi phục đúng vị trí khi quay lại, xóa mục cuối hoặc đổi pill. |
| **Hero Spotlight & Tiếp tục xem** | Carousel tự xoay 5 bộ nổi bật (dừng khi focus / reduced-motion), lưu tiến độ từng giây, thanh tiến độ mượt, dấu **✓ đã xem từng tập**, `SessionEpisodeStore` không giới hạn 1.000+ tập (`TransactionTooLargeException` = 0). |
| **Trình phát Media3 4K + AES-128** | Giải mã phần cứng qua `SurfaceView` (HWC), proxy loopback **`LocalHlsProxyServer`** hỗ trợ **AES-128 `#EXT-X-KEY`**, `#EXT-X-DISCONTINUITY`, RFC 9110, probe MPEG-TS **16 KB**, chống DNS rebinding & SSRF. |
| **Mượt trên mọi TV 24/50/60/120 Hz** | `AdaptiveFramePacer` nhận diện đúng bội số 120 Hz / 48 Hz / 24 Hz / 23.976 Hz, tự cập nhật theo `DisplayManager.DisplayListener`, `preferredDisplayModeId` cho Android 6–10, `DefaultLoadControl` tự hạ 16 MB trên TV RAM thấp. |
| **Siêu tiện ích cày phim đêm** | **Hẹn giờ tắt ngủ** (`15/30/45/60p / Hết tập`), **Tăng âm lượng** (`LoudnessEnhancer +3dB / +6dB`), **nhớ thời lượng Bỏ Intro theo từng bộ phim**, **tua nhanh tăng tốc** (`10s → 20s → 30s`), spinner đệm giữa tập, tự pause khi ngắt Bluetooth, double-Back thoát, giữ HUD khi tạm dừng kèm thời gian còn lại. |
| **Bền bỉ & Ngoại tuyến** | **`ServerHealthTracker`** tự tránh server lỗi/chậm, **Offline SWR Snapshot** mở Trang chủ cả khi mất mạng, **tên miền nguồn dự phòng** tùy chỉnh, **sao lưu & khôi phục JSON**, **Tìm kiếm bằng giọng nói**, cache tách riêng **HTML 6 MB / Ảnh 24 MB / Video uncached**. |
| **An toàn & Riêng tư tuyệt đối** | **OkHttp `4.12.0`**, `network_security_config.xml` chặn cleartext ngoài loopback, `allowBackup="false"`, lọc URL scheme, không quảng cáo, không tracking, không quyền thừa. |

---

## 🏗️ Kiến trúc hệ thống

```mermaid
flowchart LR
    UI["TV UI (OLED + D-Pad)<br/>Main • Detail • Search • Player"] --> Repo["YanRepository<br/>SWR Cache • Health Tracker • Cancel"]
    UI --> Store["WatchStore (Singleton)<br/>O(1) RAM Cache • Async Disk • Backup"]
    Repo --> Parser["YanParser<br/>Mirror BaseURL • JSONObject • URL Sanitizer"]
    Repo --> Net["OkHttp 4.12<br/>HTML 6MB • Img 24MB • Video Uncached"]
    UI --> Exo["Media3 ExoPlayer 1.4.1<br/>SmoothVideoRenderer • 120Hz AFR"]
    Exo --> Proxy["LocalHlsProxyServer<br/>127.0.0.1 • AES-128 • TS Unwrap 16KB"]
    Proxy --> Net
    UI -. Fallback .-> WV["Hardened WebView Host<br/>AdBlock • LMK-Safe • Progress Bridge"]
```

---

## 🎮 Điều khiển bằng Remote TV

### Duyệt phim
- **4 phím mũi tên**: Di chuyển focus.
- **OK / Enter**: Chọn phim / tập / tab.
- **◀ / ▶ trên Hero Banner**: Đổi slide phim nổi bật.
- **Giữ OK** (trong `Tiếp tục xem` / `Của tôi`): Xóa phim khỏi lịch sử hoặc bỏ yêu thích.
- **Back**: Cuộn lên đầu / về Trang chủ / nhấn 2 lần để thoát.
- **Biểu tượng ⚙️ Cài đặt**: Đổi ưu tiên Thuyết minh/VietSub/4K, Tăng âm lượng, đổi tên miền dự phòng, đo tốc độ server, dọn cache, sao lưu & khôi phục lịch sử/yêu thích.

### Khi đang xem phim
- **OK / Enter / Space / Play-Pause**: Phát hoặc tạm dừng (giữ HUD & thời gian còn lại khi tạm dừng).
- **◀ / ▶ / Rewind / Fast-Forward**: Tua lùi / tới tăng tốc mượt (`±10s → ±20s → ±30s`).
- **CH+ / CH- / Next / Previous**: Chuyển tập trước / sau.
- **▲ / ▼ / Menu / Info**: Mở thanh điều khiển (Tập trước/sau, Bỏ Intro theo từng phim, Tốc độ, Khung hình, Hẹn giờ ngủ, Tăng âm lượng, Chọn tập, Server, Tự chuyển tập, Tự mượt 1080p, Tải lại).
- **Back**: Đóng drawer → hủy đếm ngược tập sau → đóng HUD → nhấn 2 lần để thoát trình phát.

---

## 📦 Cài đặt nhanh (2 cách)

### Cách 1: Tải file APK trực tiếp (Khuyên dùng)
1. Tải `app-release.apk` (~1.51 MiB) và file kiểm tra `app-release.apk.sha256` từ mục [**Releases**](https://github.com/thephong2210/yanhh3d-tv/releases/latest).
2. Cài lên Android TV / Google TV qua **Send Files to TV**, USB, hoặc lệnh ADB:
   ```powershell
   adb connect <TV_IP>:5555
   adb install -r app-release.apk
   adb shell am start -n com.yanhh3d.tv/.ui.MainActivity
   ```

### Cách 2: Build từ mã nguồn & cài qua Wi-Fi
**Yêu cầu:** JDK 17, Android SDK 34 (`ANDROID_HOME` hoặc `local.properties`).

```powershell
git clone https://github.com/thephong2210/yanhh3d-tv.git
cd yanhh3d-tv
.\build-and-install.ps1 -TvHost <TV_IP>
```

Chỉ kiểm thử, lint và build release APK:
```powershell
.\build-and-install.ps1 -BuildOnly
# hoặc trực tiếp qua Gradle:
.\gradlew.bat testDebugUnitTest lintDebug assembleRelease --console=plain
```

---

## 🧪 Công nghệ & Kiểm thử

- **Ngôn ngữ**: Java 17 • Android SDK 34 (`minSdk 24`, `targetSdk 34`)
- **Media**: AndroidX Media3 ExoPlayer `1.4.1` (HLS + Custom `SmoothVideoRenderer` + `AdaptiveFramePacer` + `LoudnessEnhancer`)
- **Network**: OkHttp `4.12.0` + Loopback HTTP/1.1 HLS Proxy (`LocalHlsProxyServer` + `TsStreamUnwrapper`)
- **Kiểm thử**: **97/97 unit & integration tests (17 suites)**:
  `AdaptiveFramePacerTest`, `ImageLoaderTest`, `ImageRequestCoordinatorTest`, `LocalHlsProxyServerTest`, `PlaybackStallWatchdogTest`, `PlayerHostPolicyTest`, `SeekCoalescerTest`, `ServerHealthTrackerTest`, `ServerSelectionTest`, `TsStreamUnwrapperTest`, `WatchStorePersistenceTest`, `WatchStoreTest`, `YanParserTest`, `YanRepositoryCacheTest`, `YanRepositoryIntegrationTest`, `YanRepositoryMemoryCacheTest`, `YanV2RegressionTest`.
- **CI/CD**: GitHub Actions chạy `testDebugUnitTest`, `lintDebug`, `assembleRelease`, tải artifact và tự động publish GitHub Release kèm checksum SHA-256 khi đẩy tag `v*`.
- **Release APK**: R8 minify + resource shrinking + stripped dependency metadata → **1.51 MiB**.

---

## 🤝 Đóng góp & Tài liệu

- Đọc [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md) và [CHANGELOG.md](CHANGELOG.md).
- **Nếu ứng dụng hữu ích cho bạn, hãy cho repo 1 ⭐ Star nhé!**
- *Lưu ý: Ứng dụng là trình duyệt/phát client mã nguồn mở phục vụ mục đích học tập & trải nghiệm cá nhân, không lưu trữ hay sở hữu bất kỳ nội dung video nào.*
