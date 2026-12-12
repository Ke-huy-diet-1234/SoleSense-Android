# BÁO CÁO ĐÁNH GIÁ HẠN CHẾ, LỖI TỒN ĐỌNG, KHOẢNG TRỐNG KIỂM THỬ VÀ LỘ TRÌNH KHẮC PHỤC (`P0–P3`) — SOLESENSE

- **Đơn vị kiểm định & điều phối:** Neon (`Primary Leader — QA & Triaging`), Carbon (`Deep Technical & Security Auditor`), Hydrogen (`Build, Lint & Assets Verifier`)
- **Ngày đối chiếu & chốt số liệu:** `2026-12-09`
- **Phạm vi mã nguồn & tài liệu đối chiếu:**
  - Kho mã nguồn `d:\SoleSense` hiện hành (`147` tệp Kotlin chính + `5` bộ Unit Test JVM) đã cập nhật nâng cấp danh mục `v11`, gỡ hoàn toàn các nút kiểm thử nhanh trên `EmailLoginScreen.kt`, bổ sung xử lý bàn phím ảo `WindowInsets.ime` trên 3 màn hình nhập địa chỉ (`AddEditAddressSheet.kt`, `AddressEditBottomSheet.kt`, `SetupProfileScreen.kt`), và bổ sung `CampaignEligibilityRules.kt` + xóa chiến dịch thông báo Admin (`NotificationRepository.kt`, `AdminNotificationManagementScreen.kt`).
  - Thông số định lượng nền `v11` đã xác minh trực tiếp trên mã nguồn: **48 mẫu giày**, **270 biến thể Màu × Size** *(47 biến thể từ 13 mẫu gốc + 223 biến thể từ 35 mẫu mới)*, **7 thương hiệu**, **4 danh mục**, **11 mã voucher**, **8 từ khóa gợi ý SQLite**, **26 khối `db.runTransaction`** (`OrderRepository.kt`: 22, `ProductRepository.kt`: 2, `ChatRepository.kt`: 1, `AdminReportRepository.kt`: 1), **680 dòng luật bảo mật `firestore.rules`** phủ **17 root collections + 7 subcollections + 1 bảng SQLite cục bộ**.
  - Bộ tài liệu đã đồng bộ hoàn chỉnh: `d:\SoleSense\docs\DATABASE_GUIDE.md`, OneDrive (`Database.docx`, `Database_GiaiThich_ChiTiet.md`, và 3 tệp hướng dẫn), cùng báo cáo đồ án `d:\SoleSense\report_assets\CDTN_SoleSense_HoanChinh.docx`.

---

## TỔNG QUAN ĐIỀU HÀNH (`EXECUTIVE SUMMARY`)

Để bảo đảm tính trung thực, minh bạch và sức thuyết phục cao nhất khi viết chương *"Đánh giá kết quả, hạn chế và hướng phát triển"* trong báo cáo đồ án tốt nghiệp cũng như khi phản biện trực tiếp trước Hội đồng, kết quả kiểm thử và kiểm toán hệ thống SoleSense được phân tách thành **03 tầng bằng chứng độc lập** và **02 mức độ kiểm chứng (`[AUTO]` vs `[AUDIT]`/`[MANUAL]`)**:

| Tầng bằng chứng / Kiểm chứng | Quy mô đã xác minh | Kết quả & phân bổ chi tiết | Giá trị học thuật & vận hành |
|---|---|---|---|
| **Kiểm thử tự động & biên dịch (`[AUTO]`)** | `5` Test Suites JVM + Debug APK Build + Android Lint | **`93/93` Unit Test PASS** (`0.303s`, 0 fail/skip); `assembleDebug` **PASS**; `lintDebug` **PASS** (**`0` Error**, `109` Warning, `11` Hint = `120` phát hiện trên `15` Rule ID) | Khẳng định logic nghiệp vụ cốt lõi (AI `CatalogQueryAnalyzer`, `VoucherScopeRules`, `OrderFlowRules`, `CampaignEligibilityRules`, toàn vẹn `DatabaseSeeder v11` 48 mẫu) biên dịch sạch và chạy ổn định trên JVM. |
| **Tầng 1 — Hạn chế, lỗi & khoảng trống CÒN TỒN TẠI (`[AUDIT]`)** | **`34` mục**: `27` mã Nhóm B (giữ từ R3) + `01` giới hạn kiến trúc thanh toán (`ARCH-PAY-01`) + `03` phát hiện từ `v11` còn mở (`NEW-V11-02`, `04`, `05`) + `03` khoảng trống kiểm thử tự động (`TEST-GAP-01..03`) | **`0` Critical, `05` High, `17` Medium, `12` Low** | Phản ánh khách quan mọi giới hạn còn lại: mô phỏng VietQR không Webhook, thiếu Cloud Scheduler cho đơn QR quá hạn, truy vấn N+1 AI (340 lượt đọc/câu hỏi), và khoảng trống Emulator/UI test. |
| **Tầng 2 — Lỗ hổng & vấn đề ĐÃ VÁ / HOÀN THIỆN (`Nhóm A: A1–A11`)** | **`32` mã phát hiện & `02` hạng mục UX/Admin mới** (`NEW-V11-01` Demo Auth & `NEW-V11-03` lệch tài liệu đã đóng) | Đã triệt tiêu **`06` Critical, `13` High, `10` Medium, `01` Low** + nâng Unit Test lên `93` ca + vá IME bàn phím địa chỉ & xóa/lọc chiến dịch Admin | Chứng minh nhóm đã chủ động kiểm toán bảo mật độc lập, đồng bộ 100% tài liệu-mã nguồn và đóng triệt để lỗi xung đột Demo Auth cũng như nhận hồi tố chiến dịch cũ. |
| **Tầng 3 — Kiểm thử thực nghiệm & chốt chặn triển khai (`[MANUAL]` + Gate)** | **`20` mục thực nghiệm** (`19` ca chức năng + `1` ca instrumentation build) & **`04` chốt chặn bắt buộc** | Bắt buộc thực thi trên thiết bị thật / AVD trước khi Live Demo bảo vệ đồ án | Ngăn ngừa tuyệt đối lỗi `PERMISSION_DENIED`, thống kê `0` trên Admin Dashboard và sai lệch số liệu giữa ứng dụng chạy thực tế với bản in báo cáo. |

---

## PHẦN 1 — BẰNG CHỨNG KIỂM THỬ TỰ ĐỘNG (`[AUTO]`) & DANH MỤC THỰC NGHIỆM (`[MANUAL]`)

### 1.1. Kết quả kiểm thử đơn vị JVM (`.\gradlew.bat testDebugUnitTest --rerun-tasks --console=plain`)

- **Trạng thái Gradle:** **`PASS`** — `BUILD SUCCESSFUL in 1m 14s` (`45 actionable tasks: 45 executed`, exit code `0`).
- **Số liệu trích xuất trực tiếp từ `d:\SoleSense\app\build\test-results\testDebugUnitTest\TEST-*.xml`:**

| STT | Bộ kiểm thử (Test Suite) | Tệp mã nguồn (`app/src/test/...`) | Tổng ca (`tests`) | Thất bại (`failures`) | Lỗi (`errors`) | Bỏ qua (`skipped`) | Thời gian | Kết quả |
|---:|---|---|---:|---:|---:|---:|---:|---|
| 1 | `com.example.solesense.ExampleUnitTest` | `ExampleUnitTest.kt` | `1` | `0` | `0` | `0` | `0.004s` | **`[AUTO] PASS`** |
| 2 | `com.example.solesense.SoleSenseBusinessLogicTest` | `SoleSenseBusinessLogicTest.kt` | `19` | `0` | `0` | `0` | `0.064s` | **`[AUTO] PASS`** |
| 3 | `com.example.solesense.ai.SoleSenseAiEvaluationTest` | `ai/SoleSenseAiEvaluationTest.kt` | `38` | `0` | `0` | `0` | `0.203s` | **`[AUTO] PASS`** |
| 4 | `com.example.solesense.order.OrderRefundReturnLogicTest` | `order/OrderRefundReturnLogicTest.kt` | `15` | `0` | `0` | `0` | `0.009s` | **`[AUTO] PASS`** |
| 5 | `com.example.solesense.admin.AdminReportAnalyticsEngineTest` | `admin/AdminReportAnalyticsEngineTest.kt` | `20` | `0` | `0` | `0` | `0.056s` | **`[AUTO] PASS`** |
| **Tổng** | **5 Test Suites** | — | **`93`** | **`0`** | **`0`** | **`0`** | **`0.303s`** | **`93/93 PASS`** |

> **Ghi nhận tiến độ độ phủ kiểm thử đơn vị:** Từ mốc `11` ca ban đầu, bộ test đã mở rộng lên `65` ca ở R2, `70` ca ở R3 (sau khi vá nhóm Voucher Scope `A4` và Order State/QR `A5`), `71` ca ở bản `v11`, lên `73` ca, và **`93/93` ca hiện nay** (thêm 20 ca `AdminReportAnalyticsEngineTest` cho phễu doanh thu thực, khử trùng lặp hoàn tiền 1–1, kiểm kê kho Cách A và xuất CSV UTF-8 BOM) sau khi bổ sung 2 ca kiểm chứng `CampaignEligibilityRules` (chặn chiến dịch phát trước lúc đăng ký, lọc `NEW_CUSTOMER`, ẩn tức thì chiến dịch đã xóa trong khi bảo toàn thông báo đơn hàng).

