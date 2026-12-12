# HƯỚNG DẪN THUYẾT TRÌNH BẢO VỆ ĐỒ ÁN TRONG 20 PHÚT, KỊCH BẢN LIVE DEMO & 15 CÂU HỎI PHẢN BIỆN — SOLESENSE

- **Đề tài:** *Xây dựng ứng dụng di động bán giày tích hợp AI tư vấn ngữ nghĩa nhằm nâng cao trải nghiệm khách hàng cho chuỗi SoleSense*
- **Đơn vị:** Khoa Công nghệ Thông tin — Trường Đại học Thăng Long
- **Nhóm sinh viên thực hiện:** **Vương Khắc Hoàn** (`A46420`) & **Nguyễn Đức Hiệu** (`A45463`)
- **Giảng viên hướng dẫn:** **ThS. Trần Văn Nam**
- **Tổng thời lượng bảo vệ chuẩn:** **20 phút (`00:00 → 20:00`)** gồm `10p30s` trình bày kiến trúc & điểm nhấn kỹ thuật (Slides `1–11`) + **`05p00s` Demo Live 2 thiết bị song song** (`10:30–15:30`) + `04p30s` Bảo mật, Kiểm thử, Hạn chế & Kết luận (Slides `13–15`).
- **Bộ số liệu chuẩn `v11` dùng thống nhất khi trình bày:** `147` tệp Kotlin chính, `48` mẫu giày chính hãng (`270` biến thể Màu × Size = `47` biến thể 13 mẫu gốc + `223` biến thể 35 mẫu mới), `7` thương hiệu, `4` danh mục, `11` voucher, `8` từ khóa seed SQLite (`MAX_HISTORY_COUNT = 15`), `17` root collections + `7` subcollections + `1` bảng SQLite cục bộ, **`26` khối `db.runTransaction`**, **`680` dòng `firestore.rules`**, **`93/93` Unit Test PASS (`0.303s`)**, **`0` Error Lint**.

> [!TIP]
> **Nguyên tắc vàng từ Trưởng nhóm (Neon Leader) để đạt điểm xuất sắc (`A/A+`):**
> Không đọc mô tả giao diện kiểu *"màn hình này có nút A, bấm vào ra màn hình B"*. Hãy nói theo công thức 3 nhịp: **Bài toán kỹ thuật thực tế → Cơ chế giải quyết trong mã nguồn → Bằng chứng định lượng (`93/93` tests, `26` Transactions, `680` dòng Rules)**. Chủ động thừa nhận thẳng thắn **03 hạn chế kiến trúc còn lại** (`ARCH-PAY-01` chưa gắn Bank Webhook, `C-APP-01-F1`/`NEW-V11-02` cần Cloud Functions & TTL Cache, `TEST-GAP-01..03` khoảng trống Emulator/UI test) ngay ở Slide 14 trước khi Hội đồng kịp chất vấn!

---

## PHẦN 1 — CẤU TRÚC SLIDE CHI TIẾT (`15 SLIDE`)

> **Tài nguyên hình ảnh sẵn có:** Chèn trực tiếp 14 biểu đồ PNG tại `d:\SoleSense\report_assets\diagrams\fig_*.png` kết hợp ảnh chụp màn hình ứng dụng thực tế (`Hình 3.14–3.28` trong `CDTN_SoleSense_HoanChinh.docx`).

| STT | Tiêu đề Slide | Nội dung cốt lõi trình bày | Sơ đồ / Visual chèn | Thời lượng định mức |
|---:|---|---|---|---|
| **01** | **Trang bìa** | Tên đề tài; Logo Trường ĐH Thăng Long & SoleSense; Nhóm 2 SV (`Vương Khắc Hoàn — A46420`, `Nguyễn Đức Hiệu — A45463`); GVHD (`ThS. Trần Văn Nam`). | `ic_solesense_logo` + Banner ứng dụng | `00:30` |
| **02** | **Đặt vấn đề & mục tiêu đề tài** | 3 nút thắt mua giày trực tuyến (sai size/form chân, bộ lọc cứng, hết hàng ảo khi mở bán); 4 mục tiêu trọng tâm (Catalog đa biến thể `v11`, AI tư vấn ngữ nghĩa + Handoff 1–1, Transaction COD/VietQR, Hậu mãi Đổi/Trả & QC kho). | Sơ đồ tóm tắt 3 Pain-points ↔ 4 Giải pháp | `00:45` |
| **03** | **Khảo sát hệ thống tương tự & đóng góp mới** | Đối chiếu nhanh Nike App, Adidas App, Shopee Giày thể thao -> làm nổi bật 4 đóng góp riêng của SoleSense (Grounding tồn kho thật 48 mẫu + Handoff 1–1 cùng phòng chat + Transaction giữ kho QR + Hậu mãi QC 3 nhánh & hoàn tiền 2 chiều). | Bảng so sánh rút gọn (`4` tiêu chí × `4` hệ thống) | `00:45` |
| **04** | **Kiến trúc tổng thể & Client MVVM (UDF)** | Mô hình 3 lớp (`Jetpack Compose` -> `ViewModel` -> `Repository` / `Pure Kotlin Rules`) kết hợp Firebase BaaS (`Auth`, `App Check`, `Firestore`, `Firebase AI Logic`), `Push Relay` trên Vercel, `Cloudinary` & `VietQR`. | `fig_2_1_system_architecture.png` & `fig_3_7_client_architecture.png` | `01:00` |
| **05** | **Phân rã chức năng (BFD) & phân quyền 4 vai trò** | `Guest`, `CUSTOMER`, `SUPPORT`, `ADMIN` trên 7 nhóm chức năng; nhấn mạnh chế độ **Xem cửa hàng chỉ đọc (`StorefrontPreviewBanner`)** và nguyên tắc khóa phân quyền ở tầng server `firestore.rules`. | `fig_3_6_bfd.png` & `fig_3_8_usecase_overview.png` | `00:45` |
| **06** | **Kiến trúc dữ liệu lai (NoSQL + SQLite)** | **17 Root Collections + 7 Subcollections** Cloud Firestore + **1 bảng SQLite cục bộ** (`solesense_search_history.db`: 0ms, 8 từ khóa seed, giới hạn 15 dòng, `@Synchronized`) + `SharedPreferences`. Chiến lược **Historical Snapshot** (`OrderItem`) & **Denormalization** có kiểm soát. | `fig_3_13_erd_firestore.png` *(đủ 17+7+1)* | `01:00` |
| **07** | **Khởi tạo thông minh & khám phá không dấu (`L01` + `L03` + `L04`)** | Splash preload song song có `withTimeoutOrNull(3500)`, `NetworkConnectivityObserver`, catalog `v11` (`48` mẫu, `270` biến thể), tìm kiếm NFD tiếng Việt không dấu (`ProductMapper`), lọc `0–7.000.000đ`, chọn biến thể Màu→Size & bảng đo chân 4 bước. | Ảnh UI `Home`, `Explore`, `ProductDetail` | `00:45` |
| **08** | **Trợ lý AI tư vấn ngữ nghĩa & hậu kiểm (`L05`)** | `async/awaitAll` nạp song song 48 mẫu + 270 biến thể, `Sliding Window 12 tin`, chuỗi fallback đa tầng (`gemini-3.5-flash-lite` -> `gemini-3.5-flash` -> `gemini-3.8-flash` -> `CatalogQueryAnalyzer` 13 ý định), `ThinkingLevel.LOW`, `postValidateResult()` chống ảo giác 0%. | `fig_3_2_act_ai_advisory.png` & `fig_3_9_seq_ai_advisory.png` | `01:20` |
| **09** | **Chuyển giao AI sang nhân viên (`Human Handoff` 1–1 — `L06`)** | Hủy ngang coroutine AI `PROCESSING -> CANCELLED` (`Triple Cancellation Guard`), `staffAssignTicketTransaction` khóa phiếu `WAITING -> ASSIGNED` 1–1, live chat kèm tra cứu đơn/tồn kho, `RESOLVED` bật chấm sao 1–5. | `fig_3_3_act_handoff.png` & `fig_3_10_seq_handoff.png` | `01:10` |
| **10** | **Voucher 9 bước & đặt hàng nguyên tử / VietQR 5p (`L07` + `L08`)** | `VoucherScopeRules` tính `applicableSubtotal` đúng phạm vi (như `RUNNING15`), **26 khối `db.runTransaction`** (`READ-before-WRITE`) chống âm kho khi `stock = 1`, đếm ngược `Wall-Clock` (`ON_RESUME`) 5 phút & hoàn kho/hủy lũy đẳng. | `fig_3_4_act_checkout_qr.png` & `fig_3_11_seq_checkout_qr.png` | `01:30` |
| **11** | **Hậu mãi khép kín: Đánh giá Cloudinary, Đổi vs Trả & QC kho (`L09`)** | Upload tối đa 4 ảnh Cloudinary + cập nhật sao; tách riêng **Đổi hàng** (giữ chỗ kho 7 ngày `EXCHANGE_RESERVE`) vs **Trả hàng** (`Prorated Voucher`, cổng chặn `AWAITING_BANK_INFO`, SLA 6h/24h/72h); **Warehouse QC Gate 3 nhánh** (`PASSED_RESTOCK`, `PASSED_DEFECTIVE` qty=0, `FAILED` >=2 ảnh) & hoàn tiền 2 chiều + Auto-Confirm 72h/5d. | `fig_3_5_act_review_return.png` & `fig_3_12_seq_inventory.png` | `01:30` |
| **12** | **DEMO LIVE ỨNG DỤNG (2 THIẾT BỊ SONG SONG)** | **Chiếu màn hình thật song song:** Khám phá không dấu -> Ghim SP hỏi AI -> Handoff CSKH -> Đặt hàng `RUNNING15` + VietQR -> Admin duyệt nhảy màn realtime & đối chiếu RBAC. | Chiếu Live 2 thiết bị (`Customer` + `Support/Admin`) | **`05:00`** |
| **13** | **Bảo mật (`firestore.rules` + Push) & kiểm thử (`[AUTO]`/`[AUDIT]`)** | `firestore.rules` **680 dòng** khóa `affectedKeys()` tách quyền `ADMIN` tài chính vs `SUPPORT` vận hành, Push Relay JWT 7 kênh & lọc chiến dịch `createdAt`/xóa chiến dịch Admin; kết quả chạy thật: **`93/93` Unit Test PASS (`0.303s`)**, `assembleDebug` PASS, `lintDebug` **`0` Error** (`109W/11H`) & `32` mã Nhóm A + `2` UX/Admin đã vá. | Bảng 5 Test Suites (`93/93`), Lint (`0 Error`) & Tóm tắt Vá A1–A11 | `01:45` |
| **14** | **Đánh giá hạn chế thực tế & khoảng trống kiểm thử** | Thừa nhận thẳng thắn 3 nhóm hạn chế cốt lõi còn lại từ 34 mục audit: (1) Chưa gắn Bank Webhook / Payout API (`ARCH-PAY-01`) & Scheduled Function quét QR (`C-APP-01-F1`), (2) `fetchCatalogWithVariants()` 340 reads chưa gắn TTL Cache (`NEW-V11-02`) & Push rate-limit (`FB-PUSH-01`), (3) Chưa có Rules/Emulator & Compose UI tests tự động (`TEST-GAP-01..03`). | Bảng Đạt được vs Hạn chế + Lộ trình `P0–P3` | `01:30` |
| **15** | **Hướng phát triển & kết luận** | Cổng thanh toán Webhook (Casso/SePay/PayOS) & Cloud Functions; In-Memory TTL Cache + RAG/Vector Search cho quy mô lớn; bộ `@firebase/rules-unit-testing`; lời cảm ơn Hội đồng & mời phản biện. | Slide Kết thúc + Q&A | `01:15` |

