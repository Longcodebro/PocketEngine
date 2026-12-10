# PLAN — PocketEngine

Kế hoạch thực thi 1-1 theo `docs/SPEC.md`. Mỗi lượt chỉ làm **1 bước nhỏ** (tối đa 1–3 file).
Đánh dấu `[x]` khi bước đó xong và đã chạy đúng lệnh kiểm chứng.

Quy ước:

- Package gốc: `com.pocketengine`. Module `:core` (JVM thuần) và `:app` (Android).
- `TC:` là danh sách test case trong `docs/SPEC.md` phải pass ở bước đó.
- `Verify:` là lệnh bắt buộc chạy trước khi đánh dấu `[x]`.
- Không bước nào được sửa công thức nghiệp vụ; nếu thấy sai thì dừng và hỏi.

---

## Phase 0 — Dựng khung Gradle & tầng SQLite nền (13 bước)

Exit Phase 0: `./gradlew :core:test :app:assembleDebug` xanh 100%; schema v1 tạo được 15 bảng; transaction `BEGIN IMMEDIATE` và audit helper chạy được trên SQLite in-memory.

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 0.1 | [ ] `settings.gradle.kts` khai báo `:core`, `:app`; `build.gradle.kts` gốc khai báo plugin bằng alias | `settings.gradle.kts`, `build.gradle.kts` | — | `./gradlew projects` |
| 0.2 | [ ] `libs.versions.toml`: Kotlin, AGP, Compose BOM, Material3, Navigation, coroutines, serialization, JUnit5, sqlite-jdbc, Robolectric, Compose UI Test | `gradle/libs.versions.toml` | — | `./gradlew help` |
| 0.3 | [ ] Gradle wrapper 8.x + `gradle.properties` (JVM args, AndroidX) | `gradle/wrapper/*`, `gradlew`, `gradle.properties` | — | `./gradlew --version` |
| 0.4 | [ ] `:core` build script: plugin `kotlin("jvm")` + `serialization`, toolchain 17, JUnit 5 | `core/build.gradle.kts` | — | `./gradlew :core:compileKotlin` |
| 0.5 | [ ] `:app` build script + `AndroidManifest.xml` + `MainActivity` Compose rỗng | `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/pocketengine/app/MainActivity.kt` | — | `./gradlew :app:assembleDebug` |
| 0.6 | [ ] Interface `SqlDatabase`: `transaction`, `query`, `execute`, `queryOne`; kiểu `DbRow`, `DbValue` | `core/src/main/kotlin/com/pocketengine/core/db/SqlDatabase.kt` | — | `./gradlew :core:compileKotlin` |
| 0.7 | [ ] `JvmSqliteDatabase` (sqlite-jdbc, `:memory:`, `PRAGMA foreign_keys = ON`) | `core/src/main/kotlin/com/pocketengine/core/db/JvmSqliteDatabase.kt` | — | `./gradlew :core:compileKotlin` |
| 0.8 | [ ] Schema v1: `money_sources`, `funds`, `fund_operations`, `entries`, `ledger_postings`, `balance_adjustments`, `tags`, `counterparties`, `debts`, `debt_movements` | `core/src/main/kotlin/com/pocketengine/core/db/SchemaV1.kt` | — | `./gradlew :core:test` |
| 0.9 | [ ] Schema v1 (tiếp): `work_sessions`, `session_sources`, `session_orders`, `audit_events`, `app_settings` + unique index phiên active + unique `reverses_posting_id` | `core/src/main/kotlin/com/pocketengine/core/db/SchemaV1.kt`, `core/src/test/kotlin/com/pocketengine/core/db/SchemaV1Test.kt` | — | `./gradlew :core:test` |
| 0.10 | [ ] `MigrationRunner`: tạo schema v1, `PRAGMA user_version`, chạy idempotent | `core/src/main/kotlin/com/pocketengine/core/db/MigrationRunner.kt`, `core/src/test/kotlin/com/pocketengine/core/db/MigrationRunnerTest.kt` | — | `./gradlew :core:test` |
| 0.11 | [ ] Transaction helper `BEGIN IMMEDIATE` + rollback khi lỗi; audit helper ghi `audit_events` (SPEC G03, G10) | `core/src/main/kotlin/com/pocketengine/core/db/Transactions.kt`, `core/src/main/kotlin/com/pocketengine/core/audit/AuditLog.kt`, `core/src/test/kotlin/com/pocketengine/core/db/TransactionTest.kt` | — | `./gradlew :core:test` |
| 0.12 | [ ] Seed: nguồn `SPF` + `Tiền mặt`, 8 tag, `app_settings` mặc định (SPEC 2.15); chạy 1 lần | `core/src/main/kotlin/com/pocketengine/core/db/Seed.kt`, `core/src/test/kotlin/com/pocketengine/core/db/SeedTest.kt` | — | `./gradlew :core:test` |
| 0.13 | [ ] `AndroidSqlDatabase` (`SQLiteOpenHelper`, `WAL`, `foreign_keys = ON`) + `AppContainer` rỗng | `app/src/main/java/com/pocketengine/app/data/AndroidSqlDatabase.kt`, `app/src/main/java/com/pocketengine/app/AppContainer.kt` | — | `./gradlew :core:test :app:assembleDebug` |