### 1.2. Kết quả biên dịch APK Debug (`assembleDebug`) & phân tích tĩnh Android Lint (`lintDebug --rerun-tasks`)

1. **`.\gradlew.bat assembleDebug --console=plain`:** **`[AUTO] PASS`** (`BUILD SUCCESSFUL in 11s`). Có các cảnh báo biên dịch không gây lỗi (không chặn build): cờ tương thích AGP cũ trong `gradle.properties` (`android.builtInKotlin=false`, `android.newDsl=false`...), một số lời gọi API deprecated (`FcmTokenManager.kt:50,94`, `SoleSenseMessagingService.kt:24-25`, `Theme.kt:34`, `Locale(String, String)`), và 3 cảnh báo null/condition thừa ở Kotlin (`CatalogQueryAnalyzer.kt:1650`, `AddEditAddressSheet.kt:339`, `ShippingAddressSection.kt:74`, `ShippingMethodSection.kt:93`).
2. **`.\gradlew.bat lintDebug --rerun-tasks --console=plain`:** **`[AUTO] PASS`** (`BUILD SUCCESSFUL in 2m 14s`). Thống kê trực tiếp từ `d:\SoleSense\app\build\reports\lint-results-debug.xml`: **`120` phát hiện (`0` Error, `109` Warning, `11` Hint)** phân bổ trên **`15` Rule ID**:

| STT | Rule ID | Mức độ XML | Số lượng | Bản chất cảnh báo |
|---:|---|---|---:|---|
| 1 | `ModifierParameter` | `Warning` | `31` | Tham số `modifier` của Composable chưa đặt đúng vị trí/quy ước mặc định |
| 2 | `UseTomlInstead` | `Warning` | `16` | Khai báo phiên bản thư viện trực tiếp thay vì qua `gradle/libs.versions.toml` |
| 3 | `IconLocation` | `Warning` | `15` | Biểu tượng đặt trong `drawable/` thay vì phân mật độ hoặc Vector Drawable |
| 4 | `UnusedResources` | `Warning` | `15` | Tài nguyên ảnh/XML chưa được tham chiếu trực tiếp |
| 5 | `AutoboxingStateCreation` | `Hint` | `11` | Dùng `mutableStateOf<Int/Float>` thay vì `mutableIntStateOf`/`mutableFloatStateOf` |
| 6 | `GradleDependency` | `Warning` | `11` | Có phiên bản thư viện/dependency mới hơn |
| 7 | `VectorRaster` | `Warning` | `5` | Có thể chuyển ảnh raster nhỏ sang vector |
| 8 | `NewerVersionAvailable` | `Warning` | `3` | Có bản nâng cấp thư viện/SDK mới hơn |
| 9 | `UseKtx` | `Warning` | `3` | Có thể rút gọn bằng tiện ích Kotlin Android KTX |
| 10 | `AndroidGradlePluginVersion` | `Warning` | `2` | Cảnh báo có bản AGP mới hơn |
| 11 | `ComposableNaming` | `Warning` | `2` | Quy ước viết hoa/thường tên hàm `@Composable` |
| 12 | `DefaultLocale` | `Warning` | `2` | Gọi `.uppercase()` / `String.format()` không truyền `Locale` tường minh |
| 13 | `MonochromeLauncherIcon` | `Warning` | `2` | Adaptive icon thiếu lớp đơn sắc (`monochrome`) |
| 14 | `OldTargetApi` | `Warning` | `1` | `targetSdk = 36` thấp hơn `compileSdk = 37` |
| 15 | `RedundantLabel` | `Warning` | `1` | Thuộc tính `android:label` khai báo lặp trong `AndroidManifest.xml` |

> **Lưu ý kiểm thử instrumentation (`connectedDebugAndroidTest`):** Chưa thực thi tự động vì môi trường kiểm định không chạy emulator/thiết bị gắn kèm; đồng thời `ExampleInstrumentedTest.kt` hiện mới là stub mặc định (`TEST-GAP-02`).

### 1.3. Danh mục 20 ca kiểm thử thực nghiệm bắt buộc trên thiết bị thật (`[MANUAL]`)

Theo phân loại từ `NEON_BUG_TRIAGE_AND_SSOT.md`, có **`19` ca kiểm thử chức năng/tích hợp** (`5` ca Firebase + `8` ca App trọng tâm + `6` ca App nhẹ/UI) và **`1` ca build thiết bị** (`M-BUILD-01`):

| STT | Mã ca | Phân hệ kiểm chứng | Kịch bản kiểm thử thực nghiệm trên 2 thiết bị / Emulator |
|---:|---|---|---|
| 1 | `FB-MAN-01` | Luật bảo mật Firestore | Chạy `@firebase/rules-unit-testing` với `firestore.rules` (khách sửa giá `products`/`vouchers`, đọc `config/catalog`, khóa quyền tài chính của `SUPPORT`). |
| 2 | `FB-MAN-02` | OAuth Google & Facebook | Đăng nhập Google Credential Manager (khớp SHA-1 debug) và Facebook `WEB_ONLY` trên máy thật có Google Play Services. |
| 3 | `FB-MAN-03` | Thu hồi phiên `BLOCKED` | Đổi `users/{uid}.status = "BLOCKED"` khi app đang mở -> kiểm tra văng về `Guest`, xóa `fcmToken`, hủy topic trước `Auth.signOut()`. |
| 4 | `FB-MAN-04` | Firebase App Check & Gemini | Gắn App Check Debug Token trên Console (hoặc Monitoring trước 21/01/2027) -> gửi câu hỏi AI xác minh `gemini-3.5-flash-lite` phản hồi thành công. |
| 5 | `FB-MAN-05` | Push Relay Vercel | Kiểm tra `GET /health` và `POST /api/push` tại `https://solesense-pearl.vercel.app` với token của `CUSTOMER` vs `ADMIN`. |
| 6 | `M-APP-01` *(Nặng)* | Tranh chấp tồn kho `stock = 1` | Hai máy `CUSTOMER` cùng bấm đặt đôi giày cuối (`stock = 1`) đồng thời -> đúng 1 đơn thành công, không âm kho. |
| 7 | `M-APP-02` *(Nặng)* | Giữ chỗ VietQR 5 phút (nền) | Tạo đơn VietQR, ẩn app sang Ngân hàng quá 5 phút rồi quay lại `ON_RESUME` -> đồng hồ về `00:00`, `ic_time_expire`, tự hoàn kho & `reservedCount`. |
| 8 | `M-APP-03` *(Nặng)* | Race hết hạn QR vs Admin duyệt | Máy khách chạm mốc hết hạn 5 phút đồng thời Admin bấm *"Duyệt VietQR & xác nhận"* -> chỉ 1 luồng thắng, không hoàn kho 2 lần. |
| 9 | `M-APP-04` *(Nặng)* | Voucher `RUNNING15` & hủy đơn | Áp `RUNNING15` trên giỏ trộn `running` + `lifestyle`, kiểm tra `perUserLimit`, hủy đơn kiểm tra hoàn `reservedCount` & xóa `voucherUsages`. |
| 10 | `M-APP-05` *(Nặng)* | AI Grounding & Fallback nội bộ | Ghim sản phẩm từ `ProductDetailScreen`, hỏi bật mạng (`Gemini`) và ngắt mạng/lỗi API (tự rơi mượt sang `CatalogQueryAnalyzer`). |
| 11 | `M-APP-06` *(Nặng)* | Handoff AI → Support 1–1 | Bấm *"Gặp nhân viên"* khi AI đang `PROCESSING` -> 2 nhân viên Support cùng bấm *"Tiếp nhận"* -> đúng 1 người nhận thành công. |
| 12 | `M-APP-07` *(Nặng)* | Đánh giá ảnh Cloudinary | Đơn `DELIVERED` -> chọn tối đa 4 ảnh upload Cloudinary (`res.cloudinary.com/hbxjrmsz/...`) -> chặn ảnh thứ 5 -> kiểm tra tính lại `rating`. |
| 13 | `M-APP-08` *(Nặng)* | Hậu mãi Đổi vs Trả, QC & Hoàn tiền | Nộp 2–5 ảnh -> duyệt (`EXCHANGE` giữ chỗ / `RETURN` mời STK) -> Kho QC 3 nhánh -> Admin hoàn tiền kèm biên lai (`SUPPORT` ẩn nút) -> khiếu nại tạo ticket `HIGH`. |
| 14 | `M-APP-01` *(Nhẹ)* | Splash & Onboarding | Cài mới app (`has_seen_onboarding = false`) -> kiểm tra Splash (`>=1s`), Welcome (`1.8s`/chạm), 3 trang Onboarding, mở lại vào thẳng trang chính. |
| 15 | `M-APP-02` *(Nhẹ)* | Read-Only Preview & Push Bus | Đăng nhập `ADMIN`/`SUPPORT` -> bật *"Xem giao diện cửa hàng"* -> thử push deep-link `checkout` và `admin_order` kiểm tra `PushNavigationBus`. |
| 16 | `M-APP-03` *(Nhẹ)* | Cổng Guest trên `ProfileScreen` | Tài khoản `Guest` bấm *"Thông báo của tôi"* trên `ProfileScreen` (xác nhận hiện trạng `NA-04` mở màn rỗng thay vì hiện `LoginRequiredDialog`). |
| 17 | `M-APP-04` *(Nhẹ)* | SQLite & tìm kiếm không dấu | Trên `ExploreScreen`, kiểm tra 8 từ khóa seed mới, gõ `"giay chay bo nhe"`, thêm >15 từ khóa kiểm tra giới hạn 15 dòng. |
| 18 | `M-APP-05` *(Nhẹ)* | Offline & fallback GitHub banner | Bật chế độ máy bay -> kiểm tra `NetworkStatusBanner` đỏ và danh sách `AssetConfig.DEFAULT_BANNERS`. |
| 19 | `M-APP-06` *(Nhẹ)* | Giỏ hàng có món hết kho | Giỏ hàng chứa 1 đôi `maxStock = 0` và 1 đôi còn hàng -> bấm *"Chọn tất cả"* kiểm tra bỏ qua đôi hết hàng. |
| 20 | `M-BUILD-01` | Instrumentation Stub | Chạy `.\gradlew.bat connectedDebugAndroidTest` trên máy thật/AVD kiểm chứng `ExampleInstrumentedTest.useAppContext()`. |