> *Lưu ý cộng dồn thời gian:* Phần Slides `1–11` được đóng khung cứng trong **`10:30` (`00:00 – 10:30`)** theo bảng Time-boxing bên dưới (nén nhẹ ở các slide chuyển tiếp `1–7` để dành trọn `5p30s` cho 4 slide công nghệ nặng `8–11`, bảo đảm đúng **`10:30`** bật màn hình Live Demo!).

---

## PHẦN 2 — BẢNG TIME-BOXING CHI TIẾT (`00:00 → 20:00`)

### 2.1. Phương án A — 2 Sinh viên trình bày luân phiên (Khuyến nghị chính thức)

- **Phân công vai trò:**
  - **SV1 — Vương Khắc Hoàn (`A46420`):** Trình bày **Phần 1** (Slides `1–7`: Đặt vấn đề, Kiến trúc, CSDL Lai, Catalog `v11`), điều khiển **Máy 1 (`CUSTOMER`)** trong Live Demo, và trình bày **Slide `13–14`** (Bảo mật, `93/93` Unit Test & Hạn chế thực tế).
  - **SV2 — Nguyễn Đức Hiệu (`A45463`):** Trình bày **Phần 2** (Slides `8–11`: Deep Tech AI + Handoff + 26 Transaction/VietQR/Voucher + Hậu mãi QC/Hoàn tiền 2 chiều), điều khiển **Máy 2 (`SUPPORT` / `ADMIN`)** trong Live Demo, và chốt **Slide `15`** (Hướng phát triển & Kết luận).

| Mốc thời gian | Thời lượng | Slide / Hoạt động | Người nói chính | Người phối hợp (Thao tác ngầm) | Trọng tâm truyền đạt |
|---|---|---|---|---|---|
| `00:00 – 00:30` | `00:30` | **Slide 1:** Trang bìa | **Hoàn** | **Hiệu** kiểm tra cast/cáp 2 thiết bị sẵn sàng | Chào Hội đồng, nêu tên đề tài, 2 SV & GVHD ThS. Trần Văn Nam. |
| `00:30 – 02:00` | `01:30` | **Slide 2 & 3:** Đặt vấn đề, Mục tiêu & Đóng góp | **Hoàn** | **Hiệu** điều khiển chuyển slide | Nêu 3 nút thắt mua giày đa biến thể -> 4 đóng góp mới của SoleSense. |
| `02:00 – 03:30` | `01:30` | **Slide 4 & 5:** Kiến trúc 3 lớp MVVM & RBAC 4 vai trò | **Hoàn** | **Hiệu** mở sẵn app trên 2 máy | Serverless BaaS + Push Relay Vercel + `Cloudinary` + `fig_2_1` & `fig_3_7`; phân quyền 4 vai trò + Read-Only Preview. |
| `03:30 – 05:00` | `01:30` | **Slide 6 & 7:** CSDL Lai (`17+7+1`) & Catalog `v11` | **Hoàn** | **Hiệu** mở sẵn `SupportDashboardScreen` trên Máy 2 | Vì sao tách Firestore vs SQLite (`0ms`, `8` seed, limit `15`); `48` mẫu / `270` biến thể; tìm không dấu & đo size 4 bước. |
| `05:00 – 07:30` | `02:30` | **Slide 8 & 9:** Deep Tech Cụm A — AI Grounding & Handoff 1–1 *(Bản tinh gọn)* | **Hiệu** | **Hoàn** đứng sẵn tại `ExploreScreen` trên Máy 1 | `async/awaitAll` 48 mẫu, Sliding Window `12` tin, Fallback đa tầng (`gemini-3.5-flash-lite -> 3.5-flash -> 3.8-flash -> CatalogQueryAnalyzer`), `postValidateResult()`, Handoff hủy ngang AI 3 lớp & khóa phiếu 1–1. |
| `07:30 – 10:30` | `03:00` | **Slide 10 & 11:** Deep Tech Cụm B — Transaction, VietQR 5p, Voucher 9 bước & Hậu mãi *(Bản tinh gọn)* | **Hiệu** | **Hoàn** sẵn sàng chia sẻ màn hình Máy 1 lên máy chiếu | `VoucherScopeRules` (`applicableSubtotal`), **26 Transaction `READ-before-WRITE`**, `Wall-Clock` 5p (`ON_RESUME`), Đổi vs Trả (`Prorated Voucher`), QC 3 nhánh & Hoàn tiền 2 chiều + Auto-Confirm `72h`/`5d`. |
| **`10:30 – 15:30`** | **`05:00`** | **Slide 12: DEMO LIVE 2 THIẾT BỊ SONG SONG** | **Hoàn (`Customer`) & Hiệu (`Support/Admin`)** | Tung-hứng chuẩn từng giây (Phần 3 bên dưới) | Khám phá không dấu -> Ghim SP hỏi AI -> Handoff cho Support -> `RUNNING15` + VietQR -> Admin duyệt nhảy màn realtime & RBAC. |
| `15:30 – 17:15` | `01:45` | **Slide 13:** Bảo mật (`firestore.rules` 680 dòng) & Kiểm thử | **Hoàn** | **Hiệu** tắt cast điện thoại, bật lại Slide 13 | Whitelist `affectedKeys()`, tách `SUPPORT` vs `ADMIN`, **`93/93` Unit Test PASS (`0.303s`)**, `assembleDebug` PASS, `lintDebug` **`0` Error** & 32 mã + 2 UX/Admin đã vá Nhóm A. |
| `17:15 – 18:45` | `01:30` | **Slide 14:** Đánh giá thẳng thắn 3 hạn chế & Lộ trình `P0–P3` | **Hoàn** | **Hiệu** chuẩn bị Slide 15 | Chỉ rõ hạn chế Bank Webhook (`ARCH-PAY-01`), Cloud Scheduler + TTL Cache 340 reads (`C-APP-01-F1`/`NEW-V11-02`), và khoảng trống Rules/Emulator Test (`TEST-GAP-01..03`). |
| `18:45 – 20:00` | `01:15` | **Slide 15:** Hướng phát triển & Lời cảm ơn | **Hiệu** | **Hoàn** đứng cạnh sẵn sàng trả lời Hội đồng | Nâng cấp Webhook thật, Cloud Functions, Vector Search; chốt bài học kinh nghiệm & mời Hội đồng đặt câu hỏi. |