---

## Phase 1 — Lõi nghiệp vụ `:core` theo thứ tự phụ thuộc (34 bước)

Quy tắc: chỉ sang module kế tiếp khi 100% `TC-Fxx-*` của module hiện tại pass trên SQLite in-memory.
Mỗi bước con vẫn phải chạy regression của module đã xong.

### F01 — Nguồn tiền vật lý (3 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.1.1 | [ ] `MoneySource` entity + repository đọc/ghi `money_sources` | `core/.../f01/MoneySource.kt`, `core/.../f01/MoneySourceRepository.kt` | — | `./gradlew :core:test` |
| 1.1.2 | [ ] `SourceService`: `createSource`, `updateSource`, `archiveSource`, `restoreSource`, kiểm tra tên/âm/hệ thống | `core/.../f01/SourceService.kt` | `TC-F01-02`, `TC-F01-03`, `TC-F01-04`, `TC-F01-05`, `TC-F01-06`, `TC-F01-07`, `TC-F01-08` | `./gradlew :core:test --tests "*F01*"` |
| 1.1.3 | [ ] `BalanceQuery`: `physical`, `locked_fund`, `personal_spendable`, `total_personal_cash` (SPEC G02, G16) | `core/.../f01/BalanceQuery.kt` | `TC-F01-01`, `TC-F01-02`, `TC-F01-03`, `TC-F01-04`, `TC-F01-05`, `TC-F01-06`, `TC-F01-07`, `TC-F01-08` | `./gradlew :core:test --tests "*F01*"` |

### F02 — Quỹ tiền tách biệt (4 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.2.1 | [ ] `Fund`, `FundOperation` entity + repository + `fund_balance` | `core/.../f02/Fund.kt`, `core/.../f02/FundRepository.kt` | — | `./gradlew :core:test` |
| 1.2.2 | [ ] `createFund`, `fundIn`, `fundOut` + posting `reason='fund'` | `core/.../f02/FundService.kt` | `TC-F02-01`, `TC-F02-02`, `TC-F02-03` | `./gradlew :core:test --tests "*F02*"` |
| 1.2.3 | [ ] `earmark`, `release`, `moveFundStorage`, `archiveFund` (không sinh posting khi không di chuyển tiền) | `core/.../f02/FundService.kt` | `TC-F02-04`, `TC-F02-05`, `TC-F02-06`, `TC-F02-07`, `TC-F02-08`, `TC-F02-09`, `TC-F02-10` | `./gradlew :core:test --tests "*F02*"` |
| 1.2.4 | [ ] `reverseFundOperation` + kiểm tra quỹ âm + test hồi quy F01 | `core/.../f02/FundReversal.kt` | `TC-F02-08`, `TC-F02-09` | `./gradlew :core:test` |