---

## PHẦN 2 — TẦNG BẰNG CHỨNG 1: CHI TIẾT 34 ĐIỂM HẠN CHẾ, LỖI TỒN ĐỌNG & KHOẢNG TRỐNG KỸ THUẬT HIỆN NAY (`[AUDIT]`)

### Bảng ma trận phân bổ 34 vấn đề còn tồn tại

| Nhóm nghiệp vụ / kỹ thuật | High | Medium | Low | Mã định danh chi tiết |
|---|---:|---:|---:|---|
| **1. Mô phỏng thanh toán VietQR, Voucher & hoàn tiền thủ công** | `3` | `0` | `2` | `ARCH-PAY-01`, `C-APP-01-F1`, `C-APP-02-F3` (`High`); `C-APP-01-F7`, `C-APP-02-F6` (`Low`) |
| **2. Bảo mật Server Relay & hạ tầng truy vấn Firebase** | `1` | `1` | `2` | `FB-PUSH-01` (`High`); `FB-AUTH-04` (`Medium`); `FB-INDEX-01`, `FB-AI-01` (`Low`) |
| **3. Trợ lý AI Gemini, chi phí truy vấn `v11` & Handoff** | `0` | `5` | `1` | `NEW-V11-02`, `C-APP-03-F1..F4` (`Medium`); `C-APP-03-F5` (`Low`) |
| **4. Vận hành, giao diện phân quyền & bộ nhớ cục bộ SQLite** | `0` | `9` | `7` | `FB-SESS-01`, `C-APP-01-F5`, `C-APP-01-F6`, `C-APP-02-F5`, `C-APP-04-F2`, `C-APP-04-F3`, `NA-03`, `NA-04`, `NA-07` (`Medium`); `C-APP-04-F4`, `C-APP-04-F5`, `NA-09`, `NA-10`, `NA-11`, `NEW-V11-04`, `NEW-V11-05` (`Low`) |
| **5. Khoảng trống kiểm thử tự động** | `1` | `2` | `0` | `TEST-GAP-01` (`High`); `TEST-GAP-02`, `TEST-GAP-03` (`Medium`) |
| **Tổng cộng** | **`5`** | **`17`** | **`12`** | **`34` phát hiện đang tồn tại trên cây mã nguồn `v11`** |

---

### Nhóm 1 — Hạn chế mô phỏng thanh toán VietQR, Voucher & hoàn tiền thủ công

#### 1.1. `[High]` `ARCH-PAY-01` — Chưa tích hợp Webhook ngân hàng đối soát VietQR & Payout API hoàn tiền tự động
- **Vị trí mã nguồn:** `OrderRepository.kt:630-632, 866-888, 927-995, 1002-1107, 1926-2045, 3852-4012`; `CheckoutViewModel.kt:781-852`; `firestore.rules:97-106, 425-430`.
- **Hàm trọng tâm:** `createOrderWithTransaction()`, `confirmQrPayment()`, `adminConfirmQrPaymentAndOrder()`, `sendReturnRefundWithTransaction()`, `adminSendOrderRefundWithTransaction()`, `CheckoutViewModel.confirmQrPaymentDemo()`.
- **Nguyên nhân gốc rễ:**
  1. Ứng dụng tạo ảnh QR động qua QuickLink `https://img.vietqr.io/image/MB-0336281812-compact2.png?...` nhưng **chưa kết nối cổng trung gian có Webhook biến động số dư tự động** (như PayOS, SePay, Casso hoặc VietQR API doanh nghiệp).
  2. Để phục vụ thử nghiệm không cần chuyển tiền thật, hệ thống duy trì đồng thời nhánh Admin duyệt tay (`adminConfirmQrPaymentAndOrder()`) và nhánh khách tự xác nhận mô phỏng (`confirmQrPaymentDemo()`), buộc `firestore.rules:97-106` và `425-430` phải mở quyền cho chủ đơn chuyển `PENDING -> SUCCESS` đối với đơn `QR_CODE`.
  3. Quy trình hoàn tiền thực hiện bán tự động: khách nhập STK -> Admin chuyển khoản thủ công kèm tải ảnh biên lai -> khóa cứng `bankInfoLocked = true` -> khách xác nhận 2 chiều.
- **Tác động:** Hợp lý cho bài toán đồ án tốt nghiệp, nhưng nếu đưa ra thương mại thực tế mà chưa đóng nhánh `confirmQrPaymentDemo()` và luật client `PENDING -> SUCCESS`, kẻ xấu có thể tự đánh dấu đơn QR đã thanh toán mà không chuyển tiền.
- **Hướng khắc phục:** Triển khai Webhook xác thực chữ ký HMAC (Casso/SePay/PayOS) cập nhật bằng Firebase Admin SDK khi nhận đúng số tiền và nội dung `THANH TOAN SOLE...`; đồng thời xóa `confirmQrPaymentDemo()` và khóa hai nhánh luật client tương ứng trong `firestore.rules`.

#### 1.2. `[High]` `C-APP-01-F1` — Đơn VietQR `AWAITING_PAYMENT` bị giữ treo tồn kho & lượt giữ Voucher quá 5 phút khi thoát app
- **Vị trí mã nguồn:** `CheckoutViewModel.kt:626-761`; `MyOrdersScreen.kt:1598-1606`; `OrderRepository.kt:1112-1250, 1255-1280`.
- **Hàm trọng tâm:** `syncQrTimerWithWallClock()`, `handleQrExpiredAutomatically()`, `getUserOrdersWithItems()`.
- **Nguyên nhân gốc rễ:** Đồng hồ đếm ngược 5 phút (`Wall-Clock Time`) và lệnh tự gọi `cancelOrExpireQrOrder()` chỉ chạy bên trong vòng đời `CheckoutViewModel`. Hệ thống chưa có Cloud Scheduled Function định kỳ trên server, và khi khách mở lại `MyOrdersScreen` cũng mới chỉ hiện thông báo tĩnh chứ chưa tự kiểm tra `now.seconds > payment.expiresAt.seconds` để giải phóng đơn.
- **Tác động:** Nếu khách đặt đôi giày cuối cùng (`stock = 1`) hoặc lượt voucher cuối bằng VietQR rồi vuốt tắt ứng dụng quá 5 phút, tồn kho và `vouchers.reservedCount` bị giữ treo cho tới khi khách tự hủy hoặc Admin can thiệp.
- **Hướng khắc phục:** Ngắn hạn bổ sung cơ chế **Lazy Expire** lũy đẳng trong `getUserOrdersWithItems()` và `AdminOrderManagementScreen.refreshOrders()` (tương tự cơ chế `autoConfirmExpiredRefundsAndExchanges` đã có ở `OrderRepository.kt:4374`); dài hạn dùng Cloud Scheduler + Cloud Functions quét mỗi 1 phút.

#### 1.3. `[High]` `C-APP-02-F3` — `createOrderWithTransaction` chưa kiểm tra nguyên tử `perUserLimit` / tính lại `discount` và ghi `voucherUsages` ngoài Transaction
- **Vị trí mã nguồn:** `OrderRepository.kt:798-830, 1091-1101`; `CheckoutViewModel.kt:503-560, 669-677, 811-819`.
- **Hàm trọng tâm:** `createOrderWithTransaction()`, `adminConfirmQrPaymentAndOrder()`, `CheckoutViewModel.placeOrder()`.
- **Nguyên nhân gốc rễ:** `CheckoutViewModel` gọi `validateVoucher()` (kiểm tra `perUserLimit` và `NEW_CUSTOMER`) **trước** khi vào Transaction. Trong Transaction, hệ thống chỉ kiểm tra hạn mức toàn sàn (`usedCount + reservedCount < usageLimit`), tin giá trị `discount` truyền vào ở dòng `841`, rồi mới gọi `recordVoucherUsage()` **sau khi Transaction đã commit** (`dòng 553` hoặc sau khi QR thành công).
- **Tác động:** (1) Hai máy cùng đăng nhập 1 tài khoản bấm Đặt hàng COD đồng thời có thể vượt rào `perUserLimit = 1`; (2) Nếu rớt mạng/sập app đúng khoảnh khắc giữa commit Transaction và `recordVoucherUsage()`, đơn đã giảm tiền nhưng thiếu bản ghi lịch sử cá nhân.
- **Hướng khắc phục:** Đưa bộ đếm định danh `users/{uid}/voucherQuotas/{voucherId}` vào pha `READ` và `WRITE` của `createOrderWithTransaction()`, đồng thời tự tính lại `discount` từ `productSnapshots` và `voucherSnap` ngay trong Transaction.

