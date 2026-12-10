# Phân tích nghiệp vụ bản cũ — DongTien-Lite v2.0.0 (APK)

Tài liệu này chỉ ghi lại những gì **đọc được từ file APK** `DongTien-Lite-v2.0.0.apk`.
Mỗi kết luận đều kèm căn cứ (tên class / câu SQL / chuỗi giao diện).
Chỗ nào không đủ bằng chứng sẽ ghi rõ `[Cần xác nhận]`.

Cách thực hiện:

- Giải nén APK vào `/tmp/old_apk_inspect` (không giải nén vào repo).
- Decompile bằng `jadx 1.5.7` (bản portable tải vào `/tmp/jadx`, không cài vào hệ thống) ra `/tmp/old_apk_src`: 3.064 file `.java`, 76 file lỗi decompile (đều là thư viện AndroidX/Kotlin, **không có file lỗi trong package ứng dụng**).
- File APK không bị xóa, không bị đưa vào git (`.gitignore` dòng 18 đã chặn `*.apk`; đã kiểm tra bằng `git check-ignore`).

---

## Phần 1 — Công nghệ & mức độ đọc được

### 1.1. Công nghệ build

| Hạng mục | Kết quả | Căn cứ |
|---|---|---|
| Loại app | **Android Native**, không phải WebView/Capacitor/React Native/Flutter | Chỉ có `classes.dex`; `lib/` chỉ có `libandroidx.graphics.path.so`, không có `libflutter.so`, `libapp.so`, `index.android.bundle`, thư mục `assets/www` hay `assets/public` |
| Ngôn ngữ | **Kotlin** | `kotlin/`, `kotlin-tooling-metadata.json`, `DebugProbesKt.bin` |
| Giao diện | **Jetpack Compose + Material3** | Metadata `androidx.compose.*` trong APK; code UI dạng `Composer`, `C0292p` (Composer), `u2.b(...)` (Text) |
| Package | `vn.dongtien.lite` | `AndroidManifest.xml` |
| Phiên bản | `versionName 2.0.0`, `versionCode 1` | `AndroidManifest.xml` |
| SDK | `minSdk 26` (Android 8.0), `targetSdk 35` | `AndroidManifest.xml` |
| Lưu trữ | **SQLite thuần** qua `SQLiteOpenHelper` (không dùng Room) | `vn.dongtien.lite.data.DatabaseHelper`; SQL `CREATE TABLE` nằm trong code |
| DB | Tên `dongtien_lite.db`, `DB_VERSION = 1`, bật WAL và foreign key | `DatabaseHelper` |
| Mã hóa | R8/ProGuard: tên class UI bị đổi (`p2`, `o2`), tên resource bị rút gọn (`res/0c.9.png`) | Không thấy `vn/dongtien/lite/ui/...`; resource name ngẫu nhiên |
| Bảo mật | PIN băm bằng SHA-256 với salt cố định; sinh trắc học; tự khóa 5 phút | `CashFlowRepository.hashPin`, `MainActivity.onStart` |

### 1.2. Mức độ đọc được

- **Lớp dữ liệu và nghiệp vụ (`vn.dongtien.lite.data`): đọc được ~100%.** Toàn bộ schema, toàn bộ hàm ghi/đọc, toàn bộ công thức nằm trong `CashFlowRepository` (1.925 dòng) và `BackupManager` (518 dòng). Decompile sạch, giữ nguyên tên hàm.
- **Lớp UI (`p2`, `o2`): đọc được ~70–80%.** Logic hiển thị và tính toán phụ đọc được (ví dụ `p2/C0528z` tự cộng thu/chi hôm nay, `p2/B` là ViewModel). Nhưng Compose bị biên dịch thành state-machine nên **tên tham số layout, thứ tự modifier và một phần lambda bị mất**; không thể tái tạo chính xác pixel/layout.
- **Không đọc được:** nội dung ảnh/icon (`res/*.png`), style/theme chi tiết, và các đoạn code AndroidX đã bị R8 gộp.
- **Không có mã hóa nghiệp vụ riêng** (không có file DB mã hóa, không có native lib xử lý tiền). Toàn bộ công thức nằm trong DEX đọc được.

> Kết luận: nghiệp vụ đọc được gần đủ để viết lại đặc tả. Phần giao diện chỉ đọc được luồng và nội dung chữ, không đọc được thiết kế chi tiết.

### 1.3. Danh sách class nghiệp vụ đã đọc

`vn.dongtien.lite.data`: `DatabaseHelper`, `CashFlowRepository`, `BackupManager`, `AppSecuritySettings`, `MoneySource`, `SourceType`, `CashEntry`, `EntryKind`, `TagItem`, `TagStat`, `WorkSession`, `SessionEarning`, `DebtItem`, `DebtDirection`, `DebtMovement`, `BalanceAdjustment`, `AuditEvent`.
UI: `vn.dongtien.lite.MainActivity`, `o2.a` (root), `o2.t` (5 tab), `p2.B` (ViewModel), `p2.G1` (UiState), `p2.C0528z` (loader), `p2.C0517t0` (thẻ tổng quan), `p2.C0511q` (bộ lọc thống kê), `p2.AbstractC0491g0` (định dạng tiền).

---

## Phần 2 — Mô hình dữ liệu (Entities & Schema)

DB có **10 bảng**, tất cả khóa chính là `TEXT` (id sinh dạng `tiền tố_UUID12`, ví dụ `ent_ab12cd34ef56`), thời gian lưu dạng chuỗi.

### 2.1. `money_sources` — Nguồn tiền (Ví / Tài khoản)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | TEXT PK | Khóa |
| `name` | TEXT | Tên hiển thị |
| `type` | TEXT | `cash` / `bank` / `ewallet` / `deposit` / `system_spf` |
| `balance` | REAL | **Số dư hiện tại, lưu trực tiếp (denormalized)** |
| `allow_negative` | INTEGER 0/1 | Cho phép số dư âm |
| `is_deleted` | INTEGER 0/1 | Ẩn mềm (không xóa cứng) |
| `is_system` | INTEGER 0/1 | Nguồn hệ thống `SPF`, không sửa/ẩn |
| `created_at` | TEXT | ISO local date-time |

Dữ liệu mồi khi tạo DB (`DatabaseHelper.seedDefaults`):

- `src_spf_system` — tên `SPF`, type `system_spf`, `allow_negative = 1`, `is_system = 1`.
- `src_cash_default` — tên `Tiền mặt`, type `cash`, `allow_negative = 0`.

