# Changelog

Mọi thay đổi đáng chú ý của **YanHH3D TV** được ghi lại tại đây.

## [2.0.0] - 2026-12-27

### Trình phát & Streaming (Media3 ExoPlayer + HLS Proxy)
- Hỗ trợ giải mã **AES-128** (`#EXT-X-KEY` proxy) và `#EXT-X-DISCONTINUITY` trực tiếp trên ExoPlayer bản địa thay vì rơi về WebView.
- `LocalHlsProxyServer`: token phiên ngẫu nhiên (`SecureRandom`), kiểm tra `Host` header chống DNS rebinding, từ chối duplicate `Host` & bare `\r` với `400 Bad Request`, chặn SSRF IP nội bộ/loopback (gồm cả IPv4 phi chuẩn và IPv6 nhúng/scoped), trả `431 Request Header Fields Too Large` khi vượt quá `64` header / `4096` byte mỗi dòng / tổng header `32 KiB` / flood `\r`, bounded `ThreadPoolExecutor`, RFC 9110 `200 OK` khi upstream không rõ `Content-Length`, hỗ trợ suffix range, backoff retry, và tăng probe offset MPEG-TS lên **16 KB**.
- `AdaptiveFramePacer`: hỗ trợ tấm nền **120 Hz / 119.88 Hz / 48 Hz / 24 Hz / 23.976 Hz** và tự cập nhật theo `DisplayManager.DisplayListener`; bổ sung `preferredDisplayModeId` cho Android 6–10.
- `PlayerActivity`: sửa lỗi LMK kill WebView làm sập ExoPlayer đang phát (đánh dấu mất `window.__yanhhFrags` để bỏ qua chờ 6.5s khi renderer chết, giải phóng WebView thay vì recreate ngay dưới áp lực RAM và thoát nhanh cả khi `handler.post()` bị từ chối), tự động dời `txt_seek_feedback` / `txt_auto_downgrade_banner` tránh đè thanh HUD trên khi HUD mở, bổ sung `onNewIntent`, tách hẳn OkHttp client không cache (`.cache(null)`) cho segment `.ts`, `DefaultLoadControl` tự co giãn theo RAM TV (16 MB trên TV RAM thấp), `ACTION_AUDIO_BECOMING_NOISY` tự pause khi ngắt Bluetooth, lưu & tiếp tục xem ở cả WebView fallback.
- Tiện ích xem phim mới: **Hẹn giờ tắt ngủ** (`15/30/45/60p / Hết tập`), **Tăng cường âm lượng** (`LoudnessEnhancer +3dB / +6dB`), **nhớ thời lượng Bỏ Intro theo từng bộ phim**, **SeekCoalescer** tăng tốc tua (`10s → 20s → 30s`), spinner đệm giữa tập không khóa HUD, double-Back thoát, giữ HUD khi tạm dừng kèm thời gian còn lại.

### Dữ liệu, Cache & Ổn định
- `WatchStore`: chuyển sang singleton an toàn luồng với cache RAM `O(1)` và ghi đĩa nền (chống ANR trên eMMC TV), lưu trạng thái **đã xem từng tập**, tăng giới hạn (60 lịch sử / 120 yêu thích / 10 tìm kiếm gần đây), và hỗ trợ **sao lưu / khôi phục JSON có phiên bản** (trả `ImportResult` phân biệt `INVALID_FORMAT` / `IO_FAILURE` / `TIMEOUT` / `INTERRUPTED`, xác nhận `commit()` tuần tự qua `IO_EXECUTOR`, hủy `commitFuture` + rollback cache theo generation khi lỗi ghi/timeout/interrupt, và bắt đủ lỗi `SharedPreferences` trong `exportBackupSnapshot()` mà không làm bẩn cache).
- `YanRepository`: sửa lỗi cache poisoning `not-found.webp`, giới hạn kích thước phản hồi HTTP/AJAX tối đa **4 MiB** (gồm cả gzip, tránh nhân đôi buffer `byte[]` bằng `ExposedByteArrayOutputStream`, đóng `ResponseBody` an toàn, không retry phản hồi quá cỡ, bỏ qua đọc body với HTTP lỗi), bổ sung `RequestHandle` hủy request ngay lập tức, không retry lỗi 4xx, **ServerHealthTracker** (circuit breaker + đo độ trễ server), tách riêng cache HTML (6 MB) / ảnh (24 MB) / video (uncached), và **Offline SWR Snapshot** cho Trang chủ.
- `YanParser`: sửa regex số tập (`phan-2-tap-1 → 1`), dùng `JSONObject` chuẩn, chặn scheme URL nguy hiểm (`file://`, `javascript:`, `intent://`), bỏ qua iframe quảng cáo, tối ưu regex tĩnh, hỗ trợ đổi tên miền nguồn dự phòng.
- `ImageLoader`: sửa crash `IllegalArgumentException` URL hỏng, đọc luồng có giới hạn bộ nhớ chống OOM chunked, giải mã theo kích thước mục tiêu, chống nhấp nháy ảnh khi rebind.
- `SessionEpisodeStore`: loại bỏ nguy cơ `TransactionTooLargeException` trên bộ phim dài 500–2000+ tập.
- Sửa lỗi `ServerOption` nhận nhầm `"html"` / `"fastmode"` là Thuyết minh (`tm`).

### Giao diện OLED, D-Pad TV & Khả năng tiếp cận
- Đạt chuẩn **WCAG AA** cho nút CTA chính (`#BE123C` / `#D41645`), vùng an toàn TV overscan (`48dp` ngang / `24–28dp` dọc), cỡ chữ tối thiểu `12sp`, target tối thiểu `44–48dp`.
- Chuyển cả 4 adapter sang **`DiffUtil` + stable IDs + payload updates** để giữ nguyên D-pad focus khi quay lại hoặc bấm pill.
- Bổ sung hộp thoại **Cài đặt & Chẩn đoán**, nút **Tìm kiếm bằng giọng nói** (tự ẩn nếu TV không hỗ trợ), banner ngoại tuyến + nút mở Thư viện Offline, hộp thoại **Xem đầy đủ nội dung phim**, huy hiệu `"MỚI"` xanh ngọc, dấu `✓` trên tập đã xem, và sửa cắt góc tròn ở Rank card.

### Bảo mật, Build, CI/CD & Kiểm thử
- Nâng cấp **OkHttp `3.12.13 → 4.12.0`**, thay `usesCleartextTraffic` global bằng `network_security_config.xml`, tắt `allowBackup`, siết chặt ProGuard/R8, bổ sung ký APK release qua biến môi trường / `keystore.properties`.
- Sửa `gradlew` sang LF + bit thực thi `+x`, thêm `.gitattributes`, mở rộng CI chạy đủ `testDebugUnitTest lintDebug assembleRelease`, và thêm workflow tự động publish Release kèm SHA-256.
- Gỡ bỏ hoàn toàn IP LAN và đường dẫn cá nhân khỏi script và tài liệu.
- Bổ sung `org.json:json` + `okhttp3:mockwebserver` và mở rộng toàn bộ bộ unit/integration test.

## [1.0.0] - 2026-12-26
- Phát hành đầu tiên với giao diện OLED tối, Media3 ExoPlayer 4K và bộ lọc TV cơ bản.