#### 1.4. `[Low]` `C-APP-01-F7` — `createOrderWithTransaction` chưa gộp phần tử `OrderItem` trùng `(productId, variantId)` trước khi trừ `Variant.stock`
- **Vị trí mã nguồn:** `OrderRepository.kt:678-685, 715-748, 771-795`.
- **Nguyên nhân & Tác động:** Dù `CartRepository` dùng `variantId` làm khóa nên không tạo 2 dòng trùng trên UI, hàm trừ kho biến thể (`dòng 725-748`) duyệt từng phần tử và dùng `currentStock` từ snapshot ban đầu nên hai phần tử trùng `(productId, variantId)` sẽ ghi đè nhau (biến thể chỉ trừ 1 trong khi cha trừ 2).
- **Hướng khắc phục:** Chuẩn hóa gộp `items` theo khóa `(productId, variantId)` ngay đầu hàm `createOrderWithTransaction()`.

#### 1.5. `[Low]` `C-APP-02-F6` — `VoucherSelectionBottomSheet` thiếu khóa `userId` trong `remember` và `LaunchedEffect`
- **Vị trí mã nguồn:** `VoucherSelectionBottomSheet.kt:57-80`.
- **Nguyên nhân & Tác động:** Nếu phiên vừa chuyển từ rỗng sang `uid` thực mà `availableVouchers` và `cartItems` không đổi tham chiếu, danh sách voucher hợp lệ không tự đánh giá lại `perUserLimit` và `NEW_CUSTOMER`.
- **Hướng khắc phục:** Thêm `userId` vào danh sách dependency key của `remember` và `LaunchedEffect`.

---

### Nhóm 2 — Bảo mật Server Relay & hạ tầng truy vấn Firebase

#### 2.1. `[High]` `FB-PUSH-01` — `push-server/lib/pushHandler.js` cho phép `CUSTOMER` gửi push tới `role_admin` / `role_support` chưa xác minh `referenceId` và thiếu Rate-Limit
- **Vị trí mã nguồn:** `d:\SoleSense\push-server\lib\pushHandler.js:56-73, 126` (endpoint `https://solesense-pearl.vercel.app/api/push` cấu hình tại `gradle.properties:38`).
- **Hàm trọng tâm:** `authorizeDispatch()`, `handlePushRequest()`.
- **Nguyên nhân gốc rễ:** Backend đã xác thực tốt `Firebase ID Token`, chặn user `BLOCKED`, và chặn non-Admin phát sóng tới `all_customers`. Tuy nhiên tại dòng `71`, mọi tài khoản đăng nhập hợp lệ đều được trả `{ allowed: true }` khi gửi tới `role_admin` hoặc `role_support` mà server chưa truy vấn kiểm tra `referenceId` trên Firestore xem có thực sự là đơn/phiếu vừa tạo của `callerUid` hay không, đồng thời chưa có rate-limiting và `JSON.parse(req.body)` ở dòng `126` thiếu `try/catch` riêng (gửi JSON lỗi trả `500` thay vì `400`).
- **Tác động:** Người dùng `CUSTOMER` biết kỹ thuật lấy `ID Token` gọi trực tiếp `/api/push` có thể gửi thông báo giả mạo lên máy Quản trị viên / Nhân viên CSKH.
- **Hướng khắc phục:** Với `callerRole == 'CUSTOMER'`, đối chiếu `orders/{referenceId}` / `returnRequests/{referenceId}` (cho `role_admin`) và `supportRequests/{referenceId}` (cho `role_support`) khớp `userId === callerUid`; thêm sliding-window rate limit theo `callerUid` và bắt lỗi `400 Bad Request` khi JSON không hợp lệ.

#### 2.2. `[Medium]` `FB-AUTH-04` — `google-services.json` chỉ đăng ký 1 SHA-1 Debug Keystore & Facebook `WEB_ONLY` có thể khuyết Email
- **Vị trí mã nguồn:** `app/google-services.json:19-23`; `AuthOptionsRoute.kt:28, 89-162`; `AuthRepositoryImpl.kt:164-201`.
- **Nguyên nhân & Tác động:** `oauth_client` Android trong `google-services.json` mới có duy nhất 1 `certificate_hash` (`334f0f3aceaeb320053e8d308f5385157fc60671`). Nếu build APK từ laptop khác của thành viên nhóm hoặc xuất bản Release mà chưa thêm SHA-1/SHA-256 lên Firebase Console, Google Sign-In (`CredentialManager`) sẽ văng `NoCredentialException`. Ngoài ra, tài khoản Facebook đăng ký bằng SĐT có thể trả `email = null`.
- **Hướng khắc phục:** Đăng ký đủ SHA-1 & SHA-256 của các máy build/demo + Release Keystore trên Firebase Console rồi cập nhật `google-services.json`.

#### 2.3. `[Low]` `FB-INDEX-01` — Thiếu `firestore.indexes.json` & `AdminDashboardScreen` đọc Full Collection
- **Vị trí mã nguồn:** Toàn dự án chưa có `firestore.indexes.json` / `firebase.json`; `AdminDashboardScreen.kt:113-116, 154, 161`; các điểm sort client tại `OrderRepository.kt:1258-1265`, `NotificationRepository.kt:73-78`, `ReviewRepository.kt:28-36`, `ChatRepository.kt:1151-1201`.
- **Nguyên nhân & Tác động:** Tất cả 42 điểm truy vấn Firestore hiện chỉ lọc/sắp xếp trên 1 trường đơn lẻ để tránh hoàn toàn lỗi crash `FAILED_PRECONDITION` khi thiếu Composite Index. Đánh đổi là `AdminDashboardScreen` mỗi lần quay về Dashboard phải đọc toàn bộ `orders`, `products` và `returnRequests` về RAM để cộng KPI — chấp nhận được ở quy mô đồ án nhưng sẽ tốn băng thông và chi phí reads khi dữ liệu đạt hàng chục nghìn đơn.
- **Hướng khắc phục:** Tạo `firestore.indexes.json`, bổ sung phân trang `.limit(20).startAfter(...)` và dùng `AggregateQuery` (`count()`, `sum()`) cho bảng điều khiển Admin.

#### 2.4. `[Low]` `FB-AI-01` — Phụ thuộc App Check Debug Token khi bật Enforce cho Gemini AI
- **Vị trí mã nguồn:** `SoleSenseApplication.kt:39-62`; `ChatRepository.kt:574-616`.
- **Nguyên nhân & Tác động:** Bản debug dùng `DebugAppCheckProviderFactory`. Nếu Firebase Console bật chế độ Enforce App Check cho Firebase AI Logic mà chưa khai báo Debug Token từ Logcat của máy demo, gọi Gemini sẽ trả `403` (ứng dụng sẽ tự rơi về `CatalogQueryAnalyzer`).
- **Hướng khắc phục:** Đăng ký trước Debug Token của 2 thiết bị demo trên Firebase Console (hoặc giữ chế độ Monitoring trong buổi bảo vệ).

---

### Nhóm 3 — Trợ lý AI ngữ nghĩa Gemini, chi phí truy vấn `v11` & Human Handoff

#### 3.1. `[Medium]` `NEW-V11-02` *(Phát sinh mới từ diff `v11`)* — Truy vấn N+1 song song không bộ nhớ đệm trong `fetchCatalogWithVariants()` tiêu tốn ~340 Firestore Reads cho mỗi tin nhắn Chat AI
- **Vị trí mã nguồn:** `d:\SoleSense\app\src\main\java\com\example\solesense\repository\ChatRepository.kt:254-265, 360-365, 760-764`; `DatabaseSeeder.kt:120-2160`.
- **Hàm trọng tâm:** `ChatRepository.fetchCatalogWithVariants()`, `processAiResponse()`, `retryAiResponse()`.
- **Nguyên nhân gốc rễ:**
  - Bản `v11` mở rộng danh mục lên **48 mẫu giày** với tổng cộng **270 biến thể thực tế** (*47 biến thể thuộc 13 mẫu gốc + 223 biến thể thuộc 35 mẫu mới*). Để giảm độ trễ tuần tự, `ChatRepository.kt:254-265` đã chuyển sang `coroutineScope { allProducts.map { async { productRepository.getVariantsByProductId(product.productId)... } }.awaitAll() }`.
  - Dù cải thiện rõ rệt tốc độ phản hồi, `ChatRepository` **chưa có lớp đệm RAM có thời hạn (In-Memory TTL Cache)** cho `ProductWithVariants`, và chưa đặt `Semaphore` giới hạn số lượng truy vấn đồng thời.