### F03 — Giao dịch & engine báo cáo (4 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.3.1 | [ ] `Entry` entity + `addEntry` (expense/income/transfer) sinh posting đúng dấu, kiểm tra nguồn | `core/.../f03/Entry.kt`, `core/.../f03/EntryService.kt` | `TC-F03-01`, `TC-F03-02`, `TC-F03-03`, `TC-F03-04`, `TC-F03-05`, `TC-F03-06`, `TC-F03-07` | `./gradlew :core:test --tests "*F03*"` |
| 1.3.2 | [ ] `updateEntry`, `moveEntryToTrash`, `restoreEntry` (bút toán đảo, không sửa posting gốc) | `core/.../f03/EntryReversal.kt` | `TC-F03-08`, `TC-F03-09`, `TC-F03-10` | `./gradlew :core:test --tests "*F03*"` |
| 1.3.3 | [ ] Entry trong phiên `during_session_id` + chặn sửa sau khi phiên chốt | `core/.../f03/EntryService.kt` | `TC-F03-11` | `./gradlew :core:test --tests "*F03*"` |
| 1.3.4 | [ ] `ReportEngine.reportTotals`, `sumByDay`, `todayTotals` (SPEC G08, G20) | `core/.../f03/ReportEngine.kt` | `TC-F03-01`, `TC-F03-02`, `TC-F03-03` | `./gradlew :core:test` |

### F04 — Tag & phân loại (3 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.4.1 | [ ] `Tag` entity + `createTag`, `updateTag`, `archiveTag` (gán fallback, không tag mồ côi) | `core/.../f04/TagService.kt` | `TC-F04-01`, `TC-F04-02`, `TC-F04-03`, `TC-F04-04`, `TC-F04-08` | `./gradlew :core:test --tests "*F04*"` |
| 1.4.2 | [ ] Bộ lọc thời gian chuẩn `today/7d/14d/month/lastMonth/custom` | `core/.../f04/DateRangePresets.kt` | `TC-F04-07` | `./gradlew :core:test --tests "*F04*"` |
| 1.4.3 | [ ] `tagStats` + nhóm "Khác" thống nhất với `listEntriesByTag` | `core/.../f04/TagStats.kt` | `TC-F04-05`, `TC-F04-06` | `./gradlew :core:test --tests "*F04*"` |

### F05 — Nợ / Cho vay / Bù trừ (5 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.5.1 | [ ] `Counterparty`, `Debt`, `DebtMovement` entity + repository + công thức `remaining` | `core/.../f05/Debt.kt`, `core/.../f05/DebtRepository.kt` | — | `./gradlew :core:test` |
| 1.5.2 | [ ] `createCounterparty`, `createDebt` (có/không nguồn), `splitBill`, `createNonCashPayable` | `core/.../f05/DebtService.kt` | `TC-F05-01`, `TC-F05-02`, `TC-F05-03`, `TC-F05-04` | `./gradlew :core:test --tests "*F05*"` |
| 1.5.3 | [ ] `recordDebtPayment`, `correctDebtPayment` (cờ `is_debt_principal`) | `core/.../f05/DebtPayment.kt` | `TC-F05-05`, `TC-F05-06`, `TC-F05-07`, `TC-F05-12` | `./gradlew :core:test --tests "*F05*"` |
| 1.5.4 | [ ] `offsetDebts`, `writeOffDebt`, `cancelDebt` | `core/.../f05/DebtSettlement.kt` | `TC-F05-08`, `TC-F05-09`, `TC-F05-10` | `./gradlew :core:test --tests "*F05*"` |
| 1.5.5 | [ ] `listDebts`, `listByCounterparty`, nợ ròng theo người, lọc quá hạn | `core/.../f05/DebtQuery.kt` | `TC-F05-11` | `./gradlew :core:test` |

