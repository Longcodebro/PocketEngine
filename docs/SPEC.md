# SPEC — PocketEngine

Đặc tả nghiệp vụ. Đây là **nguồn đúng duy nhất** (source of truth) cho mọi công thức và quy tắc.
Trạng thái: **đã chốt v1.0** — không còn mục nào chờ xác nhận.

Tài liệu chia nghiệp vụ thành các **module độc lập** `F01`…`F10`, xếp theo thứ tự phụ thuộc.
Mỗi module được code, kiểm thử và đóng lại trước khi làm module kế tiếp.
Căn cứ nghiệp vụ: `docs/OLD_APK_ANALYSIS.md` (phân tích APK `DongTien-Lite-v2.0.0`) và các quyết định đã chốt của chủ dự án.

Cách đọc:

- Mọi con số tiền trong tài liệu này là **số nguyên đồng**.
- `Fxx` chỉ được gọi dịch vụ (service) của module đứng trước, không ghi thẳng vào bảng của module đó.
- Ký hiệu `S` là một nguồn tiền vật lý, `F` là một quỹ tiền.
- Toàn bộ điểm mơ hồ của bản cũ đã được chốt; tài liệu không còn mục nào chờ xác nhận.

---

## 1. Nguyên tắc nền tảng toàn hệ thống (Global Invariants)

Các quy tắc dưới đây áp dụng cho **mọi** module, không có ngoại lệ. Chúng triệt tiêu đúng 5 nhóm lỗi dây chuyền của bản cũ (xem `docs/OLD_APK_ANALYSIS.md` Phần 5) và các lỗi mới phát sinh khi thêm Quỹ, Phiên SPF, Nợ và Tìm kiếm.

### G01 — Tiền là số nguyên đồng

- Mọi số tiền (`amount`, `delta`, `balance`, `remaining`, `expected_fee`, `hub_amount`…) lưu và tính bằng **số nguyên có dấu, đơn vị đồng** (kiểu `Long`/`INTEGER`).
- **Cấm** dùng số thực (`double`/`float`/`REAL`) cho tiền. Cấm hằng số dung sai kiểu `0.001`.
- Mọi phép so sánh tiền là so sánh chính xác: `= 0`, `< 0`, `> 0`.
- Số tiền nhập từ người dùng phải là số nguyên; nhập số lẻ thập phân bị từ chối ở tầng nhập liệu.
- Lý do: bản cũ lưu `REAL` + ngưỡng `0.001` ở 6 chỗ, gây lệch 1 đồng và trạng thái "âm nhưng hiển thị 0".

### G02 — Một nguồn sự thật duy nhất cho mọi số dư

- **Không có cột `balance` ghi được** trên bảng nguồn tiền và bảng quỹ.
- Số dư nguồn **chỉ được suy ra**:

```
physical_balance(S) = Σ ledger_postings.delta  WHERE source_id = S
fund_balance(F)     = Σ fund_operations.fund_delta WHERE fund_id = F
```

- `ledger_postings` và `fund_operations` là **append-only**: chỉ `INSERT`, không `UPDATE`, không `DELETE`.
- Mọi thay đổi tiền — kể cả "đặt lại số dư thực tế" — đều phải sinh một bút toán.
- Cấm mọi đường ghi đặt số dư tuyệt đối. Không có hàm `setBalance`.
- Hệ quả: số dư không bao giờ "trôi" mà không có bút toán giải thích được.

### G03 — Mọi thay đổi tiền nằm trong một transaction nguyên tử

- Một thao tác nghiệp vụ ghi **một hoặc nhiều** bảng (entry + postings + quỹ + nợ + audit…) phải chạy trong **một transaction** duy nhất.
- Hoặc tất cả cùng thành công, hoặc tất cả cùng hủy. Không có trạng thái nửa vời.
- Trong transaction **không** được đọc dữ liệu bằng connection khác.

### G04 — Sửa sai bằng bút toán đảo, không bằng ghi đè

- Không sửa/xóa posting hay dòng quỹ. Muốn hủy tác động thì **thêm bút toán đảo** có `delta = -delta_gốc` và `reverses_posting_id` trỏ về posting gốc; với quỹ là dòng `fund_operations.kind = 'reversal'` có `reverses_operation_id`.
- Một bút toán chỉ được đảo **một lần**. Bút toán đã bị đảo không được đảo lại.
- Lý do: giữ lịch sử kiểm toán đầy đủ, và số dư luôn tái lập được từ lịch sử.

### G05 — Một cơ chế xóa duy nhất

- Chỉ có **xóa mềm** cho dữ liệu nghiệp vụ: đặt `deleted_at` (thời điểm xóa). Không có xóa cứng dữ liệu nghiệp vụ.
- Bản ghi đã xóa mềm: bị loại khỏi mọi báo cáo/tổng, nhưng vẫn còn trong DB và trong file sao lưu.
- **Không có xóa cứng** trong phiên bản 1 (không có purge): bản ghi trong thùng rác được giữ nguyên, chỉ khôi phục được. Lý do: `ledger_postings` là append-only (G02) và khóa ngoại chặn xóa entry còn posting; purge sẽ phá một trong hai điều đó.
- Cấm cơ chế thứ hai kiểu `ON DELETE SET NULL` + gán lại thủ công như tag ở bản cũ.
- Quỹ, giao dịch quỹ và khoản nợ **không xóa**: sửa sai bằng nghiệp vụ đảo/hủy tương ứng.

### G06 — Số tiền giao dịch luôn dương, dấu nằm ở bút toán

- `entries.amount > 0` với mọi giao dịch. Không có giao dịch số tiền 0 hoặc âm.
- Chiều tiền (thu/chi/chuyển) do `kind` quyết định, không do dấu của `amount`.
- `ledger_postings.delta` mới được phép âm.

### G07 — Không âm số dư vật lý trừ khi nguồn cho phép

- Trước khi ghi posting làm `physical_balance` **giảm**, kiểm tra `physical_balance(S) + delta >= 0`, trừ khi `allow_negative = 1`.
- Không có dung sai. Số dư đúng bằng `-1` đồng là âm và bị chặn.
- Nguồn hệ thống `SPF` (Ví tài xế ShopeeFood) có `allow_negative = 1` (giữ như bản cũ).

### G08 — Chỉ một nơi tính toán, chỉ một định nghĩa báo cáo

- Mọi con số tổng hợp (tổng số dư, tiền cá nhân khả dụng, thu/chi, lãi ròng SPF, công nợ ròng, tổng kết tìm kiếm) được tính **trong lớp lõi của đúng một module**, không tính lại trong giao diện.
- Mọi truy vấn tổng hợp dùng chung một bộ lọc chuẩn: `deleted_at IS NULL` và `business_day` trong khoảng đang xét.
- Giao diện chỉ hiển thị kết quả lõi trả về. Giao diện không cộng trừ tiền.
- Lý do: bản cũ tính thu/chi hôm nay hai lần (Kotlin ở Home, SQL ở Lịch), dễ lệch nhau.

### G09 — Giao dịch gắn module khác là bất biến tại chỗ

- Giao dịch có `session_id`, `debt_movement_id`, hoặc `income_type IN ('hub_payout','debt_payment')` **không** được sửa/xóa từ module Giao dịch (`F03`).
- Muốn đổi thì phải đổi tại module sở hữu (`F05` Nợ, `F06` Phiên); module đó lo việc đảo bút toán và cập nhật trạng thái liên quan.
- Ngoại lệ có chủ đích: giao dịch cá nhân phát sinh trong lúc phiên **đang chạy** mang `during_session_id` **vẫn sửa/xóa được** từ `F03`; phiên dùng nó để tính lại bảng đối chứng live.
- Khi phiên đã `completed`, giao dịch `during_session_id` của phiên đó **không** sửa/xóa được từ `F03` nữa (sửa sẽ làm `session_sources.delta` lệch với số dư thật); muốn đổi phải dùng `F06.resettleSession`.
- Lý do: bản cũ cho sửa giao dịch trong phiên đã chốt, làm báo cáo phiên và số dư mâu thuẫn.

### G10 — Mọi thay đổi tiền đều có vết kiểm toán

- Mỗi thao tác làm thay đổi số dư ghi **một** `audit_events`: loại thực thể, id, hành động, số tiền trước/sau (nếu áp dụng), thời điểm.
- Bắt buộc với: tạo/sửa/xóa/khôi phục giao dịch, đối soát, mọi thao tác quỹ, mở nợ/trả nợ/bù trừ/xóa nợ/hủy nợ, mở/chốt/hủy phiên, sửa số dư cuối ca, xác nhận/sửa/hủy Hub.
- Audit là append-only.

### G11 — Thời gian và ngày ghi sổ

- `business_day` là **ngày địa phương** dạng `yyyy-MM-dd`, dùng cho mọi báo cáo và nhóm theo ngày.
- `created_at` là **thời điểm tuyệt đối** (có múi giờ), chỉ dùng để sắp xếp và kiểm toán.
- Ngày ghi sổ được phép khác ngày tạo; không cho chọn ngày trong tương lai.
- Phiên chạy xuyên 00:00 **không** bị cắt: ngày ghi sổ của phiên lấy theo `started_at`.
- Tháng/năm tính theo lịch địa phương của máy.

### G12 — Toàn vẹn tham chiếu

- Khóa ngoại luôn bật. Không tồn tại bản ghi trỏ tới bản ghi không tồn tại.
- Xóa mềm không được tạo tham chiếu treo: nếu một bản ghi bị xóa mềm mà bản ghi khác còn trỏ tới, module sở hữu phải xử lý tường minh (xem từng module).

### G13 — Chỉ một phiên làm việc đang chạy

- Toàn DB có tối đa **một** phiên `status = 'active'`. Ràng buộc này do DB bảo đảm (unique index có điều kiện), không chỉ do kiểm tra ở code.

### G14 — Sao lưu và khôi phục phải tự nhất quán

- File sao lưu chứa **toàn bộ** bảng, kể cả bản ghi đã xóa mềm, kèm phiên bản định dạng và số đếm từng bảng.
- Khôi phục là **thay thế toàn bộ** và chạy trong **một transaction**. Kiểm tra hợp lệ xong mới ghi.
- Trước khi commit, phải kiểm tra lại: số bút toán khớp, mọi khóa ngoại hợp lệ, không có posting trỏ tới entry không tồn tại.
- File lỗi/thiếu bảng → từ chối toàn bộ, giữ nguyên dữ liệu hiện có, báo lỗi cụ thể.

### G15 — Ranh giới module

- Mỗi module chỉ ghi vào bảng của mình. Thay đổi tiền của module khác phải đi qua API của module đó.
- Một module không được đọc trực tiếp bảng nội bộ của module khác ngoài dữ liệu công khai đã định nghĩa.
- Mục đích: lỗi khoanh vùng được, regression test của module trước là lưới an toàn.

### G16 — Tách tiền vật lý, tiền quỹ và tiền cá nhân

- Mỗi nguồn vật lý `S` có ba con số, không được lẫn nhau:

```
physical_balance(S)         = Σ ledger_postings.delta của S
locked_fund_balance(S)      = Σ fund_balance(F) với F.storage_source_id = S, F chưa lưu trữ
personal_spendable_balance(S) = physical_balance(S) − locked_fund_balance(S)
```

- **Tổng tiền cá nhân** hiển thị ở màn hình chính = `Σ personal_spendable_balance(S)` của các nguồn chưa lưu trữ. **Không** cộng tiền quỹ.
- Mọi giao dịch chi, chuyển khoản, cho vay từ nguồn `S` kiểm tra `personal_spendable_balance(S)`, không chỉ `physical_balance`.
- Mặc định **chặn** chi vượt tiền cá nhân (tức là chặn tiêu vào tiền quỹ). Chỉ cho phép khi người dùng bật cài đặt `allow_spend_locked_funds = 1` và xác nhận từng lần.
- Một quỹ luôn nằm trong **đúng một** nguồn vật lý. Một nguồn vật lý giữ được nhiều quỹ.

### G17 — Nghiệp vụ quỹ không tạo thu nhập hay chi tiêu

- Nhận tiền quỹ từ ngoài, chi từ quỹ, trích tiền cá nhân vào quỹ, rút quỹ về cá nhân, chuyển nơi giữ quỹ: **không** làm đổi `Σ personal_spendable_balance` theo hướng thu nhập/chi tiêu.
- Các thao tác này **không** vào báo cáo Thu/Chi, **không** vào tổng kết tìm kiếm dạng thu/chi.
- Chỉ tiền cá nhân chuyển vào/ra quỹ mới làm đổi `personal_spendable_balance`, và đó là **điều chuyển nội bộ**, không phải chi tiêu.

### G18 — Không ghi tiền Hub/kết toán phiên khi đang có phiên chạy

- Khi tồn tại phiên `active`, **cấm** ghi posting có `reason IN ('hub_payout','session_settlement')` và cấm sửa số dư cuối ca của phiên khác. Ngoại lệ duy nhất: chính `closeSession` của phiên `active` đó được ghi posting `session_settlement` cho phiên mình, trong transaction đóng phiên.
- Nhờ vậy, trong suốt một phiên, số dư vật lý chỉ đổi do giao dịch thật của người dùng (chi, thu, chuyển khoản, nợ, quỹ). Bảng đối chứng cuối phiên vì thế không bị nhiễu.
- Hệ quả: xác nhận tiền ca Hub chỉ làm được khi **không** có phiên đang chạy.

### G19 — Gốc vay/cho vay không phải thu nhập hay chi tiêu

- Mở khoản `receivable` (cho vay) hay `payable` (đi vay), và mọi lần trả nợ gốc, **không** tính vào Thu/Chi tháng.
- Chỉ phần **xóa nợ** mới vào thu/chi: xóa `receivable` ghi chi phí thất thoát; xóa `payable` ghi thu nhập khác.
- Nhờ vậy: `Tài sản ròng = Tiền cá nhân khả dụng + Tổng phải thu − Tổng phải trả` luôn đúng sau mọi nghiệp vụ nợ.
- Để loại trừ đúng phần gốc khi tính Thu/Chi, mọi giao dịch trả nợ gốc mang cờ `entries.is_debt_principal = 1` (xem 2.4); phần xóa nợ có cờ này bằng 0 nên vẫn vào Thu/Chi.
- `Tiền cá nhân khả dụng` trong công thức **không** gồm tiền trong quỹ (G16). Đây là chủ đích: tiền quỹ là tiền giữ hộ/tách biệt, không phải tiền tiêu cá nhân.

### G20 — Báo cáo tìm kiếm không đếm trùng

- Thanh tổng hợp của tìm kiếm chỉ cộng `entries` `kind IN ('expense','income')`.
- **Loại trừ**: chuyển khoản nội bộ, mọi thao tác quỹ, phần gốc vay/cho vay (`entries.is_debt_principal = 1`), bút toán đối soát, bút toán kết toán phiên.
- Chi phí chạy xe đã trừ vào tiền thực đếm của phiên thì không bị trừ lần hai khi tính lãi ròng (xem `F06`).
- Cùng một engine báo cáo dùng cho Home, Lịch, Thống kê tag và Tìm kiếm.

---

## 2. Mô hình dữ liệu tối giản (Clean Data Model)

Quy ước chung:

- Khóa chính: `id TEXT` sinh một lần, không đổi (tiền tố theo loại, ví dụ `src_`, `ent_`, `pst_`, `fnd_`, `dbt_`).
- Xóa mềm: cột `deleted_at TEXT NULL` (G05). Không có cột `is_deleted` dạng 0/1.
- Không có cột `balance` ghi được (G02).
- Mọi cột tiền: `INTEGER`, đơn vị đồng (G01).