---

### 2.2. Phương án B — Bảng quy đổi nhanh khi 1 sinh viên trình bày toàn bộ 20 phút

> Áp dụng nếu 1 thành viên vắng mặt đột xuất hoặc Hội đồng yêu cầu 1 người trình bày chính xuyên suốt.

| Mốc thời gian | Thời lượng | Nội dung thực hiện (1 Người) | Cách tinh giản thao tác |
|---|---|---|---|
| `00:00 – 01:30` | `01:30` | **Slides 1–3:** Mở đầu, đặt vấn đề & khảo sát | Lướt nhanh bảng so sánh 4 tiêu chí trong `30s`. |
| `01:30 – 04:30` | `03:00` | **Slides 4–7:** Kiến trúc MVVM, RBAC, CSDL Lai (`17+7+1`) & `v11` (`48` mẫu) | Gộp kiến trúc + ERD thành 1 mạch liền; nhấn con số tổng, không đọc tên từng collection. |
| `04:30 – 09:30` | `05:00` | **Slides 8–11:** AI Grounding, Handoff, Transaction VietQR 5p, Đổi/Trả QC | Mỗi luồng chốt đúng **1 từ khóa kỹ thuật đắt giá** (`postValidateResult`, `staffAssignTicketTransaction`, `READ-before-WRITE + Wall-Clock`, `Prorated + QC 3 nhánh`). |
| **`09:30 – 15:00`** | **`05:30`** | **Live Demo (2 cửa sổ Scrcpy/AVD cạnh nhau trên 1 laptop)** | Mở sẵn bên Trái = `Customer`, bên Phải = `Support`/`Admin` trên cùng màn chiếu để điều khiển bằng chuột tức thì, không mất thời gian chuyển cáp. |
| `15:00 – 17:30` | `02:30` | **Slide 13:** Bảo mật (`680` dòng Rules) & Kiểm thử (`93/93` Unit Test, `0` Error Lint) | Chiếu bảng 5 Test Suites & khẳng định độ phủ toàn bộ logic thuần Kotlin. |
| `17:30 – 20:00` | `02:30` | **Slides 14–15:** 3 Hạn chế, Lộ trình `P0–P3`, Hướng phát triển & Cảm ơn | Chừa tối thiểu 45s chốt hạ gọn gàng trước mốc `20:00`. |

---

## PHẦN 3 — KỊCH BẢN DEMO LIVE 5 PHÚT (`10:30 – 15:30`) — 2 THIẾT BỊ SONG SONG

### 3.1. Thiết lập thiết bị, tài khoản thật & dữ liệu mồi

> [!IMPORTANT]
> **Quy tắc bắt buộc (tránh lỗi phiên đăng nhập giả lập):** Các nút đăng nhập nhanh vai trò trước đây trên `EmailLoginScreen.kt` đã được gỡ bỏ hoàn toàn. Khi Live Demo, hãy đăng nhập trực tiếp bằng **03 tài khoản Firebase Authentication thật** (`CUSTOMER`, `SUPPORT`, `ADMIN` có document thật tương ứng trên `users/{uid}`) để toàn bộ truy vấn thống kê, đồng bộ catalog và đẩy thông báo vận hành chính xác.

- **Thiết bị 1 (`CUSTOMER` — Hoàn cầm):** Đã đăng nhập tài khoản `CUSTOMER` thật (có địa chỉ giao hàng mặc định, chưa dùng voucher `RUNNING15`), đang mở sẵn tab **Khám phá (`ExploreScreen`)**.
- **Thiết bị 2 (`SUPPORT` -> `ADMIN` — Hiệu cầm):** Ban đầu đăng nhập tài khoản `SUPPORT` thật ở `SupportDashboardScreen` (tab **`Chờ nhận`**); chuẩn bị sẵn tài khoản `ADMIN` thật để chuyển sang duyệt VietQR & kiểm tra tab `Người dùng` từ phút `14:15` (khuyến nghị dùng 1 Emulator phụ thứ 2 nếu muốn chuyển `SUPPORT` <-> `ADMIN` không mất 10s đăng xuất/đăng nhập lại).
- **Dữ liệu kiểm chứng sẵn trên `DatabaseSeeder v11`:**
  - Từ khóa tìm không dấu: **`giay chay bo nhe`**
  - Sản phẩm trọng tâm: **`Nike Pegasus 41`** (`nike_pegasus_41_fd2722_102`, `categoryId = "running"`, giá bán **`3.200.000đ`** giảm từ `3.829.000đ`, màu **`Trắng Bạc`**, size **`41`** còn **`11`** đôi).
  - Câu hỏi AI chuẩn bị sẵn trong Clipboard Máy 1: **`Chân mình dài 25.5cm hơi bè ngang, có nên lấy Nike Pegasus 41 chạy 10km không?`**
  - Mã giảm giá áp dụng: **`RUNNING15`** (`scope = CATEGORY`, `applicableCategoryIds = ["running"]`, giảm `15%` tối đa `500.000đ` -> trên `3.200.000đ` giảm đúng **`480.000đ`**, cộng ship tiêu chuẩn `30.000đ` = **`2.750.000đ`**).

### 3.2. Kịch bản bấm chi tiết từng giây (`10:30 – 15:30`)

