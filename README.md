<div align="center">

# PocketEngine

**Ứng dụng quản lý Chi tiêu Cá nhân & Dòng tiền Tài xế chạy 100% Local-First trên Android**

*Tiền nguyên đồng (Long) · Sổ cái Append-Only · Không đám mây · Tách bạch Quỹ & Ca chạy xe SPF*

[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026–35)-111827?style=flat-square&logo=android&logoColor=white)](https://github.com/Longcodebro/PocketEngine/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21%20%7C%20Jetpack%20Compose-2563EB?style=flat-square&logo=kotlin&logoColor=white)](core/)
[![Storage](https://img.shields.io/badge/Storage-Pure%20SQLite%20(WAL)-15803D?style=flat-square&logo=sqlite&logoColor=white)](core/src/main/kotlin/com/pocketengine/core/db/SchemaV1.kt)
[![Tests](https://img.shields.io/badge/Tests-142%2F142%20Passing-D97706?style=flat-square)](docs/PLAN.md)
[![Release](https://img.shields.io/github/v/release/Longcodebro/PocketEngine?style=flat-square&color=2563EB)](https://github.com/Longcodebro/PocketEngine/releases/latest)

[Tải APK mới nhất](https://github.com/Longcodebro/PocketEngine/releases/latest) · [Giao diện](#-giao-diện-ứng-dụng) · [Cài đặt nhanh](#-cài-đặt-nhanh--dùng-thử-dữ-liệu-demo) · [Hướng dẫn sử dụng](#-hướng-dẫn-sử-dụng) · [Kiến trúc & Build](#-kiến-trúc--build-từ-mã-nguồn)

</div>

---

## Giới thiệu Sản phẩm

**PocketEngine** là ứng dụng sổ cái tài chính cá nhân và theo dõi thu nhập chạy xe công nghệ (ShopeeFood — `Part-time` & `Hub`), chạy **offline hoàn toàn trên thiết bị Android**, không cần tài khoản, không đồng bộ server.

Toàn bộ lõi tính toán (`:core` thuần Kotlin/JVM) được thiết kế theo chuẩn kế toán kép thu gọn để loại bỏ triệt để tình trạng lệch số dư, sai số làm tròn hay mất dấu dòng tiền:

### Điểm khác biệt cốt lõi
- **Tiền là số nguyên đồng (`Long`):** Cấm tuyệt đối `Double`/`Float` cho tiền tệ — không bao giờ xảy ra lệch `1 đ`.
- **Một nguồn sự thật duy nhất (Append-Only Ledger):** Số dư của mọi nguồn tiền và quỹ được suy ra trực tiếp từ tổng bút toán (`ledger_postings` & `fund_operations`). Sửa/xóa giao dịch dùng **bút toán đảo & xóa mềm**, giữ nguyên lịch sử kiểm toán.
- **Tách bạch tiền cá nhân và tiền giữ hộ:** `Tiền cá nhân khả dụng = Tổng số dư vật lý − Tổng tiền quỹ đang khóa`. Tiền quỹ bảo dưỡng, quỹ giữ hộ không bị tính nhầm vào tiền tiêu hằng ngày.
- **Tối ưu cho tài xế SPF:** Theo dõi phiên chạy xe (`SPF` + `Tiền mặt`), ghi đơn `Part-time` / `Hub`, đối chứng số dư thực tế khi chốt ca và xác nhận tiền ca Hub ngày hôm sau cộng thẳng vào ví `SPF`.
- **Giao diện Native Material 3 Slate:** Thiết kế phẳng, thoáng mắt, không hiệu ứng rườm rà, số tiền căn thẳng hàng (`tabular-nums`).

---

## Giao diện Ứng dụng

Thiết kế đồng bộ theo phong cách **Native Material 3 Slate** (`#F8FAFC` nền, `#FFFFFF` khối phẳng viền mảnh `1dp`, `#2563EB` điểm nhấn, `#15803D` Thu / `#DC2626` Chi):

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/home.png" width="200" alt="Tổng quan" /><br />
      <b>1. Tổng quan</b><br />
      <sub>Tiền khả dụng, Thu/Chi hôm nay, Nguồn tiền & Hoạt động gần đây</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/entries.png" width="200" alt="Danh sách Giao dịch" /><br />
      <b>2. Giao dịch</b><br />
      <sub>Lọc theo kỳ, tổng Thu/Chi, chạm để sửa/xóa mềm</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/funds.png" width="200" alt="Quỹ tách biệt" /><br />
      <b>3. Quỹ tách biệt</b><br />
      <sub>Nhận, Chi, Trích từ cá nhân, Rút & Chuyển nơi giữ</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/session.png" width="200" alt="Phiên SPF & Ca Hub" /><br />
      <b>4. Phiên SPF &amp; Ca Hub</b><br />
      <sub>Bảng đối chứng live, nhật ký đơn, chốt ca &amp; xác nhận Hub</sub>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/sources.png" width="200" alt="Nguồn tiền & Đối soát" /><br />
      <b>5. Nguồn tiền &amp; Đối soát</b><br />
      <sub>Khớp số dư thực tế không làm lệch Thu/Chi</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/debts.png" width="200" alt="Công nợ & Bù trừ" /><br />
      <b>6. Công nợ &amp; Bù trừ</b><br />
      <sub>Phải thu, Phải trả, trả từng phần &amp; bù trừ chéo</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/search.png" width="200" alt="Tìm kiếm tổng hợp" /><br />
      <b>7. Tìm kiếm không dấu</b><br />
      <sub>Gõ <code>do xang</code> ra "Đổ xăng", tổng hợp khớp ngay</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/settings.png" width="200" alt="Thêm, Sao lưu & PIN" /><br />
      <b>8. Sao lưu &amp; Bảo mật</b><br />
      <sub>JSON v4 có checksum, nhập v2, PIN 6 số PBKDF2</sub>
    </td>
  </tr>
</table>

---

## Cài đặt Nhanh & Dùng thử Dữ liệu Demo

### Bước 1: Tải file từ trang Release
Vào mục **[GitHub Releases (v1.0.0)](https://github.com/Longcodebro/PocketEngine/releases/latest)** và tải về điện thoại Android (Android 8.0 trở lên):
1. **`PocketEngine-v1.0.0.apk`** — File cài đặt bản Release đã ký (**6.9 MB**, cài trực tiếp và nâng cấp đè dữ liệu ổn định).
2. **`pocketengine-demo-data.json`** *(tùy chọn)* — Bộ dữ liệu demo chuẩn JSON v4 (gồm 4 nguồn tiền, 2 quỹ, giao dịch mẫu, công nợ và 1 ca Hub chờ xác nhận).

### Bước 2: Cài đặt trên điện thoại Android
- **Cài trực tiếp trên máy:** Mở file `PocketEngine-v1.0.0.apk` vừa tải → cho phép *"Cài đặt ứng dụng từ nguồn không xác định"* nếu hệ thống hỏi → bấm **Cài đặt**.
- **Hoặc cài qua cáp USB (ADB):**
  ```bash
  adb install -r PocketEngine-v1.0.0.apk
  ```

### Bước 3: Nạp dữ liệu demo (tùy chọn — 3 chạm)
1. Lưu file `pocketengine-demo-data.json` vào thư mục **Download** trên điện thoại.
2. Mở **PocketEngine** → tab **Thêm** → **Sao lưu & Khôi phục** → **Khôi phục từ file (.json)**.
3. Chọn `pocketengine-demo-data.json` → quay lại **Tổng quan**, **Quỹ**, và **Phiên** để trải nghiệm ngay đầy đủ luồng.

---

## Hướng dẫn Sử dụng

### 1. Tóm tắt thao tác hằng ngày

| Nhu cầu | Màn hình | Thao tác nhanh |
| :--- | :--- | :--- |
| **Ghi thu / chi / chuyển** | **Tổng quan / Giao dịch → `+`** | Chọn `Chi` / `Thu` / `Chuyển` → nhập số tiền nguyên đồng → chọn Nguồn & Tag → bật **Chi phí chạy xe** (nếu là xăng/nhớt/sửa xe) → **Lưu giao dịch**. |
| **Sửa hoặc xóa giao dịch** | **Tổng quan / Giao dịch** | Chạm trực tiếp vào dòng giao dịch → sửa thông tin hoặc bấm **Xóa (chuyển vào thùng rác)**. Khôi phục lại tại **Thêm → Thùng rác**. |
| **Khớp lại số dư ví** | **Tổng quan → Quản lý → Đối soát** | Nhập số tiền thực tế đang có trong ví/tài khoản → **Đối soát**. Số dư khớp ngay, lịch sử được lưu lại và **không tính nhầm vào Thu/Chi**. |
| **Tách tiền giữ hộ / tiết kiệm** | **Quỹ** | Tạo quỹ gắn với một nguồn giữ quỹ → dùng **Trích** để khóa tiền cá nhân vào quỹ, **Rút** để trả lại tiền cá nhân, **Nhận / Chi** khi có tiền ngoài vào/ra quỹ. |
| **Chạy ca ShopeeFood (SPF)** | **Phiên → Bắt đầu phiên SPF** | Ví `SPF` luôn được chọn sẵn (tick thêm `Tiền mặt` nếu thu tiền mặt). Trong ca bấm **Thêm đơn** (`Part-time` / `Hub`) hoặc **Ghi bổ sung** chi phí dọc đường. Cuối ca bấm **Chốt phiên** và nhập số dư thực tế đếm được (có thể nhập `0` hoặc số âm cho `SPF`). |
| **Nhận tiền ca Hub hôm sau** | **Phiên → Tiền ca Hub chờ nhận** | Chốt phiên đang chạy (nếu có) → bấm **Xác nhận** ở ca Hub chờ → nhập số tiền thực nhận. Hệ thống tự tạo giao dịch thu và cộng thẳng vào ví **`SPF`**. |
| **Theo dõi nợ & bù trừ** | **Thêm → Nợ & Cho vay** | Tạo đối tượng nợ → mở khoản **Cho vay / Đi vay** → ghi trả từng phần hoặc dùng **Bù trừ** khi hai bên có nợ qua lại. |
| **Tìm kiếm nhanh** | **Biểu tượng Kính lúp** | Gõ tiếng Việt không dấu (ví dụ `do xang`), lọc theo loại/kỳ/thùng rác và xem tổng Thu/Chi khớp tức thì. |
| **Sao lưu & Đặt PIN** | **Thêm → Sao lưu / Bảo mật** | Xuất file JSON v4 định kỳ (hỗ trợ nhập file v2 từ app cũ `DongTien-Lite`). Đặt PIN 6 số (PBKDF2 120.000 vòng) và thời gian tự khóa khi ẩn app. |

---

## Kiến trúc & Build từ Mã nguồn

Dự án chia thành **2 module Gradle** độc lập (JDK 17, `minSdk = 26`, `targetSdk = 35`):

- **`:core`** — Pure Kotlin/JVM, không import `android.*`. Chứa Entities, SQL Schema (`SchemaV1`), `MigrationRunner`, `Seed`, toàn bộ nghiệp vụ `F01..F10`, Engine báo cáo/tìm kiếm, Backup/Restore v4 + Legacy v2 importer, PIN PBKDF2.
- **`:app`** — Jetpack Compose Material 3, Navigation Compose, `AndroidSqlDatabase` (`SQLiteOpenHelper` bật `WAL` & `PRAGMA foreign_keys = ON`), Manual DI qua `AppContainer`, ViewModel mỏng chỉ gọi `:core`.

```bash
# Chạy toàn bộ 134 unit test (:core) + 8 UI state test (:app) + build APK Debug & Release
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

---

## Tài liệu Kỹ thuật

- [docs/SPEC.md](docs/SPEC.md) — Đặc tả nghiệp vụ `F01..F10`, 20 bất biến toàn hệ thống (`G01..G20`) và 95 test case.
- [docs/PLAN.md](docs/PLAN.md) — Kế hoạch triển khai 65 bước và trạng thái kiểm chứng.
- [docs/SMOKE.md](docs/SMOKE.md) — Checklist kiểm tra nhanh 2 phút.
- [docs/ACCEPTANCE.md](docs/ACCEPTANCE.md) — Báo cáo rà soát SWE & nghiệm thu trên máy ảo `pocket_demo` (Android 35).