### 2.1. `money_sources` — Nguồn tiền vật lý

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `name` | TEXT NOT NULL | Không trùng (không phân biệt hoa thường) giữa các nguồn chưa lưu trữ; cấm tên `SPF` trừ nguồn hệ thống |
| `type` | TEXT NOT NULL | `cash` / `bank` / `ewallet` / `deposit` / `system_spf` |
| `allow_negative` | INTEGER NOT NULL | 0/1 |
| `is_system` | INTEGER NOT NULL | 0/1. Nguồn `SPF` duy nhất có `is_system = 1` |
| `is_archived` | INTEGER NOT NULL | 0/1. Ẩn khỏi danh sách và tổng tiền cá nhân |
| `archived_at` | TEXT NULL | |
| `sort_order` | INTEGER NOT NULL | Thứ tự hiển thị |
| `created_at` | TEXT NOT NULL | |

Bỏ so với bản cũ: cột `balance` (suy ra từ ledger), `is_deleted` (đổi thành `is_archived` cho đúng nghĩa — nguồn tiền không bị "xóa", chỉ bị ẩn).

### 2.2. `funds` — Quỹ tiền tách biệt / Quỹ giữ hộ

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `name` | TEXT NOT NULL | Không trùng (không phân biệt hoa thường) giữa các quỹ chưa lưu trữ |
| `storage_source_id` | TEXT NOT NULL FK `money_sources` | Nguồn vật lý đang giữ quỹ (G16) |
| `note` | TEXT NULL | Ví dụ "Quỹ lớp", "Tiền giữ hộ" |
| `is_archived` | INTEGER NOT NULL | 0/1 |
| `archived_at` | TEXT NULL | |
| `created_at` | TEXT NOT NULL | |

Số dư quỹ **không lưu cột**: `fund_balance(F) = Σ fund_operations.fund_delta` (G02).

### 2.3. `fund_operations` — Nghiệp vụ quỹ (append-only)

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `fund_id` | TEXT NOT NULL FK `funds` | |
| `kind` | TEXT NOT NULL | `in_external` / `out` / `earmark` / `release` / `move` / `reversal` |
| `amount` | INTEGER NOT NULL | `> 0`, số tiền vật lý liên quan. Riêng `move` quỹ có số dư 0 thì không tạo dòng (xem `F02`) |
| `fund_delta` | INTEGER NOT NULL | Thay đổi số dư quỹ; `= 0` với `kind = 'move'` và với `reversal` của một `move`; ngược lại `= ±amount` |
| `source_id` | TEXT NULL FK `money_sources` | Nguồn vật lý liên quan; với `move` là nguồn đi |
| `destination_source_id` | TEXT NULL FK | Chỉ `move`: nguồn đến |
| `note` | TEXT NULL | |
| `business_day` | TEXT NOT NULL | |
| `reverses_operation_id` | TEXT NULL FK UNIQUE | Dòng bị đảo (G04) |
| `created_at` | TEXT NOT NULL | |

Bảng này là **sổ của quỹ**. Bút toán vật lý tương ứng nằm ở `ledger_postings` với `ref_type = 'fund_operation'`, `ref_id = fund_operations.id`.

### 2.4. `entries` — Giao dịch

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `kind` | TEXT NOT NULL | `expense` / `income` / `transfer` |
| `name` | TEXT NOT NULL | Khác rỗng sau khi trim |
| `amount` | INTEGER NOT NULL | `> 0` (G06) |
| `source_id` | TEXT NULL FK | Nguồn chi / nhận / gửi. Chỉ NULL khi `is_non_cash = 1` |
| `destination_source_id` | TEXT NULL FK | Chỉ `transfer`; khác `source_id` |
| `tag_id` | TEXT NULL FK | Chỉ `expense`/`income` |
| `photo_uri` | TEXT NULL | Ảnh hóa đơn, chỉ `expense` |
| `is_non_cash` | INTEGER NOT NULL | 0/1. 1 = bút toán không đi qua nguồn tiền (mua thiếu, xóa nợ) |
| `is_vehicle_cost` | INTEGER NOT NULL | 0/1. Chi phí chạy xe SPF (xăng, gửi xe, sửa xe); chỉ `expense` |
| `session_id` | TEXT NULL FK | Giao dịch do module Phiên tạo (chỉ tiền ca Hub; kết toán phiên không sinh entry) |
| `during_session_id` | TEXT NULL FK | Giao dịch cá nhân phát sinh trong lúc phiên đang chạy |
| `income_type` | TEXT NULL | Chỉ `kind='income'`: `manual` / `parttime_direct` / `debt_payment` / `hub_payout`. `expense`/`transfer` luôn NULL |
| `debt_movement_id` | TEXT NULL FK | Gắn lần trả nợ / xóa nợ / mua thiếu (`F05`) |
| `is_debt_principal` | INTEGER NOT NULL | 0/1, mặc định 0. 1 = trả nợ **gốc**, không tính vào Thu/Chi (G19) |
| `business_day` | TEXT NOT NULL | `yyyy-MM-dd` |
| `created_at` | TEXT NOT NULL | |
| `deleted_at` | TEXT NULL | Xóa mềm |

Quy ước giá trị `income_type`:

- `manual`: thu nhập thường do người dùng nhập.
- `parttime_direct`: thu nhập SPF Part-time chạy trực tiếp, không mở phiên; cộng ngay vào Ví SPF.
- `debt_payment`: sinh bởi `F05`.
- Không có giá trị `session_settlement`: kết toán phiên chỉ sinh posting `reason = 'session_settlement'`, không sinh entry (vì `delta` có thể âm, còn `entries.amount` bắt buộc dương).
- `hub_payout`: sinh bởi `F06` khi xác nhận tiền ca Hub.

Bỏ so với bản cũ: không còn `income_type` rỗng lẫn `manual`/NULL; mọi giao dịch **thu** có `income_type` xác định, mọi giao dịch chi/chuyển có `income_type = NULL`.

### 2.5. `ledger_postings` — Sổ bút toán vật lý (append-only)

Đây là **nguồn sự thật duy nhất về tiền vật lý**.

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `source_id` | TEXT NOT NULL FK | |
| `delta` | INTEGER NOT NULL | Có dấu; khác 0 |
| `reason` | TEXT NOT NULL | `opening` / `entry` / `entry_reversal` / `reconcile` / `debt` / `session_settlement` / `hub_payout` / `fund` |
| `entry_id` | TEXT NULL FK | Posting của giao dịch |
| `ref_type` | TEXT NULL | `entry` / `debt_movement` / `balance_adjustment` / `session` / `fund_operation` |
| `ref_id` | TEXT NULL | Id bản ghi nguồn |
| `reverses_posting_id` | TEXT NULL FK UNIQUE | Trỏ posting bị đảo (G04) |
| `business_day` | TEXT NOT NULL | Ngày ghi sổ của posting |
| `created_at` | TEXT NOT NULL | |

Ràng buộc: `UNIQUE(reverses_posting_id)` — mỗi posting chỉ bị đảo một lần. Đảo một posting đảo (khôi phục giao dịch) tạo chuỗi mới, hợp lệ.

Với `reason='reconcile'` của `F07`: `ref_type='balance_adjustment'`, `ref_id` = id dòng `balance_adjustments` (sinh id trước rồi mới ghi posting). Với `reason='reconcile'` của `F06.resettleSession`: `ref_type='session'`, `ref_id = sessionId` và **không** có dòng `balance_adjustments`.

### 2.6. `balance_adjustments` — Lịch sử đối soát

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `source_id` | TEXT NOT NULL FK | |
| `posting_id` | TEXT NOT NULL FK | Posting `reason = reconcile` tương ứng |
| `previous_balance` | INTEGER NOT NULL | Số dư vật lý suy ra trước đối soát |
| `actual_balance` | INTEGER NOT NULL | Số dư thực tế người dùng nhập |
| `note` | TEXT NULL | |
| `created_at` | TEXT NOT NULL | |

Bỏ so với bản cũ: cột `delta` (suy ra = `actual − previous`), tránh hai chỗ lưu cùng một số.

### 2.7. `tags` — Nhãn phân loại

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `name` | TEXT NOT NULL | |
| `flow` | TEXT NOT NULL | `expense` / `income` |
| `color` | TEXT NOT NULL | Mã màu hex |
| `is_default` | INTEGER NOT NULL | 0/1; tag mặc định không xóa được |
| `is_archived` | INTEGER NOT NULL | 0/1 |
| `created_at` | TEXT NOT NULL | |

Ràng buộc: `UNIQUE(name, flow)` không phân biệt hoa thường.

### 2.8. `counterparties` — Đối tượng nợ

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `name` | TEXT NOT NULL | Không trùng (không phân biệt hoa thường); ví dụ "Nguyễn Văn A", "ShopeeFood" |
| `note` | TEXT NULL | |
| `created_at` | TEXT NOT NULL | |
| `deleted_at` | TEXT NULL | Chỉ xóa được khi không còn khoản nợ `active` |

Đây là nơi chuẩn hóa tên người để gộp mọi khoản vay/cho vay của cùng một người và tính công nợ ròng.

### 2.9. `debts` — Khoản nợ / cho vay

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `direction` | TEXT NOT NULL | `receivable` (người khác nợ mình) / `payable` (mình nợ người khác) |
| `counterparty_id` | TEXT NOT NULL FK | |
| `original_amount` | INTEGER NOT NULL | `> 0` |
| `remaining_amount` | INTEGER NOT NULL | `>= 0`; bản sao kiểm tra được, bằng `original − Σ payment − Σ offset − Σ writeoff` |
| `opened_day` | TEXT NOT NULL | |
| `due_date` | TEXT NULL | Hạn trả, không bắt buộc |
| `note` | TEXT NULL | |
| `status` | TEXT NOT NULL | `active` / `settled` / `cancelled`. `active` ⇒ `remaining > 0`; `settled` ⇔ `remaining = 0`; `cancelled` giữ `remaining > 0` và không tính vào công nợ |
| `created_at` | TEXT NOT NULL | |
| `closed_at` | TEXT NULL | |

`remaining_amount` là **bản sao kiểm tra được** (G02 áp dụng cho tiền): bắt buộc khớp công thức và được kiểm tra lại trong mọi transaction.

### 2.10. `debt_movements` — Biến động nợ

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `debt_id` | TEXT NOT NULL FK | |
| `kind` | TEXT NOT NULL | `opening` / `payment` / `offset` / `writeoff` / `cancel` |
| `amount` | INTEGER NOT NULL | `> 0` |
| `source_id` | TEXT NULL FK | Nguồn tiền liên quan (nếu có) |
| `entry_id` | TEXT NULL FK | Giao dịch thu/chi tương ứng (nếu có) |
| `offset_group_id` | TEXT NULL | Ghép cặp hai lần bù trừ của cùng một thao tác |
| `business_day` | TEXT NOT NULL | |
| `created_at` | TEXT NOT NULL | |

`amount` của `kind='cancel'` bằng `remaining_amount` tại thời điểm hủy.

Bỏ so với bản cũ: `source_delta` (suy ra từ posting và hướng nợ).

### 2.11. `work_sessions` — Phiên chạy ShopeeFood

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `started_at` | TEXT NOT NULL | Thời điểm tuyệt đối; quyết định `business_day` của phiên |
| `ended_at` | TEXT NULL | |
| `status` | TEXT NOT NULL | `active` / `completed` / `cancelled` |
| `hub_status` | TEXT NOT NULL | `none` / `pending` / `confirmed` / `cancelled` |
| `hub_expected_amount` | INTEGER NULL | Tiền ca Hub ước tính (nhập lúc chốt phiên) |
| `hub_confirmed_amount` | INTEGER NULL | Tiền ca Hub thực nhận |
| `hub_income_entry_id` | TEXT NULL FK | Giao dịch `hub_payout` |
| `hub_confirmed_at` | TEXT NULL | |
| `note` | TEXT NULL | |
| `created_at` | TEXT NOT NULL | |
| `deleted_at` | TEXT NULL | Dùng khi hủy phiên |

Bỏ so với bản cũ: bốn cột JSON `starting_balances`, `ending_balances_manual`, `calculated_flow`, `discrepancy` — thay bằng `session_sources`; bỏ `session_income`, `session_earnings` (số báo cáo tính lại từ dữ liệu).

### 2.12. `session_sources` — Nguồn theo dõi trong phiên

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `session_id` | TEXT NOT NULL FK | PK phức hợp `(session_id, source_id)` |
| `source_id` | TEXT NOT NULL FK | |
| `opening_balance` | INTEGER NOT NULL | `physical_balance` chụp lúc nguồn vào phiên |
| `closing_app_balance` | INTEGER NULL | `physical_balance` ngay trước khi chốt |
| `closing_actual_balance` | INTEGER NULL | Số dư thực tế người dùng đếm được |
| `delta` | INTEGER NULL | `actual − app`; chính là thu nhập thực nhận trên nguồn này |

### 2.13. `session_orders` — Nhật ký đơn / nhóm đơn trong phiên

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `session_id` | TEXT NOT NULL FK | |
| `order_type` | TEXT NOT NULL | `hub` / `parttime` |
| `order_ref` | TEXT NULL | Ví dụ "Đơn #2–#5" |
| `order_count` | INTEGER NOT NULL | 1..5 (nhóm đơn ghép) |
| `expected_fee` | INTEGER NOT NULL | `> 0`, tiền công dự kiến |
| `note` | TEXT NULL | |
| `created_at` | TEXT NOT NULL | |
| `deleted_at` | TEXT NULL | |

Ràng buộc: `order_count BETWEEN 1 AND 5`. Các dòng này **không** sinh bút toán khi thêm (G17, chống đếm hai lần).

### 2.14. `audit_events` — Nhật ký thao tác

| Trường | Kiểu | Ghi chú |
|---|---|---|
| `id` | TEXT PK | |
| `entity_type` | TEXT NOT NULL | |
| `entity_id` | TEXT NOT NULL | |
| `action` | TEXT NOT NULL | `create` / `update` / `delete` / `restore` / `reconcile` / `fund_in` / `fund_out` / `earmark` / `release` / `fund_move` / `debt_offset` / `debt_writeoff` / `open_session` / `close_session` / `resettle_session` / `hub_confirm` / `hub_update` / `hub_cancel` / … |
| `summary` | TEXT NOT NULL | Chuỗi người đọc được |
| `amount_before` | INTEGER NULL | |
| `amount_after` | INTEGER NULL | |
| `created_at` | TEXT NOT NULL | |

Bản mới ghi mọi thao tác đổi tiền (G10), không chỉ 2 loại như bản cũ.

### 2.15. `app_settings` — Cấu hình

| Khóa | Kiểu giá trị | Mặc định |
|---|---|---|
| `pin_hash` | TEXT | không có (chưa đặt PIN) |
| `pin_salt` | TEXT | không có |
| `pin_failed_count` | INTEGER | `0` |
| `pin_locked_until` | TEXT NULL | NULL |
| `pin_lock_stage` | INTEGER | `0` (bậc phạt hiện tại: 0→30s, 1→60s, 2→120s) |
| `biometric_enabled` | INTEGER | `0` |
| `auto_lock_ms` | INTEGER | `300000` (5 phút); `0` = tắt tự khóa |
| `last_background_at` | TEXT NULL | Thời điểm app vào nền gần nhất, để tính tự khóa (`F10`) |
| `allow_spend_locked_funds` | INTEGER | `0` (mặc định chặn tiêu vào tiền quỹ) |
| `backup_include_pin` | INTEGER | `0` |