| Thời gian | Thiết bị | Thao tác UI cụ thể | Lời thoại minh họa ngắn gọn | Thông điệp kỹ thuật Hội đồng nhìn thấy |
|---|---|---|---|---|
| `10:30 – 10:55` | **Máy 1 (`Customer`)** | Chạm ô tìm kiếm `ExploreScreen` -> chỉ nhanh `8` từ khóa gợi ý SQLite -> gõ/dán **`giay chay bo nhe`** -> nhấn Tìm. | *"Mở đầu trên máy Khách: chạm ô tìm kiếm, SQLite phản hồi 0ms với 8 từ khóa gợi ý. Nhập không dấu `giay chay bo nhe`..."* | SQLite `SearchHistoryDatabase` (`8` seed, `@Synchronized`), chuẩn hóa NFD `ProductMapper`. |
| `10:55 – 11:20` | **Máy 1 (`Customer`)** | Bấm **Bộ lọc** -> lướt nhanh thanh **Khoảng giá** `0–7.000.000đ` -> **Áp dụng** -> bấm mở **`Nike Pegasus 41`**. | *"...hệ thống lọc chính xác mẫu chạy bộ theo bộ lọc đa tiêu chí trần 7 triệu và mở trang chi tiết `Nike Pegasus 41`."* | `ExploreScreen` lọc đa chiều `48` mẫu `v11`. |
| `11:20 – 11:45` | **Máy 1 (`Customer`)** | Chọn màu **`Trắng Bạc`**, size **`41`** -> bấm **`"Hướng dẫn chọn kích cỡ >"`** xem nhanh 4 bước đo & bảng `cm ↔ EU` rồi đóng. | *"Chọn màu tự động đổi ảnh và lọc size còn hàng; kèm bảng hướng dẫn đo chân 4 bước cho khách."* | `ProductDetailViewModel` tách Màu→Size, `SizeGuideBottomSheet`. |
| `11:45 – 12:25` | **Máy 1 (`Customer`)** | Bấm **FAB Chat** -> sang `ChatScreen` thấy banner ghim `Nike Pegasus 41 (Trắng Bạc, Size 41)` -> dán câu hỏi -> gửi -> chờ JSON & chạm **`"Vì sao AI đề xuất?"`**. | *"Bấm Chat để ghim thẳng ngữ cảnh giày. Gemini đọc tồn kho thực của 48 mẫu, phân tích chân 25.5cm bè ngang và giải thích lý do đề xuất."* | Song song 48 mẫu + 270 biến thể, `postValidateResult()`, giải thích AI. |
| `12:25 – 12:45` | **Máy 1 (`Customer`)** | Bấm **`"Gặp nhân viên"`** trên header -> khung chat chuyển *"Đang chờ nhân viên tiếp nhận"* và bắn Push tới `role_support`. | *"Khách cần hỏi trực tiếp CSKH chỉ cần bấm `Gặp nhân viên` để tạo ticket vào hàng chờ realtime."* | Hủy job AI + tạo `supportRequests (WAITING)` + Push `role_support`. |
| `12:45 – 13:25` | **Máy 2 (`Support`)** | Trên `SupportDashboardScreen` (tab **Chờ nhận**), thấy ticket mới -> bấm **`"Tiếp nhận hỗ trợ ngay"`** -> chọn 1 **Quick Reply** hoặc gõ `"Size 41 Trắng Bạc hiện còn 11 đôi bạn nhé!"` -> Gửi (Máy 1 hiện tức thì) -> bấm **`"Kết thúc"`**. | *"Trên máy Nhân viên: nhận thông báo và bấm Tiếp nhận bằng Transaction chống trùng người nhận, chat realtime 2 chiều rồi Kết thúc phiên để khách chấm sao."* | `staffAssignTicketTransaction`, `getMessagesFlow` realtime, `staffResolveTicket` trả về `AI`. |
| `13:25 – 13:45` | **Máy 1 (`Customer`)** | Đóng hộp thoại chấm sao -> quay lại `Nike Pegasus 41` -> bấm **`"Mua ngay"`** -> xác nhận Màu `Trắng Bạc`, Size `41`, SL `1` sang `CheckoutScreen`. | *"Sau khi được tư vấn, khách chốt mua ngay `Nike Pegasus 41` size 41."* | `ProductVariantBottomSheet` -> `CheckoutSessionHolder`. |
| `13:45 – 14:15` | **Máy 1 (`Customer`)** | Chọn Voucher **`RUNNING15`** (hiện giảm **`480.000đ`**) -> chọn **VietQR** -> bấm **`"Đặt hàng"`** -> hiện `QrPaymentDialog` kèm đồng hồ đếm ngược **`04:59`**. | *"Áp dụng `RUNNING15` giảm đúng 480.000đ cho dòng Running. Đặt đơn VietQR sẽ trừ tồn kho ngay và giữ chỗ 5 phút."* | `VoucherScopeRules` (`CATEGORY = running`), `createOrderWithTransaction()`, `Wall-Clock` 300s. |
| `14:15 – 14:55` | **Máy 2 (`Admin`)** | Mở `AdminDashboardScreen` -> chỉ nhanh 4 thẻ KPI thực -> vào **`1. Quản lý đơn hàng`** -> lọc **`Chờ duyệt VietQR`** -> bấm **`"Duyệt VietQR & xác nhận"`**. **(Đặt 2 máy cạnh nhau để Hội đồng thấy `QrPaymentDialog` Máy 1 tự đóng nhảy màn Thành công!)** | *"Trên máy Admin, khi Admin duyệt thanh toán VietQR, Transaction chốt `CONFIRMED` và máy Khách lập tức tự chuyển màn Thành công qua Realtime Listener."* | `adminConfirmQrPaymentAndOrder()` + `observePaymentStatus()` realtime. |
| `14:55 – 15:30` | **Máy 2 (`Admin` & `Support`)** | Mở **`5. Quản lý người dùng, đánh giá & đổi/trả hàng`** chứng minh `ADMIN` có đủ `3` tab (kèm hoàn tiền tài chính), đối chiếu nhanh `SUPPORT` bị ẩn tab `Người dùng` và khóa nút hoàn tiền. | *"Cuối cùng là phân tách quyền RBAC: chỉ Admin quản lý tài khoản và chi tiền hoàn, còn Support xử lý Đánh giá và vận hành kho Đổi/Trả."* | `OrderFlowRules.canManageUsers`, `resolveSafeCustomerOpsTab`, `firestore.rules`. |

### 3.3. Checklist chuẩn bị trước giờ G (`24h` / `2h` / `15m`)

- **Trước `24 giờ` (`T - 24h`):**
  - [ ] Publish trọn bộ `d:\SoleSense\firestore.rules` (**`680` dòng**, mới thêm dòng `605` `allow delete: if isAdmin();` trên `notifications`) lên Firebase Console (`sneakerai-b4f26`).
  - [ ] Đăng nhập tài khoản `ADMIN` thật -> vào *Quản lý sản phẩm* bấm **`Đồng bộ 48 mẫu`** để bảo đảm Firestore có đủ `48` mẫu / `270` biến thể (`config/catalog.version == 11`).
  - [ ] Kiểm tra dữ liệu mồi: `Nike Pegasus 41` màu `Trắng Bạc` size `41` còn `stock >= 5`; mã `RUNNING15` đang `ACTIVE` và tài khoản Customer demo còn lượt dùng; Customer có địa chỉ mặc định; hàng chờ `supportRequests` đang sạch.
  - [ ] Test thử 1 câu Chat AI để xác nhận `gemini-3.5-flash-lite` trả lời trực tiếp (Firebase AI Logic đã bật, App Check Monitoring hoặc Debug Token hợp lệ) và `GET https://solesense-pearl.vercel.app/health` trả `200 OK`.
  - [ ] Quay sẵn **01 video Demo dự phòng `1080p` (~4p30s)** đúng theo kịch bản trên.
- **Trước `2 giờ` (`T - 2h`):** Cài APK Debug mới nhất (`assembleDebug`) lên 2 thiết bị / AVD; sạc pin > 80%; tắt pop-up thông báo cá nhân; copy sẵn câu hỏi AI vào Clipboard Máy 1; kiểm tra đăng nhập mượt cả 3 tài khoản thật (`CUSTOMER`, `SUPPORT`, `ADMIN`).
- **Trước `15 phút` (`T - 15m`):** Test chuyển cửa sổ PowerPoint ↔ Scrcpy/Emulator trên máy chiếu; bật hotspot 4G/5G dự phòng; đặt sẵn Máy 1 ở `ExploreScreen` và Máy 2 ở `SupportDashboardScreen`.

### 3.4. Xử lý 3 sự cố phát sinh trong buổi Live Demo

| Tình huống sự cố | Dấu hiệu nhận biết | Cách xử lý ngay tại chỗ |
|---|---|---|
| **1. Hỏng cáp/chỉ chiếu được 1 máy** | Không cast được đồng thời 2 điện thoại lên màn chiếu | Dùng **1 máy thật (`Customer`) + 1 Android Emulator hoặc Firebase Console trên laptop** đặt cạnh nhau để Hội đồng thấy bản ghi `chats`/`orders`/`payments` nhảy trạng thái realtime. |
| **2. Mạng chậm hoặc Gemini API trả lỗi / bị App Check chặn** | Bong bóng AI xoay lâu hoặc báo lỗi đám mây | Để hệ thống **tự rơi mượt sang `CatalogQueryAnalyzer`** (vẫn trả JSON thẻ `Nike Pegasus 41` + nút *"Vì sao AI đề xuất?"*) và biến sự cố thành minh chứng trực tiếp cho **kiến trúc dự phòng đa tầng**! Nếu đứt mạng hoàn toàn, chuyển ngay sang **video 1080p quay sẵn**. |
| **3. Quá giờ ở phút `14:30`** | Đồng hồ chạm `14:30` khi chưa kịp đối chiếu RBAC chi tiết | Bỏ qua phần đi sâu tab `Người dùng`, chốt nhanh 3 điểm đắt: **(1) AI + Handoff** -> **(2) VietQR Admin duyệt nhảy màn** -> **(3) Slide 13 (`93/93` Test, `0` Error)** rồi kết luận gọn ở Slide 15. |

