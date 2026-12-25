<div align="center">

# 🎬 YanHH3D TV

**Ứng dụng xem hoạt hình 3D (Donghua) chuẩn rạp chiếu dành riêng cho Android TV & Google TV.**  
Giao diện tối OLED • Điều khiển mượt bằng Remote D-pad • Trình phát **Media3 ExoPlayer 4K** bản địa • APK siêu nhẹ chỉ **~1.4 MB** • Tối ưu cho TV RAM yếu (~1 GB).

[![Latest Release](https://img.shields.io/github/v/release/thephong2210/yanhh3d-tv?color=E11D48&label=Download%20APK&style=for-the-badge)](https://github.com/thephong2210/yanhh3d-tv/releases/latest)
[![Android CI](https://img.shields.io/github/actions/workflow/status/thephong2210/yanhh3d-tv/ci.yml?branch=main&style=for-the-badge&label=CI)](https://github.com/thephong2210/yanhh3d-tv/actions)
[![License](https://img.shields.io/badge/License-MIT-F59E0B?style=for-the-badge)](LICENSE)
[![Size](https://img.shields.io/badge/APK%20Size-1.4%20MB-10B981?style=for-the-badge)](https://github.com/thephong2210/yanhh3d-tv/releases/latest)

<br />

<img src="docs/home-preview.png" alt="YanHH3D TV running on real Android TV" width="90%" />

*Ảnh chụp thực tế đang chạy trên TV Android / Google TV (`Smart TV Pro`).*

</div>

---

## ✨ Vì sao YanHH3D TV khác biệt?

Hầu hết TV Android giá rẻ (TCL, Casper, Xiaomi, Sony đời cũ) chỉ có **1–1.5 GB RAM**, mở trình duyệt web để xem hoạt hình 3D rất dễ lag, văng app và dính đầy quảng cáo. **YanHH3D TV** được viết thuần Java + Android native để giải quyết triệt để:

| Tính năng | Chi tiết |
| :--- | :--- |
| **Hero Spotlight Carousel** | Tự xoay 5 bộ nổi bật (dừng khi đang focus), dùng D-pad **◀ / ▶** đổi slide mượt, CTA thông minh (`Xem tiếp Tập X` / `Xem ngay`). |
| **Tiếp tục xem chuẩn Netflix** | Lưu chính xác từng giây (`positionMs` / `durationMs`), hiển thị thanh tiến độ đỏ trên thẻ phim & tự động tiếp tục khi mở lại. |
| **Auto-Next Countdown** | Tự đếm ngược **5 giây** chuyển tập tiếp theo kèm nút `Xem ngay` / `Hủy` khi xem hết tập. |
| **Trình phát bản địa Media3 / ExoPlayer** | Giải mã phần cứng qua `SurfaceView` (HWC), proxy HLS loopback cục bộ (`LocalHlsProxyServer`), tự hạ 4K → 1080p khi TV quá tải (`PlaybackStallWatchdog`), fallback WebView thông minh. |
| **Siêu tiện ích cày phim** | **Tốc độ phát** (`0.75x → 2.0x`), **Tỷ lệ khung hình** (`Vừa khung / Cắt đầy / Giãn đầy`), **Bỏ Intro +85s**, **tua nhanh gộp mượt**, **Prefetch tập kế tiếp**, HUD telemetry (`4K / 1080p • fps`) + đồng hồ thực. |
| **Trang chi tiết khí quyển** | Backdrop full-bleed tái sử dụng cache ảnh (0 RAM phát sinh), chia cụm 30 tập, đảo thứ tự `Mới → Cũ / Cũ → Mới`. |
| **Lịch chiếu & Tìm kiếm nhanh** | Lịch phát sóng Thứ 2 – Chủ Nhật, lọc theo thể loại (Tu Tiên, Tiên Hiệp, Kiếm Hiệp, Xuyên Không, Trùng Sinh…), lưu **lịch sử tìm kiếm gần đây**. |
| **Tối ưu TV RAM thấp (~1 GB)** | Ảnh giải mã `RGB_565` + gộp request trùng URL, cache disk 8 MB, tự xả RAM theo `onTrimMemory`, **không quảng cáo, không tracking**. |
| **Launcher Card Ready** | Tích hợp sẵn thẻ module trên Android TV Leanback & Clean Your TV (`com.gathin.tvhome`). |

---

## 🎮 Điều khiển bằng Remote TV

### Duyệt phim
- **4 phím mũi tên**: Di chuyển focus.
- **OK / Enter**: Chọn phim / tập / tab.
- **◀ / ▶ trên Hero Banner**: Đổi slide phim nổi bật.
- **Giữ OK** (trong `Tiếp tục xem` / `Của tôi`): Xóa phim khỏi lịch sử hoặc bỏ yêu thích.
- **Back**: Quay lại / về Trang chủ.

### Khi đang xem phim
- **OK / Enter / Play-Pause**: Phát hoặc tạm dừng.
- **◀ / ▶**: Tua lùi / tới gộp mượt (`±10s`, bấm liên tiếp cộng dồn `+20s, +30s…`).
- **▲ / ▼ / Menu / Info**: Mở thanh điều khiển (Tập trước/sau, Bỏ Intro `+85s`, Tốc độ, Khung hình, Chọn tập, Server Thuyết minh / VietSub / 4K, Tự chuyển tập, Tự mượt 1080p, Tải lại).
- **Back**: Đóng drawer / hủy đếm ngược tập sau / đóng HUD / thoát trình phát.

---

## 📦 Cài đặt nhanh (2 cách)

### Cách 1: Tải file APK trực tiếp (Khuyên dùng)
1. Tải `app-release.apk` (~1.4 MB) từ mục [**Releases**](https://github.com/thephong2210/yanhh3d-tv/releases/latest).
2. Cài lên Android TV / Google TV qua **Send Files to TV**, USB, hoặc lệnh ADB:
   ```powershell
   adb connect <IP_TV>:5555
   adb install -r app-release.apk
   adb shell am start -n com.yanhh3d.tv/.ui.MainActivity
   ```

### Cách 2: Build từ mã nguồn & cài qua Wi-Fi
```powershell
git clone https://github.com/thephong2210/yanhh3d-tv.git
cd yanhh3d-tv
.\build-and-install.ps1 -TvHost 192.168.1.13
```

Chỉ chạy unit test hoặc build APK:
```powershell
.\gradlew.bat testDebugUnitTest --console=plain   # 64/64 tests
.\build-and-install.ps1 -BuildOnly
```

---

## 🏗️ Công nghệ & Kiểm thử

- **Ngôn ngữ**: Java 17 • Android SDK 34 (`minSdk 24`)
- **Media**: AndroidX Media3 ExoPlayer `1.4.1` (HLS + Custom `SmoothVideoRenderer` + `AdaptiveFramePacer`)
- **Network**: OkHttp `3.12.13` + Loopback HTTP/1.1 HLS Proxy (`LocalHlsProxyServer` + `TsStreamUnwrapper`)
- **Kiểm thử**: **64 unit test** (`YanParser`, `WatchStore`, `LocalHlsProxyServer`, `TsStreamUnwrapper`, `PlaybackStallWatchdog`, `AdaptiveFramePacer`, `PlayerHostPolicy`, `ServerSelection`, `ImageLoader`, `YanRepositoryCache`).
- **Build release**: R8 minify + resource shrinking + Lint Vital sạch lỗi → **1.4 MB**.

---

## 🤝 Đóng góp & Lưu ý

- Mọi PR, issue báo lỗi trên dòng TV cụ thể (TCL, Xiaomi, Sony, Casper, Chromecast…) đều rất được hoan nghênh!
- **Nếu app hữu ích cho bạn, hãy cho repo 1 ⭐ Star để nhiều anh em xem Donghua trên TV cùng biết tới nhé!**
- *Lưu ý: Ứng dụng là trình duyệt/phát client mã nguồn mở phục vụ mục đích học tập & trải nghiệm cá nhân, không lưu trữ hay sở hữu bất kỳ nội dung video nào.*