Quy tắc: tên `SPF` bị **dành riêng** (không tạo/đổi tên nguồn thành `SPF`).

### 2.2. `entries` — Giao dịch (thu / chi / chuyển)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | TEXT PK | Khóa |
| `kind` | TEXT | `expense` / `income` / `transfer` |
| `name` | TEXT | Nội dung |
| `amount` | REAL | Số tiền (luôn dương) |
| `source_id` | TEXT FK | Nguồn xuất tiền (chi) / nhận tiền (thu) / nguồn gửi (chuyển) |
| `destination_source_id` | TEXT FK | Chỉ dùng cho `transfer` |
| `tag_id` | TEXT FK, `ON DELETE SET NULL` | Nhãn phân loại |
| `photo_path` | TEXT | Ảnh hóa đơn (chỉ `expense`) |
| `session_id` | TEXT FK, `ON DELETE SET NULL` | Gắn với phiên SPF |
| `income_type` | TEXT | `manual` / `debt_payment` / `driver_session` / `driver_hub` |
| `debt_movement_id` | TEXT | Gắn với lần trả nợ |
| `business_day` | TEXT `yyyy-MM-dd` | Ngày ghi sổ (dùng để lọc/thống kê) |
| `created_at` | TEXT | Thời điểm tạo (ISO local) |
| `deleted_at` | TEXT NULL | Xóa tạm (thùng rác) |

### 2.3. `tags` — Danh mục / nhãn

`id`, `name`, `flow` (`expense` / `income`), `color` (hex), `is_default` (0/1), `created_at`. Ràng buộc `UNIQUE(name, flow)`.

Tag mặc định (`seedDefaults`):

| id | Tên | flow | Màu | is_default |
|---|---|---|---|---|
| `tag_exp_other` | Khác | expense | `#94A3B8` | 1 |
| `tag_exp_food` | Ăn uống | expense | `#F97316` | 0 |
| `tag_exp_fuel` | Xăng xe | expense | `#EAB308` | 0 |
| `tag_exp_debt` | Trả nợ | expense | `#EF4444` | 1 |
| `tag_inc_other` | Khác | income | `#94A3B8` | 1 |
| `tag_inc_salary` | Lương / Thưởng | income | `#22C55E` | 0 |
| `tag_inc_debt` | Nhận trả nợ | income | `#3B82F6` | 1 |

Tag `is_default = 1` không được xóa. Xóa tag khác sẽ gán lại giao dịch sang `tag_exp_other` / `tag_inc_other`.

### 2.4. `balance_adjustments` — Lịch sử đối soát số dư

`id`, `source_id` FK, `previous_balance` REAL, `actual_balance` REAL, `delta` REAL, `note`, `created_at`.
Lưu vết mỗi lần người dùng nhập "số dư thực tế ngoài đời".

### 2.5. `debts` — Khoản nợ / cho vay

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | TEXT PK | Khóa |
| `direction` | TEXT | `receivable` (đang cho nợ — người khác nợ mình) / `payable` (đang nợ — mình nợ người khác) |
| `person_name` | TEXT | Người liên quan |
| `original_amount` | REAL | Số tiền ban đầu |
| `remaining_amount` | REAL | Số còn lại |
| `opened_day` | TEXT | Ngày phát sinh |
| `note` | TEXT | Ghi chú |
| `status` | TEXT | `active` / `settled` |
| `created_at` | TEXT | |

### 2.6. `debt_movements` — Lịch sử biến động nợ

`id`, `debt_id` FK `ON DELETE CASCADE`, `kind` (`opening` / `payment`), `amount` REAL, `source_id` FK (nguồn tiền liên quan, có thể NULL), `source_delta` REAL (số tiền đã cộng/trừ vào nguồn), `business_day`, `created_at`.

### 2.7. `work_sessions` — Phiên SPF (ca làm)

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | TEXT PK | Khóa |
| `start_time` | TEXT `yyyy-MM-dd HH:mm` | Bắt đầu |
| `end_time` | TEXT | Kết thúc |
| `status` | TEXT | `active` / `completed` |
| `starting_balances` | TEXT JSON `{sourceId: balance}` | Ảnh chụp số dư đầu ca |
| `ending_balances_manual` | TEXT JSON | Số dư thực tế người dùng nhập cuối ca |
| `calculated_flow` | TEXT JSON | **Số dư app tại thời điểm chốt** (không phải "dòng tiền") |
| `discrepancy` | TEXT JSON | Chênh lệch = thực tế − app |
| `session_income_id` | TEXT | Id giao dịch "Thu nhập phiên" được tạo khi chốt |
| `hub_status` | TEXT | `none` / `pending` / `confirmed` |
| `hub_estimated_amount` | REAL NULL | Tiền ca Hub ước tính / đã xác nhận |
| `hub_income_id` | TEXT | Id giao dịch "Tiền ca Hub" |
| `hub_confirmed_at` | TEXT | |
| `created_at` | TEXT | |

### 2.8. `session_earnings` — Tiền công trong phiên

`id`, `session_id` FK `ON DELETE CASCADE`, `kind` (`trip` = cuốc lẻ, `total` = tổng nhận), `name`, `amount` REAL, `created_at`.
Mỗi phiên chỉ có tối đa **một** bản ghi `kind = 'total'` (hàm `addSessionEarning` cập nhật nếu đã có).

### 2.9. `audit_events` — Nhật ký thao tác

`id`, `entity_type`, `entity_id`, `action`, `summary`, `created_at`. Hiện chỉ ghi cho: sửa số dư cuối ca, sửa/hủy tiền ca Hub.

### 2.10. `app_settings` — Cấu hình

`key` PK, `value`. Các khóa đang dùng: `pin_hash`, `biometric_enabled` (`1`/`0`), `auto_lock_5m` (`1`/`0`, mặc định bật).

### 2.11. Quan hệ

```
money_sources 1 ──< entries (source_id, destination_source_id)
money_sources 1 ──< balance_adjustments
money_sources 1 ──< debt_movements.source_id
tags          1 ──< entries.tag_id (ON DELETE SET NULL)
work_sessions 1 ──< entries.session_id (ON DELETE SET NULL)
work_sessions 1 ──< session_earnings (ON DELETE CASCADE)
debts         1 ──< debt_movements (ON DELETE CASCADE)
```

### 2.12. Những thực thể KHÔNG có trong bản cũ