Bỏ so với bản cũ: `auto_lock_5m` dạng bật/tắt — thay bằng số mili giây (một nguồn sự thật).

### 2.16. Quan hệ

```
money_sources 1 ──< ledger_postings
money_sources 1 ──< entries (source_id, destination_source_id)
money_sources 1 ──< balance_adjustments
money_sources 1 ──< funds (storage_source_id)
funds         1 ──< fund_operations
tags          1 ──< entries.tag_id
counterparties 1 ──< debts
debts         1 ──< debt_movements >── 0..1 entries
work_sessions 1 ──< session_sources >── 1 money_sources
work_sessions 1 ──< session_orders
work_sessions 1 ──< entries (session_id, during_session_id)
```

Không dùng `ON DELETE CASCADE` cho dữ liệu nghiệp vụ (G05). Chỉ dùng `RESTRICT` để chặn xóa cứng ngoài ý muốn.

### 2.17. Bảng đối chiếu bản cũ → bản mới

| Bản cũ | Bản mới | Thay đổi chính |
|---|---|---|
| `money_sources.balance` | suy ra từ `ledger_postings` | Bỏ cột ghi được; hết lỗi lệch số dư |
| `money_sources.is_deleted` | `is_archived` | Đúng nghĩa "ẩn nguồn" |
| `entries` | `entries` | Thêm `is_non_cash`, `is_vehicle_cost`, `during_session_id`; bỏ `income_type` rỗng |
| `balance_adjustments.delta` | suy ra | Bỏ cột trùng |
| `work_sessions.*_balances` (JSON ×4) | `session_sources` | Chuẩn hóa, truy vấn được |
| `work_sessions.session_income` | suy ra từ `session_sources.delta` | Không lưu số báo cáo trùng |
| `session_earnings` | `session_orders` | Ghi đơn/nhóm đơn + loại Hub/Part-time |
| `debt_movements.source_delta` | suy ra | Bỏ cột trùng |
| `debts.person_name` | `counterparties.name` | Gộp công nợ theo một người, tính nợ ròng |
| `audit_events` | `audit_events` | Ghi mọi thao tác tiền |
| `app_settings.auto_lock_5m` | `auto_lock_ms` | Một nguồn sự thật |
| — | `funds`, `fund_operations` | **Mới**: quỹ tiền tách biệt, tiền giữ hộ |

Không có trong bản mới (giữ nguyên phạm vi đã chốt): Hạn mức ngân sách chi tiêu (Budget), giao dịch định kỳ, sao lưu tự động, đa tiền tệ, tài khoản/đồng bộ đám mây.

---

## 3. Danh sách Module Nghiệp vụ

Thứ tự thực hiện: `F01 → F02 → F03 → F04 → F05 → F06 → F07 → F08 → F09 → F10`.
Mỗi module chỉ được bắt đầu khi module trước đã đạt Exit Criteria.

### F01 — Nguồn tiền vật lý

#### 1. Phạm vi & Ranh giới

**Làm:** tạo, sửa, ẩn (archive) nguồn tiền vật lý; ghi số dư ban đầu; quản lý nguồn hệ thống `SPF` (Ví tài xế ShopeeFood); trả về ba con số cho mỗi nguồn: `physical`, `locked_fund`, `personal_spendable`; trả về tổng tiền cá nhân.

**Không đụng:** giao dịch, quỹ, tag, nợ, phiên, đối soát, sao lưu, PIN. Không tự tạo giao dịch. Không xóa cứng nguồn. Không đổi số dư của nguồn khác.

#### 2. Phụ thuộc

Không phụ thuộc module nghiệp vụ nào. Dùng mô hình dữ liệu chung (`money_sources`, `ledger_postings`). Phần `locked_fund_balance` đọc qua API công khai của `F02` khi `F02` đã tồn tại; trước đó coi bằng 0.

#### 3. Quy tắc nghiệp vụ & Công thức

**Ba con số của một nguồn (G16):**

```
physical_balance(S)           = Σ ledger_postings.delta WHERE source_id = S
locked_fund_balance(S)        = Σ fund_balance(F) với F.storage_source_id = S, F.is_archived = 0
personal_spendable_balance(S) = physical_balance(S) − locked_fund_balance(S)
total_personal_cash           = Σ personal_spendable_balance(S) với S.is_archived = 0
```

`total_personal_cash` là con số duy nhất hiển thị ở màn hình chính. Tiền quỹ **không** nằm trong con số này.

**Tạo nguồn** `createSource(name, type, initialBalance, allowNegative)`:

```
name = trim(name); rỗng → lỗi "Hãy nhập tên nguồn tiền."
nếu name trùng tên nguồn chưa lưu trữ (không phân biệt hoa thường) → lỗi "Tên nguồn tiền đã tồn tại."
nếu name = "SPF" (không phân biệt hoa thường) → lỗi "Tên SPF được dành riêng."
type phải thuộc {cash, bank, ewallet, deposit}; không cho tạo type system_spf từ UI.
nếu allowNegative = false và initialBalance < 0 → lỗi "Nguồn không cho phép số dư âm."
BẮT ĐẦU TRANSACTION
  INSERT money_sources(is_system = 0, is_archived = 0)
  nếu initialBalance != 0: INSERT ledger_postings(delta = initialBalance, reason = 'opening')
  INSERT audit_events(action = 'create')
COMMIT
```

`initialBalance = 0` không sinh posting (posting cấm `delta = 0`), số dư suy ra = 0.

**Sửa nguồn** `updateSource(id, name, allowNegative)`:

```
chặn nếu is_system = 1 → "Không thể sửa nguồn hệ thống."
kiểm tra tên như trên (trừ chính nó)
nếu tắt allowNegative và physical_balance(id) < 0 → "Số dư đang âm, không thể tắt cho phép âm."
```

Sửa nguồn **không** đổi số dư, **không** sinh posting.

**Ẩn nguồn** `archiveSource(id)`:

```
chặn nếu is_system = 1 → "Không thể ẩn nguồn hệ thống."
chặn nếu locked_fund_balance(id) > 0 → "Nguồn đang giữ tiền quỹ. Hãy chuyển quỹ sang nguồn khác trước."
chặn nếu physical_balance(id) != 0 → "Chỉ ẩn được nguồn có số dư bằng 0."
chặn nếu nguồn đang trong một phiên active (F06) → "Nguồn đang được dùng trong phiên chưa kết thúc."
BẮT ĐẦU TRANSACTION: is_archived = 1, archived_at = now, audit
COMMIT
```

Nguồn đã ẩn: không hiện trong danh sách chọn, không tính vào `total_personal_cash`. Lịch sử cũ vẫn giữ nguyên và vẫn xem được trong báo cáo.

**Khôi phục nguồn đã ẩn** `restoreSource(id)`: bỏ `is_archived`, xóa `archived_at`; kiểm tra trùng tên với nguồn đang hoạt động; ghi `audit_events(action='restore')` trong cùng transaction.

Bỏ tính năng so với bản cũ: không có "xóa nguồn tiền" (bản cũ cũng không có), chỉ ẩn.

#### 4. Bất biến bắt buộc

- `physical_balance(id) = Σ ledger_postings.delta` của nguồn, luôn đúng sau mọi thao tác.
- `personal_spendable_balance(S) = physical_balance(S) − locked_fund_balance(S)`, luôn đúng.
- Tồn tại **đúng một** nguồn `is_system = 1`, tên `SPF`, `allow_negative = 1`, `type = system_spf`.
- Không có hai nguồn chưa lưu trữ trùng tên (không phân biệt hoa thường).
- Nguồn có `allow_negative = 0` luôn có `physical_balance >= 0`.
- Không bao giờ ẩn được nguồn còn giữ tiền quỹ hoặc còn số dư khác 0.
- Ẩn/khôi phục nguồn không tạo, sửa hay xóa posting nào.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F01-01`: Given DB mới, When khởi tạo, Then có đúng 2 nguồn: `SPF` (hệ thống, cho âm) và `Tiền mặt` (số dư 0).
- `TC-F01-02`: Given chưa có nguồn "Ví Momo", When tạo với số dư ban đầu 500.000, Then có nguồn mới, `physical = personal = 500.000`, có đúng 1 posting `reason = opening, delta = 500.000`.
- `TC-F01-03`: Given đã có nguồn "Tiền mặt", When tạo nguồn "TIỀN MẶT", Then báo lỗi trùng tên và không tạo bản ghi.
- `TC-F01-04`: Given nhập tên "SPF", When tạo nguồn, Then báo lỗi tên dành riêng.
- `TC-F01-05`: Given nguồn không cho âm, When tạo với số dư ban đầu -1, Then báo lỗi và không tạo nguồn.
- `TC-F01-06`: Given nguồn có số dư 10.000, When ẩn nguồn, Then báo lỗi; When đưa số dư về 0 (bằng giao dịch hoặc đối soát) rồi ẩn, Then thành công và `total_personal_cash` không đổi.
- `TC-F01-07`: Given nguồn hệ thống SPF, When sửa tên hoặc ẩn, Then bị chặn ở cả hai thao tác.
- `TC-F01-08`: Given nguồn cho phép âm có số dư -5.000, When tắt cho phép âm, Then báo lỗi và giữ nguyên cấu hình.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F01-01`…`TC-F01-08`.
- Kiểm tra bất biến số dư chạy được trên dữ liệu rỗng và dữ liệu có 1.000 posting (không lệch).
- Không có API nào cho phép ghi trực tiếp số dư.

---

### F02 — Quỹ tiền tách biệt / Quỹ giữ hộ

#### 1. Phạm vi & Ranh giới

**Làm:** tạo, đổi tên, đổi nơi giữ, lưu trữ quỹ; nhận tiền quỹ từ ngoài; chi từ quỹ; trích tiền cá nhân vào quỹ; rút quỹ về tiền cá nhân; chuyển nơi giữ quỹ; trả về số dư từng quỹ và `locked_fund_balance` của từng nguồn.

**Không đụng:** giao dịch thu/chi cá nhân (F03), tag, nợ, phiên, đối soát, sao lưu. Không sửa số dư vật lý bằng cách ghi đè; mọi thay đổi vật lý đều qua posting.

#### 2. Phụ thuộc

`F01` (nguồn vật lý, `physical_balance`). Không phụ thuộc module khác.

#### 3. Quy tắc nghiệp vụ & Công thức

Định nghĩa:

```
fund_balance(F)          = Σ fund_operations.fund_delta WHERE fund_id = F
locked_fund_balance(S)   = Σ fund_balance(F) với F.storage_source_id = S, F chưa lưu trữ
personal_spendable(S)    = physical_balance(S) − locked_fund_balance(S)
```

**Tạo quỹ** `createFund(name, storageSourceId, note)`:

```
name = trim(name); rỗng → "Hãy nhập tên quỹ."
name trùng quỹ chưa lưu trữ (không phân biệt hoa thường) → "Tên quỹ đã tồn tại."
storageSourceId phải là nguồn đang hoạt động → "Nguồn giữ quỹ không hợp lệ."
BẮT ĐẦU TRANSACTION: INSERT funds; audit
COMMIT
```

Quỹ mới có số dư 0 và không sinh bút toán.

**Nhận tiền quỹ từ ngoài** `fundIn(fundId, amount, day, note)` — `kind = 'in_external'`:

```
amount nguyên > 0
source_id của thao tác luôn = funds.storage_source_id hiện tại
BẮT ĐẦU TRANSACTION
  INSERT fund_operations(fund_id, kind='in_external', amount, fund_delta=+amount, source_id=storage)
  INSERT posting(storage, +amount, reason='fund', ref_type='fund_operation', ref_id=op)
  audit('fund_in')
COMMIT
```

Kết quả: `physical +amount`, `fund_balance +amount`, `personal_spendable` **không đổi**. Không phải thu nhập (G17).

**Chi từ quỹ** `fundOut(fundId, amount, day, note)` — `kind = 'out'`:

```
amount nguyên > 0
chặn nếu amount > fund_balance(F) → "Quỹ không đủ tiền."
BẮT ĐẦU TRANSACTION
  INSERT fund_operations(kind='out', amount, fund_delta=-amount, source_id=storage)
  INSERT posting(storage, -amount, reason='fund', ref_type='fund_operation', ref_id=op)   // kiểm tra G07
  audit('fund_out')
COMMIT
```

Kết quả: `physical −amount`, `fund_balance −amount`, `personal_spendable` **không đổi**. Không phải chi tiêu.

**Trích tiền cá nhân vào quỹ** `earmark(fundId, amount, day, note)` — `kind = 'earmark'`:

```
amount nguyên > 0
chặn nếu amount > personal_spendable_balance(storage) → "Vượt quá tiền cá nhân khả dụng của nguồn."
BẮT ĐẦU TRANSACTION
  INSERT fund_operations(kind='earmark', amount, fund_delta=+amount, source_id=storage)
  // KHÔNG sinh posting: tiền vật lý không di chuyển
  audit('earmark')
COMMIT
```

Kết quả: `physical` không đổi, `fund_balance +amount`, `personal_spendable −amount`.

**Rút quỹ về tiền cá nhân** `release(fundId, amount, day, note)` — `kind = 'release'`:

```
amount nguyên > 0
chặn nếu amount > fund_balance(F) → "Quỹ không đủ tiền."
BẮT ĐẦU TRANSACTION
  INSERT fund_operations(kind='release', amount, fund_delta=-amount, source_id=storage)
  // KHÔNG sinh posting
  audit('release')
COMMIT
```

Kết quả: `physical` không đổi, `fund_balance −amount`, `personal_spendable +amount`.

**Chuyển nơi giữ quỹ** `moveFundStorage(fundId, toSourceId, day)` — `kind = 'move'`:

```
fromSource = fund.storage_source_id; toSource phải đang hoạt động và khác fromSource
amount = fund_balance(F)
nếu amount = 0 → chỉ UPDATE storage_source_id + audit('fund_move'); không tạo fund_operations, không sinh posting
chặn nếu physical_balance(fromSource) < amount và allow_negative = 0
    → "Nguồn đang giữ quỹ không đủ tiền để chuyển."
BẮT ĐẦU TRANSACTION
  INSERT fund_operations(kind='move', amount, fund_delta=0, source_id=from, destination_source_id=to)
  INSERT posting(from, -amount, reason='fund', ref_type='fund_operation', ref_id=op)
  INSERT posting(to,   +amount, reason='fund', ref_type='fund_operation', ref_id=op)
  UPDATE funds SET storage_source_id = toSource              // cùng transaction, nguyên tử
  audit('fund_move')
COMMIT
```

Kết quả: `personal_spendable` của **cả hai** nguồn không đổi (G16 kiểm chứng bằng test `TC-F02-07`).

**Lưu trữ quỹ** `archiveFund(fundId)`:

```
chặn nếu fund_balance(F) != 0 → "Quỹ còn tiền. Hãy chi hết hoặc rút về tiền cá nhân trước."
BẮT ĐẦU TRANSACTION: is_archived = 1, archived_at = now, audit
COMMIT
```

**Đảo một thao tác quỹ** `reverseFundOperation(opId)`: chỉ dùng để sửa sai; thêm dòng `kind = 'reversal'` có `fund_delta = -gốc`, `reverses_operation_id = opId`, và posting đảo tương ứng (nếu gốc có posting). Một dòng chỉ bị đảo một lần. Trước khi ghi, kiểm tra `fund_balance(F) + fund_delta >= 0`; nếu không → "Đảo thao tác sẽ làm quỹ âm."