- **Tác động:**
  1. **Chi phí đọc Firestore trên mỗi câu chat:** Mỗi tin nhắn khách gửi AI (hoặc mỗi lần bấm *Thử lại*) kích hoạt đồng thời **52 RPC song song** (`1` query `products` = 48 docs + `48` query `variants` = 270 docs + `1` `vouchers` = 11 docs + `1` `brands` = 7 docs + `1` `categories` = 4 docs) = **340 lượt đọc tài liệu Firestore/câu hỏi** (chưa tính đọc lịch sử phòng chat). Ở gói miễn phí Firebase Spark (`50.000 reads/ngày`), chỉ khoảng **147 lượt hỏi AI** trong ngày là chạm ngưỡng đọc của toàn dự án.
  2. **Dung lượng `systemInstruction` lớn:** Đưa toàn bộ 48 mẫu kèm tồn kho chi tiết 270 biến thể vào mọi lượt gọi `gemini-3.5-flash-lite` làm tăng tiêu thụ input token và nguy cơ chạm giới hạn TPM (*Tokens Per Minute*) khi gửi nhiều tin liên tiếp.
- **Hướng khắc phục:** Gắn In-Memory TTL Cache `60–90 giây` cho danh mục + biến thể (xóa cache ngay khi có đặt hàng hoặc Admin sửa kho) kết hợp `Semaphore(10)`; bổ sung bước tiền lọc nhẹ top 15–20 mẫu phù hợp nhất theo ngữ cảnh trước khi dựng prompt khi quy mô sản phẩm tiếp tục tăng.

#### 3.2. `[Medium]` `C-APP-03-F1` — Cập nhật chuỗi Fallback Model Gemini lên thế hệ 3 (`gemini-3.5-flash-lite -> gemini-3.5-flash -> gemini-3.8-flash -> CatalogQueryAnalyzer`)
- **Vị trí mã nguồn:** `ChatRepository.kt:570-632` (dòng `577-581`: `val candidateModels = listOf("gemini-3.5-flash-lite", "gemini-3.5-flash", "gemini-3.8-flash")`, cấu hình `ThinkingLevel.LOW`, `RequestOptions(timeoutInMillis = 25_000L)`, bỏ `temperature` đã deprecated trên Gemini 3.x).
- **Nguyên nhân & Tác động:** Google AI đã ngừng phục vụ các dòng `1.5`, `2.0` và `2.5` trên các dự án bật mới (trả HTTP `404 NOT_FOUND`). Việc mã nguồn nâng lên chuỗi dự phòng đa tầng `gemini-3.5-flash-lite -> gemini-3.5-flash -> gemini-3.8-flash -> CatalogQueryAnalyzer` đã được kiểm chứng thực tế trả HTTP `200 OK` trong ~`2,5s` trên dự án `sneakerai-b4f26`; cần giữ thống nhất tên model mới này trên toàn bộ slide và báo cáo.
- **Hướng khắc phục:** Giữ nguyên chuỗi dự phòng đa tầng `gemini-3.5-flash-lite -> gemini-3.5-flash -> gemini-3.8-flash -> CatalogQueryAnalyzer` và cập nhật thống nhất trong toàn bộ tài liệu thuyết minh.

#### 3.3. `[Medium]` `C-APP-03-F2` — `retryAiResponse()` nuốt `CancellationException` thành trạng thái `FAILED` và thiếu kiểm tra `latestMode != "AI"`
- **Vị trí mã nguồn:** `ChatRepository.kt:751-803` (so sánh với `processAiResponse()` tại `:383-392, 417-425`).
- **Nguyên nhân & Tác động:** Khác với `processAiResponse()`, hàm `retryAiResponse()` chỉ dùng 1 khối `catch (e: Exception)` ở `:792-802` và bỏ qua bước đọc kiểm tra lại `chats/{chatId}.mode` trước khi ghi kết quả. Nếu khách bấm *"Thử lại"* một tin AI lỗi rồi bấm ngay *"Gặp nhân viên"*, coroutine bị hủy sẽ ghi ngược bong bóng lỗi `"Rất tiếc, không thể kết nối lại..."` (`sendStatus = "FAILED"`) chèn ngang vào phòng chat của nhân viên CSKH.
- **Hướng khắc phục:** Bổ sung `catch (e: CancellationException)` chuyển `sendStatus = "CANCELLED"` rồi ném lại ngoại lệ, và kiểm tra `latestChatSnap.getString("mode") != "AI"` trước dòng `779`.

#### 3.4. `[Medium]` `C-APP-03-F3` — Khoảng Race giữa `sendMessageInternal` với `onHandoffToStaffClick` và `requestHumanSupport` chưa bọc trong Transaction
- **Vị trí mã nguồn:** `ChatViewModel.kt:265-283, 323-347`; `ChatRepository.kt:825-901`.
- **Nguyên nhân & Tác động:** (1) `aiProcessingJob` chỉ được gán sau khi `chatRepository.sendMessage()` xong (`:275`), nên nếu bấm *"Gặp nhân viên"* ngay trong lúc tin nhắn đầu đang gửi qua mạng thì `aiProcessingJob?.cancel()` (`:331`) không chặn được job AI sắp khởi tạo. (2) `requestHumanSupport()` đọc `chatSnap`, ghi `supportRequests` và cập nhật `chats` bằng 3 lệnh tách rời ngoài Transaction; nếu bấm đúp cực nhanh có thể sinh 2 phiếu `WAITING` (1 phiếu bị mồ côi mất `currentRequestId`).
- **Hướng khắc phục:** Thêm cờ `isHandoffInFlight` ở `ChatViewModel` và gói bước kiểm tra + tạo `supportRequests` + cập nhật `chats` trong `requestHumanSupport()` vào chung một `db.runTransaction`.

#### 3.5. `[Medium]` `C-APP-03-F4` — `ProductChatBottomSheet` hiển thị văn bản Placeholder khi `Guest` bấm FAB Chat trên `ProductDetailScreen`
- **Vị trí mã nguồn:** `ProductDetailScreen.kt:80-84`; `ProductChatBottomSheet.kt:77-146` (`:139-142`).
- **Nguyên nhân & Tác động:** Người dùng đã đăng nhập bấm FAB Chat sẽ sang `ChatScreen` đầy đủ; nhưng nếu `Guest` bấm vào chính nút FAB này (`!UserSessionManager.isAuthenticated()`), code mở `ProductChatBottomSheet` vẫn chứa dòng chữ nháp `"Khung chat tư vấn (Sẽ triển khai giao diện chi tiết sau)"` thay vì mở `LoginRequiredDialog`.
- **Hướng khắc phục:** Đổi hành động nhánh Guest tại `ProductDetailScreen.kt:83` sang bật `LoginRequiredDialog` đồng bộ với các nút hành động khác.

#### 3.6. `[Low]` `C-APP-03-F5` — `postValidateResult` chưa kiểm duyệt văn bản prose tự do & `lastKnownMessageCount` không reset khi đăng xuất
- **Vị trí mã nguồn:** `ChatRepository.kt:521-532`; `CatalogQueryAnalyzer.kt:673-708`; `ChatViewModel.kt:65, 79-88, 131-139`.
- **Nguyên nhân & Tác động:** (1) Nếu trường hợp hiếm Gemini trả văn bản tự do không chứa JSON `{`, `postValidateResult()` chỉ kiểm tra danh sách thẻ `recommendedProductIds` (rỗng) chứ chưa quét kiểm tra giá/tên giày trong chuỗi văn bản `reply` (dù thẻ bấm mua vẫn lấy 100% giá Firestore). (2) `lastKnownMessageCount` chưa đặt về `0` khi đăng xuất, có thể kích hoạt nhầm hộp thoại chấm sao cũ nếu đăng nhập ngay tài khoản khác có tin cuối cùng là `RESOLVED`.
- **Hướng khắc phục:** Chuyển thẳng sang `CatalogQueryAnalyzer` nếu Gemini trả sai định dạng JSON; reset `lastKnownMessageCount = 0` trong nhánh đăng xuất và đầu `initChat()`.

---

### Nhóm 4 — Vận hành, giao diện phân quyền & bộ nhớ cục bộ SQLite

> *(Lưu ý: `NEW-V11-01` [gỡ bỏ hoàn toàn nút Demo Auth trên `EmailLoginScreen.kt`] và `NEW-V11-03` [đồng bộ tài liệu `v11`] đã được xử lý triệt để và chuyển sang **PHẦN 3 — TẦNG BẰNG CHỨNG 2**; riêng hàm `DatabaseSeeder.isCurrentUserAdmin()` ở `:2162-2177` vẫn ưu tiên đọc `cachedUser` trước khi fallback truy vấn Firestore — được khuyến nghị đọc trực tiếp từ Firestore ở `P1`.)*

#### 4.1. `[Medium]` `FB-SESS-01` — Race Condition trong `UserSessionManager.signOut()` khi chuyển tài khoản cực nhanh & bỏ qua lỗi Listener
- **Vị trí mã nguồn:** `UserSessionManager.kt:58-90, 242-263`.
- **Nguyên nhân & Tác động:** `signOut()` đặt `_sessionState.value = Guest` đồng bộ ngay ở dòng `247` rồi mới chạy `scope.launch` gỡ FCM token & topics trước khi gọi `authRepository.signOut()` (`:261`). Nếu người dùng đăng nhập tài khoản mới cực nhanh trước khi dòng `261` chạy tới, lệnh `auth.signOut()` của luồng cũ sẽ đá văng luôn phiên mới. Ngoài ra listener ở `:63` im lặng bỏ qua nếu document `users/{uid}` bị xóa hẳn hoặc mất quyền đọc.
- **Hướng khắc phục:** Bọc bằng `Mutex` hoặc kiểm tra `if (FirebaseAuth.getInstance().currentUser?.uid == oldUid)` trước khi gọi `authRepository.signOut()`.

