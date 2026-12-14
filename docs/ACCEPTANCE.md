# ACCEPTANCE — PocketEngine v1.0.0

Ngày nghiệm thu: 2026-12-14  
Môi trường kiểm thử: JVM 21 (source/target 17) + Android Emulator `pocket_demo` (Android 35, x86_64)

## 1. Kiểm thử tự động (`:core` & `:app`)
- `./gradlew :core:test`: **134/134 tests PASS** (đầy đủ 95 test case `TC-F01`…`TC-F10` theo `docs/SPEC.md`, `F09BackupTest` gồm `LegacyV2Importer` sai số 0 đồng, và `InvariantFuzzTest` 250 thao tác ngẫu nhiên).
- `./gradlew :app:testDebugUnitTest`: **8/8 tests PASS** (`UiStateTest`: Form giao dịch, Quỹ, Nợ, Phiên SPF, Nguồn số dư âm/0, Tìm kiếm không dấu, stress burst refresh).
- `./gradlew :app:assembleDebug :app:assembleRelease`: **BUILD SUCCESSFUL** (APK Release đã ký bằng keystore nội bộ gitignored).

## 2. Rà soát SWE & Lỗi thực tế đã xử lý
- `AndroidSqlDatabase.kt`:
  - Sửa lỗi `depth--` bị gọi 2 lần trong `transaction()` khiến các transaction sau transaction đầu không còn được bọc transaction nguyên tử.
  - Sửa lỗi `onOpen(db)` gọi gián tiếp `readableDatabase` (gây `getDatabase called recursively` trên Android thật) bằng `openingDb`.
  - Đồng bộ `activeDb()` và `ThreadLocal` `depth` theo đúng SPEC G03.
- `MainActivity.kt` & `SettingsScreens.kt`:
  - Đưa `verifyPin` (120.000 vòng PBKDF2) sang `Dispatchers.IO` để không chặn main thread.
  - Bổ sung `KeyboardType.NumberPassword` cho ô nhập PIN.
- `Amounts.kt`, `SessionScreen.kt`, `SourceScreen.kt`:
  - Bổ sung `Amounts.parseSigned` cho phép nhập số dư `0` đ hoặc số âm khi chốt phiên / đối soát / tạo nguồn cho phép âm.

## 3. Nghiệm thu trên máy ảo `pocket_demo` (Android 35)
- Cài đặt thành công bản Release APK đã ký (`PocketEngine-v1.0.0.apk`, `6,9 MB`) qua `adb install -r`.
- Cold launch `com.pocketengine/com.pocketengine.app.MainActivity`: `TotalTime: 978ms`, `PID: 2020`, `logcat AndroidRuntime:E` trống (0 crash).
- Kiểm tra `uiautomator dump` tại màn hình **Tổng quan**: hiển thị đúng `Tiền cá nhân khả dụng`, `Thu hôm nay`, `Chi hôm nay`, nguồn `SPF` và `Tiền mặt`, nút `Quản lý` clickable, và 5 tab bottom bar.
- Chuyển lần lượt qua cả 5 tab (`Tổng quan`, `Giao dịch`, `Quỹ`, `Phiên`, `Thêm`): tiến trình giữ nguyên `PID 2020`, 0 crash.
- File dữ liệu demo (`pocketengine-demo-data.json`) đã được chép vào `/sdcard/Download/` trên máy ảo và kiểm chứng khôi phục ở `:core`.
