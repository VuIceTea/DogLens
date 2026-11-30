# Kiểm thử DogLens Premium với SePay Sandbox

1. Đăng nhập [SePay](https://my.sepay.vn). Mở **Cổng thanh toán → Đăng ký → Bắt đầu ngay → Sandbox → Bắt đầu hướng dẫn tích hợp**. Lưu **Merchant ID** và **Secret Key** của Sandbox. [Hướng dẫn SePay Sandbox](https://developer.sepay.vn/vi/cong-thanh-toan/sandbox)
2. Điền cấu hình vào `functions/.env.sandbox` (tham khảo `sandbox.env.example`). Giữ cấu hình Firebase Admin hiện có.

   ```dotenv
   SEPAY_SANDBOX_MERCHANT_ID=
   SEPAY_SANDBOX_SECRET_KEY=
   SEPAY_SANDBOX_IPN_SECRET=
   SEPAY_SANDBOX_PUBLIC_BASE_URL=https://your-sandbox-host.example
   ```

   `SEPAY_SANDBOX_IPN_SECRET` là chuỗi riêng tự tạo. Giữ cả hai khóa bí mật trong cấu hình backend. `SEPAY_SANDBOX_PUBLIC_BASE_URL` là địa chỉ HTTPS công khai của backend, không kèm `/sepay`.

3. Chạy `npm --prefix functions run start:sandbox`. Mở `/sepay/health` trên địa chỉ công khai để kiểm tra backend trả về `configured: true`.
4. Trong SePay Sandbox, mở **Cổng thanh toán → Cấu hình → IPN**, đặt URL thành `https://your-sandbox-host.example/sepay/ipn`, chọn **Secret Key** và nhập cùng giá trị `SEPAY_SANDBOX_IPN_SECRET`. [Hướng dẫn IPN](https://developer.sepay.vn/vi/cong-thanh-toan/IPN)
5. Đặt `DOG_PREMIUM_API_URL=https://your-sandbox-host.example/sepay` trong `local.properties` rồi build lại Android. Nếu đổi tên miền của tunnel, cập nhật cả cấu hình backend, IPN trên SePay và URL của app.
6. Đăng nhập DogLens bằng tài khoản thử, chọn một gói và bấm **Thanh toán**. Hoàn tất giao dịch thử trên trang SePay bên trong app. Khi quay lại, DogLens tự cập nhật gói hiện tại và ngày hết hạn.

Backend kiểm tra số tiền và trạng thái của đơn, rồi ghi giao dịch và hạn Premium trong cùng một giao dịch Firestore. Nếu IPN chưa tới, khi app kiểm tra giao dịch backend sẽ tra cứu đơn qua API SePay Sandbox bằng mã hóa đơn và đối chiếu trước khi cấp Premium. Mở URL quay lại chỉ làm mới trạng thái. SePay Sandbox sử dụng giao dịch giả lập.