- **Không có Quỹ / Ngân sách (budget).** Không có bảng ngân sách, hạn mức, phân bổ. "Tag" chỉ là nhãn phân loại và thống kê.
- **Không có giao dịch định kỳ / chu kỳ lặp.** Không có bảng recurrency, không có `next_run`, không có scheduler.
- **Không có đa tiền tệ.** Mọi số tiền mặc định là VNĐ (hậu tố `₫`).
- **Không có người dùng / tài khoản / đồng bộ.** Dữ liệu 100% local, `allowBackup=false`.

---

## Phần 3 — Công thức & Quy tắc nghiệp vụ cốt lõi

Tất cả nằm trong `CashFlowRepository`. Mọi thao tác ghi tiền đều chạy trong một `SQLiteDatabase.beginTransaction()`.

### 3.1. Nguyên tắc số dư

Số dư là **giá trị lưu sẵn** trong `money_sources.balance`, không tính lại từ `entries` mỗi lần hiển thị. Mọi thay đổi đi qua một hàm duy nhất:

```
applyBalanceDeltaTx(sourceId, delta, force):
    src = getSourceByIdTx(sourceId); nếu không có → lỗi "Nguồn tiền không còn tồn tại."
    newBalance = src.balance + delta
    nếu force OR src.allow_negative OR newBalance >= -0.001:
        UPDATE money_sources SET balance = newBalance
    ngược lại → lỗi "<tên nguồn> không cho phép số dư âm."
```

Ngưỡng so sánh số dư âm là **-0.001** (dung sai 0,001 ₫). Cờ `force` được dùng khi cần bỏ qua ràng buộc (đảo bút toán cũ, ghi tiền vào nguồn hệ thống SPF).

### 3.2. Hạch toán thu / chi / chuyển khoản (`addEntry`)

Điều kiện vào:

- Tên giao dịch (sau `trim`) phải khác rỗng → "Hãy nhập tên giao dịch."
- `amount > 0` → "Số tiền phải lớn hơn 0."
- Nếu `transfer`: phải có nguồn nhận, và nguồn nhận ≠ nguồn gửi → "Hai nguồn chuyển tiền phải khác nhau."

Hạch toán:

| kind | Tác động số dư | Trường lưu |
|---|---|---|
| `expense` | `source.balance -= amount` | `photo_path`, `tag_id` |
| `income` | `source.balance += amount` | `tag_id`, `income_type = "manual"` |
| `transfer` | `source.balance -= amount` **và** `destination.balance += amount` | `destination_source_id`, `tag_id = NULL` |

Sau đó `INSERT entries` với `business_day` do người dùng chọn, `created_at = now`.

Ghi chú: `expense` và `income` **không** kiểm tra `allow_negative` của nguồn nhận (chỉ nguồn bị trừ mới bị kiểm tra). Chuyển khoản trừ nguồn gửi trước, cộng nguồn nhận sau, cùng transaction.

### 3.3. Sửa giao dịch (`updateEntry`)

1. Kiểm tra giao dịch tồn tại, **không** ở thùng rác, **không** có `session_id`, **không** có `debt_movement_id` (hai loại này chỉ sửa trong màn hình tương ứng).
2. **Đảo bút toán cũ** với `force = true`: chi → `+amount`, thu → `-amount`, chuyển → `+amount` nguồn gửi và `-amount` nguồn nhận.
3. **Áp bút toán mới** với `force = false` (có kiểm tra số dư âm).
4. Cập nhật `name`, `amount`, `source_id`, `destination_source_id`, `tag_id`, `photo_path`, `business_day`.

Không có ràng buộc nào cấm sửa giao dịch của ngày quá khứ. Sửa giao dịch trong một phiên đã chốt **được phép** nếu giao dịch đó không có `session_id` — nó làm thay đổi số dư hiện tại nhưng **không** làm thay đổi bản ghi phiên đã chốt.

### 3.4. Xóa tạm / khôi phục / xóa vĩnh viễn

- **Xóa tạm** (`moveEntryToTrash`): chặn nếu giao dịch thuộc phiên (`session_id != null`) hoặc là dòng trả nợ (`debt_movement_id != null`). Sau đó **đảo bút toán** (chi → cộng lại, thu → trừ lại, chuyển → trả về hai nguồn) rồi đặt `deleted_at = now`.
- **Khôi phục** (`restoreFromTrash`): đảo ngược lại (áp bút toán gốc) và đặt `deleted_at = NULL`.
- **Xóa vĩnh viễn** (`deleteForever`): chỉ cho phép khi `deleted_at != null`; chỉ `DELETE` dòng, **không đụng số dư** (vì số dư đã được đảo lúc xóa tạm).
- **Sửa một giao dịch đang ở thùng rác** bị chặn ("Giao dịch đã nằm trong thùng rác.").

### 3.5. Đối soát số dư (`reconcileBalance`)

```
delta = actual - current
nếu |delta| <= 0.001 → lỗi "Số dư thực tế đã khớp..."
nếu actual < 0 và nguồn không cho phép âm → lỗi
UPDATE money_sources SET balance = actual
INSERT balance_adjustments(previous_balance=current, actual_balance=actual, delta, note)
```

Đối soát **không tạo giao dịch thu/chi**; chênh lệch chỉ nằm trong lịch sử đối soát. Chuỗi UI xác nhận: "Thao tác này không tạo khoản thu hoặc chi và sẽ lưu vào lịch sử đối soát."

### 3.6. Tổng quan (Home)

- `TỔNG SỐ DƯ CÁC NGUỒN` = **tổng `balance` của các nguồn chưa ẩn** (`listSources(false)` lọc `is_deleted = 0`), cộng dồn trong UI (`p2/C0517t0`).
- `Thu hôm nay` = tổng `amount` của `entries` có `kind = income`, `business_day = LocalDate.now()`, `deleted_at IS NULL`.
- `Chi hôm nay` = tổng tương tự với `kind = expense`.
- `Dòng tiền ròng` = **Thu hôm nay − Chi hôm nay**.
- Hai khoản trên **không** loại trừ giao dịch thuộc phiên; tức "Thu nhập phiên" và "Tiền ca Hub" vẫn được tính vào thu hôm nay.
- Danh sách gần đây: 15 giao dịch mới nhất, sắp xếp `business_day DESC, created_at DESC`, bỏ giao dịch đã xóa.

### 3.7. Lịch và thống kê

- Lịch tháng: với mỗi `business_day` trong tháng, SQL trả về `SUM(income)` và `SUM(expense)`:
  ```sql
  SELECT business_day,
         SUM(CASE WHEN kind='income'  THEN amount ELSE 0 END),
         SUM(CASE WHEN kind='expense' THEN amount ELSE 0 END)
  FROM entries
  WHERE deleted_at IS NULL AND business_day LIKE 'yyyy-MM%'
  GROUP BY business_day
  ```
