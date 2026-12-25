# YanHH3D TV (Android TV / Google TV)

Ứng dụng xem hoạt hình 3D từ `https://yanhh3d.ee/` thiết kế riêng cho TV TCL (Android TV / Google TV, remote D-pad, giao diện nền tối OLED, tối ưu RAM ~1 GB).

## Tính năng
- **Trang chủ tối ưu TV**: Banner nổi bật, Tiếp tục xem, Mới cập nhật, Lịch chiếu hôm nay, Top xem nhiều.
- **Lịch chiếu theo ngày (Thứ 2 – Chủ Nhật)**: Tải nhanh qua AJAX, không cần mở trình duyệt web nặng.
- **Thể loại & Tìm kiếm**: Lọc theo Tu Tiên, Tiên Hiệp, Kiếm Hiệp, Xuyên Không, Trùng Sinh, Cổ Trang, Đô Thị, Hoàn Thành; tìm kiếm tức thì kèm phím tắt các bộ hot.
- **Chi tiết phim & Chia cụm tập**: Hỗ trợ chia cụm 30 tập và đổi thứ tự Mới → Cũ / Cũ → Mới để chọn tập nhanh bằng remote.
- **Trình phát tối giản toàn màn hình**: Chỉ nạp iframe player (`streamfree.vip`), chặn script quảng cáo/tracking, tự bấm phát khi tải xong, tự fallback giữa các nguồn **Thuyết minh 4K / 1080p / VietSub 4K / 1080p**.
- **Tích hợp thẻ module launcher (`com.gathin.tvhome`)**: Tự hiện thẻ **YanHH3D** trên màn hình chính Clean Your TV.

## Điều khiển bằng Remote TV
- **Trong giao diện duyệt phim**: Phím 4 chiều di chuyển, **OK / Enter** để chọn, **Back** để quay lại.
- **Khi đang xem phim**:
  - **OK / Enter / Play-Pause**: Phát hoặc tạm dừng.
  - **Trái / Phải**: Tua lùi / tua tới 5 giây.
  - **Lên / Xuống / Menu**: Mở thanh điều khiển (Tập trước, Tập sau, Chọn nhanh tập, Đổi Server Thuyết minh / VietSub / 4K, Tải lại).
  - **Back**: Đóng thanh điều khiển hoặc thoát trình phát.

## Build & Cài lên TV TCL
Bật TV TCL và đảm bảo cùng Wi-Fi với máy tính (IP mặc định `192.168.1.12`):

```powershell
cd D:\Projects_Backup\yanhh3d-tv
.\build-and-install.ps1 -TvHost 192.168.1.12
```

Nếu TV chưa bật hoặc chỉ muốn build file APK:

```powershell
.\build-and-install.ps1 -BuildOnly
```

File APK release nằm tại: `app\build\outputs\apk\release\app-release.apk`.
