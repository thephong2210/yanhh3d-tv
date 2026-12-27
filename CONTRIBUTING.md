# Contributing to YanHH3D TV

Cảm ơn bạn đã quan tâm đóng góp cho **YanHH3D TV**!

## Môi trường phát triển
- **JDK 17** (Temurin / OpenJDK)
- **Android SDK 34** (`compileSdk 34`, `minSdk 24`)
- Gradle Wrapper (`./gradlew` trên Linux/macOS, `.\gradlew.bat` trên Windows)

## Quy trình kiểm thử trước khi mở Pull Request
Chạy đủ bộ kiểm tra tự động:

```bash
./gradlew testDebugUnitTest lintDebug assembleRelease --console=plain
```

Trên Windows PowerShell:

```powershell
.\build-and-install.ps1 -BuildOnly
```

## Quy ước code & thiết kế
- Giữ ứng dụng siêu nhẹ, tối ưu RAM cho TV Android 1 GB (tránh thư viện nặng không cần thiết).
- Mọi thay đổi UI phải đảm bảo vùng an toàn TV overscan (`48dp` ngang / `24–28dp` dọc), độ tương phản WCAG AA (`>= 4.5:1`), cỡ chữ `>= 12sp`, và focus ring D-pad rõ ràng.
- Mọi sửa lỗi hoặc tính năng logic mới đều nên đi kèm unit test (JUnit / `MockWebServer`).
- Không commit đường dẫn cục bộ, IP cá nhân, keystore hoặc token bí mật.
