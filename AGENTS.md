# AGENTS.md

Hướng dẫn cho mọi AI agent làm việc trong repo này. Đọc kỹ trước khi code.

## Project Overview

PocketEngine là ứng dụng quản lý chi tiêu cá nhân, chạy local-first trên Android.
Dữ liệu nằm trên máy người dùng. Ứng dụng có lõi xử lý nghiệp vụ phức tạp.

## Source of Truth

- Luôn đọc `docs/SPEC.md` (nghiệp vụ) và `docs/PLAN.md` (tiến độ) trước khi code.
- Không tự ý thay đổi công thức nghiệp vụ. Nếu thấy công thức sai, hãy hỏi và chờ xác nhận.
- `docs/SPEC.md` là nguồn đúng duy nhất về nghiệp vụ.
- `docs/PLAN.md` là nguồn đúng duy nhất về thứ tự công việc và phạm vi từng bước.

## Tech Stack (đã chốt — khóa cứng)

Android Native, Kotlin, JDK 17:

- `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`.
- Quản lý phiên bản tập trung trong `gradle/libs.versions.toml`. Không ghi version trực tiếp trong file build.
- **CẤM tự ý nâng cấp phiên bản thư viện hoặc thêm thư viện mới** ngoài danh sách dưới đây nếu chưa có xác nhận rõ ràng của người dùng.
- **CẤM dùng Room, KSP, kapt, Hilt, Dagger.** Dùng SQLite thuần qua interface `SqlDatabase` và Manual DI qua `AppContainer`.

Thư viện được phép (không thêm ngoài danh sách này):

| Nhóm | Thư viện |
|---|---|
| JSON | `kotlinx-serialization-json` |
| Bất đồng bộ | `kotlinx-coroutines-core`, `kotlinx-coroutines-android` |
| UI | Jetpack Compose BOM, Material 3, Navigation Compose, Activity Compose |
| Test `:core` | JUnit 5, `org.xerial:sqlite-jdbc` (SQLite in-memory) |
| Test `:app` | Compose UI Test, Robolectric, AndroidX Test |

## Architecture Rule (2 module Gradle bắt buộc)

### `:core` — Pure Kotlin/JVM

- Tuyệt đối **KHÔNG** import `android.*`. Chạy được bằng JVM thuần, không cần máy ảo, không cần màn hình.
- Chứa: toàn bộ Entities, SQL Schema/Migrations, toàn bộ nghiệp vụ `F01..F10` theo `docs/SPEC.md`, Engine Báo cáo/Tìm kiếm tiếng Việt không dấu, Backup (định dạng hiện hành theo `docs/SPEC.md` F09 + đọc một chiều file v2), PIN PBKDF2.
- Chứa interface `SqlDatabase` (transaction, query, execute) và bản `JvmSqliteDatabase` (in-memory) chỉ dùng cho test.
- Không biết gì về Android, Activity, Compose, `Context`.

### `:app` — Android UI

- Chỉ chứa: `AndroidSqlDatabase` (`SQLiteOpenHelper`, bật `WAL` và `PRAGMA foreign_keys = ON`), `AppContainer` (Manual DI), ViewModel mỏng và màn hình Jetpack Compose.
- Tuyệt đối **KHÔNG** cộng trừ tiền, không chứa công thức nghiệp vụ, không tự tính tổng. Mọi con số lấy từ `:core`.
- Không truy cập SQLite trực tiếp từ Composable.

### Ranh giới

- `:app` được phụ thuộc `:core`. `:core` **không** được phụ thuộc `:app`.
- Một module nghiệp vụ trong `:core` chỉ ghi bảng của mình; đổi tiền của module khác phải qua API của module đó (SPEC G15).
- Lớp `:core` phải chạy unit test độc lập, không cần database thật hay màn hình.

## Verification Gates (bắt buộc)

- Sửa `:core`: bắt buộc `./gradlew :core:test` pass 100%, gồm test mới **và** toàn bộ regression test của các module trước.
- Sửa `:app`: bắt buộc `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug` pass 100%.
- Không được sửa code test để né lỗi khi test đỏ. Phải sửa đúng nguyên nhân gốc.
- Không được làm yếu hoặc bỏ qua kiểm tra bất biến tài chính.
- Nếu chưa có lệnh kiểm thử, phải nói rõ điều đó trước khi báo xong.

## Workflow & Scope

- Mỗi lượt chỉ làm đúng 1 bước nhỏ trong `docs/PLAN.md`.
- Tối đa 1–3 file mỗi lượt (trừ bước khung Gradle ở Phase 0).
- Sau khi xong, đánh dấu `[x]` cho đúng bước đó trong `docs/PLAN.md`.
- Không commit khi người dùng chưa yêu cầu rõ.

## Laptop Demo Workflow

Máy ảo demo nhẹ: `pocket_demo` (Android 35, bản `default`, không Play Store).

```bash
# Khởi chạy máy ảo ở nền
$HOME/Android/Sdk/emulator/emulator -avd pocket_demo -gpu host -no-boot-anim &

# Chờ máy ảo lên
$HOME/Android/Sdk/platform-tools/adb wait-for-device

# Cài bản debug
./gradlew :app:installDebug

# Tắt máy ảo
$HOME/Android/Sdk/platform-tools/adb emu kill
```

Nếu `adb`/`emulator` chưa có trong `PATH`, dùng đường dẫn đầy đủ trong `$HOME/Android/Sdk`.

## Security

- Tuyệt đối không đưa dữ liệu tài chính thật vào mã nguồn hay commit.
- Không commit file database cá nhân.
- Không commit API key hoặc secret. Dùng biến môi trường hoặc file local đã bị gitignore.
- Không log số dư, số tiền giao dịch hay PIN ở bản phát hành.