### F06 — Phiên SPF / Ca Hub (5 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.6.1 | [ ] `WorkSession`, `SessionSource`, `SessionOrder` entity + `startSession` (SPF bắt buộc), `addSessionSource` | `core/.../f06/SessionService.kt` | `TC-F06-01`, `TC-F06-02`, `TC-F06-03` | `./gradlew :core:test --tests "*F06*"` |
| 1.6.2 | [ ] `addSessionOrder`, `deleteSessionOrder`, `addDuringSessionEntry` (không sinh tiền cho đơn) | `core/.../f06/SessionOrders.kt` | `TC-F06-04`, `TC-F06-05` | `./gradlew :core:test --tests "*F06*"` |
| 1.6.3 | [ ] `closeSession`: bảng đối chứng, posting `session_settlement = delta`, `business_day` theo `started_at` | `core/.../f06/SessionClose.kt` | `TC-F06-06`, `TC-F06-07`, `TC-F06-08`, `TC-F06-12` | `./gradlew :core:test --tests "*F06*"` |
| 1.6.4 | [ ] `confirmHub`, `cancelHub` (chặn khi có phiên active, chống cộng hai lần) | `core/.../f06/HubService.kt` | `TC-F06-09`, `TC-F06-10` | `./gradlew :core:test --tests "*F06*"` |
| 1.6.5 | [ ] `resettleSession`, `cancelActiveSession`, báo cáo `spf_net_income` / `spf_gross_income` | `core/.../f06/SessionReport.kt` | `TC-F06-11`, `TC-F06-13` | `./gradlew :core:test` |

### F07 — Đối soát (2 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.7.1 | [ ] `reconcileBalance`: posting `reconcile`, `balance_adjustments`, chặn dưới tiền quỹ và nguồn ẩn | `core/.../f07/ReconcileService.kt` | `TC-F07-01`, `TC-F07-02`, `TC-F07-03`, `TC-F07-04`, `TC-F07-06`, `TC-F07-07` | `./gradlew :core:test --tests "*F07*"` |
| 1.7.2 | [ ] Lịch sử 50 lần đối soát + xác nhận không đổi Thu/Chi | `core/.../f07/ReconcileHistory.kt` | `TC-F07-05`, `TC-F07-08` | `./gradlew :core:test` |

### F08 — Tìm kiếm & báo cáo tổng hợp (3 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.8.1 | [ ] `VietnameseNormalizer` (NFD, bỏ dấu, `đ→d`, trim) + test | `core/.../f08/VietnameseNormalizer.kt`, `core/src/test/kotlin/.../f08/NormalizerTest.kt` | `TC-F08-01` | `./gradlew :core:test --tests "*F08*"` |
| 1.8.2 | [ ] `SearchEngine`: tìm nhiều loại bản ghi, bộ lọc chip, sắp xếp, `in_trash` | `core/.../f08/SearchEngine.kt` | `TC-F08-02`, `TC-F08-03`, `TC-F08-04`, `TC-F08-05`, `TC-F08-06`, `TC-F08-07`, `TC-F08-09` | `./gradlew :core:test --tests "*F08*"` |
| 1.8.3 | [ ] Thanh tổng hợp live dùng `ReportEngine` (không đếm trùng) + báo cáo SPF | `core/.../f08/SearchSummary.kt` | `TC-F08-08`, `TC-F08-10` | `./gradlew :core:test` |

### F09 — Sao lưu & khôi phục (3 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.9.1 | [ ] `BackupExporter`: JSON version 4, 15 bảng, `counts`, `checksum` tất định | `core/.../f09/BackupExporter.kt` | — | `./gradlew :core:test` |
| 1.9.2 | [ ] `BackupRestorer`: kiểm tra định dạng/FK/bất biến, thay thế toàn bộ trong 1 transaction | `core/.../f09/BackupRestorer.kt` | `TC-F09-01`, `TC-F09-02`, `TC-F09-03`, `TC-F09-04`, `TC-F09-05`, `TC-F09-07`, `TC-F09-08` | `./gradlew :core:test --tests "*F09*"` |
| 1.9.3 | [ ] `LegacyV2Importer`: đọc một chiều `dongtien-lite-backup` | `core/.../f09/LegacyV2Importer.kt` | `TC-F09-06` | `./gradlew :core:test` |