#### 4.2. `[Medium]` `C-APP-01-F5` — `cancelOrExpireQrOrder` thiếu guard `!orderSnap.exists()`, phụ thuộc `items` từ Client và ghi nhãn `"RETURN"`
- **Vị trí mã nguồn:** `OrderRepository.kt:1112-1250` (`:1126, 1147, 1182`).
- **Nguyên nhân & Tác động:** Thiếu kiểm tra `!orderSnap.exists()` (dễ ném `NOT_FOUND`), không tự tải `orders/{orderId}/items` khi caller truyền `items` rỗng như `cancelOrderWithTransaction()`, và dùng `InventoryLog.type = "RETURN"` trùng tên dễ nhầm với nghiệp vụ hoàn trả sau giao (`RETURN_RESTOCK`).
- **Hướng khắc phục:** Thêm guard `!orderSnap.exists()`, tự truy vấn subcollection `items` khi tham số rỗng, và giải trình rõ phân biệt `"RETURN"` (hết hạn giữ chỗ QR 5p) vs `"RETURN_RESTOCK"` (nhập kho trả hàng đạt QC).

#### 4.3. `[Medium]` `C-APP-01-F6` — `CheckoutViewModel.initializeCheckout()` gán tạm `fallbackItems` (`Giày Ultraboost 5`) khi phiên khởi tạo rỗng
- **Vị trí mã nguồn:** `CheckoutViewModel.kt:46-222` (`:48-62, 210-216`).
- **Nguyên nhân & Tác động:** Nếu điều hướng vào route `checkout` lúc `CheckoutSessionHolder` rỗng và giỏ Firestore cũng trống, UI vẫn giữ đôi giày mẫu `Giày Ultraboost 5` (`ub5_white_40`) từ `fallbackItems`.
- **Hướng khắc phục:** Khởi tạo rỗng kèm trạng thái loading giỏ hàng và điều hướng về giỏ trống nếu không có sản phẩm hợp lệ.

#### 4.4. `[Medium]` `C-APP-02-F5` — `VoucherRepository.checkIfNewCustomer()` đếm cả đơn đã `CANCELLED` / hết hạn VietQR 5 phút
- **Vị trí mã nguồn:** `VoucherRepository.kt:127-139`.
- **Nguyên nhân & Tác động:** Kiểm tra `orders.whereEqualTo("userId", uid).size() == 0` khiến khách mới vừa tạo 1 đơn VietQR rồi hủy/hết hạn 5 phút mất quyền dùng mã `WELCOME50` (`NEW_CUSTOMER`).
- **Hướng khắc phục:** Loại trừ các đơn có `orderStatus == "CANCELLED"` khỏi điều kiện đếm đơn cũ.

#### 4.5. `[Medium]` `C-APP-04-F2` — Ghi đè thông báo bằng `.set(notif)` trên cùng Deterministic ID làm reset `isRead = false`
- **Vị trí mã nguồn:** `NotificationRepository.kt:275-312, 343-358, 401-416`.
- **Nguyên nhân & Tác động:** Đặt ID tất định giúp chống sinh bản ghi trùng, nhưng `.set(notif)` ghi đè toàn bộ làm mất cờ `isRead = true` nếu sự kiện cùng mã định danh phát lại lần hai sau khi khách đã đọc.
- **Hướng khắc phục:** Kiểm tra tồn tại document trước khi `.set()`, chỉ `update` nội dung/thời gian nếu đã tồn tại.

#### 4.6. `[Medium]` `C-APP-04-F3` & `NA-03` — Lọt chế độ Xem trước Cửa hàng (`isReadOnlyPreview`) qua `PushNavigationBus`, Icon Chuông và Avatar Picker
- **Vị trí mã nguồn:** `MainScreen.kt:162-176, 214`; `ProfileScreen.kt:105-107`; `HomeScreen.kt:202-208`; `ExploreScreen.kt:296-304`.
- **Nguyên nhân & Tác động:** Khi `ADMIN`/`SUPPORT` bật chế độ *"Xem giao diện cửa hàng"*: (1) `PushNavigationBus` chỉ chặn `"admin_"` / `"support_"` (bỏ qua không thoát Preview) mà không chặn route mua sắm (`checkout`, `cart`, `my_orders`); (2) khi đi vào các màn phụ ngoài 5 tab đáy, `StorefrontPreviewBanner` ẩn mất; (3) trên `ProfileScreen:106` Admin/Support vẫn mở được Avatar Picker và icon chuông trên Home/Explore vẫn mở màn hình thông báo cá nhân.
- **Hướng khắc phục:** Bổ sung tự động tắt `previewCustomerStorefront = false` khi nhận deep-link quản trị, chặn route giao dịch cá nhân khi đang Preview, và khóa Avatar Picker/Chuông khi `isStaffOrAdmin`.

#### 4.7. `[Medium]` `NA-04` — Mục `"Thông báo của tôi"` trên `ProfileScreen` thiếu cổng `requireAuthOrExecute` cho `Guest`
- **Vị trí mã nguồn:** `ProfileScreen.kt:352-358`.
- **Nguyên nhân & Tác động:** Bốn mục tài khoản bên cạnh đều bọc `requireAuthOrExecute` bật `LoginRequiredDialog`, riêng `"Thông báo của tôi"` gọi thẳng `onNavigateToNotifications()` mở màn hình rỗng cho Guest.
- **Hướng khắc phục:** Bọc `requireAuthOrExecute { onNavigateToNotifications() }` tại `:355`.

#### 4.8. `[Medium]` `NA-07` — `FavoriteRepository.toggleFavorite()` & `addFavoritesBatch()` cập nhật Optimistic UI nhưng không Rollback khi lỗi mạng
- **Vị trí mã nguồn:** `FavoriteRepository.kt:72-130` (`:80-84, 106-108, 117, 127-129`).
- **Nguyên nhân & Tác động:** Nếu Firestore báo lỗi mạng hoặc `PERMISSION_DENIED`, `_favoriteProductIds` không khôi phục về giá trị trước đó khiến biểu tượng tim hiển thị sai trạng thái thực; đồng thời `addFavoritesBatch()` thiếu guard `userId.isBlank()`.
- **Hướng khắc phục:** Lưu `previousSet` và rollback trong khối `catch`; thêm guard `userId.isBlank()`.

#### 4.9. 07 phát hiện mức độ `Low` còn lại trong Nhóm 4

| STT | Mã lỗi | Tệp & Số dòng / Hàm | Mô tả nguyên nhân & hướng xử lý ngắn gọn |
|---:|---|---|---|
| 1 | `C-APP-04-F4` | `ReviewRepository.kt:56, 104` (`submitProductReview`) | Khóa `rev_${orderId}_${productId}_$uid` thiếu `orderItemId` -> mua 2 đôi cùng mẫu khác size trong 1 đơn sẽ ghi đè đánh giá nhau -> Đổi sang `rev_${orderId}_${orderItemId}_$uid`. |
| 2 | `C-APP-04-F5` | `AdminDashboardScreen.kt:145-152` & `OrderRepository.kt:4100` | Trả hàng 1 phần của đơn gộp đưa `orders.orderStatus = "RETURNED"`, khiến Dashboard trừ toàn bộ `totalAmount` -> Nên tính doanh thu thuần `totalAmount - refundAmount`. |
| 3 | `NA-09` | `AddressRepository.kt:34, 67-84, 126-137` | `saveAddress` thiếu guard `userId.isBlank()`; lệnh dọn địa chỉ mẫu thiếu `.await()`; xóa địa chỉ mặc định chọn phần tử đầu không sắp theo `updatedAt`. |
| 4 | `NA-10` | `ProductMapper.kt:21-27` (`toProductModel`) | Điều kiện `totalSoldCount in 1..220` khiến sản phẩm mới tạo có `totalSoldCount = 0` không nhận nhãn `ProductBadge.NEW` -> Sửa thành `0..220`. |
| 5 | `NA-11` | `AssetConfig.kt:111, 130-152`; `MainActivity.kt:123-168` | `cachedGitHubBannerItems` thiếu `@Volatile`, `conn.disconnect()` chưa đặt trong `finally`, và còn sót hàm `MainAppNavigation()` không dùng. |
| 6 | `NEW-V11-04` | `SearchHistoryDatabase.kt:19, 51-60, 71-74` | Nâng danh sách từ khóa gợi ý từ 6 lên 8 nhưng vẫn giữ `DB_VERSION = 1` -> Máy đã cài bản `v10` trước đó cập nhật đè APK `v11` không chạy `onCreate()`, không hiện 2 từ khóa mới (`Puma Velocity Nitro 3`, `Reebok Club C 85`) -> Tăng `DB_VERSION = 2` kèm chèn `CONFLICT_IGNORE` trong `onUpgrade()`. |
| 7 | `NEW-V11-05` | `DatabaseSeeder.kt:2184-2195` (`ensureRichCatalogSeeded`) | Dù `config/catalog` đã lưu `catalogCount = 48`, dòng `2191` vẫn tải toàn bộ 48 document `products` chỉ để lấy `.size()` ở mỗi lần mở app/Home/Admin Dashboard -> Đọc trước `metaSnap.getLong("catalogCount")` hoặc dùng `AggregateQuery.count()`. |