---

## PHẦN 4 — DEEP TECH TALKING POINTS "ĂN ĐIỂM KỸ THUẬT" (KHUNG `05:00 – 10:30`)

> **Lưu ý điều phối nhịp nói (Neon Leader):** Khi thuyết minh Slides `8–11` trong buổi bảo vệ 20 phút, Nguyễn Đức Hiệu có tổng ngân sách **`05:30`** (`05:00–07:30` cho Cụm A và `07:30–10:30` cho Cụm B) để kịp bật Live Demo đúng **`10:30`**. Dưới đây là **bản Talking Points đầy đủ** — khi nói trực tiếp, giữ mỗi trụ cột trong `25–30 giây` (bằng cách lướt nhanh phần tên file phụ, chỉ đọc đúng 1–2 tên hàm đắt giá nhất) để nén Cụm A xuống **`2p30s`** và Cụm B xuống **`3p00s`**.

### 4.1. Cụm A — Trợ lý AI ngữ nghĩa SoleSense & Human Handoff 1–1 (`05:00 – 07:30`, bản tinh gọn `2p30s`)

- **Câu dẫn mở đầu (15 giây):**
  > *"Thưa Hội đồng, điểm khác biệt cốt lõi đầu tiên của SoleSense là chúng em không nhúng một chatbot trò chuyện tự do dễ sinh ảo giác, mà xây dựng một **Pipeline tư vấn ngữ nghĩa gắn chặt dữ liệu kho thời gian thực (`Real-time Catalog Grounding`)** trên toàn bộ **48 mẫu giày chính hãng (270 biến thể Màu × Size)**, kết hợp **Hậu kiểm JSON chống ảo giác** và **Chuyển giao 1–1 sang nhân viên CSKH bằng giao dịch nguyên tử**."*

- **05 trụ cột kỹ thuật cần nhấn mạnh:**
  1. **Neo dữ liệu kho thực tế (`Live Grounding`):** `ChatRepository.fetchCatalogWithVariants()` dùng `coroutineScope` + `async/awaitAll` nạp song song 48 mẫu + 270 biến thể, kết hợp Voucher thực tế, bảng size `EU 36–45` (cộng `+0.5` đến `+1` size cho chân bè) và chính sách 7 ngày; ghim sản phẩm từ `ProductDetailScreen` sẽ đối chiếu lại giá & `DISABLED` trước khi hỏi.
  2. **Bộ nhớ trượt có kiểm soát (`Sliding Window 12 tin`):** `processAiResponse()` giữ `takeLast(12)` kèm nhãn thứ tự `[Đã gợi ý theo thứ tự: ...]`, giúp khách hỏi nối tiếp tự nhiên (*"đôi thứ hai còn size 42 không?"*) mà vẫn kiểm soát token.
  3. **Ép JSON cứng & Hậu kiểm tất định (`0% Hallucination`):** Ép `responseMimeType = "application/json"`, `thinkingLevel = ThinkingLevel.LOW` (tối ưu tốc độ phản hồi trên họ Gemini 3.x), `RequestOptions(25s)`, rồi `CatalogQueryAnalyzer.postValidateResult()` xóa 100% `productId` giả hoặc `DISABLED`, gắn nhãn `"Tạm hết hàng"` nếu tồn `<= 0` và render giá từ `productsMap` gốc của Firestore.
  4. **Dự phòng đa tầng không gián đoạn:** `gemini-3.5-flash-lite` -> `gemini-3.5-flash` -> `gemini-3.8-flash` -> **`CatalogQueryAnalyzer`** (thuần Kotlin, 13 nhóm ý định, kiểm chứng qua `38` ca Unit Test).
  5. **Handoff 1–1 chống xung đột:** Bấm *"Gặp nhân viên"* lập tức hủy `aiProcessingJob?.cancel()`, đổi tin `PROCESSING -> CANCELLED`, kiểm tra `chats.mode == "AI"` lần cuối trước khi ghi; phía Support khóa phiếu `WAITING -> ASSIGNED` bằng `staffAssignTicketTransaction` chống 2 nhân viên nhận trùng.

---

### 4.2. Cụm B — 26 Transaction nguyên tử, VietQR 5 phút, Voucher 9 bước & hậu mãi 2 chiều (`07:30 – 10:30`, bản tinh gọn `3p00s`)

- **Câu dẫn mở đầu (15 giây):**
  > *"Ở phần lõi thương mại điện tử, bài toán khó nhất trên NoSQL phân tán là **chống âm kho khi tranh chấp đồng thời, giữ chỗ QR theo thời gian thực, tính đúng phạm vi Voucher và kiểm soát rủi ro hoàn tiền**. SoleSense giải quyết trọn vẹn chuỗi này bằng **25 khối Firestore Transaction tuân thủ READ-before-WRITE** và sổ cái kiểm toán kho **10 trạng thái**."*

- **06 trụ cột kỹ thuật cần nhấn mạnh:**
  1. **26 Transaction (`READ-before-WRITE`) & Sổ cái `InventoryLog` 11 loại:** Đóng gói tại `OrderRepository` (22), `ProductRepository` (2), `ChatRepository` (1); cơ chế OCC của Firestore tự retry nếu 2 khách cùng đặt biến thể `stock = 1`, đồng bộ `variants`, `products` và log bất biến.
  2. **Giữ chỗ VietQR 5 phút theo `Wall-Clock Time`:** Trừ kho & tăng `vouchers.reservedCount + 1` ngay khi mở QR (`expiresAt = now + 300s`); `syncQrTimerWithWallClock()` đọc `qrExpireAtMillis - System.currentTimeMillis()` tại `ON_RESUME` tránh sai giờ khi Android đóng băng app nền; Transaction hết hạn và Admin duyệt bảo vệ lũy đẳng hai chiều.
  3. **Thẩm định Voucher 9 bước (`VoucherScopeRules`):** Đối chiếu phạm vi `BRAND`/`CATEGORY`/`PRODUCT` (như `RUNNING15`) trước để tính đúng **`applicableSubtotal`** rồi mới xét `minOrderValue`, chặn trần `FREE_SHIPPING <= shippingFee`.
  4. **Tách biệt Đổi hàng (`EXCHANGE`) vs Trả hàng (`RETURN`):** 2–5 ảnh Cloudinary trong 7 ngày (+1 lần bổ sung khi bị từ chối); Đổi hàng giữ chỗ biến thể mới 7 ngày (`EXCHANGE_RESERVE`, `EXCHANGE_OUT` không trừ kho 2 lần); Trả hàng hoàn tiền theo **Prorated Voucher** cho đơn gộp.
  5. **Cổng Kiểm định Kho 3 nhánh (`Warehouse QC Gate`):** `PASSED_RESTOCK` nhập kho bán lại (`RETURN_RESTOCK`), `PASSED_DEFECTIVE` ghi `qty = 0` (`RETURN_DEFECTIVE` — không bán nhầm giày lỗi), `FAILED` bắt buộc `>= 2` ảnh kho và nhả giữ chỗ (`EXCHANGE_RESERVE_RELEASE`).
  6. **Hoàn tiền 2 chiều & phân tách `SUPPORT` vs `ADMIN`:** Khóa STK `AWAITING_BANK_INFO` + SLA 6h/24h/72h; chỉ `ADMIN` (UI & `firestore.rules`) mới được hoàn tiền kèm biên lai, kiểm tra `expectedAccountNumber` chống TOCTOU, khóa `bankInfoLocked = true`, xác nhận 2 chiều + Lazy Auto-Confirm (`72h` hoàn tiền / `5 ngày` đổi hàng).

---

## PHẦN 5 — BỘ 15 CÂU HỎI PHẢN BIỆN KHÓ ("TỦ") CỦA HỘI ĐỒNG

### Nhóm I — Kiến trúc hệ thống & Cơ sở dữ liệu lai (Câu 1 – Câu 4)