- Chuyển tháng: `YearMonth.plusMonths(±1)`; không giới hạn số tháng.
- Bộ lọc thống kê theo tag có 4 preset (`p2/C0511q`):
  - `7d` — từ `hôm nay − 6` đến hôm nay.
  - `14d` — từ `hôm nay − 13` đến hôm nay.
  - `month` — từ **ngày 1 của tháng hiện tại** đến hôm nay (không phải hết tháng).
  - `custom` — người dùng nhập `Từ ngày` / `Đến ngày`.
- Thống kê tag (`getTagStats`): nhóm theo tag, `SUM(amount)`, `COUNT(*)`, chỉ lấy `deleted_at IS NULL`, `kind` theo flow, `business_day` trong khoảng, sắp xếp tổng giảm dần. Tag NULL được gộp vào nhóm "Khác".
- Tổng của bộ lọc: `TỔNG THU ĐÃ LỌC` hoặc `TỔNG CHI ĐÃ LỌC` theo flow đang chọn, cộng từ danh sách `tagStats`.

### 3.8. Nợ / Cho vay

Tạo khoản nợ (`createDebt`): tham số gồm hướng, tên người, số tiền, ngày, ghi chú, và tùy chọn "có gắn nguồn tiền hay không".

- `remaining_amount = original_amount = amount`, `status = active`.
- Tạo `debt_movements` kind `opening`.
- Nếu **có** gắn nguồn:
  - `receivable` (cho người khác vay) → **trừ** nguồn `amount` (tiền ra khỏi ví), `source_delta = -amount`.
  - `payable` (mình đi vay) → **cộng** nguồn `amount` (tiền vào ví), `source_delta = +amount`.
- Nếu không gắn nguồn: chỉ ghi sổ nợ, không đụng số dư (`source_delta = 0`).

Ghi nhận trả nợ (`recordDebtPayment`):

- Chặn nếu nợ không `active` hoặc `remaining <= 0.001` → "Khoản nợ này đã tất toán."
- Chặn nếu `amount > remaining + 0.001` → "Số tiền trả không được lớn hơn số còn nợ."
- `receivable`: người kia trả mình → **cộng** nguồn `amount`; tạo `entries` kind `income`, tên `"Nhận trả nợ · <tên>"`, tag `tag_inc_debt`, `income_type = debt_payment`.
- `payable`: mình trả nợ → **trừ** nguồn `amount`; tạo `entries` kind `expense`, tên `"Trả nợ · <tên>"`, tag `tag_exp_debt`.
- `remaining = max(0, remaining − amount)`; nếu `remaining <= 0.001` → `status = settled` và ghi `remaining_amount = 0`.
- Luôn tạo `debt_movements` kind `payment` và gắn `entries.debt_movement_id`.

### 3.9. Phiên SPF (ca làm)

**Bắt đầu** (`startWorkSession`):

- Phải chọn ≥ 1 nguồn → "Chọn ít nhất một nguồn cho phiên."
- Không được có phiên `active` khác → "Đang có một phiên chưa kết thúc."
- Phải tồn tại nguồn hệ thống SPF.
- Lưu `starting_balances = {sourceId: balance hiện tại}` (ảnh chụp), `status = active`, `start_time = now (yyyy-MM-dd HH:mm)`.

**Tiền công trong phiên** (`addSessionEarning`):

- Chỉ thêm khi phiên đang `active` và đúng `sessionId`.
- `kind = trip` (cuốc lẻ) hoặc `total` (tổng nhận). Với `total`, nếu đã có bản ghi `total` thì **cập nhật**, không tạo mới.
- Chỉ lưu vào `session_earnings`, **chưa** cộng vào số dư nguồn nào.

**Chốt phiên** (`completeWorkSession`):

1. Phiên phải đang `active`.
2. `earnings = tổng session_earnings`.
3. Với mỗi nguồn trong `starting_balances`:
   - `current` = số dư app hiện tại.
   - `actual` = số người dùng nhập (nếu không nhập thì lấy `current`).
   - `delta = actual − current`.
   - Ghi `calculated_flow[source] = current` (số dư app lúc chốt).
   - Ghi `discrepancy[source] = delta`.
   - Nếu `|delta| > 0.001` → **ghi đè** `balance = actual`.
   - `totalDelta += delta`.
4. `sessionIncome = totalDelta + earnings`.
5. Nếu `sessionIncome > 0.001`:
   - Cộng `sessionIncome` vào nguồn hệ thống SPF (force = true).
   - Tạo `entries`: kind `income`, tên `"Thu nhập phiên"`, tag `tag_inc_other`, `session_id = phiên`, `income_type = driver_session`, `business_day = ngày bắt đầu phiên`.
6. Nếu phiên có chạy Hub (`hasHub = true`): bắt buộc tiền ca ước tính `> 0`, lưu `hub_status = pending`, `hub_estimated_amount`.
7. Lưu `end_time`, `status = completed`, các map JSON, `session_income_id`.

Công thức cốt lõi: **Thu nhập phiên = Σ(số dư thực tế − số dư app của các nguồn theo dõi) + Σ tiền công trong phiên.**

**Xác nhận tiền ca Hub** (`confirmHubIncome`):

- Chỉ khi `hub_status = pending`, `amount > 0`.
- Cộng `amount` vào nguồn SPF (force).
- Tạo `entries` kind `income`, tên `"Tiền ca Hub"`, tag `tag_inc_other`, `income_type = driver_hub`, cùng `session_id`.
- Đặt `hub_status = confirmed`, `hub_income_id`, `hub_confirmed_at`.

**Sửa tiền ca Hub** (`updateConfirmedHubIncome`): chỉ khi `confirmed`; `diff = newAmount − oldAmount`; nếu `|diff| > 0.001` thì cộng `diff` vào nguồn của giao dịch, sửa `entries.amount`, sửa `hub_estimated_amount`, ghi `audit_events` ("Sửa tiền ca Hub: cũ → mới").

**Hủy tiền ca Hub** (`cancelHubIncome`): nếu `confirmed` và có `hub_income_id` → trừ lại đúng số tiền (force), **xóa hẳn** giao dịch, ghi audit. Đặt lại `hub_status = none`, xóa `hub_estimated_amount`, `hub_income_id`, `hub_confirmed_at`.

**Sửa số dư cuối ca của phiên đã chốt** (`updateCompletedSessionEndingBalances`):

