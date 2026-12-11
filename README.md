# PocketEngine

**PocketEngine** là ứng dụng quản lý chi tiêu cá nhân và dòng tiền chạy xe công nghệ (ShopeeFood), hoạt động **local-first 100% trên Android** — không cần server, không đồng bộ đám mây, mọi dữ liệu nằm gọn trên thiết bị của bạn.

Ứng dụng được xây dựng với lõi tính toán kế toán kép tách rời (`:core` thuần Kotlin/JVM):
- **Tiền là số nguyên đồng (`Long`)**: không dùng số thực (`Double`/`Float`), không sai số làm tròn.
- **Sổ cái append-only**: mọi thay đổi số dư đều sinh bút toán giải thích được; sửa/xóa dùng bút toán đảo & xóa mềm (giữ trọn lịch sử kiểm toán).
- **Tách bạch tiền cá nhân và tiền quỹ giữ hộ**: `Tiền cá nhân khả dụng = Tổng số dư vật lý − Tổng tiền quỹ đang khóa`.

---

## Giao diện ứng dụng (Material 3 Slate)

| Tổng quan | Giao dịch | Quỹ tách biệt | Phiên SPF & Ca Hub |
| :---: | :---: | :---: | :---: |
| ![Tổng quan](docs/screenshots/home.png) | ![Giao dịch](docs/screenshots/entries.png) | ![Quỹ tách biệt](docs/screenshots/funds.png) | ![Phiên SPF](docs/screenshots/session.png) |

---

## Tính năng chính (`F01` – `F10`)

- **Nguồn tiền vật lý (`F01`) & Đối soát (`F07`)**: Mặc định có sẵn ví hệ thống **`SPF`** (cho phép âm) và **`Tiền mặt`**. Tạo thêm ngân hàng, ví điện tử, sổ tiết kiệm (tuỳ chọn cho phép số dư âm nếu cần). Đối soát cập nhật số dư thực tế mà **không làm lệch báo cáo Thu/Chi**.
- **Quỹ tách biệt (`F02`)**: Tách riêng tiền giữ hộ, tiền phòng thân, quỹ bảo dưỡng xe… khỏi tiền tiêu cá nhân. Hỗ trợ **Nhận**, **Chi**, **Trích từ cá nhân**, **Rút về cá nhân**, **Chuyển nơi giữ**, và **Lưu trữ**.
- **Giao dịch & Thống kê (`F03`, `F04`)**: Ghi **Chi / Thu / Chuyển**, chọn tag, đính kèm ảnh hóa đơn, đánh dấu **Chi phí chạy xe**. Bộ lọc thời gian chuẩn (`Hôm nay`, `7 ngày`, `14 ngày`, `Tháng này`, `Tháng trước`) và thống kê theo tag.
- **Công nợ & Bù trừ (`F05`)**: Theo dõi **Phải thu / Phải trả** theo từng đối tượng, trả nợ từng phần, **bù trừ công nợ chéo**, xóa nợ/hủy nợ và tính **Tài sản ròng**.
- **Phiên chạy xe SPF & Ca Hub (`F06`)**: Mở phiên (luôn gắn ví `SPF`, thêm được `Tiền mặt`…), ghi nhật ký đơn `Part-time` / `Hub`, ghi chi phí phát sinh trong phiên, chốt phiên theo số dư thực tế đếm được, và **xác nhận tiền ca Hub** (tự động cộng thẳng vào ví `SPF`).
- **Tìm kiếm tổng hợp không dấu (`F08`)**: Gõ `do xang` tự ra `"Đổ xăng"`, lọc theo loại bản ghi, thời gian, thùng rác và tổng hợp Thu/Chi trực tiếp.
- **Sao lưu & Khôi phục (`F09`)**: Xuất/nhập toàn bộ 15 bảng ra file JSON v4 có checksum kiểm tra toàn vẹn, đồng thời hỗ trợ **nhập một chiều** file backup v2 từ app cũ `DongTien-Lite`.
- **Bảo mật PIN & Tự khóa (`F10`)**: Đặt PIN 6 số (mã hóa PBKDF2-HMAC-SHA256 120.000 vòng, chống dò sai theo bậc), hỗ trợ tự khóa khi ẩn ứng dụng và sinh trắc học.

---

## Hướng dẫn sử dụng

### 1. Cài đặt lên điện thoại Android
1. Tải hoặc chép file APK đã ký debug (`PocketEngine-v1.0.0.apk`) vào điện thoại.
2. Mở file APK trên điện thoại và cho phép **Cài đặt ứng dụng từ nguồn không xác định** (nếu hệ thống hỏi).
   - *Hoặc cài qua ADB từ máy tính:*
     ```bash
     adb install -r PocketEngine-v1.0.0.apk
     ```

