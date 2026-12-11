# Manual Smoke Checklist (PocketEngine)

Thực hiện sau khi build bản debug (`./gradlew :app:assembleDebug`) hoặc cài lên máy ảo `pocket_demo` (`./gradlew :app:installDebug`):

1. **Tổng quan (`HomeScreen`)**: Mở app, kiểm tra "Tiền cá nhân khả dụng", "Thu hôm nay", "Chi hôm nay", danh sách Nguồn tiền. Nhấn "Quản lý" ở mục Nguồn tiền để mở màn hình Nguồn tiền.
2. **Ghi giao dịch (`EntryFormScreen`)**: Nhấn nút `+`, thêm 1 khoản chi `20.000` đ từ `Tiền mặt`, nhấn "Lưu giao dịch". Quay lại Tổng quan, kiểm tra số dư giảm đúng `20.000` đ.
3. **Quỹ tách biệt (`FundScreen`)**: Mở tab Quỹ, tạo quỹ mới tại `Tiền mặt`, chọn "Trích" `100.000` đ. Kiểm tra tiền cá nhân khả dụng giảm đúng `100.000` đ.
4. **Phiên SPF (`SessionScreen`)**: Mở tab Phiên, bắt đầu phiên SPF, ghi 1 đơn Part-time, chốt phiên với số dư thực tế (kể cả `0` đ cho ví SPF), kiểm tra kết quả đối chứng khớp số đếm.
5. **Tìm kiếm không dấu (`SearchScreen`)**: Nhập `do xang` ở màn hình Tìm kiếm, kiểm tra ra giao dịch "Đổ xăng" và thanh tổng hợp Thu/Chi khớp.
6. **Ổn định dữ liệu & PIN (`MainActivity`)**: Thoát và mở lại app — dữ liệu còn nguyên; nếu bật PIN 6 số, kiểm tra mở khóa mượt không bị đơ giao diện.
