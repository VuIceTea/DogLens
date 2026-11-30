# Kiểm thử thanh toán Premium qua VietQR

Luồng này dùng VietQR Callback trên môi trường Dev. App hiển thị mã QR trong DogLens. API Test Callback của VietQR mô phỏng một giao dịch ghi có và gọi webhook. Backend kiểm tra tài khoản nhận, số tiền và mã đơn trước khi cập nhật Premium cho tài khoản kiểm thử. [Quy trình của VietQR](https://api.vietqr.vn/vi/tong-quan/mo-ta-luong-nghiep-api)

1. Mở tài khoản VietQR ở trang đăng ký dành cho người dùng mới. Nếu cổng merchant chuyển về màn đăng nhập hoặc trang khai báo không mở được, gửi yêu cầu cấp môi trường test tới `sales@vietqr.vn` theo tài liệu VietQR. Điền username và password API được cấp, mã ngân hàng, số tài khoản nhận test và tên người nhận vào các mục `VIETQR_SANDBOX_*` trong `functions/.env.sandbox`. Backend dùng khóa Firebase Admin đã cấu hình trên máy. [Đăng ký tài khoản VietQR](https://vietqr.vn/register) · [Hướng dẫn khai báo kết nối test](https://api.vietqr.vn/vi/tong-quan/khai-bao-merchant-connection)
2. Cung cấp cho VietQR URL HTTPS ổn định của backend cùng hai đường dẫn `/vietqr/api/token_generate` và `/vietqr/bank/api/transaction-sync`. Cấu hình username và password xác thực callback qua kênh bảo mật của VietQR. Hai giá trị nằm trong `VIETQR_CALLBACK_USERNAME` và `VIETQR_CALLBACK_PASSWORD`. Mật khẩu callback cần ít nhất 32 ký tự ngẫu nhiên. Các giá trị API và callback chỉ được lưu trên máy chủ. [API cấp token](https://api.vietqr.vn/vi/api-vietqr-callback/api-get-token) · [API Transaction Sync](https://api.vietqr.vn/vi/api-vietqr-callback/api-transaction-sync)
3. Chạy `npm.cmd run start:sandbox --prefix functions` từ thư mục gốc dự án. Kiểm tra `https://<backend>/vietqr/health` trả `configured: true`. Đặt `DOG_PREMIUM_API_URL=https://<backend>/vietqr` trong `local.properties` rồi chạy DogLens.
4. Dùng tài khoản kiểm thử, mở **Cá nhân → Xem gói Premium → Thanh toán**. Ghi lại mã đơn từ màn hình QR.
5. Từ máy đang chạy backend, gọi API Test Callback bằng lệnh sau. Thay `ORDER_ID` bằng mã đơn hiển thị trong app. Lệnh gửi số tiền và nội dung đã tạo cho đơn tới môi trường test chính thức. [API Test Callback](https://api.vietqr.vn/vi/api-vietqr-callback/goi-api-test-callback)

```powershell
npm.cmd run test:vietqr-callback --prefix functions -- ORDER_ID
```

6. Khi lệnh báo đơn đã thanh toán, quay lại màn **DogLens Premium** để app cập nhật trạng thái và đối chiếu hạn Premium.