**Truy vấn hiển thị:**

```
listFunds() → mỗi quỹ: name, storage source, fund_balance
sourceFundBreakdown(S) → danh sách quỹ nằm trong S và tổng locked_fund_balance(S)
```

#### 4. Bất biến bắt buộc

- `fund_balance(F) = Σ fund_operations.fund_delta` của quỹ, luôn đúng.
- `fund_balance(F) >= 0` với mọi quỹ tại mọi thời điểm.
- `personal_spendable_balance(S) = physical_balance(S) − locked_fund_balance(S) >= 0` sau mọi thao tác quỹ.
- `in_external` và `out` đổi `physical` và `fund_balance` cùng một lượng ⇒ `personal_spendable` không đổi.
- `earmark`/`release` không sinh posting ⇒ `physical_balance` không đổi.
- `move` giữ nguyên `physical_balance(from) + physical_balance(to)` và `personal_spendable` của cả hai nguồn.
- Mỗi quỹ nằm trong đúng một nguồn; mỗi thao tác quỹ đổi tiền vật lý có posting `reason = 'fund'` tham chiếu đúng thao tác.
- Không có thao tác quỹ nào làm đổi Thu/Chi của `F03`.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F02-01`: Given DB mới, When tạo quỹ "Quỹ lớp" gắn Tiền mặt, Then quỹ tồn tại, `fund_balance = 0`, không có posting, `total_personal_cash` không đổi.
- `TC-F02-02`: Given Tiền mặt 0, When nhận tiền quỹ từ ngoài 500.000, Then Tiền mặt `physical = 500.000`, quỹ `= 500.000`, `personal_spendable = 0`, Thu hôm nay không đổi.
- `TC-F02-03`: Given quỹ 500.000 trong Tiền mặt, When chi từ quỹ 200.000, Then Tiền mặt = 300.000, quỹ = 300.000, Chi hôm nay không đổi; When chi 400.000, Then báo lỗi "Quỹ không đủ tiền".
- `TC-F02-04`: Given Tiền mặt 1.000.000, quỹ 0, When trích 300.000 vào quỹ, Then `physical` vẫn 1.000.000, quỹ = 300.000, `personal_spendable = 700.000`, không có posting mới.
- `TC-F02-05`: Given Tiền mặt có `physical = 1.000.000` và quỹ đang giữ 900.000 (`personal_spendable = 100.000`), When trích 200.000 vào quỹ, Then bị chặn vì vượt `personal_spendable_balance`.
- `TC-F02-06`: Given quỹ 300.000, When rút 100.000 về tiền cá nhân, Then `physical` không đổi, quỹ = 200.000, `personal_spendable` tăng đúng 100.000.
- `TC-F02-07`: Given quỹ 300.000 nằm trong Tiền mặt, When chuyển nơi giữ sang Ngân hàng A, Then Tiền mặt −300.000, Ngân hàng A +300.000, `personal_spendable` của cả hai nguồn không đổi, `storage_source_id` đã đổi; When giả lập lỗi giữa transaction, Then cả hai số dư và `storage_source_id` đều không đổi.
- `TC-F02-08`: Given Tiền mặt có quỹ 200.000 và số dư vật lý 200.000, When ẩn nguồn Tiền mặt, Then bị chặn với thông báo chuyển quỹ trước.
- `TC-F02-09`: Given quỹ còn 50.000, When lưu trữ quỹ, Then bị chặn; When rút hết về tiền cá nhân rồi lưu trữ, Then thành công và `locked_fund_balance(S) = 0`.
- `TC-F02-10`: Given 3 quỹ trong cùng một nguồn, When xem màn hình nguồn, Then thấy đủ 3 quỹ và `locked_fund_balance(S)` bằng tổng 3 số dư quỹ.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F02-01`…`TC-F02-10` + regression `TC-F01-*`.
- Với 200 thao tác quỹ ngẫu nhiên: `fund_balance >= 0`, `personal_spendable >= 0`, `Σ fund_delta` khớp số dư từng quỹ, không có thao tác quỹ nào làm đổi Thu/Chi.
- Không có API nào ghi trực tiếp `fund_balance`.

---

### F03 — Giao dịch Thu / Chi / Chuyển

#### 1. Phạm vi & Ranh giới

**Làm:** tạo, sửa, xóa mềm, khôi phục giao dịch thu/chi/chuyển; đánh cờ chi phí chạy xe; gắn `during_session_id` khi ghi trong lúc phiên chạy; sinh bút toán; cung cấp engine báo cáo chuẩn (tổng thu/chi theo ngày, theo khoảng, theo tag) cho mọi module khác dùng lại.

**Không đụng:** tạo/sửa nguồn tiền (F01); quỹ (F02); tag (F04); nợ (F05); phiên (F06); đối soát (F07). Không sửa giao dịch do F05/F06 tạo (G09). Không xóa cứng.

#### 2. Phụ thuộc

`F01` (nguồn, `physical_balance`), `F02` (`personal_spendable_balance`, `locked_fund_balance`). `F04` chỉ để kiểm tra `tag_id` hợp lệ — nếu chưa xong, cho phép `tag_id = NULL`.

#### 3. Quy tắc nghiệp vụ & Công thức

**Kiểm tra nguồn khi chi tiền** (dùng chung cho chi, chuyển khoản, cho vay):

```
spendable = F02.personal_spendable_balance(sourceId)
nếu amount > spendable:
    nếu app_settings.allow_spend_locked_funds = 1 và người dùng xác nhận chủ động:
        chỉ kiểm tra G07 trên physical_balance
    ngược lại → lỗi "Số tiền vượt quá tiền cá nhân khả dụng (tiền quỹ không được tính)."
```

**Tạo giao dịch** `addEntry(kind, name, amount, sourceId, destinationId?, tagId?, photoUri?, businessDay, isVehicleCost?, duringSessionId?, incomeType?, isDebtPrincipal?, sessionId?)`:

`incomeType` (`hub_payout`, `debt_payment`) và `isDebtPrincipal` chỉ dành cho `F05`/`F06` gọi nội bộ; giao diện người dùng không được đặt hai giá trị này. `sessionId` chỉ dành cho `F06` (tiền ca Hub).

```
name = trim(name); rỗng → "Hãy nhập tên giao dịch."
amount phải là số nguyên và > 0 → "Số tiền phải lớn hơn 0."
businessDay phải là ngày hợp lệ, không ở tương lai → "Ngày ghi sổ không hợp lệ."
sourceId phải là nguồn đang hoạt động (chưa ẩn)
kind = transfer:
    destinationId bắt buộc, phải là nguồn đang hoạt động, và != sourceId → "Hai nguồn chuyển tiền phải khác nhau."
    tagId = NULL; isVehicleCost = 0; kiểm tra nguồn gửi đủ tiền (mục kiểm tra nguồn ở trên)
kind = expense:
    kiểm tra nguồn đủ tiền; tagId thuộc flow expense
    income_type = NULL
    isVehicleCost chỉ được 1 khi có duringSessionId hoặc do người dùng bật
kind = income:
    không kiểm tra âm ở nguồn nhận; tagId thuộc flow income
    income_type mặc định 'manual'; nếu chọn loại Part-time trực tiếp thì 'parttime_direct'
    isVehicleCost = 0

BẮT ĐẦU TRANSACTION
  INSERT entries(...)
  expense : INSERT posting(sourceId, -amount, reason='entry', entry_id)
  income  : INSERT posting(sourceId, +amount, reason='entry', entry_id)
  transfer: INSERT posting(sourceId, -amount); INSERT posting(destinationId, +amount)
  INSERT audit_events(action='create', amount_after=amount)
COMMIT
```

Kiểm tra số dư phải nằm **trong** transaction (đọc lại số dư ngay trước khi ghi) để tránh hai thao tác đồng thời cùng vượt hạn mức.

**Ghi bổ sung chi/thu cá nhân trong phiên** — chính là `addEntry` với `duringSessionId`:

```
phiên phải đang active
sourceId phải nằm trong session_sources của phiên đó
INSERT entries(... during_session_id = sessionId ...); ghi posting ngay lập tức
```

Giao dịch này **sửa/xóa được** từ `F03` khi phiên còn `active` (G09 ngoại lệ); `F06` tính lại bảng đối chứng live. Khi phiên đã `completed`, việc sửa/xóa bị chặn: "Phiên đã chốt. Hãy dùng chức năng sửa số dư cuối ca của phiên."

**Sửa giao dịch** `updateEntry(id, ...)`:

```
entry = lấy theo id; không có → "Giao dịch không tồn tại."
entry.deleted_at != NULL → "Giao dịch đã nằm trong thùng rác."
entry.session_id IS NOT NULL HOẶC entry.debt_movement_id IS NOT NULL
    HOẶC income_type IN ('hub_payout','debt_payment')
    → "Giao dịch này chỉ sửa được ở màn hình tương ứng." (G09)
validate dữ liệu mới như khi tạo
BẮT ĐẦU TRANSACTION
  với mỗi posting của entry: INSERT posting(delta = -posting.delta, reason='entry_reversal',
                                            reverses_posting_id = posting.id, entry_id = entry.id)
  INSERT các posting mới theo kind/amount mới (kiểm tra nguồn với số dư đã tính cả bút toán đảo)
  UPDATE entries SET name, amount, source_id, destination_source_id, tag_id, photo_uri,
                     is_vehicle_cost, business_day
  INSERT audit_events(action='update', amount_before, amount_after)
COMMIT
```

Sửa giao dịch quá khứ: **được phép**, nhưng bắt buộc ghi audit. Giao dịch có `during_session_id` của phiên đã chốt thì bị chặn sửa/xóa (xem trên): phải dùng `F06.resettleSession`.

**Xóa mềm** `moveEntryToTrash(id)`:

```
chặn như G09 (giao dịch của nợ/phiên) → "Giao dịch này chỉ xóa được ở màn hình tương ứng."
chặn nếu entry.during_session_id thuộc phiên đã completed → "Phiên đã chốt. Hãy dùng chức năng sửa số dư cuối ca của phiên."
chưa xóa → BẮT ĐẦU TRANSACTION
  INSERT posting đảo cho mọi posting của entry
  UPDATE entries SET deleted_at = now
  INSERT audit_events(action='delete')
COMMIT
```

**Khôi phục** `restoreEntry(id)`:

```
chỉ khi deleted_at != NULL
nếu tag_id đang trỏ tag đã lưu trữ → gán tag mặc định của flow trước khi khôi phục
BẮT ĐẦU TRANSACTION
  INSERT posting đảo của các posting đảo (tức áp lại bút toán gốc), kiểm tra nguồn
  UPDATE entries SET deleted_at = NULL
  INSERT audit_events(action='restore')
COMMIT
```

**Không có xóa vĩnh viễn.** Giao dịch trong thùng rác chỉ khôi phục được (G05). Lý do: posting là append-only và khóa ngoại `ledger_postings.entry_id` chặn xóa dòng entry còn posting.

**Engine báo cáo chuẩn (G08, G20) — định nghĩa duy nhất:**

```
reportTotals(filter) =
    count        = COUNT(entries thỏa filter)     // dùng cho "Số giao dịch"
    totalIncome  = Σ amount WHERE kind='income'
    totalExpense = Σ amount WHERE kind='expense'
    net          = totalIncome − totalExpense

filter mặc định: deleted_at IS NULL, business_day trong [fromDay, toDay]
loại trừ khỏi totalIncome/totalExpense: kind='transfer' và entries.is_debt_principal = 1
    (trả nợ gốc). Các bản ghi không phải entries (fund_operations, balance_adjustments,
    debt_movements, posting reconcile/session_settlement) đương nhiên không vào tổng vì
    engine chỉ đọc bảng entries.

sumByDay(kind, fromDay, toDay) = nhóm reportTotals theo business_day
todayTotals(today) = reportTotals({fromDay = toDay = today})
```

`transfer` **không** được tính vào thu hay chi (chỉ đổi chỗ tiền giữa hai nguồn).

#### 4. Bất biến bắt buộc

- Với mỗi entry chưa xóa: tổng delta của các posting còn hiệu lực đúng bằng tác động của `kind` và `amount` hiện tại. "Còn hiệu lực" = posting gốc chưa bị đảo, cộng posting đảo của posting đảo (khôi phục).
- Không tồn tại entry chưa xóa mà không có posting, trừ entry có `is_non_cash = 1` (do `F05` tạo, xem `F05`).
- Tổng số dư vật lý thay đổi đúng bằng `+income − expense` của giao dịch mới có `is_non_cash = 0` (transfer và non-cash làm tổng không đổi).
- `physical_balance >= 0` với nguồn không cho âm, sau mọi thao tác.
- `personal_spendable_balance(S) >= 0` sau mọi giao dịch chi/chuyển/cho vay, trừ khi bật `allow_spend_locked_funds`.
- Mọi entry có `deleted_at != NULL` đều có bút toán đảo đầy đủ.
- Hai giao dịch cùng `id` không thể tạo hai lần (không nhân đôi tiền khi bấm lưu hai lần).
- `reportTotals` chỉ có một cài đặt, dùng chung cho Home, Lịch, Thống kê tag và Tìm kiếm.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F03-01`: Given nguồn Tiền mặt 1.000.000, When chi 200.000 ngày hôm nay, Then số dư = 800.000, `expense` hôm nay = 200.000, có 1 audit.
- `TC-F03-02`: Given nguồn Tiền mặt 1.000.000, When thu 300.000, Then số dư = 1.300.000 và `income` hôm nay = 300.000.
- `TC-F03-03`: Given Tiền mặt 1.000.000 và Bank 0, When chuyển 400.000 từ Tiền mặt sang Bank, Then Tiền mặt = 600.000, Bank = 400.000, tổng thu/chi hôm nay không đổi.
- `TC-F03-04`: Given Tiền mặt 100.000, When chi 150.000, Then báo lỗi "không đủ tiền" và không có entry, không có posting.
- `TC-F03-05`: Given Tiền mặt 1.000.000 trong đó quỹ giữ 900.000 (`personal_spendable = 100.000`), When chi 200.000, Then bị chặn vì vượt tiền cá nhân; When bật `allow_spend_locked_funds` và xác nhận, Then cho ghi và `locked_fund_balance` vẫn 900.000.
- `TC-F03-06`: Given chuyển khoản chọn cùng một nguồn, When lưu, Then báo lỗi và không ghi gì.
- `TC-F03-07`: Given số tiền 0 hoặc -5.000 hoặc 12.500, When lưu, Then bị từ chối ở cả ba trường hợp.
- `TC-F03-08`: Given giao dịch chi 200.000 của tháng trước, When sửa thành 250.000, Then số dư giảm thêm đúng 50.000, có 1 posting đảo + 1 posting mới, có audit `update` ghi 200.000 → 250.000.
- `TC-F03-09`: Given giao dịch đã xóa mềm, When khôi phục, Then số dư trở lại như trước khi xóa và không có posting trùng; When xóa lần hai cùng giao dịch, Then bị chặn.
- `TC-F03-10`: Given giao dịch có `session_id`, When sửa hoặc xóa từ F03, Then bị chặn với thông báo trỏ sang màn hình phiên.
- `TC-F03-11`: Given phiên đang chạy, When ghi chi 50.000 có `during_session_id` và cờ chi phí chạy xe, Then số dư nguồn giảm ngay 50.000, giao dịch sửa được từ F03, và bảng đối chứng của phiên thấy khoản chi này.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F03-01`…`TC-F03-11` và toàn bộ `TC-F01-*`, `TC-F02-*`.
- Kiểm tra bất biến: với 1.000 giao dịch ngẫu nhiên (thu/chi/chuyển/sửa/xóa/khôi phục), `Σ balance` luôn bằng `Σ posting`, không có nguồn không cho âm bị âm, không có nguồn bị chi vào tiền quỹ khi cài đặt chặn.
- Không có đường code nào ghi số dư ngoài `ledger_postings`.

