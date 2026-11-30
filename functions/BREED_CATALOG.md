# Danh mục giống chó quốc tế

`fci-breeds.json` ghi mã giống, tên, trạng thái công nhận và liên kết tiêu chuẩn có trên [danh mục FCI](https://www.fci.be/en/nomenclature/). Bản nhập hiện có 344 giống được công nhận chính thức và 20 giống được công nhận tạm thời. Tên khác và quốc gia được lưu khi nguồn có thông tin; các trường chưa có nguồn được để trống.

`worldwide-breeds.js` giữ nguyên ID của các hồ sơ đã liên kết mã FCI và bổ sung hồ sơ cho các mã còn lại. Danh mục cũng bổ sung một số giống từ [AKC](https://www.akc.org/press-center/articles-resources/facts-and-stats/breeds-year-recognized/) và ba giống có tiêu chuẩn của [VKA](https://vka.vn/tai-van-ban/).

Để cập nhật bản chụp, tải trang danh mục tiếng Anh của FCI và 10 trang từng nhóm. Chạy `python functions/import-fci-catalog.py` với trang danh mục trước, rồi 10 trang nhóm theo thứ tự. Kiểm tra phần thay đổi trước khi nhập vào Firestore.

```text
node functions/seed-catalog.js <project-id> --worldwide
node functions/seed-catalog.js <project-id> --worldwide --write
```

Lệnh `--worldwide` chỉ tạo hồ sơ còn thiếu. Các hồ sơ đang tồn tại và dữ liệu người dùng không bị ghi đè.

Danh mục tra cứu và tập nhãn nhận diện có phạm vi riêng. Việc nhập hồ sơ không thay đổi mô hình phân loại. Khi bổ sung nhãn mới cho mô hình, cần giữ ánh xạ tới ID hiện có, lưu nguồn và giấy phép từng ảnh, chia dữ liệu theo từng con chó hoặc nhóm ảnh chụp và đo cả số ảnh nhận nhầm sang giống gần giống. Chỉ sau khi đạt kiểm thử thì mới bật nhãn đó trên cả Android và backend.

Hồ sơ và bài đọc H’Mông cộc đuôi, Bắc Hà và Lài Sông Mã nằm trong `vietnamese-breeds.js`. Có thể xem thay đổi rồi nhập riêng ba giống này với lệnh sau.

```text
node functions/seed-catalog.js <project-id> --vietnam-breeds
node functions/seed-catalog.js <project-id> --vietnam-breeds --write
```

Chế độ này cập nhật hồ sơ và bài viết được sinh từ dữ liệu biên tập, đồng thời giữ lại các trường đã được sửa riêng trên Firestore.