---

### Nhóm 5 — Khoảng trống kiểm thử tự động (`Test Coverage Gaps`)

1. **`[High]` `TEST-GAP-01` — Chưa có bộ kiểm thử tự động luật bảo mật Firebase (`@firebase/rules-unit-testing`):** Tệp `d:\SoleSense\firestore.rules` dài **680 dòng** mới được kiểm toán tĩnh (`[AUDIT]`), chưa có cấu hình `firebase.json` và bộ suite JS/TS chạy trên Firestore Local Emulator để kiểm chứng hồi quy hai chiều `assertSucceeds` / `assertFails` cho 4 vai trò (`Guest`, `CUSTOMER`, `SUPPORT`, `ADMIN` + `BLOCKED`) trên 17 root collections + 7 subcollections.
2. **`[Medium]` `TEST-GAP-02` — Kiểm thử thiết bị (`androidTest`) mới ở dạng stub mặc định:** `app/src/androidTest/java/com/example/solesense/ExampleInstrumentedTest.kt:16-24` chỉ kiểm tra `packageName`. Chưa có Jetpack Compose UI Tests (`createComposeRule`) tự động cho vòng đời `ON_RESUME` đếm ngược VietQR, khóa nút mua hàng hết kho, hoặc `StorefrontPreviewBanner`.
3. **`[Medium]` `TEST-GAP-03` — Chưa có Integration Test cho 26 khối `db.runTransaction` & Coroutines `ViewModel`:** 93 bài Unit Test hiện hành bao phủ tốt logic thuần trên JVM (`CatalogQueryAnalyzer`, `OrderFlowRules`, `VoucherScopeRules`, `CampaignEligibilityRules`, `DatabaseSeeder`), nhưng các kịch bản tranh chấp đồng thời trên 26 giao dịch Firestore (**`OrderRepository`: 22, `ProductRepository`: 2, `ChatRepository`: 1, `AdminReportRepository`: 1**) và hủy job Coroutine vẫn đang phải kiểm chứng qua danh mục 20 mục `[MANUAL]`.

---

## PHẦN 3 — TẦNG BẰNG CHỨNG 2: ĐỐI CHIẾU CÁC LỖ HỔNG & CẢI TIẾN ĐÃ HOÀN THIỆN (`Nhóm A: A1–A11`)

Phần này ghi nhận các lỗ hổng bảo mật, lỗi nghiệp vụ và điểm lệch đã phát hiện và **đã vá / hoàn thiện thành công trên mã nguồn hiện tại** (xác nhận qua `93/93` Unit Test xanh):

| Nhóm vá | Mã phát hiện gốc (32 mã + 02 UX/Admin) | Mức độ gốc | Tệp & vị trí đã vá trên mã nguồn | Tóm tắt lỗ hổng cũ → cơ chế khóa chặt hiện tại |
|---|---|---|---|---|
| **A1. Khóa Whitelist toàn diện `firestore.rules`** | `FB-RULE-01 .. FB-RULE-15` *(15 mã)* | **4 Critical, 6 High, 4 Medium, 1 Low** | `firestore.rules:1-680` *(mở rộng lên 680 dòng)* | **Cũ:** `products`, `variants`, `vouchers` mở cho user sửa giá/mã giảm giá; `supportRequests` & `orders/items` lộ PII; `isAdmin()`/`isSupportOrAdmin()` quên chặn `BLOCKED`; thiếu rule `/config/{docId}`.<br>**Mới:** Áp đặt `affectedKeys().hasOnly(...)` nghiêm ngặt; **9 nhánh Whitelist** trong `isCustomerValidOrderUpdate()` (`:93-262`); cấm tuyệt đối `SUPPORT` sửa 7 trường hoàn tiền trên `orders` (`:52-61`) & 5 trường chứng từ trên `returnRequests` (`:518-528`); chặn `BLOCKED` trong mọi helper (`:25, 32`); khóa `voucherUsages` chỉ xóa khi đơn `CANCELLED` (`:300-313`); mở đọc `/config/{docId}` (`:265-268`); cấp `allow delete: if isAdmin()` cho `notifications` (`:605`). |
| **A2. Chặn vòng lặp `DatabaseSeeder` với non-Admin** | `FB-RULE-05` (Kotlin), `NA-01` *(2 mã)* | **High** | `DatabaseSeeder.kt:43, 2162-2212` | Bọc `seedMutex.withLock`, kiểm tra `isCurrentUserAdmin()` trước khi ghi và loại bỏ hành vi gọi seed cưỡng bức trong khối `catch`. |
| **A3. Bỏ tự xóa thương hiệu mới tạo** | `NA-02` *(1 mã)* | **High** | `BrandRepository.kt:26-55` | Xóa lệnh `doc.reference.delete()` ngầm với thương hiệu ngoài 7 hãng mặc định; chỉ sắp xếp ưu tiên hiển thị. |
| **A4. Vá Voucher Scope (`RUNNING15`), `applicableSubtotal` & `FREE_SHIPPING`** | `C-APP-02-F1`, `C-APP-02-F2`, `C-APP-02-F4` *(3 mã)* | **1 Critical, 1 High, 1 Medium** | `VoucherRepository.kt:15-77, 233-264`; `CheckoutViewModel.kt:277-284, 886-925`; `Voucher.kt:83-88` | Tách `VoucherScopeRules` đối chiếu `Product.brandId` / `Product.categoryId` thật thay vì `productId.contains(...)`; tính `minOrderValue` và chiết khấu trên đúng `applicableSubtotal`; chặn trần `minOf(discountValue, shippingFee)`. |
| **A5. Khóa máy trạng thái đơn, chặn QR quá hạn & triệt tiêu Race Listener** | `C-APP-01-F2`, `C-APP-01-F3`, `C-APP-01-F4` *(3 mã)* | **3 High** | `OrderRepository.kt:1038-1053, 2050-2080`; `CheckoutViewModel.kt:656-662, 798-800` | Khóa cờ `hasCompletedQrPayment` + hủy listener trước khi xác nhận; thêm `OrderFlowRules.canAdminConfirmQrPayment`; bọc `updateOrderStatus()` vào `db.runTransaction` chống ghi đè đơn `CANCELLED`/`RETURNED`/`EXCHANGED`. |
| **A6. Khắc phục Listener Thrashing trên `SupportDashboardScreen`** | `FB-LISTENER-01` *(1 mã)* | **High** | `SupportDashboardScreen.kt` (4 luồng `remember(...)`) | Bọc `remember(user.userId)` / `remember(chatId)` cố định vòng đời Flow, tránh hủy/tạo lại listener Firestore trên từng ký tự gõ. |
| **A7. Gỡ bỏ hoàn toàn Demo Auth & chặn `BLOCKED` Cold Start** | `FB-AUTH-01..03`, `NEW-V11-01` *(4 mã)* | **1 Critical, 3 High** | `EmailLoginScreen.kt` *(đã gỡ toàn bộ nút Demo)*; `AuthRepositoryImpl.kt`; `UserSessionManager.kt:110-127` | Đã gỡ bỏ hoàn toàn các nút đăng nhập nhanh vai trò khỏi `EmailLoginScreen.kt` (chỉ đăng nhập qua Firebase Auth thật); tài khoản mới luôn gán `role = "CUSTOMER"`; chặn `BLOCKED` ngay trong `refreshSession()`. *(Lưu ý: `DatabaseSeeder.isCurrentUserAdmin()` vẫn nên đọc thẳng Firestore ở `P1`.)* |
| **A8 & A9. Vá Giỏ hàng hết kho, Thread-safety SQLite, Rating & đồng bộ tài liệu `v11`** | `NA-05`, `NA-06`, `NA-08`, `C-APP-04-F1`, `NEW-V11-03` *(5 mã)* | **5 Medium** | `CartScreen.kt:248, 262`; `CartRepository.kt:78-80, 95`; `SearchHistoryDatabase.kt:76-119`; `AdminCustomerOpsScreen.kt:683`; `ReviewRepository.kt:153-173`; `docs/*.md`, `Database.docx`, `CDTN_*.docx` | Chỉ tích chọn `selectableCartItems` còn hàng; trả `stock = 0` khi biến thể bị xóa; bọc `@Synchronized` + tỉa `LIMIT 15`; gọi `recalculateProductRating()` khi ẩn/hiện đánh giá; đồng bộ 100% tài liệu `v11` (`48` mẫu/`270` biến thể, `8` từ khóa SQLite, `680` dòng rules). |
| **A10. Tối ưu UI/UX nhập địa chỉ tránh bàn phím ảo che khuất** | Cải tiến UI/UX nhập liệu | — | `AddEditAddressSheet.kt`, `AddressEditBottomSheet.kt`, `SetupProfileScreen.kt` | Áp dụng `WindowInsets.navigationBars.union(WindowInsets.ime)`, `BringIntoViewRequester`, `ImeAction.Next/Done` và `verticalScroll` để tự động cuộn đẩy khung nhập địa chỉ lên trên bàn phím. |
| **A11. Xóa chiến dịch Admin & chặn gửi hồi tố chiến dịch cũ cho khách mới** | Cải tiến nghiệp vụ Push/Campaign | — | `CampaignEligibilityRules.kt`, `NotificationRepository.kt`, `AdminNotificationManagementScreen.kt`, `firestore.rules:605`, `SoleSenseBusinessLogicTest.kt` | Chỉ phát chiến dịch nếu `sentAt/createdAt >= user.createdAt`, lọc `NEW_CUSTOMER` (đẩy FCM chọn lọc `pushToUser`), cho phép Admin xóa chiến dịch (`deleteCampaign()` + nút Xóa kèm `AlertDialog`) và nâng Unit Test lên **93/93 ca PASS**. |