---

### F04 — Tag & Phân loại

#### 1. Phạm vi & Ranh giới

**Làm:** tạo, đổi tên/màu, lưu trữ tag; gán tag mặc định khi xóa; thống kê chi/thu theo tag; danh sách giao dịch theo tag.

**Không đụng:** số dư, posting, giao dịch (không sửa `amount`, `kind`, `source_id`). Chỉ cập nhật `entries.tag_id` đúng một lần khi lưu trữ tag.

#### 2. Phụ thuộc

`F03` (đọc giao dịch để thống kê và gán lại tag). Không phụ thuộc F01.

#### 3. Quy tắc nghiệp vụ & Công thức

**Tạo tag** `createTag(name, flow, color)`:

```
name = trim(name); rỗng → "Hãy nhập tên tag."
flow ∈ {expense, income}
trùng (name, flow) không phân biệt hoa thường → "Tag \"X\" đã tồn tại."
color phải là mã hex hợp lệ
INSERT tags(is_default = 0, is_archived = 0)
```

**Sửa tag**: đổi tên/màu; áp dụng cùng kiểm tra trùng. Tag mặc định được đổi tên và màu.

**Lưu trữ tag** `archiveTag(id)` — cơ chế xóa **duy nhất**:

```
chặn nếu id ∈ {tag_exp_other, tag_inc_other, tag_exp_debt, tag_inc_debt} → "Không thể xóa tag hệ thống."
fallback = tag_exp_other (flow expense) hoặc tag_inc_other (flow income)
BẮT ĐẦU TRANSACTION
  UPDATE entries SET tag_id = fallback
      WHERE tag_id = id AND deleted_at IS NULL AND kind phù hợp với flow của tag
  nếu còn entry khác flow trỏ tới tag (dữ liệu bất thường) → rollback, báo lỗi dữ liệu
  UPDATE tags SET is_archived = 1
  INSERT audit_events(action='archive_tag')
COMMIT
```

Không dùng `ON DELETE SET NULL`. Không xóa cứng tag (G05). `entries.tag_id` không bao giờ trỏ tới tag đã lưu trữ sau thao tác này.

**Seed tag mặc định** (giữ nguyên bản cũ, thêm một tag chi phí chạy xe):

| id | Tên | flow | Màu | is_default |
|---|---|---|---|---|
| `tag_exp_food` | Ăn uống | expense | `#F97316` | 0 |
| `tag_exp_fuel` | Xăng xe | expense | `#EAB308` | 0 |
| `tag_exp_vehicle` | Chi phí chạy xe | expense | `#0EA5E9` | 0 |
| `tag_exp_other` | Khác | expense | `#94A3B8` | 1 |
| `tag_exp_debt` | Trả nợ | expense | `#EF4444` | 0 |
| `tag_inc_salary` | Lương / Thưởng | income | `#22C55E` | 0 |
| `tag_inc_other` | Khác | income | `#94A3B8` | 1 |
| `tag_inc_debt` | Nhận trả nợ | income | `#3B82F6` | 0 |

Ràng buộc bất biến: mỗi flow có **đúng một** tag mặc định — `tag_exp_other` (expense) và `tag_inc_other` (income). Hai tag này là nơi gán lại khi lưu trữ tag khác và **không được lưu trữ**. `tag_exp_debt` và `tag_inc_debt` là tag hệ thống do `F05` dùng, cũng không được lưu trữ; chúng vẫn hiện trong thống kê tag cho phần xóa nợ.

**Thống kê theo tag** `tagStats(flow, fromDay, toDay)`:

```
với mỗi tag đang hoạt động của flow:
    total = Σ entries.amount, count = COUNT(*)
    WHERE kind khớp flow, deleted_at IS NULL, is_debt_principal = 0,
          business_day BETWEEN fromDay AND toDay, tag_id = tag.id
entry có tag_id = NULL hoặc tag đã lưu trữ: gộp vào nhóm "Khác" của flow
sắp xếp tổng giảm dần
filterTotal = Σ total của tất cả nhóm
```

"Khác" trong thống kê là **một nhóm duy nhất** gồm tag `*_other` cộng mọi entry không có tag. `listEntriesByTag('other')` phải dùng đúng định nghĩa này để số liệu khớp danh sách (sửa lỗi bản cũ 5.9).

Entry có `is_debt_principal = 1` bị loại khỏi mọi nhóm (G19), nên `tag_exp_debt`/`tag_inc_debt` chỉ còn phần xóa nợ trong thống kê.

**Bộ lọc thời gian chuẩn** (một cài đặt dùng chung cho mọi module):

| Preset | Khoảng |
|---|---|
| `today` | hôm nay … hôm nay |
| `7d` | hôm nay − 6 … hôm nay |
| `14d` | hôm nay − 13 … hôm nay |
| `month` | ngày 1 của tháng hiện tại … hôm nay |
| `lastMonth` | ngày 1 … ngày cuối của tháng trước |
| `custom` | người dùng chọn `fromDay` ≤ `toDay` |

#### 4. Bất biến bắt buộc

- Mọi `entries.tag_id` khác NULL của entry **chưa xóa** trỏ tới tag `is_archived = 0` có `flow` khớp `kind`. Entry trong thùng rác được giữ tag cũ; khi khôi phục phải gán lại tag mặc định nếu tag đó đã lưu trữ.
- Tồn tại đúng một tag `is_default = 1` cho mỗi flow.
- `Σ tagStats.total = reportTotals(flow, from, to).total` (không lệch một đồng); cả hai cùng loại `is_debt_principal = 1`.
- Không có tag trùng `(name, flow)`.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F04-01`: Given DB mới, When khởi tạo, Then có đúng 8 tag seed và đúng 1 tag `is_default` cho mỗi flow (expense: `tag_exp_other`; income: `tag_inc_other`).
- `TC-F04-02`: Given đã có tag "Ăn uống" flow expense, When tạo "ăn uống" cùng flow, Then báo lỗi trùng.
- `TC-F04-03`: Given tag "Cà phê" (expense) đang gắn 3 giao dịch, When lưu trữ tag, Then 3 giao dịch chuyển sang `tag_exp_other`, tag bị đánh dấu lưu trữ, không có entry mồ côi.
- `TC-F04-04`: Given tag mặc định "Khác", When xóa, Then bị chặn.
- `TC-F04-05`: Given 10 giao dịch chi trong 7 ngày (3 không tag, 7 có tag), When `tagStats('expense', 7d)`, Then tổng các nhóm = tổng chi 7 ngày và nhóm "Khác" gồm đúng 3 giao dịch không tag.
- `TC-F04-06`: Given tag expense "Cà phê" bị lưu trữ, When mở danh sách giao dịch của nó, Then danh sách rỗng và số liệu thống kê không còn nhóm này.
- `TC-F04-07`: Given preset `month` vào ngày 10, When lọc, Then khoảng là ngày 1 đến ngày 10 (không phải hết tháng).
- `TC-F04-08`: Given giao dịch thu, When gán tag expense, Then bị chặn vì sai flow.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F04-*` và regression `TC-F01-*`, `TC-F02-*`, `TC-F03-*`.
- Kiểm tra: sau khi lưu trữ mọi tag không mặc định, `Σ tagStats` vẫn bằng tổng thu/chi của F03.

---

### F05 — Nợ / Cho vay / Bù trừ công nợ

#### 1. Phạm vi & Ranh giới

**Làm:** quản lý đối tượng nợ; mở khoản phải thu / phải trả (có hoặc không gắn nguồn tiền); trả hộ / chia hóa đơn nhóm; mua thiếu (không đi qua nguồn tiền); trả nợ nhiều lần từ nhiều nguồn; bù trừ công nợ cùng một người; xóa nợ (write-off); hủy khoản nợ; xem công nợ ròng theo từng người và theo hạn trả.

**Không đụng:** sửa số dư trực tiếp (chỉ qua posting do F05 tạo); sửa nguồn tiền; sửa tag; sửa giao dịch không do F05 tạo; sửa phiên.

#### 2. Phụ thuộc

`F01` (nguồn tiền, số dư), `F02` (`personal_spendable_balance`), `F03` (tạo giao dịch thu/chi), `F04` (tag `tag_inc_debt` / `tag_exp_debt`).

#### 3. Quy tắc nghiệp vụ & Công thức

**Công thức công nợ:**

```
remaining(debt) = original_amount − Σ payment − Σ offset − Σ writeoff   (của chính khoản đó)
total_receivable = Σ remaining(debt) với direction='receivable' và status='active'
total_payable    = Σ remaining(debt) với direction='payable'    và status='active'
net_worth        = total_personal_cash + total_receivable − total_payable
net_by_person(c) = Σ remaining('receivable') − Σ remaining('payable')   của đối tượng c
    > 0 → hiển thị "<tên> còn nợ ròng <số tiền>"
    < 0 → hiển thị "Mình còn nợ <tên> <|số tiền|>"
```

**Tạo đối tượng nợ** `createCounterparty(name, note?)`: tên trim khác rỗng, không trùng (không phân biệt hoa thường) với đối tượng chưa xóa.

**Mở khoản nợ** `createDebt(direction, counterpartyId, amount, openedDay, note?, sourceId?, dueDate?)`:

```
direction ∈ {receivable, payable}
counterparty phải tồn tại
amount nguyên > 0 → "Số tiền phải lớn hơn 0."
openedDay hợp lệ; dueDate NULL hoặc >= openedDay; sourceId NULL hoặc là nguồn đang hoạt động
BẮT ĐẦU TRANSACTION
  INSERT debts(original_amount = remaining_amount = amount, status='active')
  INSERT debt_movements(kind='opening', amount, source_id = sourceId, business_day = openedDay)
  nếu sourceId != NULL:
      receivable → posting(sourceId, -amount, reason='debt')   // cho vay: tiền ra; kiểm tra G16/G07
      payable    → posting(sourceId, +amount, reason='debt')   // đi vay: tiền vào
  INSERT audit_events(action='create_debt')
COMMIT
```

Không gắn nguồn: chỉ ghi sổ nợ, không đổi số dư (khoản nghĩa vụ thuần).

**Trả hộ / Chia hóa đơn nhóm** `splitBill(totalAmount, ownShare, sourceId, debtors[{counterpartyId, amount}], tagId, businessDay)`:

```
Σ debtors.amount + ownShare = totalAmount; totalAmount > 0; ownShare >= 0
BẮT ĐẦU TRANSACTION
  entry = F03.addEntry(expense, "Trả hộ nhóm", ownShare, sourceId, tagId, businessDay)  // nếu ownShare > 0
  posting(sourceId, -(totalAmount − ownShare), reason='debt')   // phần ứng hộ, kiểm tra G16/G07
  với mỗi debtor: INSERT debts(receivable, remaining = amount); INSERT debt_movements(kind='opening', amount)
  INSERT audit_events(action='create_debt', summary = "Trả hộ nhóm")
COMMIT
```

Tổng tiền ra khỏi nguồn đúng `totalAmount`; Chi tiêu cá nhân chỉ `ownShare` (không bị tính oan cả hóa đơn).

**Mua thiếu / Người khác trả hộ** `createNonCashPayable(amount, counterpartyId, businessDay, tagId, name?)`:

```
BẮT ĐẦU TRANSACTION
  INSERT debts(payable, remaining = amount)
  INSERT debt_movements(kind='opening', amount, source_id=NULL)
  INSERT entries(kind='expense', amount, source_id=NULL, is_non_cash=1, tag_id, business_day,
                 debt_movement_id = movement.id)
  // KHÔNG sinh posting: chưa có tiền nào rời nguồn
  audit
COMMIT
```

Kết quả: Chi tiêu tăng đúng `amount`, số dư nguồn **không đổi**, phải trả tăng `amount`.

**Ghi nhận trả nợ** `recordDebtPayment(debtId, amount, sourceId, businessDay)`:

```
debt.status != 'active' → "Khoản nợ này đã tất toán."
amount nguyên > 0
amount > debt.remaining_amount → "Số tiền trả không được lớn hơn số còn nợ."
sourceId bắt buộc (mọi lần trả nợ phải qua một nguồn tiền)
BẮT ĐẦU TRANSACTION
  nếu direction = receivable:  // người khác trả mình
      entry = F03.addEntry(income, "Nhận trả nợ · <tên>", amount, sourceId,
                           tag_inc_debt, income_type='debt_payment', isDebtPrincipal=1)
  nếu direction = payable:     // mình trả nợ
      entry = F03.addEntry(expense, "Trả nợ · <tên>", amount, sourceId,
                           tag_exp_debt, isDebtPrincipal=1)
  INSERT debt_movements(kind='payment', amount, source_id, entry_id)
  UPDATE debts SET remaining_amount = remaining_amount - amount
  nếu remaining_amount = 0: status = 'settled', closed_at = now
  INSERT audit_events(action='debt_payment', amount_before, amount_after)
  // Gắn entry.debt_movement_id = movement.id trong cùng transaction
COMMIT
```

**Sửa một lần trả nợ** `correctDebtPayment(movementId, newAmount, newSourceId, newDay)`:

```
chỉ khi khoản nợ còn active, hoặc vừa settled do chính lần trả này
newAmount nguyên > 0; newAmount <= remaining_amount + amount_cũ
BẮT ĐẦU TRANSACTION
  xóa mềm entry cũ bằng thủ tục nội bộ F05 (đảo bút toán + deleted_at = now, giữ audit;
  không gọi F03.moveEntryToTrash vì G09 chặn entry có debt_movement_id)
  UPDATE debts SET remaining_amount = remaining_amount + amount_cũ
  gọi recordDebtPayment(debtId, newAmount, newSourceId, newDay)   // trong cùng transaction
  audit('debt_payment_update', amount_before, amount_after)
COMMIT
```

Nếu khoản nợ đã có nhiều lần trả và cần làm lại toàn bộ, hủy từng lần bằng `correctDebtPayment` tương ứng.

**Bù trừ công nợ cùng một người** `offsetDebts(counterpartyId, amount, businessDay)`:

```
amount nguyên > 0
phải có ít nhất 1 khoản receivable active và 1 khoản payable active của cùng đối tượng
amount ≤ min(Σ remaining receivable, Σ remaining payable) → nếu không: "Số tiền bù trừ vượt quá công nợ của hai bên."
BẮT ĐẦU TRANSACTION
  groupId = sinh mới
  phân bổ amount lần lượt vào các khoản receivable (mới nhất trước):
      INSERT debt_movements(kind='offset', amount_phần, offset_group_id=groupId)
      remaining_amount -= amount_phần
  phân bổ tương tự cho các khoản payable (cùng thứ tự: mở sớm nhất trước)
  // KHÔNG sinh posting, KHÔNG đi qua nguồn tiền (G19)
  audit('debt_offset')
COMMIT
```

Kết quả: `total_receivable` và `total_payable` cùng giảm `amount`; `total_personal_cash` không đổi; `net_worth` không đổi.

**Xóa nợ / Xóa phần lẻ** `writeOffDebt(debtId, amount, businessDay, note?)`:

```
chỉ khi status='active' hoặc khoản còn lại > 0
amount nguyên > 0; amount ≤ remaining_amount
BẮT ĐẦU TRANSACTION
  INSERT debt_movements(kind='writeoff', amount, business_day)
  nếu direction = receivable:   // mình cho luôn phần còn lại
      INSERT entries(kind='expense', name="Xóa nợ · <tên>", amount, source_id=NULL,
                     is_non_cash=1, tag_id=tag_exp_debt, business_day,
                     debt_movement_id = movement.id)
  nếu direction = payable:      // người kia cho mình luôn
      INSERT entries(kind='income', name="Xóa nợ · <tên>", amount, source_id=NULL,
                     is_non_cash=1, tag_id=tag_inc_debt, business_day,
                     debt_movement_id = movement.id)
  remaining_amount -= amount; nếu = 0: status='settled', closed_at=now
  audit('debt_writeoff')
COMMIT
```

Không đổi số dư vật lý. Giữ đúng `net_worth`: xóa phải thu ghi chi phí, xóa phải trả ghi thu nhập.

**Hủy khoản nợ** `cancelDebt(debtId, reason)`:

```
chỉ khi status='active' và chưa có payment/offset/writeoff nào
chỉ khi khoản nợ được mở bằng createDebt có sourceId (đọc source_id của movement 'opening')
    → nợ tạo bởi splitBill hoặc createNonCashPayable không hủy được, phải dùng writeOffDebt
BẮT ĐẦU TRANSACTION
  INSERT debt_movements(kind='cancel', amount = remaining_amount)
  nếu mở nợ có sourceId: posting đảo của posting opening (reason='debt', reverses_posting_id = posting gốc)
  debts.status='cancelled', closed_at=now
  audit
COMMIT
```

Đã có payment/offset/writeoff thì không hủy được; phải xử lý từng phần trước.

**Danh sách & lọc:**

```
listDebts({direction?, status?, counterpartyId?, dueBefore?, overdueOnly?})
  overdueOnly = status='active' AND due_date < hôm nay
listByCounterparty() → mỗi người: tổng phải thu, tổng phải trả, nợ ròng, danh sách khoản
```

#### 4. Bất biến bắt buộc

- `remaining_amount = original − Σ payment − Σ offset − Σ writeoff`, luôn đúng; `remaining >= 0`.
- `status='active'` ⇒ `remaining > 0`; `status='settled'` ⇔ `remaining = 0`; `status='cancelled'` không tính vào `total_receivable`/`total_payable`.
- Mỗi `debt_movements(kind='payment')` có đúng một entry trỏ `debt_movement_id` về nó (income hoặc expense) và ngược lại; entry đó có `is_debt_principal = 1`.
- Mỗi lần `offset` ghép đúng một cặp movement cùng `offset_group_id`, tổng hai bên bằng nhau.
- Không có thao tác nợ nào làm đổi `total_personal_cash` sai quy tắc: mở/trả nợ đổi tiền và công nợ cùng lượng; offset không đổi tiền; writeoff không đổi tiền nhưng đổi thu/chi đúng hướng.
- `net_worth` không đổi khi mở nợ, trả nợ, bù trừ; chỉ đổi khi xóa nợ (đúng bằng phần xóa).
- Khoản nợ đã có giao dịch thì không hủy được.
- Không có giao dịch nợ nào bị sửa/xóa từ `F03` (G09).

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F05-01`: Given Tiền mặt 1.000.000, When cho vay 300.000 có gắn nguồn, Then Tiền mặt = 700.000, phải thu = 300.000, `net_worth` không đổi.
- `TC-F05-02`: Given khoản `payable` 500.000 không gắn nguồn, When tạo, Then số dư các nguồn không đổi và `remaining = 500.000`.
- `TC-F05-03`: Given hóa đơn 500.000, mình ăn 100.000, An nợ 200.000, Bình nợ 200.000, When chia hóa đơn từ Ngân hàng A, Then Bank A −500.000, Chi tiêu cá nhân +100.000, có 2 khoản phải thu 200.000, `net_worth` không đổi.
- `TC-F05-04`: Given bạn trả hộ bữa ăn 50.000, When ghi mua thiếu, Then Chi tiêu +50.000, số dư mọi nguồn không đổi, phải trả +50.000.
- `TC-F05-05`: Given nợ phải thu 300.000, When ghi nhận trả 100.000, Then Tiền mặt +100.000, remaining = 200.000, có 1 entry income `debt_payment` và 1 movement; When trả tiếp 250.000, Then báo lỗi và không đổi gì.
- `TC-F05-06`: Given nợ còn 50.000, When trả đúng 50.000, Then `status = settled`; When trả thêm 1 đồng, Then báo lỗi "đã tất toán".
- `TC-F05-07`: Given nợ `payable` có gắn nguồn 500.000, When trả 200.000 từ nguồn không đủ tiền, Then báo lỗi và rollback toàn bộ (không movement, không đổi nợ, không đổi số dư).
- `TC-F05-08`: Given nợ active mở có gắn nguồn và chưa có giao dịch, When hủy, Then số dư nguồn về như trước khi mở nợ và `status = cancelled`; Given nợ tạo bởi chia hóa đơn, When hủy, Then bị chặn và phải dùng xóa nợ.
- `TC-F05-09`: Given A nợ mình 150.000 và mình nợ A 60.000, When bù trừ 60.000, Then phải thu còn 90.000, phải trả còn 0, số dư mọi nguồn không đổi, `net_worth` không đổi, có 1 cặp movement `offset` cùng nhóm.
- `TC-F05-10`: Given nợ phải thu 90.000 còn 5.000, When xóa nợ 5.000, Then Chi tiêu +5.000, phải thu = 0, `status = settled`; Given nợ phải trả 20.000, When xóa nợ, Then Thu nhập +20.000.
- `TC-F05-11`: Given ba khoản nợ của cùng một người, When xem màn hình đối tượng, Then nợ ròng hiển thị đúng phép trừ và có lọc "quá hạn" theo `due_date`.
- `TC-F05-12`: Given entry `debt_payment`, When sửa hoặc xóa từ `F03`, Then bị chặn; When sửa từ `F05` bằng cách đảo và ghi lại, Then số dư và công nợ khớp.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F05-*` + regression `F01`–`F04`.
- Sau 200 thao tác nợ ngẫu nhiên (mở/trả/offset/writeoff/cancel): `remaining` luôn khớp công thức, không âm, `Σ receivable − Σ payable` luôn khớp, và phương trình `net_worth` đúng sau mỗi bước.

---

### F06 — Phiên chạy ShopeeFood / SPF / Ca Hub

#### 1. Phạm vi & Ranh giới

**Làm:** mở phiên; tự thêm Ví SPF; thêm nguồn phát sinh giữa phiên; ghi nhật ký đơn/nhóm đơn (Hub, Part-time); ghi bổ sung chi/thu cá nhân trong phiên; chốt phiên và đối chứng số dư; quản lý tiền ca Hub chờ và xác nhận; sửa số dư cuối ca của phiên đã chốt; hủy phiên đang chạy; báo cáo thu nhập gộp/ròng SPF.

**Không đụng:** sửa nguồn tiền; sửa tag; xóa cứng giao dịch; sửa giao dịch cá nhân không thuộc phiên; đổi `allow_negative` của nguồn.

#### 2. Phụ thuộc

`F01` (nguồn, `physical_balance`, nguồn SPF), `F02` (`personal_spendable`), `F03` (giao dịch thu/chi và engine báo cáo), `F04` (tag `tag_inc_other`). `F05` chỉ để tạo khoản phải thu "ShopeeFood – Hoàn đơn" (Phát sinh 4). Không phụ thuộc `F07`: `F06` tự ghi posting kết toán riêng của phiên.

#### 3. Quy tắc nghiệp vụ & Công thức

Thuật ngữ:

- **SPF**: Ví tài xế **ShopeeFood** — một nguồn tiền hệ thống đặc biệt dùng khi chạy giao hàng.
- **Hub**: **Ca làm đăng ký** trong ShopeeFood. Tiền công ca Hub không cộng ngay khi kết thúc ca, mà sáng hôm sau ShopeeFood mới cộng vào Ví SPF.
- **Phiên**: một ca chạy có ứng tiền/thu hộ COD làm xáo trộn nhiều nguồn tiền, chốt bằng đối chứng đếm tiền cuối phiên.
- **Part-time trực tiếp**: chạy đơn lẻ/đơn ghép không mở phiên; tiền cộng ngay vào Ví SPF qua giao dịch thu nhập thường.

**Mở phiên** `startSession(sourceIds[], startTime)`:

```
SPF luôn được thêm vào danh sách nguồn, không cho bỏ chọn
các nguồn khác phải đang hoạt động
BẮT ĐẦU TRANSACTION
  nếu tồn tại phiên status='active' → lỗi "Đang có một phiên chưa kết thúc." (DB unique index, G13)
  INSERT work_sessions(status='active', started_at = startTime, hub_status='none')
  với mỗi nguồn: INSERT session_sources(opening_balance = physical_balance(nguồn))
  audit('open_session')
COMMIT
```

`business_day` của phiên = ngày địa phương của `started_at` (G11). Không cắt phiên khi qua 00:00.

**Thêm nguồn phát sinh giữa phiên** `addSessionSource(sessionId, sourceId)`:

```
phiên active; nguồn đang hoạt động và chưa có trong phiên
BẮT ĐẦU TRANSACTION
  INSERT session_sources(opening_balance = physical_balance(sourceId) tại thời điểm thêm)
  audit
COMMIT
```

Dùng khi khách chuyển khoản vào nguồn chưa đăng ký. Nguồn mới được tính vào bảng đối chứng từ mốc hiện tại.

**Ghi nhật ký đơn / nhóm đơn** `addSessionOrder(sessionId, orderType, expectedFee, orderRef?, orderCount, note?)`:

```
phiên active; orderType ∈ {hub, parttime}; expectedFee nguyên > 0; orderCount ∈ 1..5
INSERT session_orders(...)
// KHÔNG sinh bút toán, KHÔNG cộng tiền (chống đếm hai lần)
```

`deleteSessionOrder(orderId)` xóa mềm, chỉ khi phiên active.

**Ghi bổ sung chi/thu cá nhân trong phiên** `addDuringSessionEntry(...)`:

```
gọi F03.addEntry(..., duringSessionId = sessionId)
// ghi posting ngay lập tức; số dư vật lý đổi ngay; bảng đối chứng tính lại live
 hỗ trợ cờ is_vehicle_cost cho xăng xe / gửi xe / sửa xe
```

Màn hình chốt phiên **bắt buộc** có lối tắt "+ Ghi bổ sung chi/thu cá nhân" và tính lại bảng đối chứng ngay trước khi xác nhận.

**Boom hàng / Ứng tiền bị giam** (Phát sinh 4): dùng `F05.createDebt(receivable, "ShopeeFood", amount, sourceId)` — tiền ứng ra khỏi nguồn và thành khoản phải thu, nên bảng đối chứng không báo hụt ảo. Khi SPF hoàn tiền: `F05.recordDebtPayment`.

**Bảng đối chứng và Chốt phiên** `closeSession(sessionId, actualBalances{sourceId: int}, hubExpectedAmount?)`:

```
phiên phải active
sessionDay = ngày địa phương của started_at (G11)
với mỗi nguồn s trong session_sources:
    app(s)    = physical_balance(s)        // ngay trước khi chốt, đã gồm mọi giao dịch trong phiên
    actual(s) = actualBalances[s] ?? app(s)
    chặn nếu actual(s) < 0 và allow_negative = 0 → "Số dư thực tế không được âm."
    delta(s)  = actual(s) − app(s)

realized_session_income  = Σ delta(s)                        // thu nhập thực nhận trong phiên
parttime_orders          = session_orders(order_type='parttime', deleted_at IS NULL)
expected_parttime_income = Σ expected_fee(parttime_orders)
parttime_variance        = realized_session_income − expected_parttime_income
hub_orders               = session_orders(order_type='hub', deleted_at IS NULL)
hub_pending_income       = Σ expected_fee(hub_orders)   hoặc hubExpectedAmount nếu người dùng nhập

total_estimated_session_income = realized_session_income + hub_pending_income   // chỉ là số báo cáo

BẮT ĐẦU TRANSACTION
  với mỗi nguồn:
      UPDATE session_sources SET closing_app_balance = app(s),
             closing_actual_balance = actual(s), delta = delta(s)
      nếu delta(s) != 0:
          INSERT posting(s, delta(s), reason='session_settlement', ref_type='session', ref_id=sessionId,
                         business_day = sessionDay)
  nếu hub_pending_income > 0:
      UPDATE work_sessions SET hub_status='pending', hub_expected_amount = hub_pending_income
  UPDATE work_sessions SET ended_at = now, status='completed'
  audit('close_session')
COMMIT
```

Sau khi chốt: `physical_balance(s) = actual(s)` tuyệt đối 100% cho mọi nguồn trong phiên.

**Chống đếm hai lần (bắt buộc):**

- Chỉ posting `session_settlement` đúng bằng `delta(s)` được ghi; không ghi thêm "thu nhập phiên" vào SPF.
- Tiền Part-time đã về Ví SPF nằm trong `delta(SPF)`; tiền COD/tip nằm trong `delta` các nguồn. Không cộng thêm lần nữa.
- `total_estimated_session_income` chỉ là số báo cáo.
- Không ghi bút toán cho `hub_pending_income` lúc chốt.

**Xác nhận tiền ca Hub** `confirmHub(sessionId, amount)`:

```
chặn nếu tồn tại phiên active → "Hãy chốt phiên đang chạy trước khi xác nhận tiền ca Hub." (G18)
hub_status phải ∈ {pending, confirmed}; amount nguyên > 0
BẮT ĐẦU TRANSACTION
  nếu đã confirmed: xóa mềm entry Hub cũ (đảo bút toán, audit 'hub_cancel') trước khi ghi entry mới
  entry = F03.addEntry(income, "Tiền ca Hub", amount, SPF, tag_inc_other,
                       income_type='hub_payout', business_day = HÔM NAY, session_id)
  UPDATE work_sessions SET hub_status='confirmed', hub_expected_amount = COALESCE(hub_expected_amount, amount),
         hub_confirmed_amount = amount, hub_income_entry_id = entry.id, hub_confirmed_at = now
  audit('hub_confirm')
COMMIT
```

Ngày ghi sổ của tiền Hub là **ngày nhận thực tế** (lúc xác nhận), không phải ngày chạy ca.

**Hủy tiền ca Hub** `cancelHub(sessionId, reason)`:

```
chỉ khi hub_status='confirmed'
chặn nếu tồn tại phiên active (G18)
BẮT ĐẦU TRANSACTION
  xóa mềm entry Hub (đảo bút toán, KHÔNG xóa cứng)
  hub_status='cancelled', hub_confirmed_amount=NULL, hub_income_entry_id=NULL, hub_confirmed_at=NULL
  audit('hub_cancel')
COMMIT
```

Nếu ca bị hủy trước khi xác nhận: `hub_status = 'cancelled'` từ `pending`, không có bút toán nào.

**Sửa số dư cuối ca của phiên đã chốt** `resettleSession(sessionId, newActuals{})`:

```
chỉ khi status='completed'
chặn nếu tồn tại phiên active → "Hãy chốt phiên đang chạy trước." (G18)
BẮT ĐẦU TRANSACTION
  với mỗi session_source:
      oldActual = closing_actual_balance
      newActual = newActuals[s] ?? oldActual
      diff      = newActual − oldActual
      nếu diff != 0:
          INSERT posting(s, diff, reason='reconcile', ref_type='session', ref_id=sessionId)
          UPDATE session_sources SET closing_actual_balance = newActual,
                 delta = newActual − closing_app_balance
  audit('resettle_session')
COMMIT
```

Sửa sai bằng **một posting chênh lệch** `reason='reconcile'` (append-only, G04); không ghi đè số dư và không đảo posting kết toán cũ, vì tổng posting của phiên vẫn bằng `delta` mới (`delta_cũ + diff`).

**Hủy phiên đang chạy** `cancelActiveSession(sessionId, reason)`:

```
chỉ khi status='active'
chặn nếu có session_orders chưa xóa HOẶC entry có session_id/during_session_id
    → "Phiên đang có dữ liệu. Hãy chốt phiên thay vì hủy."
BẮT ĐẦU TRANSACTION
  status='cancelled', ended_at=now, deleted_at=now (xóa mềm, KHÔNG xóa cứng)
  audit
COMMIT
```

Không bao giờ gỡ `session_id` khỏi entry (tránh dữ liệu mồ côi như bản cũ).

**Báo cáo thu nhập SPF (một định nghĩa duy nhất, G20):**

```
spf_vehicle_cost(from,to) = Σ entries.amount WHERE kind='expense' AND is_vehicle_cost=1
                                                AND deleted_at IS NULL AND business_day trong khoảng
spf_net_income(from,to)   = Σ delta(session_sources) của phiên completed trong khoảng
                            + Σ income entries income_type='parttime_direct'
                            + Σ income entries income_type='hub_payout'
spf_gross_income(from,to) = spf_net_income + spf_vehicle_cost
```

Giải thích: chi phí chạy xe trong phiên đã bị trừ vào `delta`; cộng lại để ra thu nhập gộp, nên **không trừ hai lần**.

#### 4. Bất biến bắt buộc

- Tối đa một phiên `active` (DB unique index, G13).
- Ví SPF luôn có trong `session_sources` của mọi phiên.
- `session_sources.opening_balance` = `physical_balance` tại thời điểm nguồn vào phiên.
- Với phiên `completed`: `Σ delta = realized_session_income`; ngay sau `closeSession`, `physical_balance(s) = closing_actual_balance(s)` với mọi nguồn trong phiên (các giao dịch sau đó đổi số dư như bình thường).
- Tổng posting `session_settlement` + `reconcile` của một phiên luôn bằng `Σ session_sources.delta`.
- Tổng số dư toàn hệ thống tăng đúng `Σ delta` sau khi chốt, **không** cộng thêm `expected_fee`.
- `session_orders` không tạo bút toán nào.
- `hub_status='confirmed'` ⇔ tồn tại entry `hub_income_entry_id` chưa xóa với `amount = hub_confirmed_amount`.
- Trong lúc có phiên active, không có posting `hub_payout` hay `session_settlement` nào được ghi (G18).
- Phiên `completed` không bị xóa cứng; mọi sửa đổi tiền của phiên đều có audit.
- Không có entry nào mất `session_id` hay `during_session_id` do thao tác của `F06`.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F06-01`: Given Tiền mặt 200.000 và SPF 0, When mở phiên, Then phiên active, có 2 dòng `session_sources` với `opening_balance` đúng, và SPF tự động có mặt dù không chọn.
- `TC-F06-02`: Given đang có phiên active, When mở phiên thứ hai, Then bị chặn ở DB và ở service.
- `TC-F06-03`: Given phiên active chỉ có Tiền mặt, When thêm Ngân hàng A đang có 300.000 vào phiên, Then có dòng `session_sources` mới với `opening_balance = 300.000` và nguồn này vào bảng đối chứng.
- `TC-F06-04`: Given phiên active, When ghi chi 50.000 đổ xăng có `during_session_id` và cờ chi phí chạy xe, Then Tiền mặt giảm ngay 50.000 và bảng đối chứng thấy khoản chi trước khi chốt.
- `TC-F06-05`: Given sắp chốt phiên, When ghi bổ sung khoản chi bị quên 35.000, Then `app` của nguồn giảm 35.000 và `delta` được tính lại live trước khi xác nhận.
- `TC-F06-06`: Given phiên active, Tiền mặt app 500.000, When chốt với thực tế 650.000, Then Tiền mặt = 650.000 (đúng 1 posting `session_settlement` +150.000), `realized_session_income = 150.000`.
- `TC-F06-07`: Given phiên có 3 cuốc Part-time tổng `expected_fee` 90.000 và chênh lệch đếm tiền `Σ delta` 100.000, When chốt, Then tổng số dư toàn hệ thống chỉ tăng 100.000 (không phải 190.000), `parttime_variance = +10.000`.
- `TC-F06-08`: Given phiên chốt có `Σ delta` 100.000 và 2 đơn Hub `expected_fee` 70.000, When xem kết quả, Then `hub_pending_income = 70.000`, `total_estimated = 170.000`, và số dư **không** tăng thêm 70.000.
- `TC-F06-09`: Given phiên đã chốt có Hub `pending` 70.000, When xác nhận nhận 75.000 (có thưởng), Then SPF tăng 75.000, có 1 entry `hub_payout` ngày hôm nay, `hub_status='confirmed'`; When đang có phiên active, Then nút xác nhận bị chặn.
- `TC-F06-10`: Given Hub đã `confirmed` 75.000, When hủy ca, Then SPF trở lại như trước, entry nằm trong thùng rác (không xóa cứng), `hub_status='cancelled'`.
- `TC-F06-11`: Given phiên chốt có delta 100.000, When sửa thực tế để delta = 40.000, Then số dư nguồn giảm đúng 60.000 qua 1 posting `reason='reconcile'` delta −60.000, `realized` = 40.000; When đang có phiên khác active, Then bị chặn.
- `TC-F06-12`: Given phiên mở 23:30 ngày 10 và chốt 01:00 ngày 11, When xem báo cáo, Then toàn bộ delta và đơn của phiên thuộc ngày 10.
- `TC-F06-13`: Given phiên active chưa có đơn/giao dịch, When hủy phiên, Then phiên `cancelled`; Given đã có đơn, When hủy, Then bị chặn với thông báo chốt phiên.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F06-*` + regression `F01`–`F05`.
- Với 50 phiên ngẫu nhiên (chốt, sửa cuối ca, Hub confirm/cancel, thêm nguồn giữa phiên): `Σ posting` luôn khớp số dư, `physical = actual` sau mỗi lần chốt, `realized` luôn bằng `Σ delta`.
- Không có entry nào bị xóa cứng; `spf_net_income` không đếm trùng chi phí chạy xe.

---

### F07 — Đối soát số dư

#### 1. Phạm vi & Ranh giới

**Làm:** người dùng nhập số dư thực tế của một nguồn; hệ thống ghi posting chênh lệch và lưu lịch sử đối soát.

**Không đụng:** tạo giao dịch thu/chi; sửa số dư nguồn khác; sửa giao dịch; sửa phiên (F06 có bản kết toán riêng của phiên); sửa số dư quỹ.

#### 2. Phụ thuộc

`F01` (nguồn, `physical_balance`), `F02` (`locked_fund_balance`). Không phụ thuộc `F03`.

#### 3. Quy tắc nghiệp vụ & Công thức

`reconcileBalance(sourceId, actualBalance, note)`:

```
nguồn phải đang hoạt động
actualBalance phải là số nguyên
current = physical_balance(sourceId)
delta   = actualBalance - current
nếu delta = 0 → "Số dư thực tế đã khớp, không cần đối soát."
nếu actualBalance < locked_fund_balance(sourceId)
    → "Số dư thực tế thấp hơn tiền đang giữ trong quỹ. Hãy xử lý quỹ trước."
nếu delta < 0 và allow_negative = 0 và actualBalance < 0 → "Nguồn không cho phép số dư âm."
BẮT ĐẦU TRANSACTION
  sinh trước adjustmentId
  INSERT ledger_postings(source, delta, reason='reconcile', ref_type='balance_adjustment', ref_id=adjustmentId)
  INSERT balance_adjustments(id=adjustmentId, posting_id=postingId, previous_balance = current,
                             actual_balance = actualBalance, note)
  INSERT audit_events(action='reconcile', amount_before = current, amount_after = actualBalance)
COMMIT
```

Đối soát **không** tạo giao dịch thu/chi, do đó **không** làm thay đổi "Thu hôm nay"/"Chi hôm nay" và không vào báo cáo tìm kiếm dạng thu/chi.
Chênh lệch dương không được coi là thu nhập; chênh lệch âm không được coi là chi phí.

Lịch sử: 50 bản ghi gần nhất, mới nhất trước, kèm số dư trước/sau và ghi chú. Bút toán `reason='reconcile'` do `F06.resettleSession` tạo (`ref_type='session'`) **không** nằm trong lịch sử này.

#### 4. Bất biến bắt buộc

- Sau đối soát: `physical_balance(sourceId) = actualBalance`.
- `balance_adjustments.previous_balance` = số dư ngay trước posting đối soát.
- Mọi `balance_adjustments` có đúng một posting `reason='reconcile'`.
- Tổng thu/chi của `F03` không đổi sau đối soát; tiền quỹ không bị đối soát làm sai lệch.
- Không thể đối soát nguồn đang ẩn, nguồn không tồn tại, hoặc xuống dưới `locked_fund_balance`.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F07-01`: Given nguồn có số dư 1.000.000, When đối soát về 1.200.000, Then số dư = 1.200.000, `Thu hôm nay` không đổi.
- `TC-F07-02`: Given số dư 1.000.000, When đối soát về 1.000.000, Then báo lỗi "đã khớp" và không ghi gì.
- `TC-F07-03`: Given nguồn không cho âm, When đối soát về -1, Then báo lỗi và không đổi.
- `TC-F07-04`: Given nguồn cho phép âm, When đối soát về -50.000, Then số dư = -50.000 và có 1 posting âm.
- `TC-F07-05`: Given 3 lần đối soát, When xem lịch sử, Then thấy đúng 3 bản ghi, đúng thứ tự, `previous` của lần sau bằng `actual` của lần trước.
- `TC-F07-06`: Given nguồn đã ẩn, When đối soát, Then bị chặn.
- `TC-F07-07`: Given Tiền mặt 500.000 trong đó quỹ giữ 400.000, When đối soát về 300.000, Then bị chặn vì thấp hơn tiền quỹ.
- `TC-F07-08`: Given đối soát tăng 200.000, When xem tổng kết tìm kiếm và báo cáo tháng, Then không có dòng thu nhập 200.000 nào được thêm.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F07-*` + regression `F01`–`F06`.
- Đối soát 100 lần liên tiếp: số dư luôn bằng lần nhập cuối, không có posting thừa, không làm lệch `total_personal_cash` ngoài `delta`.

---

### F08 — Tìm kiếm nâng cao & Báo cáo tổng hợp

#### 1. Phạm vi & Ranh giới

**Làm:** một thanh tìm kiếm thống nhất (không dấu, không phân biệt hoa thường); bộ lọc kết hợp dạng chip; sắp xếp; thanh tổng hợp live trên tập kết quả; tìm xuyên giao dịch, quỹ, nợ, phiên, tag, nguồn, đối tượng.

**Không đụng:** không sửa dữ liệu. Module này chỉ đọc và tổng hợp, dùng engine báo cáo của `F03` và số liệu của `F02`, `F05`, `F06`.

#### 2. Phụ thuộc

`F01`–`F07`. Dùng `F03.reportTotals` làm engine duy nhất; không tự cộng tiền.

#### 3. Quy tắc nghiệp vụ & Công thức

**Chuẩn hóa tiếng Việt để tìm không dấu:**

```
normalize(s):
  lower(s)
  tách dấu Unicode (NFD), bỏ toàn bộ dấu kết hợp
  thay 'đ' → 'd', 'Đ' → 'D'
  gộp khoảng trắng thừa, trim
```

Ví dụ: `"Đổ xăng"` → `"do xang"`; gõ `"do xang"` phải tìm ra `"Đổ xăng"`.

**Trường được tìm:** `entries.name`, `tags.name`, `money_sources.name`, `funds.name`, `counterparties.name`, `session_orders.order_ref`, `session_orders.note`, `work_sessions.note`, `debts.note`, `fund_operations.note`.

**Bộ lọc (kết hợp AND giữa nhóm, OR trong cùng nhóm nếu chọn nhiều):**

| Nhóm | Giá trị |
|---|---|
| Loại bản ghi | `Thu` / `Chi` / `Chuyển khoản` / `Giao dịch quỹ` / `Nợ – Trả nợ` / `Kết toán phiên` / `Tiền ca Hub` / `Đối soát` (chọn nhiều) |
| Thời gian | `today` / `7d` / `14d` / `month` / `lastMonth` / `custom(from,to)` |
| Số tiền | `min` … `max`, hoặc `exact` (tìm đúng một con số khi đối soát lệch) |
| Nguồn tiền / Quỹ | một hoặc nhiều id |
| Tag | một hoặc nhiều id, kết hợp `OR` (mỗi entry chỉ có một `tag_id`) |
| Đối tượng nợ / Phiên | `counterparty_id` hoặc `session_id` |
| Thuộc tính | `has_photo`, `is_vehicle_cost`, `in_trash` (hoạt động / đã xóa) |

**Kết quả trả về** (hợp nhất nhiều loại, mỗi dòng có `record_type`, `id`, `business_day`, `amount`, `title`):

- `entry`: giao dịch thu/chi/chuyển.
- `fund`: thao tác quỹ (từ `fund_operations`).
- `debt`: mở nợ/trả nợ/bù trừ/xóa nợ (từ `debt_movements`).
- `session`: phiên (kết toán) và `session_order` (đơn). `amount` của `session_order` = `expected_fee`; `amount` của phiên = `Σ delta` của phiên.
- `reconcile`: lần đối soát; `amount` = chênh lệch `actual − previous`.

**Thanh tổng hợp live (G20)** — luôn hiển thị ngay trên danh sách:

```
summary = F03.reportTotals(filter đã áp dụng, chỉ entries)
hiển thị: Số giao dịch (count của entries) | Số dòng kết quả (mọi loại bản ghi)
          | Tổng Thu | Tổng Chi | Ròng (Thu − Chi)
```

Quy tắc loại trừ bắt buộc:

- Không cộng `transfer` (chuyển khoản nội bộ).
- Không cộng thao tác quỹ (kể cả nhận tiền quỹ từ ngoài).
- Không cộng gốc vay/cho vay và các lần trả nợ gốc (`is_debt_principal = 1`); phần xóa nợ vẫn cộng.
- Không cộng bút toán đối soát và kết toán phiên.
- Chỉ cộng `entries` `kind IN ('expense','income')` chưa xóa.

**Sắp xếp:** `newest`, `oldest`, `amount_desc`, `amount_asc`. Mặc định `newest`.

**Nút "Xóa tất cả bộ lọc"** đưa về preset mặc định `month` và không có chip nào.

#### 4. Bất biến bắt buộc