### F10 — PIN & khóa ứng dụng (2 bước)

| # | Bước | Phạm vi file | TC | Verify |
|---|---|---|---|---|
| 1.10.1 | [ ] `PinService`: đặt/đổi/tắt PIN, PBKDF2-HMAC-SHA256, đếm sai và khóa theo bậc | `core/.../f10/PinService.kt` | `TC-F10-01`, `TC-F10-02`, `TC-F10-03`, `TC-F10-04`, `TC-F10-06`, `TC-F10-07` | `./gradlew :core:test --tests "*F10*"` |
| 1.10.2 | [ ] Tự khóa theo `last_background_at` + cờ sinh trắc học | `core/.../f10/AutoLock.kt` | `TC-F10-05` | `./gradlew :core:test` |

### Cổng đóng Phase 1

- [ ] Chạy toàn bộ: `./gradlew :core:test` pass 100% (95 test case `TC-F01`…`TC-F10`).
- [ ] Không còn `TODO()` trong `:core`; không import `android.*`.

---

## Phase 2 — Giao diện Android `:app` (13 bước)

Mỗi bước kết thúc bằng: `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug` và **Manual Smoke Checklist 2 phút** trên `pocket_demo`.

| # | Bước | Phạm vi file | Kiểm chứng thêm |
|---|---|---|---|
| 2.1 | [ ] Khung app: theme Material 3, `NavHost`, 5 tab (Trang chủ, Giao dịch, Quỹ, Phiên, Thêm) | `app/.../ui/PocketApp.kt`, `app/.../ui/theme/*` | Mở app, chuyển đủ 5 tab |
| 2.2 | [ ] Trang chủ: tổng tiền cá nhân, thu/chi hôm nay, 15 giao dịch gần nhất | `app/.../ui/home/HomeScreen.kt`, `HomeViewModel.kt` | Số khớp `:core` |
| 2.3 | [ ] Danh sách giao dịch + preset thời gian + lọc tag/nguồn | `app/.../ui/entries/EntryListScreen.kt`, `EntryListViewModel.kt` | Đổi preset thấy số đổi đúng |
| 2.4 | [ ] Form thêm/sửa giao dịch: thu/chi/chuyển, ảnh, cờ chi phí chạy xe | `app/.../ui/entries/EntryFormScreen.kt`, `EntryFormViewModel.kt` | Lưu, sửa, xóa mềm, khôi phục |
| 2.5 | [ ] Màn hình nguồn tiền: tạo/sửa/ẩn/khôi phục + đối soát và lịch sử | `app/.../ui/sources/SourceScreen.kt`, `SourceViewModel.kt`, `ReconcileSheet.kt` | Đối soát đổi số dư, không đổi Thu/Chi |
| 2.6 | [ ] Màn hình Quỹ: danh sách, nhận/chi/trích/rút/chuyển nơi giữ, lưu trữ | `app/.../ui/funds/FundScreen.kt`, `FundViewModel.kt` | `personal_spendable` đúng sau mỗi thao tác |
| 2.7 | [ ] Màn hình Tag: CRUD, lưu trữ, thống kê theo tag | `app/.../ui/tags/TagScreen.kt`, `TagViewModel.kt` | Tổng tag khớp tổng thu/chi |
| 2.8 | [ ] Màn hình Nợ: đối tượng, mở nợ, trả nợ, bù trừ, xóa nợ, hủy, nợ ròng | `app/.../ui/debts/DebtScreen.kt`, `DebtViewModel.kt` | Nợ ròng đúng, chặn trả quá |
| 2.9 | [ ] Màn hình Phiên SPF: mở phiên, thêm nguồn, nhật ký đơn, ghi bổ sung, chốt phiên | `app/.../ui/session/SessionScreen.kt`, `SessionViewModel.kt` | Bảng đối chứng khớp số đếm |
| 2.10 | [ ] Ca Hub: danh sách chờ, xác nhận/sửa/hủy, báo cáo lãi ròng/gộp SPF | `app/.../ui/hub/HubScreen.kt`, `HubViewModel.kt` | Chặn xác nhận khi có phiên active |
| 2.11 | [ ] Tìm kiếm nâng cao: ô tìm không dấu, chip lọc, sắp xếp, thanh tổng hợp | `app/.../ui/search/SearchScreen.kt`, `SearchViewModel.kt` | `do xang` ra "Đổ xăng" |
| 2.12 | [ ] Sao lưu/khôi phục + cài đặt PIN, tự khóa, sinh trắc học | `app/.../ui/settings/BackupScreen.kt`, `PinScreen.kt`, `SettingsViewModel.kt` | Xuất rồi khôi phục khớp dữ liệu |
| 2.13 | [ ] UI State Test cho 4 form trọng yếu (giao dịch, quỹ, nợ, phiên) + ghi checklist smoke | `app/src/test/java/.../ui/*Test.kt`, `docs/SMOKE.md` | `./gradlew :app:testDebugUnitTest` |