1. Với mỗi nguồn trong `calculated_flow`:
   - `oldActual = ending_balances_manual[key]` (nếu thiếu thì `calculated_flow[key]`).
   - `newActual = map[key]` (nếu thiếu thì `oldActual`).
   - `applyBalanceDeltaTx(key, newActual − oldActual, force = true)` → điều chỉnh số dư **hiện tại** theo chênh lệch.
   - `discrepancy[key] = newActual − calculated_flow[key]`.
   - `totalDelta += discrepancy[key]`.
2. `newSessionIncome = totalDelta + earnings`.
3. `diff = newSessionIncome − số tiền giao dịch "Thu nhập phiên" cũ` (nếu có).
4. Nếu `|diff| > 0.001`:
   - Có giao dịch cũ và `newSessionIncome <= 0.001` → trừ lại toàn bộ vào SPF (force) và **xóa** giao dịch, `session_income_id = NULL`.
   - Chưa có giao dịch và `newSessionIncome > 0.001` → cộng vào SPF (force), tạo giao dịch mới.
   - Cả hai đều > 0 → cộng `diff` vào SPF (force), sửa `entries.amount = newSessionIncome`.
5. Ghi lại `ending_balances_manual`, `discrepancy`, `session_income_id`; ghi audit `"Sửa số dư cuối ca · Thu nhập phiên: cũ → mới"`.

**Xóa phiên đang chạy** (`deleteActiveSession`): chỉ cho xóa phiên `active`; `DELETE work_sessions WHERE id`. Do khóa ngoại: `session_earnings` bị xóa theo (CASCADE), `entries.session_id` bị đặt NULL. Chuỗi UI: "Phiên đang chạy và các cuốc chưa chốt sẽ bị xóa. Thu, chi và chuyển tiền riêng vẫn được giữ." Phiên đã kết thúc **không** xóa được.

### 3.10. Nguồn tiền

- Tạo: tên khác rỗng, không trùng `SPF` (không phân biệt hoa thường), số dư đầu kỳ; nếu không cho phép âm thì số dư đầu phải `>= 0`.
- Sửa (`updateSource`): không sửa được nguồn hệ thống; tắt `allow_negative` bị chặn nếu số dư hiện tại `< -0.001`.
- Ẩn (`hideSource`): chỉ khi `|balance| <= 0.001`; không ẩn nguồn hệ thống; không ẩn nguồn đang nằm trong `starting_balances` của phiên `active`; ẩn = đặt `is_deleted = 1`, **giữ nguyên** dữ liệu lịch sử.
- Không có thao tác xóa cứng nguồn tiền.

### 3.11. Nhãn (Tag)

- Tạo: tên khác rỗng; trùng `(name, flow)` → "Tag \"X\" đã tồn tại."
- Xóa: không xóa tag `is_default = 1`; gán lại mọi `entries.tag_id` đang trỏ tới tag đó sang `tag_exp_other` (nếu flow expense) hoặc `tag_inc_other` (nếu flow income), rồi xóa tag, trong cùng transaction.

### 3.12. Bảo mật

- PIN gồm đúng **6 chữ số** (xem lỗi ở Phần 5).
- Lưu `pin_hash = SHA-256("dongtien_salt_v2:" + pin)` dạng hex.
- `verifyPin`: nếu chưa có `pin_hash` thì trả `true` (không khóa); ngược lại so sánh hash.
- Tắt PIN: xóa `pin_hash` và tắt `biometric_enabled`.
- Tự khóa: khi app quay lại foreground mà đã ở nền ≥ **300.000 ms (5 phút)**, có PIN và bật `auto_lock_5m` → khóa. `MainActivity.onStart` giữ mốc `onStop`.
- Sinh trắc học: chỉ là cờ bật/tắt, dùng `USE_BIOMETRIC` + `USE_FINGERPRINT`.

### 3.13. Sao lưu / Khôi phục

Xuất (`exportJson`):

```json
{
  "format": "dongtien-lite-backup",
  "version": 2,
  "exported_at": "<ISO local date-time>",
  "tables": {
    "money_sources": [...], "balance_adjustments": [...], "tags": [...],
    "work_sessions": [...], "session_earnings": [...], "entries": [...],
    "audit_events": [...], "debts": [...], "debt_movements": [...],
    "app_settings": [...]
  }
}
```

Kiểu dữ liệu khi xuất: `NULL` → JSON null; cột INTEGER → number; cột REAL → number; còn lại → string. Xuất **toàn bộ** bảng, kể cả bản ghi đã ẩn/xóa tạm.

Nhập (`importJson`):

- Nếu có `tables.entries` → coi là **v2**: xóa sạch 10 bảng, chèn lại đúng các bảng có trong file, chạy `seedDefaults`.
- Nếu có `tables.transactions` và `tables.incomes` → coi là **v1** (tương thích "backup từ bản v1.3.1 cũ"): xóa sạch bảng, map `transactions` → `entries` (expense), `incomes` → `entries` (income), ghép tag qua mảng `entry_tags` theo khóa `entry_type:entry_id`, rồi `seedDefaults`.
- Mọi lỗi đều bị bắt và báo chung "File đã chọn không phải JSON hợp lệ."

---

## Phần 4 — Danh sách màn hình & Luồng thao tác chính

### 4.1. Điều hướng gốc

5 tab dưới cùng (`o2.t`):

| Tab | Nhãn |
|---|---|
| HOME | Tổng quan |
| CALENDAR | Lịch |
| SESSIONS | Phiên SPF |
| SOURCES | Nguồn & Nợ |
| SETTINGS | Cài đặt |

### 4.2. Tổng quan

- Thẻ tổng số dư các nguồn (cộng dồn từng nguồn chưa ẩn).
- Ba chỉ số: Thu hôm nay, Chi hôm nay, Dòng tiền ròng.
- Nút hành động nhanh: **Chi / Thu / Chuyển**.
- Danh sách "Hoạt động gần đây" (15 giao dịch).
- Thẻ phiên SPF đang chạy (nếu có) + thẻ tiền ca Hub chờ nhận (nếu `hub_status = pending`).

Luồng thêm giao dịch:

1. Chọn Chi / Thu / Chuyển.
2. Nhập nội dung, số tiền, chọn nguồn (và nguồn nhận nếu chuyển), chọn tag (chi/thu), ngày giao dịch, ghi chú, đính ảnh hóa đơn (chỉ chi).
3. Lưu → ghi `entries` + cập nhật số dư.
4. Từ danh sách, chạm giao dịch → Sửa / Xóa tạm.

### 4.3. Lịch