- `summary.totalIncome − summary.totalExpense = summary.net`, luôn đúng.
- `summary` chỉ tính từ `entries` có `kind IN ('expense','income')`, `deleted_at IS NULL`, `is_debt_principal = 0`; không có loại bản ghi nào khác lọt vào Thu/Chi.
- Tìm không dấu và không phân biệt hoa thường cho kết quả giống hệt tìm có dấu đầy đủ.
- Cùng một bộ lọc cho ra cùng một kết quả ở Home, Lịch, Thống kê và Tìm kiếm.
- Chip đang bật phản ánh đúng bộ lọc đang áp dụng; xóa hết chip = bộ lọc mặc định.
- `in_trash = false` (mặc định) không trả bản ghi đã xóa mềm.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F08-01`: Given giao dịch tên "Đổ xăng" và "Ăn trưa", When tìm `"do xang"` và `"an trua"`, Then ra đúng hai giao dịch tương ứng.
- `TC-F08-02`: Given dữ liệu có tag "Cà phê", nguồn "Ngân hàng A", quỹ "Quỹ lớp", đối tượng "Nguyễn Văn A", When tìm từ khóa trùng tên từng thứ, Then mỗi từ khóa trả đúng bản ghi liên quan.
- `TC-F08-03`: Given 6 loại bản ghi khác nhau, When lọc chọn "Chi" + "Giao dịch quỹ", Then danh sách chỉ gồm hai loại đó, không lẫn chuyển khoản.
- `TC-F08-04`: Given giao dịch lệch đúng 37.000 đồng, When tìm theo số tiền chính xác 37.000, Then chỉ ra giao dịch đó.
- `TC-F08-05`: Given dữ liệu trong hôm nay, 10 ngày trước và tháng trước, When chọn preset `7d`, `month`, `lastMonth`, Then mỗi preset trả đúng khoảng ngày.
- `TC-F08-06`: Given 2 giao dịch: một gắn tag X, một gắn tag Y, When lọc tag chọn X và Y, Then ra cả hai; When chỉ chọn X, Then chỉ ra giao dịch gắn X.
- `TC-F08-07`: Given 3 giao dịch số tiền 10.000, 500.000, 50.000, When sắp xếp `amount_desc`, Then thứ tự là 500.000, 50.000, 10.000.
- `TC-F08-08`: Given tập kết quả gồm 1 thu 300.000, 1 chi 200.000, 1 chuyển khoản 1.000.000, 1 nhận tiền quỹ 500.000, 1 cho vay 400.000, When xem thanh tổng hợp, Then hiển thị Thu 300.000, Chi 200.000, Ròng 100.000 (không cộng 1.000.000, 500.000 hay 400.000).
- `TC-F08-09`: Given 1 giao dịch đã xóa mềm, When tìm mặc định, Then không thấy; When bật `in_trash`, Then thấy và vẫn không bị cộng vào Thu/Chi.
- `TC-F08-10`: Given phiên có `Σ delta` 100.000 và chi phí chạy xe 50.000, When xem báo cáo SPF, Then `spf_net_income = 100.000`, `spf_gross_income = 150.000`, không trừ 50.000 hai lần.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F08-*` + regression `F01`–`F07`.
- Với 20 bộ lọc ngẫu nhiên: `summary` luôn bằng tổng tính tay từ `entries`, và không có loại trừ nào bị bỏ sót.
- Không có đoạn code nào trong giao diện tự cộng tiền.

---

### F09 — Sao lưu & Khôi phục

#### 1. Phạm vi & Ranh giới

**Làm:** xuất toàn bộ dữ liệu ra một file JSON; đọc file và thay thế toàn bộ dữ liệu; kiểm tra tính hợp lệ trước khi ghi; đọc file bản cũ để chuyển đổi.

**Không đụng:** sửa từng bản ghi, sửa số dư, tạo giao dịch, đối soát. Khôi phục là thay thế toàn bộ, không phải trộn.

#### 2. Phụ thuộc

Đọc mô hình dữ liệu của tất cả module trước (`F01`–`F08`). Không phụ thuộc `F10`.

#### 3. Quy tắc nghiệp vụ & Công thức

**Định dạng file (version 4):**

```json
{
  "format": "pocketengine-backup",
  "version": 4,
  "exported_at": "<ISO-8601 có múi giờ>",
  "counts": { "money_sources": 3, "entries": 120, "...": 0 },
  "checksum": "<SHA-256 của chuỗi tables đã chuẩn hóa>",
  "tables": {
    "money_sources": [], "funds": [], "fund_operations": [],
    "entries": [], "ledger_postings": [], "balance_adjustments": [],
    "tags": [], "counterparties": [], "debts": [], "debt_movements": [],
    "work_sessions": [], "session_sources": [], "session_orders": [],
    "audit_events": [], "app_settings": []
  }
}
```

- Xuất **toàn bộ** bản ghi, kể cả đã xóa mềm. Không xuất `pin_hash`/`pin_salt` mặc định; chỉ kèm khi `backup_include_pin = 1`.
- Số tiền xuất dạng số nguyên.
- `checksum` = SHA-256 của chuỗi UTF-8: JSON của `tables` với khóa sắp xếp tăng dần, mỗi mảng giữ nguyên thứ tự dòng, không khoảng trắng thừa (serialize tất định). Cùng dữ liệu luôn ra cùng checksum.

**Khôi phục** `restore(file)`:

```
1. Đọc JSON. Lỗi cú pháp → "File sao lưu không hợp lệ."
2. format = "pocketengine-backup" và version = 4; ngược lại → "Định dạng sao lưu không được hỗ trợ."
3. Kiểm tra đủ 15 bảng, đúng kiểu cột, đúng số đếm `counts`, đúng `checksum`.
4. Kiểm tra tham chiếu trong bộ nhớ: mọi FK trỏ tới bản ghi tồn tại; mỗi posting đảo trỏ posting gốc;
   `fund_operations` `kind IN ('in_external','out')` có đúng 1 posting `reason='fund'`; `move` có đúng 2;
   `earmark`/`release` không có posting; `fund_balance >= 0`; `remaining_amount` khớp công thức.
5. Hiển thị xác nhận: "Khôi phục sẽ thay thế toàn bộ dữ liệu hiện tại. Tiếp tục?"
6. BẮT ĐẦU TRANSACTION: xóa toàn bộ 15 bảng → chèn dữ liệu → chạy kiểm tra bất biến G02/G12
   → COMMIT. Bất kỳ lỗi nào → ROLLBACK, giữ nguyên dữ liệu cũ.
7. Không chạy seed nếu file đã có nguồn/tag (file luôn chứa seed của lần xuất).
```

**Khôi phục file bản cũ:**

- Hỗ trợ **một chiều** định dạng v2 (`format = "dongtien-lite-backup"`) để chuyển sang mô hình mới.
- Chuyển đổi: `money_sources.balance` → một posting `opening`; mỗi `entries` → 1 entry + posting tương ứng (bỏ ngưỡng `0.001`, làm tròn về số nguyên đồng); `work_sessions` JSON → `session_sources` + `session_orders` (mỗi `session_earnings` cũ thành 1 dòng `parttime` hoặc `hub` theo `kind`); `person_name` → `counterparties`; tạo quỹ rỗng nếu file không có.
- Không hỗ trợ định dạng v1.3.1 (bản cũ có lỗi mất dữ liệu).

**Sao lưu tự động**: không có trong phạm vi v1.

#### 4. Bất biến bắt buộc

- Sau khôi phục thành công: dữ liệu bằng đúng file; `Σ posting` = số dư suy ra; `Σ fund_delta` = số dư quỹ; không có FK treo.
- Khôi phục lỗi không làm thay đổi bất kỳ byte dữ liệu nào của DB hiện tại.
- File xuất ra rồi khôi phục lại phải cho ra dữ liệu tương đương (round-trip), kể cả quỹ, nợ và phiên.
- Không bao giờ trộn dữ liệu cũ với dữ liệu khôi phục.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F09-01`: Given DB có 3 nguồn, 2 quỹ, 50 giao dịch, 4 khoản nợ, 2 phiên, When xuất rồi khôi phục vào DB rỗng, Then mọi số dư, quỹ, nợ, phiên khớp 100%.
- `TC-F09-02`: Given file bị cắt cụt, When khôi phục, Then báo lỗi định dạng và dữ liệu hiện tại không đổi.
- `TC-F09-03`: Given file thiếu bảng `ledger_postings` hoặc `fund_operations`, When khôi phục, Then bị từ chối trước khi ghi.
- `TC-F09-04`: Given file có `checksum` sai, When khôi phục, Then bị từ chối.
- `TC-F09-05`: Given file có entry trỏ tới nguồn không tồn tại, When khôi phục, Then bị từ chối và DB giữ nguyên.
- `TC-F09-06`: Given file v2 của app cũ có 3 nguồn và 40 giao dịch, When khôi phục, Then dữ liệu được chuyển đổi và tổng số dư khớp tổng số dư cũ với sai số 0 đồng.
- `TC-F09-07`: Given file hợp lệ nhưng người dùng hủy ở bước xác nhận, Then không có thay đổi nào.
- `TC-F09-08`: Given file v4 có quỹ với `fund_balance` âm (file bị sửa tay), When khôi phục, Then bị từ chối và DB giữ nguyên.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F09-*` + regression `F01`–`F08`.
- Round-trip 3 bộ dữ liệu khác nhau (rỗng, nhỏ, 50.000 bản ghi) đều khớp, có cả quỹ/nợ/phiên.
- Không có nhánh code nào khôi phục mà không dùng transaction.

---

### F10 — Bảo mật PIN & Khóa ứng dụng

#### 1. Phạm vi & Ranh giới

**Làm:** đặt/đổi/tắt PIN 6 số; xác thực PIN; đếm số lần sai và khóa tạm; cờ sinh trắc học; tự khóa sau khoảng nền.

**Không đụng:** dữ liệu tài chính. Module này không được đọc/ghi bảng tiền.

#### 2. Phụ thuộc

Không phụ thuộc module nghiệp vụ nào. Chỉ dùng `app_settings`.

#### 3. Quy tắc nghiệp vụ & Công thức

**Đặt/đổi PIN** `setPin(pin)`:

```
pin phải gồm đúng 6 ký tự và tất cả là chữ số 0-9
    → "PIN phải gồm 6 chữ số."   (sửa lỗi bản cũ: vòng kiểm tra rỗng)
salt = salt ngẫu nhiên 16 byte (mỗi lần đổi PIN sinh salt mới)
pin_hash = PBKDF2-HMAC-SHA256(pin, salt, iterations = 120000, 32 byte)
lưu hex(pin_hash), hex(salt); đặt pin_failed_count = 0, pin_locked_until = NULL, pin_lock_stage = 0
```

**Xác thực** `verifyPin(pin)`:

```
nếu chưa có pin_hash → trả true (không khóa)
nếu pin_locked_until > now → trả lỗi "PIN đang bị khóa, thử lại sau <n> giây."
nếu hash khớp → reset pin_failed_count = 0, pin_lock_stage = 0, trả true
ngược lại → pin_failed_count += 1
    nếu pin_failed_count >= 5:
        pin_locked_until = now + [30s, 60s, 120s][min(pin_lock_stage, 2)]
        pin_lock_stage += 1
    lưu bền vào app_settings     // không nằm ở UI như bản cũ
    trả false
```

Bộ đếm và thời điểm khóa **lưu trong DB**, không lưu trong bộ nhớ UI.

**Tắt PIN** `disablePin()`: xóa `pin_hash`, `pin_salt`, đặt `biometric_enabled = 0`, reset bộ đếm và bậc phạt.

**Tự khóa**: khi app vào nền, ghi `app_settings.last_background_at = now`. Khi trở lại foreground, nếu có PIN, `auto_lock_ms > 0` và `now − last_background_at >= auto_lock_ms` → khóa. Mốc lưu trong DB để đóng app rồi mở lại vẫn đúng.

**Sinh trắc học**: chỉ là cờ bật/tắt; xác thực do hệ điều hành thực hiện. Khi sinh trắc học thành công vẫn phải có PIN dự phòng.

#### 4. Bất biến bắt buộc

- `pin_hash` chỉ tồn tại khi PIN hợp lệ 6 chữ số.
- Không có PIN dạng plaintext ở bất kỳ đâu (DB, log, file sao lưu mặc định).
- `pin_failed_count`, `pin_lock_stage` và `pin_locked_until` là nguồn sự thật duy nhất về khóa, sống qua lần mở app.
- `biometric_enabled = 1` chỉ khi đã có PIN.
- Module này không tạo/sửa/xóa bất kỳ bản ghi tiền nào.

#### 5. Bộ kịch bản kiểm thử bắt buộc

- `TC-F10-01`: Given chưa có PIN, When đặt "123456", Then lưu hash + salt, `verifyPin("123456")` = true.
- `TC-F10-02`: Given chưa có PIN, When đặt "abcdef" hoặc "12345" hoặc "1234567", Then bị từ chối ở cả ba.
- `TC-F10-03`: Given PIN "123456", When `verifyPin("654321")`, Then false và `pin_failed_count = 1`.
- `TC-F10-04`: Given sai 5 lần, When thử lần 6 ngay lập tức, Then bị chặn bởi `pin_locked_until`, kể cả khi nhập đúng PIN.
- `TC-F10-05`: Given bị khóa, When đóng app rồi mở lại trong thời gian khóa, Then vẫn bị khóa (bộ đếm lưu bền).
- `TC-F10-06`: Given đang có PIN, When tắt PIN, Then `verifyPin` trả true và `biometric_enabled = 0`.
- `TC-F10-07`: Given PIN đã đặt, When đổi PIN, Then salt mới khác salt cũ và PIN cũ không còn dùng được.

#### 6. Tiêu chí hoàn thành (Exit Criteria)

- Pass 100% `TC-F10-*` + regression toàn bộ `F01`–`F09`.
- Không có plaintext PIN trong DB, file xuất mặc định và log.

---

## 4. Thứ tự thực thi & cổng chất lượng

| Bước | Module | Phụ thuộc | Cổng |
|---|---|---|---|
| 1 | `F01` Nguồn tiền vật lý | — | Pass `F01` |
| 2 | `F02` Quỹ tiền tách biệt | F01 | Pass `F02` |
| 3 | `F03` Giao dịch & engine báo cáo | F01–F02 | Pass `F03` + regression F01–F02 |
| 4 | `F04` Tag | F03 | Pass `F04` + regression F01–F03 |
| 5 | `F05` Nợ / Bù trừ | F01–F04 | Pass `F05` + regression F01–F04 |
| 6 | `F06` Phiên SPF / Hub | F01–F05 | Pass `F06` + regression F01–F05 |
| 7 | `F07` Đối soát | F01–F02 | Pass `F07` + regression F01–F06 |
| 8 | `F08` Tìm kiếm & Báo cáo | F01–F07 | Pass `F08` + regression F01–F07 |
| 9 | `F09` Sao lưu & Khôi phục | F01–F08 | Pass `F09` + regression F01–F08 |
| 10 | `F10` PIN | — | Pass `F10` + regression toàn bộ |

Ghi chú:

- `F06` cần đối chứng số dư của phiên, nhưng phần đó nằm trong chính `F06` (posting `reason='session_settlement'`, `ref_type='session'`), không gọi `F07`.
- `F07` chỉ phụ thuộc `F01`–`F02` về bản chất, nhưng cổng chất lượng vẫn chạy regression sau `F06` để bảo đảm thứ tự.
- `F08` không tự tính tiền: mọi con số lấy từ engine báo cáo của `F03` và API của `F02`, `F05`, `F06`.
- `F10` độc lập, có thể làm song song; vẫn xếp cuối để chạy regression toàn bộ.

Một module chỉ được đánh dấu xong khi:

1. Pass 100% test case của chính nó.
2. Pass 100% regression test của mọi module trước.
3. Không có kiểm tra bất biến nào bị bỏ qua hoặc làm yếu.