### Manual Smoke Checklist 2 phút (chạy sau mỗi bước Phase 2)

1. Mở app, xem tổng tiền cá nhân.
2. Thêm 1 khoản chi 20.000 từ Tiền mặt.
3. Mở Quỹ, trích 100.000 vào quỹ, kiểm tra tiền cá nhân giảm đúng.
4. Mở một phiên, chốt với số thực tế, kiểm tra số dư bằng số đếm.
5. Tìm `do xang`, xem thanh tổng hợp.
6. Thoát và mở lại app: dữ liệu còn nguyên.

---

## Phase 3 — Đóng gói & nghiệm thu (5 bước)

| # | Bước | Phạm vi file | Verify |
|---|---|---|---|
| 3.1 | [ ] Cấu hình build bản phát hành (không ký release thật), bật `minifyEnabled = false` cho v1 | `app/build.gradle.kts` | `./gradlew :app:assembleRelease` |
| 3.2 | [ ] Nhập thử file backup v2 của app cũ trên `pocket_demo`, đối chiếu tổng số dư sai số 0 đồng | `docs/ACCEPTANCE.md` | Chạy tay trên máy ảo |
| 3.3 | [ ] Chạy lại toàn bộ bất biến tài chính: G02, G07, G16, G19 sau 200 thao tác ngẫu nhiên | `core/src/test/kotlin/.../invariants/` | `./gradlew :core:test` |
| 3.4 | [ ] Nghiệm thu tay toàn bộ luồng chính trên `pocket_demo`, ghi kết quả | `docs/ACCEPTANCE.md` | Checklist đầy đủ |
| 3.5 | [ ] Dọn thư mục tạm trong `/tmp` và đồng bộ lại `docs/PLAN.md` | — | `ls /tmp` sạch mục tạm |

---

## Tổng số bước

| Phase | Số bước |
|---|---|
| Phase 0 — Khung Gradle & SQLite nền | 13 |
| Phase 1 — Lõi nghiệp vụ F01–F10 | 34 |
| Phase 2 — Giao diện Android | 13 |
| Phase 3 — Đóng gói & nghiệm thu | 5 |
| **Tổng** | **65** bước = 67 checkbox (2 checkbox là cổng đóng Phase 1; bước 0.13 là cổng Phase 0) |

## Log

- [x] Khởi tạo khung Mini-Harness: `AGENTS.md`, `.gitignore`, `README.md`, `docs/SPEC.md`, `docs/PLAN.md`
- [x] Chốt `docs/SPEC.md` v1.0 (10 module F01–F10, 95 test case, 0 mốc chờ)
- [x] Chốt tech stack và ghi vào `AGENTS.md` (Kotlin, 2 module `:core` / `:app`)
- [x] Lập `docs/PLAN.md` 1-1 theo `docs/SPEC.md` (65 bước)