#### Câu 1: Tại sao nhóm lựa chọn kiến trúc CSDL Lai kết hợp Cloud Firestore (`16` root + `7` subcollections) với SQLite cục bộ (`solesense_search_history.db`), mà không lưu luôn lịch sử tìm kiếm lên Firestore?
- **Ý đồ giảng viên hỏi:** Đánh giá tư duy trade-off về độ trễ và mô hình tính phí theo lượt đọc/ghi của Firestore so với lưu trữ cục bộ.
- **Trả lời mẫu (35–40 giây):**
  > *"Dạ thưa thầy/cô, toàn bộ 23 nút dữ liệu cần đồng bộ thời gian thực đa tác nhân — như tồn kho, đơn VietQR, phòng chat AI/Support và phiếu đổi trả — được đặt trên Cloud Firestore để tận dụng `SnapshotListener` và `Transaction`. Ngược lại, lịch sử tìm kiếm mang tính cá nhân trên từng máy (dùng được cho cả `Guest`) và có tần suất đọc/ghi rất dày. Đặt bảng `search_history` trên SQLite (`SearchHistoryDatabase`, `@Synchronized`, tự tỉa giữ tối đa 15 dòng với 8 từ khóa seed sẵn) giúp gợi ý đạt **độ trễ 0ms kể cả khi mất mạng** và **tiết kiệm 100% chi phí Read/Write Quota trên Firestore** ạ."*
- **Lưu ý tránh bẫy:** Nhắc thêm tầng thứ 3 là `SharedPreferences("solesense_prefs")` chỉ lưu cờ boolean `has_seen_onboarding` (`MainScreen.kt`).

#### Câu 2: Tại sao phi chuẩn hóa (`denormalize`) `totalStockQuantity`, `totalSoldCount`, `rating`, `reviewCount` trên `products/{pid}` dù đã có `variants` và `reviews`, và làm sao không bị lệch số liệu?
- **Ý đồ giảng viên hỏi:** Kiểm tra hiểu biết thiết kế NoSQL Read-optimized vs 3NF và cơ chế giữ nhất quán.
- **Trả lời mẫu (35–45 giây):**
  > *"Dạ vì Firestore tính phí theo từng document đọc và không có lệnh `JOIN` phía server. Nếu không lưu các trường tổng hợp trên `products`, mỗi lần mở Trang chủ hoặc Khám phá 48 mẫu sẽ phải bắn thêm 48 truy vấn `variants` và 48 truy vấn `reviews` (bài toán N+1). Nhóm chủ động phi chuẩn hóa có kiểm soát để Trang chủ tốn đúng 1 truy vấn danh sách, và giữ đồng bộ tuyệt đối bằng cách cập nhật đồng thời cả `variants` lẫn `products` trong cùng `db.runTransaction` khi có biến động kho, còn `rating`/`reviewCount` luôn được tính lại qua `ReviewRepository.recalculateProductRating()` cả khi khách đánh giá lẫn khi nhân sự ẩn/hiện đánh giá ạ."*
- **Lưu ý tránh bẫy:** Dẫn thêm bằng chứng `SoleSenseBusinessLogicTest` kiểm chứng `variants.sumOf { it.stock } == product.totalStockQuantity` cho toàn bộ 48 mẫu.

#### Câu 3: Khi Admin đổi giá hoặc ẩn sản phẩm, đơn hàng cũ có bị đổi tiền không? Và nâng từ `v10` (13 mẫu) lên `v11` (48 mẫu / 270 biến thể) làm sao không ghi đè tồn kho đang chạy?
- **Ý đồ giảng viên hỏi:** Kiểm tra **Historical Snapshot Pattern** và **Idempotent Migration**.
- **Trả lời mẫu (35–40 giây):**
  > *"Dạ đơn hàng cũ hoàn toàn bất biến nhờ mẫu **Historical Snapshot**: trong `createOrderWithTransaction()`, mọi dòng trong `orders/{oid}/items` sao chụp cứng `productName`, `skuSnapshot`, `imageSnapshot`, `size`, `color`, `unitPrice`, `subtotal` tại thời điểm mua. Còn khi `DatabaseSeeder` nâng lên `v11`, hàm `seedCatalogInternal(forceOverwrite = false)` đối chiếu `config/catalog` và `existingProductIds`: 13 mẫu gốc được giữ nguyên tồn kho và lượt bán thực tế, hệ thống chỉ chia batch nhỏ 3 sản phẩm để nạp bổ sung 35 mẫu mới còn thiếu và sửa biến thể bị rỗng nếu có ạ."*
- **Lưu ý tránh bẫy:** Chia cụm 3 sản phẩm (`toWriteFull.chunked(3)`) giúp mỗi `WriteBatch` chỉ tầm 20–25 lệnh ghi, an toàn xa dưới trần 500 lệnh của Firestore.

#### Câu 4: Không có `firestore.indexes.json`, tại sao app không văng `FAILED_PRECONDITION`? Đánh đổi khi mở rộng quy mô là gì?
- **Ý đồ giảng viên hỏi:** Bắt thóp truy vấn kết hợp `where` + `orderBy` nhiều trường trên Firestore.
- **Trả lời mẫu (35–40 giây):**
  > *"Dạ qua kiểm toán 42 điểm truy vấn trên 13 Repository, nhóm chủ đích chỉ truy vấn trên **1 trường đơn lẻ** tận dụng Single-Field Index mặc định rồi lọc/sắp xếp trong RAM Kotlin, giúp **triệt tiêu 100% lỗi thiếu Composite Index `FAILED_PRECONDITION`** khi dựng mới. Đánh đổi là khi dữ liệu đạt hàng chục nghìn đơn, tải nguyên tập theo `userId` hoặc đọc toàn bộ `orders` trên `AdminDashboardScreen` sẽ tốn lượt đọc và RAM; vì vậy lộ trình `P3` đề xuất thêm `firestore.indexes.json`, phân trang `limit/startAfter` và `AggregateQuery` ạ."*
- **Lưu ý tránh bẫy:** Thừa nhận thẳng đánh đổi ở `AdminDashboardScreen.kt:113` thay vì nói cách hiện tại tối ưu ở mọi quy mô.

---

### Nhóm II — Xử lý đồng thời, Thanh toán VietQR & Mã giảm giá (Câu 5 – Câu 8)

#### Câu 5: Nếu đôi cuối (`stock = 1`) có 2 khách đặt cùng lúc (1 COD, 1 VietQR), Transaction xử lý thế nào và vì sao mọi `READ` phải đứng trước `WRITE`?
- **Ý đồ giảng viên hỏi:** Kiểm tra kiến thức **Optimistic Concurrency Control (OCC)** của Firestore.
- **Trả lời mẫu (40–45 giây):**
  > *"Dạ `createOrderWithTransaction()` trừ tồn kho ngay cho **cả COD lẫn VietQR** để giữ chỗ 5 phút. Hai máy gọi `db.runTransaction` đồng thời đều chạy pha READ thấy `stock = 1`. Giao dịch A commit trước cập nhật `stock = 0`; giao dịch B gửi commit thấy phiên bản document đã thay đổi nên Firestore **tự hủy lượt chạy đó và retry toàn bộ lambda của B**. Lần chạy lại, B đọc `stock = 0 < 1` nên ném lỗi hết hàng và không làm âm kho. Phải đặt mọi `transaction.get()` trước `set/update` là bắt buộc về kiến trúc để Firestore chốt toàn bộ read-set làm cơ sở phát hiện xung đột khi retry ạ."*
- **Lưu ý tránh bẫy:** Nếu hỏi *"Khách QR giữ hàng rồi bỏ đi có bất công không?"* -> Giải thích đây là đánh đổi chuẩn giữ chỗ 300s (giống vé/flash sale) để người đang quét chuyển khoản không bị hụt hàng giữa chừng.

#### Câu 6: Trong luồng VietQR 5 phút, nếu khách ẩn app sang Ngân hàng quá 6 phút, hoặc chạm giây 300 trùng lúc Admin duyệt, hoặc tắt hẳn app luôn thì sao?
- **Ý đồ giảng viên hỏi:** Xoáy vào Android Background Throttling, Race Expire vs Approve, và hạn chế không có Cron Server.
- **Trả lời mẫu (45 giây):**
  > *"Dạ nhóm giải quyết 2 tình huống đầu ngay trong code và ghi nhận minh bạch giới hạn thứ ba (`C-APP-01-F1`): (1) Dùng **Wall-Clock Time** (`qrExpireAtMillis - System.currentTimeMillis()`) kích hoạt lại ngay tại `Lifecycle.Event.ON_RESUME`, nên ẩn app sang Ngân hàng quay lại quá 5 phút là hết hạn ngay dù Android đóng băng Coroutine nền; (2) `cancelOrExpireQrOrder()` và `adminConfirmQrPaymentAndOrder()` đều chạy trong `db.runTransaction` bảo vệ **lũy đẳng 2 chiều** (Admin thắng trước thì hủy tự thoát êm, hủy thắng trước thì `canAdminConfirmQrPayment` chặn duyệt muộn); (3) Còn nếu khách tắt hẳn app không quay lại Checkout, hiện tại do chưa chạy Cloud Scheduler trả phí nên đơn chờ hủy thủ công — nhóm đã đưa giải pháp Lazy-Expire và Cloud Functions vào lộ trình `P1/P2` ạ."*