### 2. Nạp dữ liệu mẫu để trải nghiệm nhanh (tuỳ chọn)
Nếu muốn có sẵn nguồn tiền, quỹ, giao dịch và ca Hub mẫu để thử ngay:
1. Chép file `pocketengine-demo-data.json` vào điện thoại.
2. Mở app → chọn tab **Thêm** → **Sao lưu & Khôi phục** → **Khôi phục từ file (.json)** → chọn `pocketengine-demo-data.json`.

### 3. Quy trình sử dụng hằng ngày

#### A. Quản lý nguồn tiền & Đối soát số dư
- Vào **Tổng quan → Quản lý** (hoặc **Thêm → Nguồn tiền & Đối soát**).
- Bấm **`+`** để thêm nguồn mới (Ngân hàng, Ví điện tử, Tiền mặt…); bật **Cho phép số dư âm** nếu là thẻ tín dụng/ví trả sau.
- Khi tiền thực tế lệch với app (nhặt/rơi tiền lẻ, đếm lại ví), bấm **Đối soát** ở nguồn đó và nhập số dư thực tế — số dư sẽ khớp ngay mà không tính nhầm vào Thu/Chi.

#### B. Ghi & sửa giao dịch
- Bấm nút **`+`** ở màn hình **Tổng quan** hoặc **Giao dịch**.
- Chọn loại **Chi / Thu / Chuyển**, nhập số tiền nguyên đồng (ví dụ `50000`), chọn nguồn tiền và tag, bật **Chi phí chạy xe** nếu là tiền xăng/nhớt/sửa xe.
- Chạm vào một dòng giao dịch bất kỳ để sửa hoặc **Xóa (chuyển vào thùng rác)**. Giao dịch đã xóa có thể khôi phục tại **Thêm → Thùng rác**.

#### C. Quản lý Quỹ tách biệt
- Mở tab **Quỹ**, bấm **`+`** để tạo quỹ và chọn nguồn giữ quỹ.
- Dùng **Trích** để khóa một phần tiền cá nhân vào quỹ (tiền cá nhân khả dụng giảm ngay, tiền vật lý tại nguồn không đổi); dùng **Rút** để trả lại tiền cá nhân; dùng **Nhận / Chi** khi có tiền bên ngoài vào/ra quỹ.

#### D. Chạy phiên SPF & Xác nhận tiền ca Hub
1. Mở tab **Phiên** → **Bắt đầu phiên SPF** (ví `SPF` luôn có sẵn, có thể tick thêm `Tiền mặt`).
2. Trong ca: ghi đơn `Part-time` / `Hub` hoặc ghi chi phí phát sinh trong phiên (ví dụ mua nước, đổ xăng).
3. Cuối ca: bấm **Chốt phiên**, nhập số dư thực tế đếm được ở từng nguồn (có thể nhập `0` hoặc số âm với ví `SPF`). App tự đối chứng chênh lệch và tính thu nhập thực nhận.
4. Ngày hôm sau khi tiền ca Hub về: vào lại tab **Phiên**, chọn ca Hub đang chờ và bấm **Xác nhận** — hệ thống tự động tạo giao dịch thu và cộng thẳng vào ví **`SPF`** (lưu ý: cần chốt phiên đang chạy trước khi xác nhận ca Hub).

#### E. Tìm kiếm, Sao lưu & Bảo mật
- **Tìm kiếm**: Chạm biểu tượng kính lúp hoặc vào **Thêm → Tìm kiếm tổng hợp**, gõ từ khóa không dấu (ví dụ `do xang`).
- **Sao lưu định kỳ**: Vào **Thêm → Sao lưu & Khôi phục → Xuất file sao lưu (.json)** để lưu trữ hoặc chia sẻ file backup.
- **Bảo mật**: Vào **Thêm → Bảo mật & PIN** để đặt mã PIN 6 số và chọn thời gian tự khóa (`1 phút` / `5 phút`).

---

## Kiến trúc & Kiểm thử từ mã nguồn

Dự án gồm 2 module Gradle (JDK 17, `minSdk = 26`, `targetSdk = 35`):
- `:core` — Pure Kotlin/JVM, SQLite thuần qua `SqlDatabase`, toàn bộ nghiệp vụ `F01..F10`, không import `android.*`.
- `:app` — Jetpack Compose Material 3, Navigation Compose, `AndroidSqlDatabase` (`SQLiteOpenHelper` WAL), Manual DI qua `AppContainer`.

Chạy toàn bộ kiểm thử và build APK:

```bash
# Chạy 134 unit test lõi nghiệp vụ (:core) + 8 UI state test (:app) + build APK
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

---

## Tài liệu kỹ thuật

- [docs/SPEC.md](docs/SPEC.md) — Đặc tả nghiệp vụ `F01..F10`, 20 bất biến hệ thống (`G01..G20`) và 95 test case.
- [docs/PLAN.md](docs/PLAN.md) — Kế hoạch triển khai và tiến độ từng bước.
- [docs/SMOKE.md](docs/SMOKE.md) — Checklist kiểm tra nhanh trên máy ảo/điện thoại.