- Lưới tháng, mỗi ngày hiển thị tổng thu/chi trong ngày.
- Chuyển tháng trước / tháng sau; chọn một ngày để xem danh sách giao dịch của ngày đó ("Ngày này chưa có dòng tiền." nếu trống).

### 4.4. Phiên SPF

- Trạng thái trống: "Chưa có phiên làm việc" + nút "Bắt đầu phiên SPF".
- Bắt đầu: chọn các nguồn tham gia → tạo phiên `active`.
- Phiên đang chạy: giờ bắt đầu, danh sách nguồn theo dõi, số dư đầu ca, danh sách tiền công (cuốc lẻ / tổng nhận).
- Hành động: **Thêm cuốc**, **Tiền công**, **Kết ca & Đối soát** (nhập số dư thực tế cho từng nguồn, tùy chọn chạy ca Hub + tiền ca ước tính), **Xóa phiên**.
- Sau chốt: thẻ phiên hiện "Đã chốt", "Hub: Chờ nhận" hoặc "Hub: Đã nhận"; chênh lệch; nút Sửa số dư cuối ca.
- Hub: Xác nhận đã nhận tiền ca, Sửa tiền ca, Hủy Hub.
- "Lịch sử phiên": 40 phiên đã hoàn thành, mới nhất trước.

### 4.5. Nguồn & Nợ

- Danh sách nguồn tiền: tên, loại, số dư, cho phép âm hay không.
- Tạo nguồn, sửa nguồn, ẩn nguồn, **Đối soát số dư** (nhập số dư thực tế + ghi chú; xem "Lịch sử điều chỉnh" 50 bản ghi gần nhất).
- Sổ nợ: hai nhóm "Đang cho nợ" / "Đang nợ"; tạo khoản nợ ("Ghi khoản nợ mới" + chọn "Ghi nhận đã trả"/"đã nhận lại tiền"); xem "Lịch sử khoản nợ"; trạng thái "Đã tất toán".

### 4.6. Cài đặt

- Bảo vệ cục bộ: tạo / đổi / tắt PIN 6 số, bật sinh trắc học, tự khóa sau 5 phút.
- Dữ liệu & sao lưu: xuất file backup JSON, nhập (ghi đè toàn bộ) từ file backup v2 hoặc v1.3.1.
- Quản lý tag: danh sách tag theo flow, tạo tag (tên + màu), xóa tag không mặc định.
- Thùng rác: danh sách giao dịch đã xóa tạm, Khôi phục / Xóa hẳn.
- Phiên bản: "Dòng Tiền Lite · Phiên bản 2.0.0 (Native Android)".

### 4.7. Khóa ứng dụng

- Khi mở app (nếu có PIN) → màn hình "Mở khóa Dòng Tiền", nhập PIN 6 số hoặc vân tay/khuôn mặt.
- Sai PIN: đếm lùi và khóa tạm 30 giây ("Đã khóa PIN trong 30 giây.", "PIN chưa đúng · còn …").

---

## Phần 5 — Chẩn đoán nguyên nhân lỗi dây chuyền ở bản cũ

Đây là các điểm bất hợp lý **đọc được trực tiếp trong code**, không phải suy đoán.

### 5.1. Số dư bị lưu trùng ở nhiều nơi, không có nguồn đúng duy nhất

- `money_sources.balance` là số dư thật, nhưng lịch sử `entries` **cũng** ngụ ý một số dư khác. Không có hàm nào tính lại số dư từ `entries`, cũng không có job đối chiếu. Chỉ cần một đường ghi quên gọi `applyBalanceDeltaTx` là lệch vĩnh viễn.
- Nhiều đường ghi **đặt số dư tuyệt đối** thay vì cộng delta: `completeWorkSession` (`balance = actual`), `reconcileBalance` (`balance = actual`), `updateCompletedSessionEndingBalances` (delta gián tiếp). Trộn "đặt tuyệt đối" với "cộng delta" là nguồn gốc kinh điển của lỗi "sửa chỗ này hỏng chỗ kia".
- Cùng một khái niệm "số dư" tồn tại ở 4 nơi: `money_sources.balance`, `work_sessions.starting_balances`, `work_sessions.ending_balances_manual`, `work_sessions.calculated_flow`. Không nơi nào là chuẩn.

### 5.2. Tính tiền bằng `double`/`REAL`, không dùng số nguyên đồng

- Toàn bộ tiền là `double` (`amount REAL`, `balance REAL`), cộng/trừ bằng dấu phẩy động.
- Dung sai `0.001` rải rác ở 6 chỗ; có chỗ so `> 0.001`, có chỗ `>= -0.001`, có chỗ `<= 0.001`.
- Hiển thị làm tròn bằng `Math.round` (`Y1.a.O`) — nghĩa là **số lưu và số hiển thị có thể khác nhau**. Ví dụ số dư `-0.0004` hiển thị `0 ₫` nhưng vẫn bị coi là âm/khác 0 ở một số chỗ (ngưỡng `0.001`).
- Không có `BigDecimal`, không có đơn vị nhỏ nhất (đồng). Đây là gốc của lệch 1 đồng khi cộng nhiều giao dịch.

### 5.3. Trộn logic tính toán vào giao diện

- `p2/C0528z` (ViewModel loader) tự lọc `entries` và **cộng tay** thu/chi hôm nay; `p2/C0517t0` tự cộng số dư các nguồn; `p2/C0518u` tự chọn nhãn tổng.
- Song song đó, SQL trong repository cũng tính tổng (`listDaySummariesForMonth`, `getTagStats`).
- Hệ quả: **cùng một chỉ số có hai cách tính**. Home cộng trong Kotlin; lịch cộng trong SQL. Chỉ cần một bên đổi bộ lọc (ví dụ quên `deleted_at IS NULL`) là hai màn hình lệch nhau.

### 5.4. Chỉnh sửa quá khứ không bị ràng buộc

- `updateEntry` cho sửa `business_day`, `amount`, `source_id` của giao dịch bất kỳ ngày nào, không cảnh báo, không ghi audit.
- Nếu giao dịch nằm trong phiên đã chốt nhưng **không** có `session_id` (ví dụ thu/chi riêng phát sinh trong ca), sửa nó sẽ đổi số dư hôm nay nhưng **không** đổi `discrepancy` của phiên đã chốt → báo cáo phiên và số dư thực tế mâu thuẫn.
- Không có ràng buộc "không được sửa giao dịch trước ngày X" hay "phải đối soát lại phiên".

### 5.5. Ý nghĩa trạng thái phiên bị mâu thuẫn