- **Lưu ý tránh bẫy:** Chủ động nhắc mã `C-APP-01-F1` biến hạn chế thành điểm cộng kỹ thuật.

#### Câu 7: Tại sao tách `reservedCount` khỏi `usedCount`? Và với mã `RUNNING15` (giảm 15% giày chạy, tối thiểu 500k), giỏ có 1 đôi chạy 400k + 1 đôi bóng rổ 2 triệu có áp được không?
- **Ý đồ giảng viên hỏi:** Kiểm tra thuật toán 9 bước và `applicableSubtotal`.
- **Trả lời mẫu (40 giây):**
  > *"Dạ tách `reservedCount` giúp giữ suất khuyến mãi cho đơn VietQR trong 5 phút chờ chuyển khoản (`usedCount + reservedCount < usageLimit`) mà chưa tính là đã sử dụng thật; trả thành công mới chuyển sang `usedCount`, hết hạn thì trả lại `reservedCount`. Với giỏ có đôi chạy bộ 400k + đôi bóng rổ 2 triệu áp mã `RUNNING15`, hệ thống **từ chối và báo thiếu 100.000đ sản phẩm hợp lệ**. Nhờ `VoucherScopeRules.getApplicableItems()` và `calculateApplicableSubtotal()`, hệ thống chỉ cộng đúng phần tiền đôi chạy bộ `400.000đ < 500.000đ` chứ tuyệt đối không lấy tổng giỏ 2,4 triệu ạ."*
- **Lưu ý tránh bẫy:** Nếu hỏi thêm `perUserLimit` có atomic đa thiết bị chưa -> trả lời trung thực theo `C-APP-02-F3` (`P2` đưa document `voucherQuotas/{voucherId}` vào trong Transaction).

#### Câu 8: Trả lẻ 1 đôi trong đơn gộp có áp Voucher tính tiền hoàn ra sao? Tại sao `PASSED_DEFECTIVE` ở QC kho lại ghi `InventoryLog` `quantity = 0`?
- **Ý đồ giảng viên hỏi:** Kiểm tra Prorated Refund & Defective Quarantine.
- **Trả lời mẫu (40 giây):**
  > *"Dạ để tránh mua gộp lấy Voucher lớn rồi trả lẻ 1 đôi ăn chênh lệch, `OrderFlowRules.calculateReturnRefundAmount()` phân bổ chiết khấu theo tỷ trọng `selectedSubtotal / orderItemsSubtotal` (**Prorated Voucher**) nên khách chỉ nhận đúng phần tiền thực trả của đôi đó. Còn tại bước QC kho (`inspectReturnedItemWithTransaction`), nếu đúng lỗi keo/đế từ nhà sản xuất (`PASSED_DEFECTIVE`), khách vẫn được hoàn tiền hoặc đổi mới 100%, nhưng đôi lỗi được ghi log `RETURN_DEFECTIVE` với `quantity = 0` và **tuyệt đối không cộng lại `variants.stock`** để tránh bán nhầm hàng lỗi cho khách sau ạ."*
- **Lưu ý tránh bẫy:** Nhắc thêm nhánh thứ 3 (`FAILED`): bắt buộc đính kèm `>= 2` ảnh chụp tại kho và tự động giải phóng biến thể đổi đang giữ (`EXCHANGE_RESERVE_RELEASE`).

---

### Nhóm III — AI Tư vấn Ngữ nghĩa Gemini, Chống Ảo giác & Human Handoff (Câu 9 – Câu 12)

#### Câu 9: Chứng minh bằng cơ chế kỹ thuật nào trong mã nguồn rằng AI Gemini không "ảo giác" bịa tên giày, giá bán hay size hết hàng?
- **Ý đồ giảng viên hỏi:** Tìm lớp phòng vệ thực sự ngoài câu prompt cảm tính.
- **Trả lời mẫu (40–45 giây):**
  > *"Dạ nhóm khóa ảo giác bằng **3 lớp phòng vệ nối tiếp**: (1) **Live Grounding** trong `buildSystemInstruction()` nạp trực tiếp 48 sản phẩm `ACTIVE`, giá thực tế, tồn kho từng size và Voucher hiện hành kèm `ThinkingLevel.LOW` cho họ Gemini 3.x; (2) Ép `responseMimeType = 'application/json'` bắt trả kèm `productId` thật; (3) Chốt quyết định là **`CatalogQueryAnalyzer.postValidateResult()`** xóa 100% `productId` không tồn tại hoặc `DISABLED`, ghi đè `'Tạm hết hàng'` nếu tồn `<= 0`, và trên `ChatScreen` ảnh + tên + giá của thẻ sản phẩm được lấy trực tiếp từ `productsMap` Firestore chứ không hiển thị giá do AI tự viết ạ."*
- **Lưu ý tránh bẫy:** Nếu hỏi về phần văn bản `reply` tự do (`C-APP-03-F5`): thừa nhận thẻ bấm mua an toàn 100% từ Firestore, còn văn bản prose hiện kiểm soát bằng prompt/Few-Shot và có thể thêm lớp Regex đối chiếu số tiền ở bản nâng cấp.

#### Câu 10: Khi nâng lên 48 mẫu / 270 biến thể (`v11`), việc nạp ngữ cảnh AI ra sao? Nếu ngắt mạng hoặc Gemini lỗi 429/503 thì khung chat làm gì?
- **Ý đồ giảng viên hỏi:** Kiểm tra Graceful Fallback và nhận thức chi phí truy vấn `v11`.
- **Trả lời mẫu (40 giây):**
  > *"Dạ trong bản `v11`, `ChatRepository.fetchCatalogWithVariants()` chuyển sang `async/awaitAll` nạp song song 48 mẫu và 270 biến thể chỉ trong vài trăm mili-giây; đồng thời nhóm cũng ghi nhận rõ giới hạn `NEW-V11-02` là mỗi lượt hỏi đang tốn ~340 lượt đọc (52 RPC) nên ưu tiên `P1` sẽ thêm In-Memory TTL Cache `60–90s`. Còn khi Gemini lỗi `429`/`503`, mất mạng hoặc bị chặn App Check, `callGeminiWithFallbackModels()` tự chuyển tuần tự từ `gemini-3.5-flash-lite` sang `gemini-3.5-flash`, `gemini-3.8-flash` rồi rơi mượt xuống **`CatalogQueryAnalyzer`** thuần Kotlin — vẫn hiểu tiếng Việt không dấu, lọc đa tiêu chí, tính size `EU 36–45` và so sánh giày trên kho thật không gián đoạn ạ."*
- **Lưu ý tránh bẫy:** Đọc đúng tên **`gemini-3.5-flash-lite`**, **`gemini-3.5-flash`** và **`gemini-3.8-flash`** (`ChatRepository.kt:577-581`), giải thích các dòng `1.5/2.0/2.5` đã ngừng phục vụ cho dự án mới trên Gemini Developer API.

#### Câu 11: Giải thích cơ chế khi bấm "Gặp nhân viên" làm sao hủy phản hồi AI đang chạy dở và tránh 2 nhân viên nhận trùng 1 khách?
- **Ý đồ giảng viên hỏi:** Coroutine `CancellationException` & Transaction khóa phiếu.
- **Trả lời mẫu (35–40 giây):**
  > *"Dạ khi khách bấm 'Gặp nhân viên', `onHandoffToStaffClick()` hủy ngay `aiProcessingJob?.cancel()`, `processAiResponse()` bắt `CancellationException` đổi tin chờ sang `CANCELLED` (ẩn khỏi UI), `requestHumanSupport()` dọn mọi tin `PROCESSING` còn sót, chuyển phòng chat sang `mode = 'HUMAN', status = 'WAITING'` và bắn Push `role_support`. Ngay cả khi Gemini vừa phản hồi về sát nút bấm, chốt `if (latestMode != 'AI')` ở dòng `385` cũng chặn ghi đè. Phía CSKH, `staffAssignTicketTransaction()` dùng `db.runTransaction` kiểm tra `status == 'WAITING' && assignedStaffId.isNullOrEmpty()` để đúng 1 nhân viên nhận thành công ạ."*
