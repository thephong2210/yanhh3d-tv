# Security Policy

## Phiên bản được hỗ trợ
| Phiên bản | Hỗ trợ bảo mật |
| :--- | :--- |
| 2.x | ✅ |
| 1.x | Vui lòng nâng cấp lên 2.x |

## Mô hình bảo mật chính của YanHH3D TV 2.0
- Chỉ cho phép kết nối **HTTPS** theo mặc định (`network_security_config.xml`); HTTP không mã hóa chỉ mở cho loopback `127.0.0.1` / `localhost` (dùng bởi `LocalHlsProxyServer`).
- `LocalHlsProxyServer` sử dụng token phiên ngẫu nhiên (`SecureRandom`), kiểm tra `Host` header chống DNS rebinding, từ chối duplicate `Host` và bare embedded `\r` với HTTP `400 Bad Request`, chặn IP nội bộ/loopback/link-local (bao gồm cả IPv4 phi chuẩn như octal/hex/decimal/shorthand và IPv6 nhúng/scoped) để chống SSRF, và từ chối HTTP `431 Request Header Fields Too Large` khi vượt quá `64` header lines, `4096` byte mỗi dòng, tổng header `32 KiB` hoặc chuỗi `\r` bất thường.
- `YanRepository` giới hạn kích thước phản hồi HTTP/AJAX tối đa `4 MiB` (kiểm tra cả `Content-Length`, stream chunked lẫn nội dung giải nén gzip, đóng `ResponseBody` an toàn và tránh sao chép thừa buffer `byte[]`) và không retry phản hồi quá cỡ để phòng ngừa OOM DoS trên TV RAM thấp.
- `YanParser.normalizeUrl` chỉ chấp nhận `http://` và `https://`, loại bỏ `javascript:`, `file://`, `content://`, `intent://`.
- Tắt `android:allowBackup="false"` để lịch sử xem/tìm kiếm không tự đồng bộ ngoài ý muốn.
- Không chứa SDK quảng cáo, analytics hoặc tracking.

## Báo cáo lỗ hổng bảo mật
Vui lòng báo cáo riêng qua **GitHub Security Advisories** của repository thay vì mở public issue.