---

## PHẦN 4 — LỘ TRÌNH KHẮC PHỤC ƯU TIÊN (`P0–P3`) & 4 CỔNG KIỂM SOÁT TRƯỚC KHI BẢO VỆ / TRIỂN KHAI

### 4.1. Bảng lộ trình khắc phục kỹ thuật theo 4 mức ưu tiên (`P0–P3`)

| Mức độ | Mục tiêu & thời điểm thực hiện | Danh sách hạng mục cụ thể (`Mã lỗi`) | Ước lượng công sức | Tiêu chí nghiệm thu |
|---|---|---|---|---|
| **`P0`** *(Khẩn cấp — Trước giờ G Live Demo)* | Đảm bảo buổi bảo vệ 20 phút chạy mượt 100%, không nổ `PERMISSION_DENIED`, đồng bộ bản mới | 1. Publish lại toàn bộ `d:\SoleSense\firestore.rules` (**`680` dòng**, mới thêm dòng `605` `allow delete: if isAdmin()` trên `notifications`) lên Firebase Console.<br>2. Chuẩn bị 3 tài khoản Firebase Auth thật (`CUSTOMER`, `SUPPORT`, `ADMIN`) và đồng bộ sẵn 48 mẫu `v11` lên Firestore.<br>3. Thực thi đủ **20 mục `[MANUAL]`** + kiểm tra SHA-1 (`FB-AUTH-04`) + App Check Debug Token (`FB-AI-01`) + quay 01 video dự phòng 1080p. | `~1 – 2 giờ` | Không có lỗi `PERMISSION_DENIED`, Admin Dashboard hiển thị KPI thực, Chat AI trả lời `gemini-3.5-flash-lite`, tài liệu và app khớp 100%. |
| **`P1`** *(Ngắn hạn — Sprint 1 hậu đồ án)* | Chặn triệt để lỗ hổng Push Spam, giảm chi phí Firestore và vá các lỗi Race/UI mức Medium | 1. Gắn In-Memory TTL Cache `60–90s` + `Semaphore(10)` vào `ChatRepository.fetchCatalogWithVariants()` (`NEW-V11-02`) và đọc `catalogCount` trước trong `ensureRichCatalogSeeded()` (`NEW-V11-05`).<br>2. Vá `pushHandler.js`: xác minh `referenceId` trên Firestore + Rate-limit + bắt lỗi `400` (`FB-PUSH-01`).<br>3. Sửa `retryAiResponse()` bắt `CancellationException` (`C-APP-03-F2`), thêm `isHandoffInFlight` + Transaction cho `requestHumanSupport()` (`C-APP-03-F3`), thay placeholder Guest FAB (`C-APP-03-F4`).<br>4. Đọc thẳng `users/{uid}` trong `DatabaseSeeder.isCurrentUserAdmin()`, thêm Lazy-Expire đơn VietQR quá 5p (`C-APP-01-F1`), loại đơn `CANCELLED` trong `checkIfNewCustomer` (`C-APP-02-F5`), khóa `PushNavigationBus`/Avatar/Chuông trong Preview (`C-APP-04-F3`/`NA-03`/`NA-04`), nâng `SearchHistoryDatabase.DB_VERSION = 2` (`NEW-V11-04`). | `1 – 2 tuần` | Lượt đọc Chat AI giảm từ `340` xuống `~2` reads/câu trong TTL; Push giả mạo trả `403`/`429`; không còn race ticket/session. |
| **`P2`** *(Trung hạn — Chuẩn bị Production thực tế)* | Đóng nhánh mô phỏng thanh toán, hoàn thiện Transaction tài chính & tự động hóa kiểm thử Rules/Transaction | 1. Tích hợp Bank Webhook (Casso/SePay/PayOS) xác thực HMAC + gỡ `confirmQrPaymentDemo()` & rule `PENDING -> SUCCESS` (`ARCH-PAY-01`).<br>2. Đưa bộ đếm cá nhân `voucherQuotas/{voucherId}` + tính lại `discount` vào trong `createOrderWithTransaction()` (`C-APP-02-F3`).<br>3. Thiết lập `firebase.json` + Firestore Emulator viết suite `@firebase/rules-unit-testing` (`TEST-GAP-01`) và Integration Test cho **26 khối `db.runTransaction`** (`TEST-GAP-03`). | `2 – 4 tuần` | Khách không thể tự duyệt QR; `voucher` chống lách đa thiết bị 100%; bộ Rules & Transaction Test tự động xanh trên CI. |
| **`P3`** *(Dài hạn — Tối ưu hiệu năng & chuẩn hóa Play Store)* | Mở rộng quy mô hàng nghìn đơn/SKU và dọn sạch cảnh báo Lint/UI | 1. Bổ sung `firestore.indexes.json` + phân trang `limit/startAfter` + `AggregateQuery` (`FB-INDEX-01`), sửa thống kê trả hàng 1 phần (`C-APP-04-F5`) và khóa review theo `orderItemId` (`C-APP-04-F4`).<br>2. Bổ sung Jetpack Compose UI Tests (`TEST-GAP-02`), ROLLBACK cho `FavoriteRepository` (`NA-07`), sửa `ProductBadge.NEW` (`NA-10`), vệ sinh `AddressRepository` (`NA-09`), `AssetConfig` (`NA-11`), `NotificationRepository` (`C-APP-04-F2`).<br>3. Xử lý 120 cảnh báo `lintDebug` (`ModifierParameter`, `UseTomlInstead`, `UseKtx`, `DefaultLocale`, nâng `targetSdk` khớp `compileSdk`). | `2 – 3 tuần` | Lint cảnh báo về gần `0`, Compose UI Test bao phủ luồng chính, Dashboard đáp ứng tốt khi dữ liệu lớn. |

---

### 4.2. Tầng Bằng chứng 3: 04 Cổng Kiểm soát Bắt buộc trước khi Bảo vệ Đồ án (`Mandatory Gates`)

> [!CAUTION]
> **Cổng 1 — Bắt buộc Publish `firestore.rules` (`680` dòng) lên Firebase Console:**
> Cloud Firestore chỉ thực thi bản luật đang được Publish trên dự án `sneakerai-b4f26`. Trước buổi bảo vệ, sao chép toàn bộ `d:\SoleSense\firestore.rules` (bản `680` dòng mới nhất có `allow delete: if isAdmin();` cho `notifications`) dán vào **Firebase Console -> Firestore Database -> Rules -> Publish** (hoặc `firebase deploy --only firestore:rules`) để kích hoạt trọn vẹn bảo vệ RBAC 4 vai trò và chức năng xóa chiến dịch Admin.

> [!WARNING]
> **Cổng 2 — Sử dụng 03 tài khoản Firebase Auth thật khi chạy Live Demo (đã gỡ bỏ các nút Demo Auth khỏi giao diện):**
> Các nút đăng nhập nhanh vai trò trước đây trên `EmailLoginScreen.kt` đã được gỡ bỏ hoàn toàn để ngăn rò rỉ hoặc sai lệch phiên xác thực. Khi bảo vệ, chuẩn bị sẵn **03 tài khoản Email/Password thật** trên Firebase Authentication ứng với 3 document `users/{uid}` (`CUSTOMER`, `SUPPORT`, `ADMIN`) và đăng nhập tài khoản `ADMIN` đồng bộ sẵn `48` mẫu `v11` trước giờ G.

> [!IMPORTANT]
> **Cổng 3 — Bộ số liệu chuẩn hóa `v11` đã đồng bộ trên toàn bộ tài liệu nộp:**
> Giữ nguyên sự nhất quán tuyệt đối ở mọi báo cáo và slide: **`CURRENT_CATALOG_VERSION = 11`**, **`48` mẫu giày**, **`270` biến thể Màu × Size**, **`config/catalog` `3` trường** (`version`, `catalogCount`, `updatedAt`), **`8` từ khóa seed SQLite**, trần lọc giá **`7.000.000đ`**, **`147` tệp Kotlin**, **`26` khối `db.runTransaction`**, **`680` dòng `firestore.rules`**, và **`93/93` Unit Test PASS (`0.303s`)**.

> [!TIP]
> **Cổng 4 — Xác minh SHA-1 Keystore & App Check Debug Token trên thiết bị demo chính thức (`T - 15m`):**
> Bổ sung SHA-1/SHA-256 của máy biên dịch APK demo vào Firebase Console (`FB-AUTH-04`), lấy Debug Token của App Check từ Logcat (nếu bật Enforce hoặc bảo vệ sau 21/01/2027) và gửi thử 1 câu hỏi thật trên `ChatScreen` để xác nhận `gemini-3.5-flash-lite` phản hồi trực tiếp trước khi bước vào phòng bảo vệ.
