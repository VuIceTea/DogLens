# Chạy VNPAY Sandbox ngoài Cloud Functions

DogLens có thể gọi máy chủ Node.js trực tiếp qua HTTPS. Máy chủ xác minh Firebase ID token, trả giá và thời hạn gói qua `/status`, tạo đơn và ký URL Sandbox. Android hiển thị giá đã tải và gửi lại giá và thời hạn người dùng vừa xác nhận để máy chủ kiểm tra. VNPAY gọi `/ipn`. Sau khi xác minh chữ ký, mã đơn và số tiền, máy chủ cập nhật Premium trong Firestore. Dùng tài khoản DogLens dành riêng cho kiểm thử.

## 1. Chuẩn bị máy chủ trên Windows

Cài Node.js 22 và [cloudflared](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/downloads/). Tạo hoặc dùng service account của dự án `doglens-c2867` có quyền đọc thông tin người dùng Firebase Auth để kiểm tra token bị thu hồi và quyền đọc, ghi Firestore. Với bộ quyền dựng sẵn, dùng `roles/firebaseauth.viewer` và `roles/datastore.user`. Lưu khóa JSON bên ngoài repo và APK. Firebase Auth và Firestore của dự án phải truy cập được. [Cấu hình Firebase Admin SDK](https://firebase.google.com/docs/admin/setup)

```powershell
Set-Location E:\DogLens
npm.cmd ci --prefix functions
Copy-Item functions/sandbox.env.example functions/.env.sandbox
```

Điền `GOOGLE_APPLICATION_CREDENTIALS`, `VNPAY_TMN_CODE` và `VNPAY_HASH_SECRET` trong `functions/.env.sandbox`. Dùng khóa Sandbox mới nếu khóa trước đó đã bị lộ. Có thể cấp các giá trị đó bằng biến môi trường nếu chạy trên máy chủ khác.

## 2. Mở URL HTTPS và chạy backend

Trong cửa sổ PowerShell thứ nhất, chạy:

```powershell
cloudflared tunnel --url http://127.0.0.1:9080
```

Chép URL HTTPS do Cloudflare in ra vào `VNPAY_PUBLIC_BASE_URL` trong `functions/.env.sandbox`. Trong cửa sổ PowerShell thứ hai, chạy:

```powershell
Set-Location E:\DogLens
npm.cmd run start:sandbox --prefix functions
```

Mở `https://<ten-tunnel>.trycloudflare.com/health` để kiểm tra máy chủ trả JSON. Sau đó đăng ký URL `https://<ten-tunnel>.trycloudflare.com/ipn` với VNPAY Sandbox. Backend dùng cùng tên miền cho URL quay lại `/return`. Giữ hai cửa sổ đang chạy trong suốt lần kiểm thử. Quick Tunnel cấp URL tạm và có thể đổi URL khi mở lại, khi đó phải cập nhật cấu hình, đăng ký IPN mới và build lại app. Với nhiều đợt kiểm thử, dùng một hostname HTTPS cố định được VNPAY chấp nhận. [Cloudflare Quick Tunnels](https://developers.cloudflare.com/tunnel/get-started/quick-tunnels/) · [Tài liệu tích hợp VNPAY](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html)

## 3. Build và thử trên DogLens

Dùng URL gốc, không thêm `/ipn` hoặc `/return`.

```powershell
.\gradlew.bat :app:assembleDebug "-PDOG_PREMIUM_API_URL=https://<ten-tunnel>.trycloudflare.com"
```

Nếu dùng nút Run của Android Studio, thêm `DOG_PREMIUM_API_URL=https://<ten-tunnel>.trycloudflare.com` vào file `local.properties` ở gốc project rồi chạy lại app. File này được Git bỏ qua. Khi URL HTTPS thay đổi, cập nhật dòng này cùng cấu hình của backend. Cài APK, đăng nhập, vào **Cá nhân → Xem gói Premium**, chọn gói và thanh toán bằng thông tin thẻ test VNPAY. Khi trở lại DogLens, app tự cập nhật trạng thái. Gói hiện tại xuất hiện khi IPN được xác minh.

Chạy bài kiểm thử cục bộ bằng `npm.cmd test --prefix functions`. Bài kiểm thử HTTP mô phỏng VNPAY và dữ liệu Firestore để xác nhận IPN sai chữ ký bị từ chối, IPN hợp lệ cấp Premium và IPN gửi lại không cộng thời hạn lần nữa.