- `calculated_flow` thực chất lưu **số dư app lúc chốt**, không phải "dòng tiền". Tên trường sai nghĩa.
- "Thu nhập phiên" = chênh lệch đối soát + tiền công. Nếu người dùng đã ghi một khoản thu vào đúng nguồn đang theo dõi, khoản đó vừa làm tăng số dư (→ giảm chênh lệch) vừa có thể bị cộng lại lần nữa qua tiền công. Không có kiểm tra chống đếm trùng.
- `hub_status` và `entries` là hai nguồn sự thật: trạng thái `confirmed` chỉ đúng nếu giao dịch `hub_income_id` còn tồn tại. Xóa/khôi phục giao dịch đó bằng đường khác (nếu sau này mở quyền) sẽ làm trạng thái treo.
- Hủy Hub **xóa cứng** giao dịch, trong khi xóa giao dịch thường chỉ chuyển vào thùng rác. Hai chính sách xóa khác nhau cho cùng một loại dữ liệu tiền.

### 5.6. Xóa phiên đang chạy để lại dữ liệu mồ côi về tiền

- `DELETE work_sessions` khiến `entries.session_id` thành NULL, nhưng **không** đảo khoản "Thu nhập phiên"/"Tiền ca Hub" (vì phiên `active` chưa tạo các khoản này — đúng), và **không** đảo tiền công (bị CASCADE xóa).
- Tuy nhiên giao dịch thu/chi riêng phát sinh trong ca vẫn còn và mất liên kết phiên → mất khả năng truy vết.
- Không có transaction bọc ngoài cho `deleteActiveSession` (chỉ một câu DELETE, nhưng CASCADE + SET NULL chạy ngầm).

### 5.7. Nhập backup cũ bị lỗi logic rõ ràng

- Trong `importLegacyV1`, vòng lặp chép các bảng `balance_adjustments`, `work_sessions`, `session_earnings`, `debts`, `debt_movements` chỉ chép cột khi tên cột **bằng `"movement_count"`**:
  ```java
  if (j.a(next, "movement_count")) { ... contentValues.put(...) }
  ```
  Nghĩa là các bản ghi này được chèn **rỗng** (chỉ có giá trị mặc định). Nhập backup v1 sẽ mất nợ, phiên, điều chỉnh số dư.
- `importJson` bắt `Exception` chung và luôn báo "File đã chọn không phải JSON hợp lệ.", che mất lỗi thật (ví dụ thiếu bảng).
- `importV2` xóa **toàn bộ** bảng rồi mới chèn; nếu file thiếu một bảng, bảng đó thành rỗng nhưng vẫn chạy `seedDefaults`. Không có kiểm tra tính toàn vẹn tham chiếu trước khi bật lại foreign key.

### 5.8. Kiểm tra PIN không có tác dụng

- `setPin` chỉ kiểm tra `str.length() == 6`; vòng lặp kiểm tra `Character.isDigit` **không làm gì** (thân `if` rỗng). Vì vậy PIN `"abcdef"` được chấp nhận.
- Không có giới hạn số lần thử ở tầng dữ liệu; đếm lùi 30 giây nằm ở UI nên mở lại app là mất hiệu lực. `[Cần xác nhận]` — có thể có thêm logic ở một lớp UI khác, nhưng trong `CashFlowRepository` không có.
- Salt là **hằng số cố định** (`dongtien_salt_v2:`), không phải salt ngẫu nhiên theo người dùng. `[Cần xác nhận]` về mức độ chấp nhận bảo mật.

### 5.9. Tag: hai cơ chế xóa chồng nhau

- Khóa ngoại khai báo `ON DELETE SET NULL`, nhưng `deleteTag` lại **tự** gán lại `tag_id` sang tag "Khác" trước khi xóa. Hai cơ chế cùng tồn tại.
- Việc gán lại **không lọc theo `kind`**: một tag expense bị xóa sẽ gán `tag_exp_other` cho mọi entry có tag đó (đúng), nhưng nếu dữ liệu từng bị trộn flow thì entry income có thể bị gán tag expense.
- `getTagStats` gộp `COALESCE(t.id, fallback)`; entry có `tag_id = NULL` được tính vào "Khác", nhưng `listEntriesByTag` với tag "Khác" lại lấy `tag_id = ? OR tag_id IS NULL` — nghĩa là danh sách giao dịch và con số thống kê có thể không khớp nếu tag "Khác" bị xóa/đổi.

### 5.10. Thiếu lớp nghiệp vụ độc lập, thiếu test

- Toàn bộ công thức nằm trong một class 1.925 dòng phụ thuộc trực tiếp `SQLiteDatabase` và `android.database.Cursor`. Không thể unit test công thức mà không có Android/DB.
- Không có file test nào trong APK (đúng như kỳ vọng với bản release), nhưng quan trọng hơn: **kiến trúc không cho phép test công thức tách rời**. Đây là lý do "sửa lỗi này sinh lỗi khác" — không có lưới an toàn.
- UI gọi thẳng repository, không qua use-case/domain. ViewModel giữ 25 trường trạng thái trong một `UiState` (`G1`), nên mọi thay đổi dữ liệu đều phải nạp lại **toàn bộ** state.

### 5.11. Lỗi nhỏ khác đọc được trong code

- `deleteActiveSession` xóa phiên nhưng không kiểm tra còn giao dịch thu/chi gắn `session_id` hay không; UI hứa "giữ lại" nhưng liên kết bị mất.
- `addSessionEarning` gọi `getActiveSession()` (đọc DB) bên trong khi đã có `writableDatabase`; không cùng transaction với lệnh insert.
- `startWorkSession` kiểm tra `getActiveSession()` bên ngoài transaction → hai lần bấm nhanh có thể tạo hai phiên active `[Cần xác nhận]` (phụ thuộc tính tuần tự của UI).
- `createDebt` có khối `catch` gán `th` nhưng không `endTransaction()`/`throw` ở một nhánh (code decompile cho thấy nhánh lỗi chỉ gán biến và thoát khỏi hàm) → có thể để transaction treo. Cần xác nhận lại trên mã gốc nếu muốn chắc chắn 100%.
- `updateEntry` đảo bút toán cũ với `force = true` (bỏ qua kiểm tra âm) trước khi áp bút toán mới; nếu bút toán mới thất bại, transaction rollback nên an toàn, nhưng thứ tự này khiến thông báo lỗi khó hiểu.
- `completeWorkSession` đọc `listSessionEarnings` (DB khác connection) trong khi transaction đang mở.

---