- **Lưu ý tránh bẫy:** Nhắc thêm khi bấm *Kết thúc* (`staffResolveTicket`), phòng chat tự quay về `mode = "AI"` và gửi sự kiện `RESOLVED` bật hộp thoại chấm sao 1–5.

#### Câu 12: Tại sao phải dựng `push-server` trên Vercel thay vì bắn FCM từ Android? Làm sao chống lộ thông báo chéo vai trò khi đổi tài khoản trên cùng máy?
- **Ý đồ giảng viên hỏi:** Bảo mật Service Account Private Key & vòng đời FCM Token.
- **Trả lời mẫu (40–45 giây):**
  > *"Dạ FCM HTTP v1 bắt buộc ký bằng khóa bí mật Firebase Admin Service Account; nhúng vào APK sẽ bị dịch ngược lộ toàn quyền dự án. Vì thế Android gửi `Firebase ID Token` lên `pushHandler.js` trên Vercel để server `verifyIdToken()` và phát FCM Data-Only High Priority. Để chống rò rỉ thông báo chéo vai trò trên cùng điện thoại, `UserSessionManager.signOut()` luôn gọi `clearTokenAndTopicsOnSignOut()` **trước** `Auth.signOut()` để còn quyền xóa `fcmTokens` trên `users/{uid}` và unsubscribe cả 3 topic; đồng thời `SoleSenseMessagingService` có thêm **Role Guard** lọc theo `targetRole` trước khi hiện thông báo ạ."*
- **Lưu ý tránh bẫy:** Chủ động nhắc hướng nâng cấp `FB-PUSH-01` (xác minh `referenceId` và rate-limit trên `pushHandler.js`) nếu thầy/cô hỏi sâu.

---

### Nhóm IV — Bảo mật `firestore.rules`, Tài chính Hoàn tiền, Hạn chế & Kiểm thử (Câu 13 – Câu 15)

#### Câu 13: Nếu kẻ xấu gọi thẳng Firestore API để sửa giá sản phẩm về `1đ`, sửa Voucher thành 100%, hoặc nhân viên `SUPPORT` tự phát lệnh hoàn tiền thì hệ thống chặn ở đâu?
- **Ý đồ giảng viên hỏi:** Kiểm chứng server-side Security Rules vs ẩn nút UI.
- **Trả lời mẫu (40–45 giây):**
  > *"Dạ mọi ẩn nút trên Compose UI chỉ phục vụ UX, chốt chặn bảo mật thực sự nằm ở **680 dòng `firestore.rules`** với cơ chế khóa whitelist `affectedKeys().hasOnly(...)`: trên `products` và `variants`, non-Admin chỉ được sửa đúng các bộ đếm tồn kho/lượt bán/điểm sao không âm, tuyệt đối không sửa được `basePrice`, `salePrice`, `price`; trên `vouchers` chỉ sửa được `usedCount`/`reservedCount <= usageLimit`; `isSupportOrderReturnUpdate()` và luật `returnRequests` **cấm tuyệt đối `SUPPORT` chạm vào 7 trường tài chính hoàn tiền trên `orders` và 5 trường chứng từ trên `returnRequests`** — chỉ duy nhất `ADMIN` đang `ACTIVE` mới được giải ngân và chỉ `ADMIN` mới có quyền xóa thông báo chiến dịch (`allow delete: if isAdmin();` tại dòng 605) ạ."*
- **Lưu ý tránh bẫy:** Thừa nhận trung thực nhánh `PENDING -> SUCCESS` hiện mở có điều kiện cho demo QR (`ARCH-PAY-01`) sẽ đóng lại ngay khi gắn Bank Webhook ở môi trường thương mại.

#### Câu 14: Vì sao hoàn tiền không tự hoàn ngược tự động về tài khoản cũ mà yêu cầu khách nhập STK, khóa `bankInfoLocked`, kiểm tra `expectedAccountNumber` và xác nhận 2 chiều?
- **Ý đồ giảng viên hỏi:** Am hiểu thực tiễn NAPAS 247 VietQR Việt Nam & chống tranh chấp TOCTOU.
- **Trả lời mẫu (40 giây):**
  > *"Dạ vì chuyển khoản VietQR NAPAS 247 qua ví/ngân hàng tại Việt Nam không trả về đầy đủ STK nguồn để chargeback tự động như thẻ quốc tế, và khách có thể dùng ví hoặc nhờ người thân chuyển hộ. Vì vậy hệ thống tách quy trình 4 lớp: (1) Khách nhập STK qua `VietnamBankInputSection` (6–20 số, chủ TK in hoa không dấu); (2) Cổng `AWAITING_BANK_INFO` khóa cứng nút chi tiền của Admin + nút nhắc cooldown 6h; (3) Khi Admin tải biên lai lên Cloudinary và xác nhận chuyển khoản, Transaction kiểm tra `expectedAccountNumber` chống khách đổi STK đúng mili-giây cuối, khóa `bankInfoLocked = true` và chụp `refundedToBankSnapshot`; (4) Chuyển `REFUND_SENT` để khách xác nhận hoặc khiếu nại tạo ticket `HIGH`, đồng thời tự động chốt sau **72 giờ** (`5 ngày` với đổi hàng) tại `autoConfirmExpiredRefundsAndExchanges()` ạ."*
- **Lưu ý tránh bẫy:** Nhấn sự đối xứng mốc **72 giờ** (hoàn tiền) vs **5 ngày** (đổi hàng).

#### Câu 15: Đứng ở góc độ kỹ sư QA, hãy chỉ ra 3 hạn chế kỹ thuật lớn nhất của SoleSense hiện nay và đánh giá trung thực độ phủ của bộ Kiểm thử Tự động?
- **Ý đồ giảng viên hỏi:** Câu hỏi chốt phân loại xuất sắc — đánh giá trung thực giới hạn kiến trúc & ranh giới Unit Test vs Emulator/UI Test.
- **Trả lời mẫu (40–45 giây):**
  > *"Dạ qua đợt kiểm toán mã nguồn toàn diện, nhóm xác định rõ **03 hạn chế lớn nhất** cần hoàn thiện trước khi thương mại hóa:
  > 1. **Chưa có tiến trình nền & Webhook phía Server (`ARCH-PAY-01`, `C-APP-01-F1`):** Chưa nối Webhook ngân hàng tự động cho VietQR và chưa có Cloud Scheduled Function giải phóng đơn QR treo quá 5 phút khi khách tắt hẳn ứng dụng.
  > 2. **Chi phí truy vấn & gia cố Push (`NEW-V11-02`, `FB-PUSH-01`):** `fetchCatalogWithVariants()` khi lên 48 mẫu / 270 biến thể đang tốn ~340 lượt đọc Firestore qua 52 RPC mỗi câu chat AI (chưa gắn TTL Cache), và `pushHandler.js` cần thêm xác minh `referenceId` cùng rate-limit.
  > 3. **Khoảng trống Kiểm thử Tự động (`TEST-GAP-01..03`):** Dự án đã đạt **93/93 Unit Test PASS trên JVM (`0.303s`)** (bao phủ `CatalogQueryAnalyzer` 38 ca, `OrderFlowRules` 15 ca, `VoucherScopeRules` + `CampaignEligibilityRules` + FCM routing + toàn vẹn 48 mẫu **19 ca**) và `lintDebug` **`0` Error**; tuy nhiên mới chỉ kiểm toán tĩnh `firestore.rules` (680 dòng) và kiểm thử thủ công (`[MANUAL]`) trên thiết bị chứ chưa tự động hóa `@firebase/rules-unit-testing`, Jetpack Compose `androidTest` và Integration Test cho **26 khối `db.runTransaction`** trên Firestore Emulator — đây là ưu tiên hàng đầu trong lộ trình phát triển của nhóm ạ."*
- **Lưu ý tránh bẫy:** Trình bày rành mạch bằng số liệu đã kiểm chứng, phân biệt rõ **`[AUTO]`** (`93/93` Unit Test, `lintDebug` `0` Error), **`[AUDIT]`** (`680` dòng Rules, `25` Transaction, `34` mục tồn đọng) và **`[MANUAL]`** (`20` kịch bản thiết bị).
