# Backend nhận diện DogLens

Ảnh từ camera hoặc thư viện đi qua màn chỉnh ảnh rồi được gửi bằng JPEG tới `POST /recognize`. API xác thực Firebase ID token của dự án DogLens. YOLOX phát hiện vùng chó trước. Mô hình ONNX chỉ phân loại giống trên vùng đã phát hiện và trả về mã giống trong danh mục DogLens nếu đủ tin cậy. Ảnh chỉ được xử lý trong bộ nhớ.

Khi build app với `DOG_RECOGNITION_API_URL` để trống, Android chạy YOLOX-S và mô hình phân loại ngay trên máy. Cả hai chế độ cần đăng nhập và kết nối Internet để ghi lượt nhận diện lên backend theo tài khoản. Gói miễn phí có 50 lượt mỗi tháng theo giờ Việt Nam, gói tháng có 60 lượt và gói năm có 200 lượt trong mỗi đợt 5 giờ. Ảnh hợp lệ đã đưa vào phân tích dùng một lượt kể cả khi chưa tìm ra giống. Hai chế độ cùng thử vùng ảnh gần hơn khi lượt phát hiện toàn ảnh không tìm thấy chó. Tệp `yolox_s.onnx` của app lấy từ [bản phát hành YOLOX chính thức](https://github.com/Megvii-BaseDetection/YOLOX/releases/tag/0.1.1rc0). Script tải của backend kiểm tra SHA-256 của cùng tệp này.

Khi YOLOX-S bỏ sót chó ở cả ảnh đầy đủ và các vùng cắt, hệ thống thử YOLOX-M trên ảnh đầy đủ ở tối đa hai tỷ lệ lấy mẫu. Cả hai dùng cùng ngưỡng phát hiện 0,45. Tệp `yolox_m.onnx` từ cùng bản phát hành có SHA-256 `21ff6cfdeb53b013bac2249599e55f00bff3cfdfdab37ed7a4620818c1d15b3f` và tăng dung lượng APK khoảng 97 MiB.

## Ngao Tây Tạng

`mastiff-specialist.onnx` dùng MobileNetV3-Large với trọng số ImageNet V2, seed 0, 2 epoch huấn luyện đầu phân loại và tối đa 3 epoch fine-tune. Từ manifest Stanford Dogs, lọc theo tám ID trong `mastiff-specialist.json`. Tập train, validation và test lần lượt có 640, 160 và 706 ảnh. Mô hình đạt Top-1 95,0% và Macro-F1 94,0% trên tập test tám lớp. Hai ảnh người dùng gửi nằm ngoài cả ba tập.

Mô hình xác nhận Ngao Tây Tạng khi bộ phân loại chính chưa chấp nhận giống nào nhưng xếp giống này vào hai ứng viên đầu với điểm ít nhất 0,12. Mô hình chuyên biệt phải đạt ít nhất 0,90 trên cả hai khung cắt. Chỉ các ảnh đã qua bước phát hiện chó mới đi vào quy trình này.

## Dachshund

Sau khi phát hiện chó, Android và backend kiểm tra Dachshund bằng một bộ phân loại tuyến tính trên vector ảnh 512 chiều từ [CLIP ViT-B/32 ONNX INT8](https://huggingface.co/Xenova/clip-vit-base-patch32). Nếu điểm không đạt ngưỡng, hai chế độ tiếp tục với bộ phân loại giống hiện có.

`dachshund-training-sources.json` lưu nguồn 71 ảnh Dachshund. Bộ đối chứng gồm 96 ảnh giống khác trong danh mục DogLens mà YOLOX phát hiện được. Kiểm tra chéo 4 phần trên tập đã chọn cho kết quả 50/71 ảnh Dachshund vượt ngưỡng và 0/96 ảnh đối chứng bị gán Dachshund. Hai ảnh gốc do người dùng cung cấp được giữ ngoài tập huấn luyện. Đây là phép thử trên tập nhỏ, chưa đo được độ chính xác trên toàn bộ giống hoặc các biến thể hiếm.

Phần thị giác lấy từ `onnx/vision_model_quantized.onnx` của kho trên, SHA-256 `583fd1110a514667812fee7d684952aaf82a99b959760c8d7dca7e0ab9839299`. Mô hình gốc mang giấy phép MIT, được đóng gói cùng APK để hai luồng không cần gửi ảnh tới dịch vụ thứ ba.

## Chạy thử trên Windows

Chạy từ thư mục gốc dự án với Python 3.12.

```powershell
py -3.12 -m venv recognition_backend/.venv
.\recognition_backend\.venv\Scripts\python.exe -m pip install -r recognition_backend/requirements-dev.txt
.\recognition_backend\.venv\Scripts\python.exe recognition_backend/fetch_detector.py
.\recognition_backend\.venv\Scripts\python.exe -m unittest recognition_backend.test_api
$env:FIREBASE_PROJECT_ID = 'doglens-c2867'
$env:DOG_RECOGNITION_QUOTA_URL = 'http://127.0.0.1:19080/sepay/recognition-quota'
.\recognition_backend\.venv\Scripts\python.exe -m uvicorn recognition_backend.api:app --host 127.0.0.1 --port 8765
```

Chạy backend Premium bằng `npm --prefix functions run start:sandbox` trên cổng đã cấu hình trước khi gửi ảnh. Mở terminal khác, chạy các lệnh sau rồi mở APK debug và đăng nhập.

```powershell
adb reverse tcp:8765 tcp:8765
.\gradlew.bat :app:assembleDebug '-PDOG_RECOGNITION_API_URL=http://127.0.0.1:8765/recognize'
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Cấu hình để chia sẻ APK

Build container từ thư mục gốc.

```text
docker build -f recognition_backend/Dockerfile -t doglens-recognition .
```

Triển khai container lên dịch vụ có HTTPS, cấu hình `FIREBASE_PROJECT_ID` trùng với dự án Firebase của app và đặt `DOG_RECOGNITION_QUOTA_URL` thành địa chỉ HTTPS đầy đủ của route `/recognition-quota` ở backend Premium, ví dụ `https://<host>/sepay/recognition-quota`. Kiểm tra `GET /health`. Với Cloud Run, cho phép request vào container ở lớp Cloud Run để API tự kiểm tra Firebase ID token. Build lại APK với `-PDOG_RECOGNITION_API_URL=https://<host>/recognize`. Bản build bỏ trống thuộc tính này dùng mô hình trên thiết bị và gọi route hạn mức qua base URL Premium.

API trả `200` kèm `dogId` và `confidence` khi có kết quả. `422/no_dog` là chưa phát hiện được chó. `422/uncertain_breed` là đã phát hiện chó nhưng chưa xác định được giống đủ tin cậy. Điểm tin cậy mô hình phụ thuộc ảnh và danh mục giống hỗ trợ.

## Huấn luyện và đánh giá mô hình

`train_breeds.py` chạy ResNet-50, EfficientNet-B0 và MobileNetV3-Large với ba seed. Quy trình dùng trọng số ImageNet, huấn luyện đầu phân loại trước, sau đó fine-tune toàn mạng. Tập validation dùng để chọn checkpoint và học temperature. Báo cáo gồm Top-1, Top-5, macro-F1, ECE trước và sau hiệu chỉnh, confusion matrix, kích thước ONNX, độ trễ CPU và ảnh Grad-CAM. Tập `real` đánh giá riêng ảnh thực tế. So sánh các mô hình đã lên kế hoạch trước khi xem kết quả trên tập kiểm thử cuối cùng.

Với Stanford Dogs, tải `Images`, `Annotation`, `train_list.mat` và `test_list.mat` từ [trang bộ dữ liệu](https://vision.stanford.edu/aditya86/ImageNetDogs/). Script ánh xạ nhãn sang mã giống trong DogLens, giữ tập test chính thức và tách 20 ảnh mỗi lớp từ tập train để làm validation. Ánh xạ mặc định dùng 116 lớp, bỏ toy terrier chưa có mã xác minh cùng ba lớp dingo, dhole và chó hoang châu Phi. Có thể chỉ định JSON ánh xạ bổ sung qua `--label-map`.

```powershell
python -m pip install -r recognition_backend/requirements-training.txt
python -m recognition_backend.prepare_stanford path/to/stanford breeds.csv
python -m recognition_backend.train_breeds breeds.csv recognition_backend/models/experiment --baseline app/src/main/assets/recognition
```

CSV có cột `image,dog_id,group_id,split,box`. Đường dẫn ảnh tính từ thư mục CSV. `box` có dạng `xmin ymin xmax ymax` theo pixel sau khi áp dụng EXIF, hoặc để trống với ảnh đã cắt. Với ảnh thu thập bổ sung, đặt cùng `group_id` cho mọi ảnh của cùng cá thể và dùng các cá thể khác nhau giữa train, validation, test và real. Stanford Dogs không cung cấp ID cá thể nên manifest Stanford dùng đường dẫn ảnh làm ID và giữ cách chia chính thức. Tập RealDogs độc lập giúp kiểm tra ảnh khác với nguồn ImageNet. Thêm chó Việt Nam bằng các hàng có nhãn đã xác minh và ID Firestore tương ứng. Ảnh không có chó dùng để kiểm thử YOLOX riêng.

`--baseline` đo ConvNeXt hiện tại trên các ảnh có nhãn chung. Báo cáo baseline ghi số ảnh và danh sách giống bị loại vì mô hình cũ thiếu nhãn. So sánh trực tiếp số liệu tổng hợp khi hai bên dùng cùng tập ảnh.

Chạy phép so sánh cả luồng nhận diện trên ảnh nguyên gốc để đo riêng số ảnh phát hiện được chó, số kết quả đúng, số gán nhầm và số ảnh chưa xác định được giống. Tùy chọn `--per-breed` lấy mẫu lặp lại được từ mỗi giống. Tùy chọn `--negatives` dùng thêm ảnh không có chó hoặc ảnh thuộc các giống ngoài phạm vi.

```powershell
python -m recognition_backend.evaluate_recognition breeds.csv recognition_backend/models/experiment/mobilenet_v3_large/0 --per-breed 2
```

Sau khi đánh giá, thử bundle đã chọn trên FastAPI bằng `DOG_CLASSIFIER_DIR` trỏ đến thư mục chứa ONNX, `breed-catalog.json` và `model-metadata.json`. Để thử cùng mô hình trên Android, đặt ba tệp đó trong `app/src/main/assets/recognition` rồi build APK. Bundle xuất ra dùng đầu vào RGB 224×224 với chuẩn hóa ImageNet như luồng nhận diện hiện tại.

Với kết quả đủ tin cậy từ mô hình phân loại chung, API trả thêm `candidates` gồm tối đa ba giống đã xếp hạng. Android hiện tên các ứng viên có trong danh mục và lưu chúng trên thiết bị cùng ảnh. Bộ nhận diện Dachshund riêng tiếp tục cung cấp một dự đoán.

### Thêm giống chó Việt Nam

Dùng các ID hồ sơ `phu_quoc_ridgeback`, `hmong_bobtail`, `bac_ha_dog` và `song_ma_dog`. Thêm hai cột `source` và `label_evidence` vào CSV. Cột nguồn ghi đường dẫn ảnh hoặc bộ ảnh. Cột bằng chứng ghi nơi xác nhận giống hoặc mã hồ sơ của cá thể. Đặt cùng `group_id` cho ảnh chụp cùng con chó, kể cả khi ảnh đến từ nhiều trang. Kiểm tra ảnh đăng lại, ảnh đã cắt hoặc đổi kích thước trước khi chia tập. Chế độ kiểm tra nguồn chỉ phát hiện bản sao có nội dung tệp giống hệt. Kiểm tra quyền sử dụng ảnh trước khi đưa vào tập huấn luyện.

Có thể thêm cột `source_group` để giữ toàn bộ ảnh của cùng đàn, trại hoặc đợt chụp trong một tập. Mỗi dòng vẫn giữ `group_id` của cá thể. Dùng mã của nguồn ảnh thực tế, ví dụ tên trại hoặc mã đợt chụp. Các bài báo đăng lại ảnh của cùng trại dùng cùng mã. Trình huấn luyện kiểm tra cả hai mã trước khi đọc ảnh. CSV cũ có thể tiếp tục dùng khi chưa có cột này.

```powershell
python -m recognition_backend.train_breeds breeds-vn.csv recognition_backend/models/vietnam-trial --models mobilenet_v3_large --require-sources --color-augmentation --balance-classes
```

Đưa các giống dễ nhầm vào từng tập. Với Phú Quốc, cần đối chứng chó xoáy Thái, Rhodesian Ridgeback và chó bản địa hoặc chó lai có ngoại hình tương tự. Chỉ thêm vào tập huấn luyện hoặc tập đánh giá giống khi biết nhãn của cá thể. Dùng ảnh chó chưa xác minh để thử cơ chế từ chối riêng.

### Kết quả thử nghiệm Phú Quốc

Bộ thử cục bộ ở `recognition_backend/models/phu-quoc-validation` lưu nguồn, nhóm ảnh theo cá thể hoặc loạt ảnh, cùng kết quả thử đầu phân loại trên đặc trưng CLIP và DINOv2. Một ảnh Commons bị loại vì người đăng mô tả là chó ở Thái Lan, chưa xác nhận giống. Các ảnh chụp cùng con trong một loạt được gom nhóm.

Trong lượt dùng ảnh Wikimedia và ảnh cá thể có tên từ trại giống, đầu DINOv2 nhận được ảnh người dùng báo là chó Phú Quốc. Trên tập kiểm tra riêng, nó nhận 1/2 ảnh Commons và 1/3 ảnh đối chiếu từ hồ sơ cá thể, đồng thời nhận nhầm 1/108 ảnh đối chứng. Lượt thử mở rộng được thực hiện sau khi đã xem kết quả thử trước. Cần một tập kiểm tra mới có cá thể từ nhiều nguồn để đánh giá khả năng tổng quát hóa. Kết quả này chưa được sử dụng trong APK hoặc backend.

Lượt thử tiếp theo bổ sung 13 ảnh vào bộ ảnh cục bộ, gồm 5 Phú Quốc, 2 H’Mông cộc, 3 Bắc Hà và 3 Sông Mã. Danh sách nguồn trong bộ ảnh ghi tên hoặc mã cá thể khi xác minh được và gom chung ảnh từ cùng đàn hoặc địa điểm khi chưa rõ cá thể. Thư mục `recognition_backend/models/vietnam-round2` lưu mã chạy, cách chia tập và báo cáo theo ảnh. Trên 10 ảnh chó Việt giữ riêng, đầu DINOv2 nhận đúng 1 ảnh và không gán nhầm 108 ảnh đối chứng sang giống Việt. Đầu CLIP nhận đúng 2/10 và gán nhầm 1 ảnh chó xoáy Thái thành Phú Quốc. Cả hai vẫn ở giai đoạn thử nghiệm.

### Bản Android thử nghiệm giống chó Việt Nam

Lượt ba bổ sung 5 ảnh có nguồn, nâng bộ ảnh cục bộ lên 57 ảnh chó Việt và 14 ảnh chó xoáy Thái dùng làm đối chứng. Con số 57 gồm một ảnh Phú Quốc đánh dấu loại vì chưa xác nhận giống và các ảnh chờ rà soát. Ba ảnh H’Mông cộc đến từ phỏng vấn chủ của chó Sói và nghiên cứu hình thái của Đại học Thái Nguyên. Một ảnh Phú Quốc đến từ trại Thanh Nga. Ảnh Lài Sông Mã bổ sung thuộc đàn Tuấn Lài và được giữ cùng nhóm nguồn với các ảnh cũ của đàn này. Nguồn, mức sử dụng và nhóm ảnh có trong `models/vietnam-photo-collection/sources.csv`. Các ảnh nghiên cứu và ảnh báo chí được giữ trong bộ dữ liệu làm việc cục bộ, bên ngoài APK.

Sau khi thêm ảnh Bắc Hà dễ nhầm vào tập hiệu chỉnh, đầu phân loại DINOv2 nhận đúng 2/3 ảnh H’Mông cộc và 2/4 ảnh Phú Quốc trong lượt kiểm tra. Hai ảnh Bắc Hà và ba ảnh Lài Sông Mã đều bị bỏ qua. Không có ảnh nào trong nhóm 108 ảnh đối chứng bị gán thành giống chó Việt. Báo cáo theo ảnh và mã chạy lưu tại `models/vietnam-round3`. Kết quả này phản ánh bộ thử nhỏ đang có, cần kiểm tra thêm trên các đàn khác.

APK debug có thể chọn đóng gói bộ mã hóa [DINOv2-Small của Meta](https://huggingface.co/facebook/dinov2-small), bản ONNX INT8 từ [Xenova](https://huggingface.co/Xenova/dinov2-small), cùng hai đầu phân loại đã huấn luyện cho Phú Quốc và H’Mông cộc. Trong APK này, nhận diện chạy trên máy. Kết quả của hai đầu phân loại hiện nhãn “Nhận diện thử nghiệm” và có thể xem trong phiên, không ghi vào lịch sử hoặc tạo thông báo. Sau bước phát hiện chó, cả khung có vùng đệm và khung cắt sát đều phải đạt ngưỡng.

Khi chạy bộ nhận diện Android trên máy ảo bằng URI ảnh, bản APK thử đã nhận đúng hai ảnh H’Mông cộc và ảnh Phú Quốc người dùng từng gửi. Ảnh cắt từ đàn Thanh Nga vẫn bị mô hình hiện tại gán nhầm là Dachshund trên Android. Các ca kiểm tra Golden Retriever, Labrador, Affenpinscher, Dachshund và ảnh không có chó đều đạt.

```powershell
$previewAssets = (Resolve-Path recognition_backend/models/vietnam-round3/android-assets).Path
.\gradlew.bat :app:assembleDebug "-PDOG_NATIVE_PREVIEW_ASSETS=$previewAssets"
```

Thư mục assets ở trên chứa `recognition/native-breed-encoder.onnx`, `recognition/native-breed-heads.json` và giấy phép DINOv2. Cấu hình này chỉ áp dụng cho bản debug được build với tham số trên.

## Dữ liệu dùng cho bản hiện tại

| Bước nhận diện | Mô hình và nguồn dữ liệu |
| --- | --- |
| Tìm vùng có chó | YOLOX-S và YOLOX-M dùng trọng số [YOLOX huấn luyện trên COCO](https://github.com/Megvii-BaseDetection/YOLOX). |
| Phân loại giống chính | Dog-O-Matic ConvNeXt Nano INT8, huấn luyện trên [Tsinghua Dogs theo công bố của tác giả](https://huggingface.co/10cdizzle/dog-o-matic). Tệp ONNX có 127 đầu ra, 124 đầu ra có ID giống trong danh mục DogLens. |
| Nhận diện Dachshund | CLIP ViT-B/32 trích đặc trưng ảnh, sau đó bộ phân loại riêng của DogLens dùng 71 ảnh Dachshund cùng 96 ảnh đối chứng. Nguồn ảnh Dachshund nằm trong [dachshund-training-sources.json](dachshund-training-sources.json). |
| Kiểm tra Ngao Tây Tạng | MobileNetV3-Large tinh chỉnh trên tám lớp từ [Stanford Dogs](https://vision.stanford.edu/aditya86/ImageNetDogs/). |

Danh mục Firestore cung cấp tên, mô tả, ảnh minh họa và bài viết sau khi có ID giống. Bộ ảnh chó Việt Nam và các lần thử trên Stanford Dogs chưa thay thế bộ phân loại chính.

## Phát hành mô hình đã kiểm thử

1. Huấn luyện với ảnh từng giống muốn hỗ trợ và dữ liệu cho các giống đang phục vụ. Dùng tập độc lập để đo kết quả đúng, kết quả nhầm và trường hợp bị từ chối cho từng giống, kể cả ảnh chó lai, giống ngoài tập nhãn và ảnh không có chó. Một ảnh chỉ cho phép ước lượng giống dựa trên ngoại hình. Phạm vi nhận diện phụ thuộc tập nhãn và các giống đã được kiểm chứng.
2. Kiểm tra các ID trả về đã có hồ sơ Firestore. Giữ ONNX, `breed-catalog.json` và `model-metadata.json` từ cùng lần xuất, rồi chạy thử qua `DOG_CLASSIFIER_DIR` trên backend. Kiểm thử cả ảnh camera và thư viện trước khi triển khai.
3. Với APK đã cấu hình URL backend, cập nhật mô hình trên máy chủ rồi phát hành bản triển khai mới tại cùng URL. APK tiếp tục gọi cùng API. Nếu đóng gói file từ bộ xuất chuẩn trong thư mục assets, build container bằng lệnh dưới đây.
4. Với chế độ offline, chép cùng ba file vào `app/src/main/assets/recognition`, build APK mới và cài bản cập nhật. Bản APK đã cài tải mô hình từ assets đi kèm bản đó.

```powershell
docker build -f recognition_backend/Dockerfile --build-arg DOG_CLASSIFIER_MODEL=breed-classifier.onnx -t doglens-recognition .
.\gradlew.bat :app:assembleDebug
```