## Phần 6 — Danh sách mục chưa rõ `[Cần người dùng xác nhận]`

1. **"SPF" là gì?** Code chỉ cho biết: một nguồn hệ thống tên `SPF`, dùng để nhận "Thu nhập phiên" và "Tiền ca Hub"; phiên SPF theo dõi ca làm tài xế, có cuốc lẻ và tổng nhận. Không có chú thích nghĩa của từ viết tắt. `[Cần người dùng xác nhận]`
2. **"Hub" là gì?** Có `hub_status`, `hub_estimated_amount`, `income_type = driver_hub`. Không rõ đây là ví điện tử của hãng xe, tiền ca, hay khoản chờ đối tác trả. `[Cần người dùng xác nhận]`
3. **Vì sao thu nhập phiên được cộng vào nguồn hệ thống SPF thay vì nguồn tiền mặt?** Có phải "SPF" là ví trung gian để sau đó chuyển ra? `[Cần xác nhận]`
4. **Công thức "Thu nhập phiên"** hiện là `Σ(số dư thực tế − số dư app) + Σ tiền công`. Đây có phải công thức đúng mà người dùng muốn giữ, hay chỉ là cách bản cũ đang làm? `[Cần xác nhận]`
5. **Tiền công (`session_earnings`) không bao giờ được trừ khỏi nguồn nào**, chỉ được cộng vào thu nhập phiên khi chốt. Có đúng ý định không? `[Cần xác nhận]`
6. **Đối soát số dư (`balance_adjustments`) không tạo giao dịch thu/chi.** Chênh lệch chỉ nằm ở lịch sử đối soát, nên "Thu hôm nay" không phản ánh khoản đối soát. Có đúng không? `[Cần xác nhận]`
7. **Preset "Tháng này" chỉ tính từ ngày 1 đến hôm nay**, không tính hết tháng. Có phải chủ ý? `[Cần xác nhận]`
8. **Không có Quỹ/Ngân sách và không có giao dịch định kỳ** trong bản v2. Người dùng có muốn thêm vào bản mới không (đây là câu hỏi phạm vi, không phải điều đọc được từ APK)? `[Cần xác nhận]`
9. **`business_day` tách khỏi `created_at`**: người dùng được chọn ngày ghi sổ khác ngày tạo. Có giới hạn khoảng ngày được phép chọn không? Code không giới hạn. `[Cần xác nhận]`
10. **Đơn vị tiền tệ và làm tròn**: lưu `double`, hiển thị `Math.round`. Bản mới có nên lưu số nguyên đồng và bỏ phần thập phân? `[Cần xác nhận]`
11. **Ảnh hóa đơn**: chỉ `expense` có `photo_path`; khi sửa sang loại khác thì ảnh bị bỏ. Có cần giữ ảnh cho thu/chuyển khoản không? `[Cần xác nhận]`
12. **Nguồn tiền bị ẩn (`is_deleted = 1`) vẫn được tính trong lịch sử nhưng không tính vào tổng số dư.** Có đúng không? `[Cần xác nhận]`
13. **Xóa phiên đang chạy không đảo tiền công** (vì bị CASCADE xóa) và không đảo thu/chi riêng. Có cần chặn xóa khi còn tiền công hoặc giao dịch trong ca? `[Cần xác nhận]`
14. **Hủy Hub xóa cứng giao dịch**, trong khi xóa thường chỉ vào thùng rác. Có muốn giữ nhất quán (chuyển vào thùng rác) không? `[Cần xác nhận]`
15. **Mức độ bảo mật PIN**: salt cố định, không kiểm tra ký tự số thực sự, đếm lùi 30 giây chỉ ở UI. Bản mới cần chính sách nào (PBKDF2/Argon2, giới hạn thử, khóa thật)? `[Cần xác nhận]`
16. **Định dạng backup**: có phải giữ tương thích đọc file backup v1.3.1 không (dù code v1 đang lỗi), hay chỉ cần định dạng mới? `[Cần xác nhận]`
17. **`status` của nợ** chỉ có `active`/`settled`; không có hủy/xóa khoản nợ trong code. Có cần thêm không? `[Cần xác nhận]`
18. **`audit_events` chỉ ghi 2 loại thao tác** (sửa số dư cuối ca, sửa/hủy Hub). Có cần audit cho sửa/xóa giao dịch, đối soát, nợ không? `[Cần xác nhận]`
19. **Nhánh lỗi trong `createDebt`** (transaction không được đóng ở một đường) cần xác nhận lại trên hành vi thực tế; decompile có thể làm sai cấu trúc try/catch. `[Cần xác nhận]`
20. **Thứ tự và nội dung chính xác của màn hình**: tên màn hình và luồng đọc được từ chuỗi, nhưng bố cục chi tiết (vị trí nút, dialog, thứ tự trường) không tái tạo được từ Compose đã biên dịch. Cần người dùng xác nhận nếu muốn giống bản cũ. `[Cần xác nhận]`

---

## Phụ lục — Bảng tổng hợp hằng số & quy ước

| Hạng mục | Giá trị | Nguồn |
|---|---|---|
| Tên DB | `dongtien_lite.db` | `DatabaseHelper` |
| Phiên bản DB | `1` | `DatabaseHelper` |
| Ngưỡng "bằng 0" | `0.001` | `CashFlowRepository` (6 chỗ) |
| Tự khóa | `300000` ms | `MainActivity.onStart` |
| PIN | 6 ký tự; SHA-256 salt `dongtien_salt_v2:` | `setPin`, `hashPin` |
| Định dạng ngày | `yyyy-MM-dd` | `business_day` |
| Định dạng thời gian phiên | `yyyy-MM-dd HH:mm` | `sessionTimeFmt` |
| Định dạng `created_at` | `ISO_LOCAL_DATE_TIME` | `isoFmt` |
| Số giao dịch gần đây | 15 | `listRecentEntries` mặc định |
| Số phiên lịch sử | 40 | `listCompletedSessions(40)` |
| Số lần đối soát hiển thị | 50 | `listBalanceAdjustments` |
| Số preset thống kê | `7d`, `14d`, `month`, `custom` | `p2/C0514s` |
| Hậu tố tiền tệ | ` ₫` | `AbstractC0491g0.a` |
| Định dạng số | nhóm bằng `.`, làm tròn `Math.round` | `AbstractC0491g0` |
| Seed: nguồn | `src_spf_system` (SPF), `src_cash_default` (Tiền mặt) | `seedDefaults` |
| Seed: tag | 7 tag (2 mặc định mỗi flow) | `seedDefaults` |
