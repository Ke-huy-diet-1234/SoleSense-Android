# ĐẶC TẢ TOÀN DIỆN CÁC LUỒNG HOẠT ĐỘNG VÀ NGHIỆP VỤ HỆ THỐNG SOLESENSE (`L01–L10`)

- **Mục đích sử dụng:** Tài liệu chuẩn hóa phục vụ **Chương 3 (Phân tích & thiết kế hệ thống)** và **Chương 4 (Hiện thực hóa & kiểm chứng nghiệp vụ)** của báo cáo đồ án tốt nghiệp (`CDTN_SoleSense_HoanChinh.docx`).
- **Đơn vị biên soạn & kiểm chứng:** Neon (`Primary Leader — Tổng hợp kiến trúc & ánh xạ`), Carbon (`Heavy Flows & Security`), Hydrogen (`Light Flows, v11 Diffs & Diagrams`).
- **Chuẩn đối chiếu mã nguồn (`v11`):** Kho mã nguồn `d:\SoleSense` hiện hành (`147` tệp Kotlin chính + `5` bộ Unit Test JVM (`93/93` PASS), **48 mẫu giày**, **270 biến thể Màu × Size** [*47 từ 13 mẫu gốc + 223 từ 35 mẫu mới*], **7 thương hiệu**, **4 danh mục**, **11 mã voucher**, **8 từ khóa seed SQLite** `MAX_HISTORY_COUNT = 15`, **25 khối `db.runTransaction`** [`OrderRepository`: 22, `ProductRepository`: 2, `ChatRepository`: 1], **680 dòng `firestore.rules`**, **17 root collections + 7 subcollections + 1 bảng SQLite cục bộ**).

---

## PHẦN 0 — KIẾN TRÚC TỔNG QUAN, MA TRẬN 4 VAI TRÒ, ĐỐI CHIẾU `v11` & 14 BIỂU ĐỒ BÁO CÁO

### 0.1. Kiến trúc 3 tầng & hệ sinh thái dịch vụ tích hợp

1. **Tầng trình diễn (`Presentation — Jetpack Compose + Material 3`):** Giao diện phản ứng theo luồng dữ liệu một chiều (**UDF — Unidirectional Data Flow**), điều hướng tập trung tại `MainScreen` (`AppNavHost`) kết hợp `PushNavigationBus` và tách luồng hiển thị theo 4 vai trò.
2. **Tầng nghiệp vụ & miền (`Domain / Pure Kotlin Rules`):** Bao gồm các mô-đun thuần Kotlin hoàn toàn tách khỏi Android/Firebase SDK để kiểm thử đơn vị siêu tốc trên JVM (**93/93 ca PASS** trong **`0.289s`**): `CatalogQueryAnalyzer` (2.613 dòng, 13 nhóm ý định AI), `OrderFlowRules` (phân quyền hậu mãi, tính hoàn tiền Prorated, kiểm tra hợp lệ đổi/hủy/duyệt QR), `VoucherScopeRules` (khớp phạm vi `BRAND`/`CATEGORY`/`PRODUCT`), `CampaignEligibilityRules` (chặn gửi hồi tố chiến dịch cũ trước lúc đăng ký và lọc `NEW_CUSTOMER`) và `ProductMapper` (chuẩn hóa NFD tiếng Việt không dấu).
3. **Tầng dữ liệu & hạ tầng (`Data & Serverless BaaS`):**
   - **Firebase Ecosystem:** Firebase Auth (Email/Password, Google Credential Manager, Facebook OAuth), Firebase App Check (`DebugAppCheckProvider` / `PlayIntegrity`), Cloud Firestore (Realtime Snapshot + `25` Atomic Transaction + `680` dòng `firestore.rules`), Firebase AI Logic (`gemini-3.5-flash-lite` -> `gemini-3.5-flash` -> `gemini-3.8-flash`, `ThinkingLevel.LOW`).
   - **Dịch vụ vệ tinh:** Push Relay Server Node.js trên Vercel (`https://solesense-pearl.vercel.app/api/push` — Firebase Admin FCM HTTP v1 Data-Only High Priority), Cloudinary (`hbxjrmsz` / `solesense_unsigned`) lưu ảnh đánh giá/đổi trả/biên lai, VietQR QuickLink (`MB-0336281812`), GitHub CDN (`solesense-assets` banner & 7 avatar), và **SQLite cục bộ** (`solesense_search_history.db`).

### 0.2. Ma trận phân quyền 4 vai trò (`Guest`, `CUSTOMER`, `SUPPORT`, `ADMIN`)

| Vai trò | Định danh & điều kiện phiên | Phạm vi giao diện chính | Thao tác dữ liệu & chốt chặn nổi bật |
|---|---|---|---|
| **`Guest`** | `AppAuthSessionState.Guest` (chưa đăng nhập Firebase Auth) | Cửa hàng công khai (`Home`, `Explore`, `ProductDetail`, `SizeGuide`, tìm kiếm SQLite `0ms`) | Xem catalog 48 mẫu; lưu ý định `PendingProductAuthAction` & bật `LoginRequiredDialog` khi chạm Giỏ, Mua ngay, Yêu thích, Chat *(trừ lỗ hổng UX `NA-04` tại mục `"Thông báo của tôi"` trên `ProfileScreen`)*. |
| **`CUSTOMER`** | `Authenticated` (`role = "CUSTOMER"`, `status = "ACTIVE"`) | Đầy đủ 5 tab (`Home`, `Explore`, `Cart`, `Chat`, `Profile`), `Checkout`, `MyOrders`, `TrackOrder`, `Notification` | Tư vấn AI & ghim sản phẩm, chuyển nhân viên CSKH, đặt đơn COD / VietQR 5p, đánh giá Cloudinary tối đa 4 ảnh, gửi Đổi/Trả trong 7 ngày (2–5 ảnh), nhập STK và xác nhận nhận tiền hoàn / nhận hàng đổi 2 chiều. |
| **`SUPPORT`** | `Authenticated` (`role = "SUPPORT"`, `status = "ACTIVE"`) | `SupportDashboardScreen` (hàng chờ 3 tab + Live Chat CSKH) + `AdminCustomerOpsScreen` (mở khóa 2 tab `Đánh giá` & `Đổi / trả`) + *Chế độ Xem cửa hàng chỉ đọc* | Tiếp nhận phiếu 1–1 (`staffAssignTicketTransaction`), tra cứu đơn/tồn kho ngay trong sheet chat, phản hồi/ẩn/hiện đánh giá, duyệt đổi trả, nhập QC kho 3 nhánh, xuất giao đôi đổi; **bị UI và `firestore.rules` cấm tuyệt đối chạm tab `Người dùng` và 7 trường tài chính hoàn tiền**. |
| **`ADMIN`** | `Authenticated` (`role = "ADMIN"`, `status = "ACTIVE"`) | `AdminDashboardScreen` + đủ 6 màn hình quản trị (`Đơn hàng`, `Sản phẩm`, `Voucher`, `Thông báo/Chiến dịch`, `Người dùng/Đánh giá/Đổi trả`, `Kiểm kê kho & Báo cáo CSV`) + *Chế độ Xem cửa hàng chỉ đọc* | Toàn quyền vận hành + tài chính: đồng bộ catalog `v11`, nhập/điều chỉnh tồn kho (`STOCK_IN`/`MANUAL_ADJUSTMENT`), kiểm kê kho thực tế Cách A (`AUDIT_ADJUSTMENT`, biên bản bất biến `inventoryAudits`), xuất báo cáo CSV `UTF-8 BOM`, duyệt thanh toán VietQR, giải ngân hoàn tiền kèm biên lai (`REFUND_SENT`), phân quyền & khóa tài khoản `BLOCKED`. |

### 0.3. Tổng hợp 09 thay đổi mới nhất của bản nâng cấp `v11` (chưa commit)

1. **`DatabaseSeeder.kt`:** Nâng `CURRENT_CATALOG_VERSION = 11`, `EXPECTED_CATALOG_COUNT = 48`. Bảo toàn nguyên vẹn 13 mẫu gốc (47 biến thể) + thêm 35 mẫu mới (223 biến thể) = **48 mẫu / 270 biến thể thực tế** thuộc 7 hãng (`10` Nike, `10` Adidas, `8` Puma, `6` Asics, `6` New Balance, `4` Converse, `4` Reebok) và 4 danh mục (`22` Lifestyle, `15` Running, `7` Basketball, `4` Training). Bổ sung `CatalogSeedReport` & ghi 3 trường vào `config/catalog` (`version`, `catalogCount = 48`, `updatedAt`).
2. **`ChatRepository.kt`:** Nâng cấp `fetchCatalogWithVariants()` sang `coroutineScope { allProducts.map { async { ... } }.awaitAll() }` nạp song song toàn bộ biến thể 48 mẫu giày.
3. **`AdminDashboardScreen.kt`:** Tự gọi `runCatching { DatabaseSeeder().ensureRichCatalogSeeded() }` mỗi khi quay lại Dashboard.
4. **`AdminProductManagementScreen.kt`:** Thêm nút chip `"Đồng bộ 48 mẫu"` và banner `"Kho hiện có X/48 mẫu giày chuẩn — Nạp ngay"` (`triggerCatalogSync()`).
5. **`ExploreScreen.kt`:** Mở rộng trần bộ lọc giá `RangeSlider` từ `0..6.000.000đ` (`steps = 11`) lên **`0..7.000.000đ` (`steps = 13`)**.
6. **`ProductMapper.kt`:** Mở rộng từ điển từ khóa tìm kiếm tiếng Việt cho 48 dòng giày mới và các môn thể thao.
7. **`SearchHistoryDatabase.kt`:** Nâng danh sách `initialKeywords` khởi tạo sẵn từ 6 lên **8 từ khóa** đại diện đủ 7 hãng (giữ `LIMIT 15`, `@Synchronized`).
8. **`SoleSenseBusinessLogicTest.kt` & `CampaignEligibilityRules.kt`:** Kiểm chứng toàn vẹn 48 mẫu `v11`, lọc điều kiện chiến dịch theo `createdAt`/`NEW_CUSTOMER` và ẩn ngay chiến dịch đã xóa, nâng tổng Unit Test lên **93/93 PASS (`0.289s`)**.
9. **`docs/DATABASE_GUIDE.md` & báo cáo đồ án:** Đã đồng bộ hoàn chỉnh số liệu `v11` (`48` mẫu, `270` biến thể, `3` trường `config/catalog`, `8` từ khóa SQLite, `680` dòng `firestore.rules`, `140` tệp Kotlin).

### 0.4. Bảng ánh xạ 14 biểu đồ PNG có sẵn (`d:\SoleSense\report_assets\diagrams\`)

| STT | Tệp PNG (`report_assets\diagrams\...`) | Vị trí trong `CDTN_SoleSense_HoanChinh.docx` | Luồng nghiệp vụ tương ứng (`L01–L10`) |
|---:|---|---|---|
| 1 | `fig_2_1_system_architecture.png` | **Hình 2.1** — Mục `2.2.4` *(Trang 9)* | Kiến trúc tổng thể hệ thống (bao trùm `L01–L10`) |
| 2 | `fig_3_1_act_auth.png` | **Hình 3.1** — Mục `3.1.1` *(Trang 18)* | Activity Diagram: `L02` (Đăng nhập, đăng ký & RBAC) |
| 3 | `fig_3_2_act_ai_advisory.png` | **Hình 3.2** — Mục `3.1.3` *(Trang 20)* | Activity Diagram: `L05` (AI tư vấn ngữ nghĩa & hậu kiểm) |
| 4 | `fig_3_3_act_handoff.png` | **Hình 3.3** — Mục `3.1.4` *(Trang 22)* | Activity Diagram: `L06` (Chuyển giao hỗ trợ AI -> Nhân viên) |
| 5 | `fig_3_4_act_checkout_qr.png` | **Hình 3.4** — Mục `3.1.6` *(Trang 24)* | Activity Diagram: `L07` + `L08` (Voucher 9 bước & COD/VietQR) |
| 6 | `fig_3_5_act_review_return.png` | **Hình 3.5** — Mục `3.1.7` *(Trang 26)* | Activity Diagram: `L09` (Đánh giá Cloudinary, Đổi/Trả & Hoàn tiền) |
| 7 | `fig_3_6_bfd.png` | **Hình 3.6** — Mục `3.2.3` *(Trang 31)* | Biểu đồ phân rã chức năng (BFD — 7 nhóm, 35 chức năng) |
| 8 | `fig_3_7_client_architecture.png` | **Hình 3.7** — Mục `3.3.1` *(Trang 31)* | Kiến trúc phần mềm Client MVVM + Repository Pattern (UDF) |
| 9 | `fig_3_8_usecase_overview.png` | **Hình 3.8** — Mục `3.3.2` *(Trang 33)* | Biểu đồ Use Case tổng quát (4 tác nhân, 19 Use Case) |
| 10 | `fig_3_9_seq_ai_advisory.png` | **Hình 3.9** — Mục `3.3.4` *(Trang 49)* | Sequence Diagram: `L05` (AI Gemini & Post-Validation) |
| 11 | `fig_3_10_seq_handoff.png` | **Hình 3.10** — Mục `3.3.4` *(Trang 49)* | Sequence Diagram: `L06` (Handoff AI -> Support Transaction) |
| 12 | `fig_3_11_seq_checkout_qr.png` | **Hình 3.11** — Mục `3.3.4` *(Trang 49)* | Sequence Diagram: `L08` (Đặt hàng nguyên tử & VietQR 5 phút) |
| 13 | `fig_3_12_seq_inventory.png` | **Hình 3.12** — Mục `3.3.4` *(Trang 49)* | Sequence Diagram: `L10` (Điều chỉnh tồn kho & `InventoryLog`) |
| 14 | `fig_3_13_erd_firestore.png` | **Hình 3.13** — Mục `3.4.1` *(Trang 53)* | Lược đồ CSDL Cloud Firestore (16+7 nút) + 1 SQLite cục bộ |

---

## 1. LUỒNG `L01` — KHỞI ĐỘNG ỨNG DỤNG, ONBOARDING, GIÁM SÁT MẠNG & SEEDER `v11`

### 1.1. Ánh xạ thành phần & cơ chế hoạt động

1. **Khởi tạo lớp `Application` (`SoleSenseApplication.kt:19-74`):**
   - Khởi tạo Firebase App Check (`initFirebaseAppCheck()`, `:39-62`): nạp `DebugAppCheckProviderFactory` (bản Debug) hoặc `PlayIntegrityAppCheckProviderFactory` (bản Release) bảo vệ Firebase AI Logic.
   - Tạo sẵn **7 `NotificationChannel`** (`PushNotificationHelper.createNotificationChannels(this)`, `:27`) và cấu hình Coil `SvgDecoder.Factory()` (`:64-70`) để render logo SVG thương hiệu.
   - Chạy nền `DatabaseSeeder().ensureRichCatalogSeeded()` trên `Dispatchers.IO` (`:30-36`), bọc trong `seedMutex.withLock`. Chỉ ghi phần còn thiếu nếu `config/catalog.version < 11 || products.size < 48` **VÀ** `isCurrentUserAdmin() == true`, theo cụm batch tối đa 3 sản phẩm (`DatabaseSeeder.kt:2637`).
2. **Splash & Preload song song (`MainScreen.kt:71-121`, `SplashScreen.kt:20-56`):**
   - Hiển thị logo tối thiểu `1000ms` (`minDisplayJob = async { delay(1000) }`) song song với `preloadJob = async { withTimeoutOrNull(3500) { ... } }` tải đồng thời `ProductRepository.getProducts()`, `BrandRepository.getActiveBrands()` và `AssetConfig.fetchGitHubIntroBanners()` (timeout 5s từ GitHub API `solesense-assets/main/banner/intro`, fallback về `8` `DEFAULT_BANNERS`). Chốt chặn `3500ms` ngăn treo màn hình Splash khi mất mạng.
3. **Chào mừng & Onboarding 3 trang (`WelcomeScreen.kt:35-117`, `OnboardingScreen.kt:40-196`):**
   - Kiểm tra cờ `has_seen_onboarding` trong `SharedPreferences("solesense_prefs")`. Nếu `false`, mở `WelcomeScreen` (tự chuyển sau `1800ms` hoặc chạm màn hình), qua `OnboardingScreen` (`HorizontalPager` 3 bước + nút *"Bỏ qua"*), rồi lưu `has_seen_onboarding = true`.
4. **Giám sát mạng thời gian thực (`NetworkConnectivityObserver.kt:13-50`, `NetworkStatusBanner.kt:30-75`):**
   - Dùng `ConnectivityManager.registerNetworkCallback` kết hợp `callbackFlow` kiểm tra đồng thời `NET_CAPABILITY_INTERNET` và `NET_CAPABILITY_VALIDATED`, phát `Flow<Boolean>.distinctUntilChanged()`. Khi `isOnline == false`, `NetworkStatusBanner` trượt xuống cảnh báo *"Không có kết nối mạng • Đang hiển thị dữ liệu lưu tạm"*.

### 1.2. Sơ đồ luồng `L01` (`flowchart TD`)

```mermaid
flowchart TD
    A["App Launch: SoleSenseApplication.onCreate()"] --> B["Init FirebaseAppCheck + 7 NotificationChannels + Coil SvgDecoder"]
    A --> C["Coroutine IO: DatabaseSeeder.ensureRichCatalogSeeded()"]
    C --> C1{"config/catalog v < 11 hoặc count < 48?"}
    C1 -- "Có và isCurrentUserAdmin()" --> C2["Seed bổ sung 48 mẫu và 270 biến thể -> cập nhật config/catalog"]
    C1 -- "Không hoặc Non-Admin" --> C3["Bỏ qua ghi Firestore, tránh PERMISSION_DENIED"]

    B --> D["MainActivity -> MainScreen()"]
    D --> E["SplashScreen (>= 1000ms) + Preload song song (withTimeoutOrNull 3500ms)"]
    E --> F{"has_seen_onboarding trong SharedPreferences?"}
    F -- "false (Lần đầu cài)" --> G["WelcomeScreen (1800ms/chạm) -> OnboardingScreen (3 trang) -> Lưu true"]
    F -- "true" --> H["Lắng nghe UserSessionManager.sessionState"]
    G --> H
    H -- "ADMIN (!preview)" --> I["AdminDashboardScreen"]
    H -- "SUPPORT (!preview)" --> J["SupportDashboardScreen"]
    H -- "Guest / CUSTOMER / Preview" --> K["AppNavHost (Home / Explore / Cart / Chat / Profile)"]
    K --> L["NetworkConnectivityObserver.isOnline -> NetworkStatusBanner"]
```

---

## 2. LUỒNG `L02` — XÁC THỰC ĐA PHƯƠNG THỨC, PHÂN QUYỀN 4 VAI TRÒ & THU HỒI PHIÊN `BLOCKED` THỜI GIAN THỰC

### 2.1. Mục tiêu kiến trúc và bài toán kỹ thuật

1. **Đồng nhất hồ sơ đa nguồn đăng nhập:** Hợp nhất Email/Password, Google Sign-In (`CredentialManager`) và Facebook OAuth (`WEB_ONLY`) về tài liệu duy nhất `users/{uid}` mà không ghi đè mất ảnh đại diện hoặc vai trò quản trị đang có.
2. **Thu hồi phiên tức thì (`Real-time Session Revocation`) & chống rò rỉ thông báo chéo vai trò:** Khi Quản trị viên khóa tài khoản (`status = "BLOCKED"`) hoặc đổi vai trò (`role`), máy đang mở app phải phản ứng ngay, đồng thời dọn sạch FCM token và hủy đăng ký topic **trước** khi gọi `FirebaseAuth.signOut()`.
3. **Phân luồng 4 vai trò & Chế độ Xem thử Cửa hàng chỉ đọc (`Read-Only Preview`):** Cho phép `ADMIN` và `SUPPORT` kiểm tra hiển thị ngoài cửa hàng mà không sinh thao tác mua sắm hay chat nhầm.

### 2.2. Bảng ánh xạ thành phần (`L02`)

| Tầng kiến trúc | Lớp / Tệp mã nguồn | Thành phần trọng tâm | Lưu trữ / quy tắc |
|---|---|---|---|
| **UI — Xác thực** | `ui/auth/AuthOptionsRoute.kt`, `EmailLoginScreen.kt`, `RegisterScreen.kt` | `CredentialManager` (`GetSignInWithGoogleOption` + fallback `GetGoogleIdOption`), Facebook `LoginBehavior.WEB_ONLY`, Email/Password *(đã gỡ bỏ hoàn toàn các nút đăng nhập nhanh Demo)* | Chuyển tiếp credential sang `AuthViewModel` |
| **ViewModel & Repository** | `viewmodel/AuthViewModel.kt`, `repository/AuthRepositoryImpl.kt`, `model/user/User.kt` | `getCurrentSessionUser()`, `authWithGoogle()`, `authWithFacebook()`, `signInWithEmailPassword()`, `registerWithEmailPassword()`, `DocumentSnapshot.toSafeUser()` (`User.kt:34-81`) | `users/{uid}` (`role = "CUSTOMER"`, `status = "ACTIVE"`, chặn `BLOCKED`) |
| **Phiên & FCM** | `utils/UserSessionManager.kt`, `push/FcmTokenManager.kt` | `attachRealtimeUserListener()`, `refreshSession()`, `onLoginSuccess()`, `signOut()` (`:242-263`), `syncTokenAndTopicsForUser()`, `clearTokenAndTopicsOnSignOut()` | `users/{uid}` (`addSnapshotListener`); Topics `all_customers`, `role_support`, `role_admin` |
| **Điều hướng RBAC** | `ui/navigation/MainScreen.kt` | `MainScreen()` (`:72-228`), `StorefrontPreviewBanner()` (`:235-305`), `AppBottomNavigationBar()` (`:314-402`), `AppNavHost()` (`:485-813`) | `SharedPreferences("solesense_prefs")` |
| **Bảo mật Server** | `firestore.rules` | `isSignedIn()`, `isNotBlocked()`, `isSupportOrAdmin()`, `isAdmin()`, rule `match /users/{userId}` (`:272-287`) | Chặn tự nâng quyền / tự khóa chính mình (`request.auth.uid != userId`) |

### 2.3. Sơ đồ trình tự xác thực & thu hồi phiên `BLOCKED` (`sequenceDiagram`)

```mermaid
sequenceDiagram
    actor U as "Người dùng (Android)"
    participant UI as "AuthOptionsRoute / EmailLoginScreen"
    participant VM as "AuthViewModel"
    participant Repo as "AuthRepositoryImpl"
    participant Auth as "FirebaseAuth"
    participant FS as "Cloud Firestore (users/{uid})"
    participant USM as "UserSessionManager"
    participant FCM as "FcmTokenManager"
    actor Admin as "Quản trị viên (AdminCustomerOps)"

    alt "Đăng nhập Google (Credential Manager)"
        U->>UI: "Bấm Tiếp tục với Google"
        UI->>UI: "GetSignInWithGoogleOption -> fallback GetGoogleIdOption khi NoCredentialException"
        UI->>VM: "signInWithGoogle(credential)"
        VM->>Repo: "authWithGoogle(credential)"
        Repo->>Auth: "signInWithCredential(GoogleAuthProvider)"
    else "Đăng nhập Facebook (WEB_ONLY OAuth)"
        U->>UI: "Bấm Tiếp tục với Facebook"
        UI->>UI: "logOut() + setAuthType('reauthenticate') + LoginBehavior.WEB_ONLY"
        UI->>VM: "signInWithFacebook(accessToken)"
        VM->>Repo: "authWithFacebook(accessToken)"
        Repo->>Auth: "signInWithCredential(FacebookAuthProvider)"
    else "Email & Password"
        U->>UI: "Nhập Email và Mật khẩu"
        UI->>VM: "signInWithEmailPassword() hoặc registerWithEmailPassword()"
        VM->>Repo: "signInWithEmailPassword() / registerWithEmailPassword()"
        Repo->>Auth: "signInWithEmailAndPassword() / createUserWithEmailAndPassword()"
    end

    Auth-->>Repo: "Trả về FirebaseUser (uid)"
    Repo->>FS: "get() document users/{uid} -> toSafeUser(uid)"
    opt "Chưa có hồ sơ trên Firestore"
        Repo->>FS: "set(newUser: role='CUSTOMER', status='ACTIVE', isVerified=true)"
    end

    alt "Tài khoản đang bị khóa (status == 'BLOCKED')"
        Repo->>Auth: "auth.signOut() ngay lập tức"
        Repo-->>UI: "Result.failure('Tài khoản của bạn đã bị khóa bởi Quản trị viên!')"
    else "Tài khoản hợp lệ (status == 'ACTIVE')"
        Repo-->>VM: "Result.success(finalUser)"
        VM->>USM: "onLoginSuccess(finalUser)"
        USM->>USM: "Đặt _sessionState = Authenticated(user), nạp Badge Giỏ & Yêu thích"
        USM->>FCM: "syncTokenAndTopicsForUser(user)"
        FCM->>FS: "Lưu fcmToken & arrayUnion(token) vào users/{uid}"
        FCM->>FCM: "Subscribe đúng 1 topic theo role & Unsubscribe 2 topic còn lại"
        USM->>FS: "attachRealtimeUserListener(uid) qua addSnapshotListener"

        Note over Admin,Auth: "Khi Admin khóa tài khoản hoặc đổi Role trong lúc người dùng đang mở App"
        Admin->>FS: "Cập nhật users/{uid}.status = 'BLOCKED' (hoặc đổi role)"
        FS-->>USM: "Snapshot mới đẩy về tức thì"
        alt "updatedUser.status == 'BLOCKED'"
            USM->>USM: "signOut() -> Đưa về Guest, xóa sạch state Cart/Favorite/Unread/Checkout"
            USM->>FCM: "clearTokenAndTopicsOnSignOut(oldUid) chạy TRƯỚC Auth.signOut()"
            FCM->>FS: "Xóa fcmToken='' & arrayRemove(token) trên users/{uid} khi request.auth còn hiệu lực"
            FCM->>FCM: "Unsubscribe cả 3 topics (all_customers, role_support, role_admin)"
            USM->>Auth: "LoginManager.logOut() & FirebaseAuth.signOut()"
        else "Đổi vai trò (roleChanged == true)"
            USM->>FCM: "syncTokenAndTopicsForUser(mergedUser) đồng bộ lại topic mới"
        end
    end
```

### 2.4. Sơ đồ phân luồng 4 vai trò & chế độ `Read-Only Preview` (`flowchart TD`)

```mermaid
flowchart TD
    Start["MainScreen() lắng nghe UserSessionManager.sessionState"] --> BranchAuth{"Trạng thái phiên?"}
    BranchAuth -->|"Guest hoặc Checking"| StorefrontCustomer["AppNavHost (5 tab BottomBar)"]
    StorefrontCustomer --> GuestAction{"Tác nhân Guest bấm chức năng?"}
    GuestAction -->|"Home, Explore, ProductDetail, SQLite"| AllowPublic["Truy cập tự do (allow read: if true)"]
    GuestAction -->|"Giỏ hàng, Chat AI, Yêu thích, Mua ngay"| GateLogin["Hiện LoginRequiredDialog -> auth_options"]

    BranchAuth -->|"Authenticated(user)"| CheckRole{"Kiểm tra user.role?"}
    CheckRole -->|"CUSTOMER"| CheckProfile{"!isProfileCompleted && defaultAddress trống?"}
    CheckProfile -->|"Đúng (Mới đăng ký)"| SetupProf["SetupProfileScreen (setup_profile?isOnboarding=true)"]
    CheckProfile -->|"Đã hoàn thiện"| StorefrontCustomer

    CheckRole -->|"ADMIN"| CheckPreviewAdmin{"previewCustomerStorefront?"}
    CheckPreviewAdmin -->|"false"| AdminDash["AdminDashboardScreen (Thống kê thật + 6 phân hệ)"]
    AdminDash -->|"Bấm Xem giao diện cửa hàng"| EnablePreview["Đặt previewCustomerStorefront = true"]

    CheckRole -->|"SUPPORT"| CheckPreviewSupport{"previewCustomerStorefront?"}
    CheckPreviewSupport -->|"false"| SupportDash["SupportDashboardScreen (Hàng chờ CSKH & Ops; ẩn tab USERS)"]
    SupportDash -->|"Bấm Xem giao diện cửa hàng"| EnablePreview

    CheckPreviewAdmin -->|"true"| PreviewMode["Read-Only Preview: StorefrontPreviewBanner cố định"]
    CheckPreviewSupport -->|"true"| PreviewMode
    EnablePreview --> PreviewMode

    PreviewMode --> PreviewGuard["AppBottomNavigationBar: Ẩn Badge về 0 & chặn mở Cart/Chat"]
    PreviewMode -->|"Bấm Về trang Admin / Support"| ExitPreview["Đặt previewCustomerStorefront = false"]
```

---

## 3. LUỒNG `L03` — TRANG CHỦ, KHÁM PHÁ ĐA TIÊU CHÍ, TÌM KIẾM KHÔNG DẤU & SQLITE CỤC BỘ

### 3.1. Ánh xạ thành phần & cơ chế hoạt động

1. **Trang chủ (`HomeViewModel.kt:37-128`, `HomeScreen.kt:58-298`):**
   - `fetchHomeData()` kiểm tra nếu là `ADMIN` thì thử đồng bộ `DatabaseSeeder().ensureRichCatalogSeeded()`, đồng thời `async` nạp song song 3 nguồn: sản phẩm (`ProductRepository`), thương hiệu (`BrandRepository` ưu tiên `OFFICIAL_BRAND_ORDER` không xóa nhầm hãng mới — sau vá `A3`), và GitHub banner.
   - Chuyển đổi qua `ProductMapper.toProductModel()` tạo 3 kệ hàng: **Thịnh hành (`trendingProducts`, take 6)**, **Hàng mới về (`newArrivals`, take 6)**, và **Gợi ý cho bạn (`recommendedProducts`)** theo điểm kết hợp `rating * 20.0 + discountPercent`. Điều hướng intent sang `ExploreScreen` qua `ExploreFilterStateHolder` (`ExploreScreen.kt:73-112`).
2. **Màn hình Khám phá & Lọc đa tiêu chí (`ExploreScreen.kt:116-1211`):**
   - Kết hợp 7 biến lọc trong `remember(...)`: từ khóa (`searchQuery`, tự reset `selectedBrandId = "ALL"` khi gõ để không kẹt lọc hãng cũ), thương hiệu (7 hãng logo SVG cục bộ), danh mục (4 nhóm), sắp xếp (`"POPULAR"`, `"PRICE_LOW"`, `"NEWEST"` hỗ trợ **bấm lần 2 để bỏ chọn quay về `"DEFAULT"`** ở `:723` và `:1081`), **khoảng giá `0đ..7.000.000đ` (`steps = 13`)**, điểm sao tối thiểu (`0, 2, 3, 4, 5`) và chỉ lọc còn hàng (`onlyInStockFilter`).
3. **Tìm kiếm tiếng Việt không dấu (`ProductMapper.kt:14-96`, `ExploreScreen.kt:199-219`):**
   - Ghép `rawSearchBlob` từ tên, hãng, từ điển `brandDisplayKeywords` phủ 48 dòng giày `v11`, `categoryViKeywords`, mô tả, mục đích, chất liệu, đệm, địa hình; chuẩn hóa bằng `Normalizer.Form.NFD` + ánh xạ riêng `'đ' -> 'd'` thành `fullSearchKeywords`. Khi tìm, từ khóa tách token không dấu và có dấu khớp đa từ.
4. **CSDL SQLite cục bộ (`SearchHistoryDatabase.kt:14-146`):**
   - Tệp `solesense_search_history.db` (`DB_VERSION = 1`), bảng `search_history(keyword TEXT PRIMARY KEY, searched_at INTEGER)`. `onCreate()` nạp sẵn **8 từ khóa gợi ý** đại diện đủ 7 hãng (`Nike Air Force 1`, `Nike Pegasus 41`, `Adidas Ultraboost 5`, `Asics Novablast 4`, `New Balance 550`, `Converse Chuck 70`, `Puma Velocity Nitro 3`, `Reebok Club C 85`). Mọi thao tác thêm/xóa bọc `@Synchronized`, dùng `CONFLICT_REPLACE` và tự cắt tỉa vật lý `DELETE ... NOT IN (... ORDER BY searched_at DESC LIMIT 15)`, phát realtime ra `StateFlow<List<String>>`.

### 3.2. Sơ đồ luồng `L03` (`flowchart TD`)

```mermaid
flowchart TD
    A["HomeScreen / ExploreScreen"] --> B{"Nguồn kích hoạt lọc?"}
    B -- "Home Brand / Xem tất cả / Filter" --> C["ExploreFilterStateHolder (pendingBrandId / pendingSortBy / pendingSheet)"]
    C --> D["ExploreScreen tiếp nhận & consume state"]
    B -- "Mở trực tiếp tab Khám phá" --> D

    D --> E{"Đang focus ô tìm kiếm & rỗng?"}
    E -- "Có" --> F["Hiển thị SearchHistoryDatabase.recentSearches (SQLite 8 seed, LIMIT 15)"]
    F -- "Chọn / Xóa 1 / Xóa tất cả" --> G["@Synchronized cập nhật SQLite & StateFlow"]
    G --> H["Cập nhật searchQuery & selectedBrandId = ALL"]

    E -- "Không (Đang nhập từ khóa hoặc duyệt lưới)" --> I["Chuẩn hóa qRaw & qNorm = removeVietnameseAccents()"]
    H --> I
    I --> J["ProductMapper.toProductModel(): ghép rawSearchBlob + không dấu"]
    J --> K["Lọc đa tiêu chí: Token + Brand + Category + Giá 0..7.000.000đ + Sao + Còn hàng"]
    K --> L["Sắp xếp (Chip nhanh toggle 2 lần về DEFAULT hoặc BottomSheet)"]
    L --> M["LazyVerticalGrid 2 cột hoặc Empty State"]
    M -- "Chạm sản phẩm khi đang tìm" --> N["addSearchKeyword() -> CONFLICT_REPLACE + cắt >15 -> ProductDetail"]
```

---

## 4. LUỒNG `L04` — CHI TIẾT SẢN PHẨM, BIẾN THỂ MÀU→SIZE, BẢNG ĐO CHÂN, YÊU THÍCH & ĐỊA CHỈ

### 4.1. Ánh xạ thành phần & cơ chế hoạt động

1. **Tải chi tiết & Gợi ý liên quan (`ProductDetailViewModel.kt:82-195`, `ProductDetailScreen.kt:25-299`):**
   - Nạp `Product`, subcollection `variants`, trạng thái yêu thích, danh sách `ReviewUiModel` (`APPROVED`), và tính **4 sản phẩm liên quan** theo trọng số: trùng danh mục (`+3`), hãng (`+2`), mục đích (`+1`). Gom gallery không trùng từ ảnh sản phẩm và ảnh biến thể, tự động chọn màu đầu tiên.
2. **Chọn biến thể 2 tầng Màu → Size & Cảnh báo hết hàng (`ProductDetailViewModel.kt:197-277`, `ProductVariantBottomSheet.kt:20-119`, `VariantSelectorSection.kt:32-195`, `VariantProductPreview.kt:26-141`):**
   - **`selectColor(colorName)`:** Lọc biến thể đúng màu, sắp xếp size `36..44` tăng dần, tự giữ lại size cũ nếu còn hàng ở màu mới (`stockQuantity > 0`), ngược lại bỏ chọn để tránh mua nhầm; đồng thời cuộn `ProductImageGallery` tới đúng ảnh phối màu mới.
   - **`selectSize(sizeName)`:** Khóa đúng 1 `Variant`, hiển thị tồn kho chi tiết (nền mờ + khóa bấm nếu `stock <= 0`; hiện cảnh báo `"Chỉ còn X đôi cuối"` nếu `1..5`).
   - **Giữ ý định mua hàng của Guest (`:368-434`):** Lưu `PendingProductAuthAction` trước khi mở `LoginRequiredDialog` và tự động thực thi nốt thao tác khi đăng nhập quay lại. Với `ADMIN`/`SUPPORT` đang Preview, ẩn FAB Chat và khóa mọi nút mua/yêu thích.
3. **Hướng dẫn chọn kích cỡ 4 bước (`SizeGuideBottomSheet.kt:38-390`):** Hiển thị quy trình đo chân 4 bước (`img_step_1..4`) kèm bảng quy đổi **`Size EU 36..44 ↔ 22.5..27.5 cm`** (khớp toàn bộ 270 biến thể seed; trong khi AI `CatalogQueryAnalyzer` hỗ trợ mở rộng tới `EU 45` và cộng `+1` size cho bàn chân bè).
4. **Yêu thích & Sổ địa chỉ (`FavoriteRepository.kt:20-140`, `AddressRepository.kt:9-143`, `AddEditAddressSheet.kt`, `AddressEditBottomSheet.kt`):**
   - `FavoriteRepository` quản lý `users/{uid}/favorites/{productId}` với `_favoriteProductIds` Optimistic UI đồng bộ tức thì mọi màn hình.
   - `AddressRepository.saveAddress()` dùng **`WriteBatch` nguyên tử** hạ `isDefault = false` ở mọi địa chỉ cũ và đặt địa chỉ mới mặc định; `deleteAddress()` tự động chọn địa chỉ thay thế nếu xóa mất địa chỉ mặc định. Các form nhập địa chỉ (`AddEditAddressSheet`, `AddressEditBottomSheet`, `SetupProfileScreen`) đều áp dụng `WindowInsets.navigationBars.union(WindowInsets.ime)` kết hợp `BringIntoViewRequester` và `verticalScroll` để tự đẩy khung nhập lên trên bàn phím ảo.

### 4.2. Sơ đồ trình tự `L04` (`sequenceDiagram`)

```mermaid
sequenceDiagram
    actor U as "Khách hàng / Guest"
    participant UI as "ProductDetailScreen & VariantSheet"
    participant VM as "ProductDetailViewModel"
    participant SG as "SizeGuideBottomSheet"
    participant FAV as "FavoriteRepository"
    participant CART as "CartRepository & CheckoutSessionHolder"

    U->>VM: "Mở ProductDetail(productId)"
    VM-->>UI: "Nạp Product, Variants, Reviews, 4 Related & selectColor() mặc định"
    U->>UI: "Chọn Màu sắc mới"
    UI->>VM: "selectColor(colorName)"
    VM-->>UI: "Cuộn Gallery tới ảnh phối màu, lọc Size còn/hết & giữ size cũ nếu stock > 0"
    U->>UI: "Chạm Hướng dẫn chọn kích cỡ"
    UI->>SG: "Hiển thị 4 bước đo chân & Bảng cm <-> EU 36..44"
    U->>UI: "Chọn Size còn hàng & Số lượng"
    U->>VM: "selectSize(sizeName)"
    VM-->>UI: "Khóa selectedVariant, cập nhật giá & cảnh báo tồn kho"

    opt "Chưa đăng nhập (Guest)"
        U->>UI: "Bấm Thêm vào giỏ / Mua ngay / Yêu thích"
        UI->>VM: "Lưu PendingProductAuthAction & bật LoginRequiredDialog"
        U-->>VM: "Đăng nhập thành công quay lại"
        VM->>VM: "consumeAndExecutePendingAction()"
    end

    alt "Bấm Yêu thích"
        VM->>FAV: "toggleFavorite(productId, uid)"
        FAV-->>UI: "Optimistic UI cập nhật ngay _favoriteProductIds"
        FAV->>FAV: "Set hoặc Delete users/{uid}/favorites/{productId}"
    else "Bấm Thêm vào giỏ hoặc Mua ngay"
        VM->>CART: "addOrUpdateCartItem() hoặc CheckoutSessionHolder.setDirectBuyItem()"
    end
```

---

## 5. LUỒNG `L05` — TRỢ LÝ AI TƯ VẤN NGỮ NGHĨA (`GEMINI` + `CATALOGQUERYANALYZER`) & GHIM NGỮ CẢNH SẢN PHẨM

### 5.1. Mục tiêu kiến trúc và bài toán chống ảo giác (`Zero Hallucination`)

Trợ lý ảo trong thương mại điện tử thường gặp hai nhược điểm nghiêm trọng: **(1) Ảo giác dữ liệu (*Hallucination*)** — tự bịa mẫu giày, giá khuyến mãi, size tồn kho hoặc mã giảm giá không có thật; và **(2) Gián đoạn dịch vụ khi mất kết nối hoặc hết hạn mức API đám mây**. SoleSense giải quyết triệt để bằng kiến trúc **Hybrid Grounded AI**: kết hợp mô hình ngôn ngữ lớn **Gemini thế hệ 3 (`gemini-3.5-flash-lite` -> `gemini-3.5-flash` -> `gemini-3.8-flash`)** qua Firebase AI Logic có bảo vệ **Firebase App Check**, kỹ thuật neo dữ liệu kho thực tế (`Real-time Firestore Grounding` trên **48 mẫu giày / 270 biến thể**), cửa sổ trượt hội thoại (**Sliding Window 12 tin**), bộ phân tích ngữ nghĩa nội bộ thuần Kotlin (**`CatalogQueryAnalyzer`**) và lớp hậu kiểm định danh nghiêm ngặt (**`Post-Validation`**).

### 5.2. Bảng ánh xạ thành phần (`L05`)

| Tầng kiến trúc | Lớp / Tệp mã nguồn | Thành phần trọng tâm | Collection Firestore / Dữ liệu liên quan |
|---|---|---|---|
| **Bảo mật AI** | `SoleSenseApplication.kt` | `initFirebaseAppCheck()` (`:39-62`): chọn `DebugAppCheckProviderFactory` (Debug) hoặc `PlayIntegrityAppCheckProviderFactory` (Release) | Bảo vệ hạn mức gọi `Firebase.ai(GenerativeBackend.googleAI())` |
| **UI — Chi tiết SP & Chat** | `ui/navigation/MainScreen.kt`, `ui/product/components/ProductChatBottomSheet.kt`, `ui/chat/ChatScreen.kt` | `ProductChatFab()` (ảnh động WebP `ImageDecoder`), `ChatScreen()`, `PinnedProductBanner()`, `AiMessageItem()`, `RecommendedProductCard()`, `WhyAiRecommendedBottomSheet()` | Hiển thị thẻ sản phẩm gợi ý, giải thích lý do đề xuất, chip câu hỏi gợi ý & chấm sao AI |
| **ViewModel** | `ui/chat/ChatViewModel.kt` | `initChat()`, `setPinnedProductContext()`, `askAboutPinnedProduct()`, `sendTextMessage()`, `sendMessageInternal()`, `retryAiRequest()`, `openWhyAiRecommended()` | Quản lý `ChatUiState`, `aiProcessingJob` & `productsMap` |
| **Repository điều phối** | `repository/ChatRepository.kt` | `getOrCreateChat()` (`schemaVersion = 4`), `fetchCatalogWithVariants()`, `buildVerifiedProductContextNote()`, `processAiResponse()`, `evaluateAiConsultation()`, `callGeminiWithFallbackModels()`, `buildConversationPrompt()`, `retryAiResponse()` | `products` (48 mẫu), `products/{pid}/variants` (270 biến thể), `vouchers` (11 mã), `brands` (7), `categories` (4); `chats/chat_{uid}`, `chats/chat_{uid}/messages` |
| **Động cơ ngữ nghĩa & hậu kiểm** | `ai/CatalogQueryAnalyzer.kt` *(2.613 dòng, Pure Kotlin)* | `buildSystemInstruction()`, `parseStructuredAiOutput()` (`SimpleJsonParser`), `postValidateResult()`, `analyze()`, `adviseFootSize()`, `extractBudgetConstraint()`, `findMentionedProducts()`, `buildBroadCategoryResult()`, `buildDynamicComparisonResult()`, `buildRelaxedRecommendationResult()` | Xử lý 13 nhóm ý định tư vấn chuyên sâu, 0 phụ thuộc Android/Firebase SDK |

### 5.3. Sơ đồ trình tự tư vấn AI ngữ nghĩa, ghim sản phẩm & chuỗi fallback đa tầng (`sequenceDiagram`)

```mermaid
sequenceDiagram
    actor K as "Khách hàng"
    participant PDS as "ProductDetailScreen / ChatScreen"
    participant VM as "ChatViewModel"
    participant CR as "ChatRepository"
    participant FS as "Cloud Firestore (Catalog & Chats)"
    participant Gem as "Firebase AI Logic (Gemini)"
    participant CQA as "CatalogQueryAnalyzer (Pure Kotlin)"

    opt "Ghim ngữ cảnh sản phẩm từ ProductDetailScreen"
        K->>PDS: "Bấm nút Chat tư vấn trên ProductDetailScreen"
        PDS->>VM: "setPinnedProductContext(productId, name, price, imageUrl, color, size)"
        VM->>FS: "getProductById(productId) -> đối chiếu giá mới nhất & cờ DISABLED"
        VM-->>PDS: "Hiển thị PinnedProductBanner trên đầu ChatScreen"
        K->>PDS: "Bấm 'Hỏi về sản phẩm này?' (hoặc nhập câu hỏi tự do)"
        PDS->>VM: "askAboutPinnedProduct() -> tạo Message(messageType='PRODUCT', gắn 6 trường SP)"
    end

    VM->>CR: "sendMessage(chat_{uid}, userMessage)"
    CR->>FS: "Lưu messages/{msgUser} (sendStatus='SENT') & cập nhật chats.lastMessage"
    VM->>CR: "Khởi chạy aiProcessingJob = processAiResponse(chat_{uid}, userMessage, recentMessages)"
    CR->>FS: "Kiểm tra chats/chat_{uid}.mode == 'AI' -> Tạo tin AI tạm (sendStatus='PROCESSING')"

    par "Nạp song song dữ liệu Grounding thực tế từ Firestore"
        CR->>FS: "fetchCatalogWithVariants(): coroutineScope async/awaitAll nạp 48 mẫu + 270 biến thể"
    and
        CR->>FS: "fetchActiveVouchersSafely() + fetchActiveBrandsSafely() (7) + fetchActiveCategoriesSafely() (4)"
    and
        CR->>FS: "buildVerifiedProductContextNote(): kiểm tra tồn kho thực tế của Màu & Size đang ghim"
    end

    CR->>CQA: "buildSystemInstruction(catalog, vouchers, brands, categories) + Sliding Window takeLast(12)"
    CR->>Gem: "Thử Model 1: gemini-3.5-flash-lite (responseMimeType='application/json', ThinkingLevel.LOW, timeout 25s)"
    alt "gemini-3.5-flash-lite lỗi / timeout / hết quota"
        CR->>Gem: "Thử Model 2: gemini-3.5-flash -> Model 3: gemini-3.8-flash (cùng cấu hình JSON Schema)"
    end

    alt "Gemini phản hồi JSON hợp lệ"
        Gem-->>CR: "Chuỗi JSON {reply, recommendations, suggestedQuestions}"
        CR->>CQA: "parseStructuredAiOutput() qua SimpleJsonParser"
    else "Cả 3 model Gemini thất bại hoặc JSON lỗi (hoặc khách chào tạm biệt)"
        CR->>CQA: "Fallback cục bộ: CatalogQueryAnalyzer.analyze() (13 nhóm ý định nội bộ)"
        CQA-->>CR: "CatalogAnalysisResult dựa 100% trên dữ liệu kho thật"
    end

    CR->>CQA: "postValidateResult(): lọc bỏ ID không tồn tại/DISABLED, gắn nhãn 'Tạm hết hàng' nếu stock <= 0"
    CR->>FS: "Kiểm tra lại chats/chat_{uid}.mode == 'AI' (chống AI chèn ngang khi Handoff)"
    CR->>FS: "updateMessage(sendStatus='COMPLETED', content, recommendedProductIds, reasons, explanations, suggestedQuestions)"
    FS-->>PDS: "Realtime listener cập nhật UI: Bong bóng AI + RecommendedProductCard + Chips gợi ý"
```

### 5.4. Phân tích chuyên sâu các tầng kỹ thuật trong `L05`

#### 5.4.1. Ghim ngữ cảnh sản phẩm (`PinnedProductContext`) và nạp song song 48 mẫu / 270 biến thể
- Từ `ProductDetailScreen` (`MainScreen.kt:730-735`), khi người dùng đã đăng nhập bấm FAB Chat (`ProductChatFab` dựng WebP qua `ImageDecoder` trong `ProductChatBottomSheet.kt:26-73`), `ChatViewModel.setPinnedProductContext()` lập tức mở `ChatScreen` với `PinnedProductBanner` và gọi bất đồng bộ `productRepository.getProductById(productId)` làm mới giá và kiểm tra `DISABLED`. Khi bấm *"Hỏi về sản phẩm này?"*, tin nhắn `USER` lưu cứng 6 thuộc tính (`productId`, `productName`, `productPrice`, `productImage`, `productColor`, `productSize`) phục vụ cả AI lẫn nhân viên CSKH về sau.
- Hàm `ChatRepository.fetchCatalogWithVariants()` (`:254-265`) dùng `coroutineScope { allProducts.map { product -> async { productRepository.getVariantsByProductId(product.productId) } }.awaitAll() }` để tải song song toàn bộ biến thể Màu × Size của 48 mẫu giày đang mở bán trong một chu kỳ RTT thay vì nối tiếp tuần tự *(kèm ghi nhận hướng tối ưu In-Memory TTL Cache trong báo cáo hạn chế `NEW-V11-02`)*.

#### 5.4.2. Thiết kế `System Instruction`, `Sliding Window 12 tin` và Few-Shot JSON
- Hàm `CatalogQueryAnalyzer.buildSystemInstruction()` (`:447-570`) đóng gói **7 khối tri thức chuẩn**:
  1. **Quy tắc Grounding:** Cấm tự bịa ID/giá/voucher; câu hỏi danh mục rộng bắt buộc trả về **3–4 mẫu đa dạng thế mạnh**; thứ tự nới lỏng điều kiện khi không có mẫu khớp đồng thời: **`(1) Giá -> (2) Màu sắc -> (3) Thương hiệu -> (4) Mục đích`**.
  2. **Bảng quy đổi size EU 36–45 theo `cm` (`22.0 .. 28.5+ cm`):** Cộng `+0.5` đến `+1` size cho **bàn chân bè ngang** (ưu tiên *Engineered Mesh / Primeknit*) và giữ *true-to-size* cho **bàn chân thon** (khuyên buộc *heel-lock*).
  3. **Chính sách vận hành:** Giữ chỗ VietQR 5 phút (300s); ship tiêu chuẩn `30.000đ` / hỏa tốc `60.000đ`; **Đổi hàng đồng giá 7 ngày** (2–5 ảnh gồm đế giày, giữ kho đôi mới 7 ngày) và **Trả hàng hoàn tiền 2 chiều 7 ngày** (nhập STK sau duyệt, Prorated Voucher, bắt buộc biên lai chuyển khoản & Auto-Confirm 72h).
  4. **7 thương hiệu & 4 danh mục chính thức.**
  5. **Danh sách Voucher đang kích hoạt** (kèm lượt còn lại `usageLimit - (usedCount + reservedCount)`).
  6. **Chi tiết 48 mẫu giày & tồn kho 270 biến thể `Màu - Size`.**
  7. **Định dạng JSON Schema + Few-Shot Examples** ép trả đúng `{reply, recommendations, suggestedQuestions}`.
- `ChatRepository.processAiResponse()` lấy **12 tin nhắn gần nhất (`recentMessages.takeLast(12)` ở `:368`)** và chèn chú thích `[Đã gợi ý theo thứ tự: 1. Tên (ID)...]` trong `buildConversationPrompt()` (`:641-684`) để AI giải mã chính xác tham chiếu lượt trước (*"đôi đầu tiên"*, *"so sánh 2 đôi trên"*).

#### 5.4.3. Động cơ ngữ nghĩa nội bộ `CatalogQueryAnalyzer` (13 nhóm ý định thuần Kotlin)

| STT | Nhóm ý định / năng lực | Hàm trong `CatalogQueryAnalyzer.kt` | Cơ chế xử lý chi tiết |
|---:|---|---|---|
| 1 | **Kết thúc hội thoại & mời chấm sao** | `isEndingConversation()` (`:759, 2247`) | Bắt *"kết thúc"*, *"tạm biệt"*, *"bye"*, gắn `eventCode = "AI_ENDED_RATING"` để `ChatScreen` mở thẻ chấm 1–5 sao. |
| 2 | **Chặn thông tin nhạy cảm** | Khối kiểm tra bảo mật (`:772-781`) | Từ chối xử lý *"mật khẩu"*, *"mã otp"*, *"số thẻ"*, *"cvv"* và hướng dẫn bấm **Gặp nhân viên**. |
| 3 | **Tư vấn sản phẩm đang ghim** | `handlePinnedProductContext()` (`:800, 1010-1160`) | Kiểm tra trạng thái `DISABLED`, `OUT_OF_STOCK`, hoặc đúng cặp `Màu + Size` đang ghim; gợi ý mẫu thay thế còn size cùng `findBestApplicableVoucher`. |
| 4 | **Quy đổi `cm -> Size EU 36..45`** | `extractFootSizeAdvice()`, `adviseFootSize()` (`:171-215, 2283`) | Bóc tách số đo `19.0..33.0 cm` kèm form chân bè (`+1 size`) hoặc thon (`true-to-size`). |
| 5 | **Bóc tách ngân sách đa định dạng** | `extractBudgetConstraint()` (`:224-350`) | Hiểu `"2tr5"`, `"3.5 triệu"`, `"800k"`, `"từ 2tr đến 3tr5"`, phân biệt với `"5km - 21km"` và `"25.5cm"`. |
| 6 | **Lọc đa tiêu chí & chấm điểm** | `filterByFacets()`, `scoreRelevance()` (`:1658, 2060-2141`) | Lọc kết hợp danh mục, hãng (kể cả `"nb"`, `"das"`), ngân sách, size còn kho, 7 nhóm màu & 6 nhãn kỹ thuật (`FLAT_FOOT`, `MARATHON`, `MAX_CUSHION`, `SPEED_CARBON`...). |
| 7 | **Đa dạng hóa câu hỏi rộng** | `buildBroadCategoryResult()` (`:1648, 1730-1825`) | Tuyển chọn 3–4 đại diện đa dạng thế mạnh (êm tối đa, đa năng tốc độ, tiết kiệm bán chạy, hỗ trợ chân bẹt). |
| 8 | **Nới lỏng có thứ tự & size gần nhất** | `buildRelaxedRecommendationResult()` (`:1612, 1905-2052`) | Tìm size kế cận gần nhất khi hết size; nới lỏng tuần tự `Giá -> Màu -> Hãng -> Mục đích` kèm gợi ý áp Voucher. |
| 9 | **So sánh động 2–3 sản phẩm** | `resolveComparisonTargets()`, `buildDynamicComparisonResult()` (`:893, 1162-1262`) | Đối chiếu giá, chênh lệch tiền, đệm, chất liệu, đánh giá, doanh số & size sẵn kho cho bất kỳ 2–3 mẫu nào. |
| 10 | **Xếp hạng nhất (`Superlative`)** | `extractSortIntent()`, `buildSortedSuperlativeResult()` (`:1628, 1827-1903`) | Trả lời chính xác 4 hạng mục: `CHEAPEST`, `MOST_EXPENSIVE`, `BEST_SELLER`, `TOP_RATED`. |
| 11 | **Ngữ cảnh hội thoại nhiều lượt** | `resolveHistoryContextProducts()`, `buildHistoryFollowUpResult()` (`:890, 938, 2199`) | Giải mã *"đôi đầu tiên"*, *"mẫu thứ 2"*, *"đôi cuối"*, *"2 đôi trên"*, *"còn màu nào khác"*. |
| 12 | **Tra cứu Voucher & chính sách** | `buildVoucherAndPolicyResult()` (`:923, 1324-1405`) | Báo rõ mã hết hạn/hết lượt/tạm tắt; giải thích đổi trả 7 ngày, VietQR 5p, ship 30k/60k. |
| 13 | **Tổng quan kho 7 hãng & chặn ngoài lề** | `buildStoreOverviewResult()` (`:907, 1264`), Off-topic (`:972-983`) | Thống kê kho 7 hãng; từ chối lịch sự câu hỏi ngoài ngành giày (`recommendedProductIds = emptyList()`). |

#### 5.4.4. Hậu kiểm tất định (`Post-Validation`)
`CatalogQueryAnalyzer.postValidateResult(result, allValidProducts)` (`:673-708`) loại bỏ 100% `productId` không tồn tại hoặc đã `DISABLED`, khử trùng lặp giữ nguyên thứ tự ưu tiên, và tự ghi đè nhãn `"Tạm hết hàng"` nếu `totalStockQuantity <= 0`. Phía UI `ChatScreen.kt` (`AiMessageItem`, `:980-1041`) đối chiếu tiếp qua `productsMap` nên giá và ảnh thẻ sản phẩm luôn đồng bộ 100% với Firestore.

---

## 6. LUỒNG `L06` — CHUYỂN GIAO HỖ TRỢ NGƯỜI THẬT (`HUMAN HANDOFF` 1–1 & LIVE CHAT CSKH)

### 6.1. Bảng ánh xạ thành phần (`L06`)

| Tầng kiến trúc | Lớp / Tệp mã nguồn | Thành phần trọng tâm | Collection / Kênh Push |
|---|---|---|---|
| **UI — Khách hàng** | `ui/chat/ChatScreen.kt` | `ChatHeader()` (`AI` / `HUMAN + WAITING` / `HUMAN + ASSIGNED`), `TypingIndicatorBubble()`, `ReturnToAiDialog()`, `SupportRatingDialog()` | `chats/chat_{uid}`, `messages` |
| **ViewModel — Khách** | `ui/chat/ChatViewModel.kt` | `onHandoffToStaffClick()`, `cancelWaitingHandoff()`, `promptReturnToAi()`, `confirmReturnToAiFromAssigned()`, `initChat()` | Hủy `aiProcessingJob`, điều khiển hộp thoại chấm sao |
| **Repository** | `repository/ChatRepository.kt` | `cancelPendingAiMessages()`, `requestHumanSupport()`, `cancelSupportRequestAndReturnToAI()`, `returnToAIFromAssigned()`, `staffAssignTicketTransaction()` (`:1004`), `staffReleaseTicketToWaiting()`, `staffResolveTicket()`, `setTypingStatus()`, 3 Flow hàng chờ (`Waiting`/`Assigned`/`Resolved`) | `chats`, `messages`, `supportRequests`; Push `role_support` & User/Staff đích danh |
| **UI — Nhân viên CSKH** | `ui/support/SupportDashboardScreen.kt` | `SupportDashboardScreen()` (3 tab hàng chờ + Deep-link), `RealSupportTicketCard()`, `AssignedSupportTicketCard()`, `StaffLiveChatBottomSheet()` (`Quick Replies` + Panel Tra cứu Đơn hàng & Kho) | `supportRequests`, `orders`, `products` |

### 6.2. Sơ đồ trình tự `L06` (`sequenceDiagram`)

```mermaid
sequenceDiagram
    actor K as "Khách hàng (ChatScreen)"
    participant VM as "ChatViewModel"
    participant CR as "ChatRepository"
    participant FS as "Cloud Firestore (chats & supportRequests)"
    participant Push as "PushDispatchClient / FCM"
    actor S as "Nhân viên CSKH (SupportDashboardScreen)"

    K->>VM: "Bấm nút 'Gặp nhân viên' trên ChatHeader"
    VM->>VM: "aiProcessingJob?.cancel() (hủy ngay Coroutine AI đang chạy)"
    VM->>CR: "requestHumanSupport(chat_{uid}, uid, name, email, previewMessage)"
    CR->>FS: "Chống tạo trùng nếu đã ở mode='HUMAN' & status='WAITING'"
    CR->>FS: "cancelPendingAiMessages(): chuyển mọi tin PROCESSING -> CANCELLED"
    CR->>FS: "Tạo supportRequests/{reqId} (status='WAITING', priority='NORMAL')"
    CR->>FS: "Cập nhật chats/chat_{uid} (mode='HUMAN', status='WAITING', currentRequestId)"
    CR->>FS: "Ghi tin SYSTEM (eventCode='HANDOFF_REQUESTED')"
    CR->>Push: "pushToTopic(topic='role_support', type='SUPPORT_WAITING')"

    opt "Nhánh phụ: Khách hủy chờ khi chưa có nhân viên nhận"
        K->>VM: "Bấm 'Hủy yêu cầu / Quay lại AI'"
        VM->>CR: "cancelSupportRequestAndReturnToAI(chat_{uid}, reqId)"
        CR->>FS: "supportRequests='CANCELLED', chats(mode='AI', status='ACTIVE'), tin RETURNED_TO_AI"
    end

    Push-->>S: "Thông báo hàng chờ mới & cập nhật realtime Tab 'Chờ nhận'"
    S->>CR: "Bấm 'Tiếp nhận hỗ trợ ngay' -> staffAssignTicketTransaction(reqId, staffId, staffName)"
    Note over CR,FS: "db.runTransaction (READ-before-WRITE): kiểm tra status == 'WAITING' && assignedStaffId rỗng"
    alt "Nhân viên khác vừa nhận trước"
        FS-->>S: "Ném IllegalStateException('Yêu cầu này đã được tiếp nhận bởi nhân viên khác!')"
    else "Khóa phiếu 1-1 thành công"
        CR->>FS: "Cập nhật nguyên tử supportRequests(ASSIGNED) & chats(HUMAN, ASSIGNED)"
        CR->>FS: "Ghi tin SYSTEM (eventCode='HANDOFF_ACCEPTED') & pushToUser(customerUid)"
    end

    loop "Live Chat 2 chiều & Tác nghiệp CSKH"
        S->>CR: "Gõ phím -> setTypingStatus(isStaff=true) -> khách thấy TypingIndicatorBubble"
        S->>S: "Dùng Quick Replies hoặc Panel 'Tra cứu đơn của khách' / 'Tra cứu kho'"
        S->>CR: "sendMessage(STAFF) -> lưu messages & pushToUser(customerUid)"
        K->>CR: "sendMessage(USER) -> lưu messages & pushToUser(assignedStaffId, SUPPORT_CHAT)"
    end

    alt "Bàn giao lại cho đồng nghiệp"
        S->>CR: "staffReleaseTicketToWaiting(reqId, chat_{uid}, staffName)"
        CR->>FS: "WriteBatch: đưa supportRequests & chats về WAITING, xóa assignedStaffId"
        CR->>Push: "pushToTopic('role_support')"
    else "Hoàn tất hỗ trợ"
        S->>CR: "staffResolveTicket(reqId, chat_{uid})"
        CR->>FS: "supportRequests='RESOLVED' & chats(mode='AI', status='ACTIVE', currentRequestId=null)"
        CR->>FS: "Ghi tin SYSTEM (eventCode='RESOLVED') & pushToUser(customerUid)"
        FS-->>VM: "Phát hiện tin mới nhất có eventCode == 'RESOLVED'"
        VM-->>K: "Bật SupportRatingDialog mời khách chấm 1-5 sao"
    end
```

### 6.3. Phân tích các cơ chế kỹ thuật trong `L06`

1. **Triệt tiêu xung đột AI – Nhân viên 3 lớp (`Triple Cancellation Guard`):**
   - *Lớp 1 (Coroutine):* `ChatViewModel.onHandoffToStaffClick()` (`:331`) hủy `aiProcessingJob?.cancel()`, khối `catch (e: CancellationException)` trong `processAiResponse()` (`:417-424`) đánh dấu `sendStatus = "CANCELLED"`.
   - *Lớp 2 (Dọn Firestore):* `cancelPendingAiMessages()` (`:808-819`) quét mọi tin `PROCESSING -> CANCELLED`; `getMessagesFlow()` (`:157`) ẩn toàn bộ bản ghi `CANCELLED`.
   - *Lớp 3 (Double-Check cuối):* `processAiResponse()` (`:383-392`) kiểm tra lại `chats/{chatId}.mode == "AI"` ngay trước khi ghi kết quả `COMPLETED`.
2. **Khóa phiếu 1–1 nguyên tử (`staffAssignTicketTransaction`, `ChatRepository.kt:996-1074`) & định tuyến Push thông minh:**
   - Trong `db.runTransaction` (`:1004`), kiểm tra `currentStatus == "WAITING" && currentAssigned.isNullOrEmpty()` trước khi cập nhật đồng thời cả `supportRequests` và `chats`. Khi đã `ASSIGNED`, tin của khách chỉ gửi Push đích danh tới đúng `assignedStaffId`, đồng thời `PushForegroundTracker.activeChatId` chặn banner trùng lặp nếu người nhận đang mở phòng chat đó.
3. **Không gian tác nghiệp CSKH (`SupportDashboardScreen.kt:711-1213`):** Tích hợp 3 tab (`Chờ nhận`, `Đang xử lý`, `Đã xong` — chế độ chỉ đọc xem lại lịch sử), 4 câu trả lời nhanh (`quickReplies`) và 2 bảng tra cứu đơn hàng của khách (`OrderRepository().getUserOrdersWithItems`) + tra cứu tồn kho (`ProductRepository().getProducts`) kèm nút chèn thẳng vào khung chat. Ngoài ra hỗ trợ kích hoạt tự động ticket `priority = "HIGH"` từ luồng tranh chấp hoàn tiền/đổi hàng của `L09`.

---

## 7. LUỒNG `L07` — GIỎ HÀNG ĐỒNG BỘ TỒN KHO & THẨM ĐỊNH MÃ GIẢM GIÁ 9 BƯỚC (`VOUCHER 9-STEP`)

### 7.1. Bảng ánh xạ thành phần (`L07`)

| Tầng kiến trúc | Lớp / Tệp mã nguồn | Thành phần trọng tâm | Collection Firestore liên quan |
|---|---|---|---|
| **Repository Giỏ hàng** | `repository/CartRepository.kt` | `getCartItems()`, `fetchVariantStockAndPrice()`, `addOrUpdateCartItem()`, `updateItemQuantity()`, `removeCartItem()`, `removeMultipleCartItems()`, `distinctCartItemCount` | `carts/{uid}`, `carts/{uid}/items/{variantId}`, đối chiếu `products/{pid}/variants/{vid}` |
| **UI Giỏ hàng** | `ui/cart/CartScreen.kt` | Chọn mục `maxStock > 0`, tìm kiếm trong giỏ, sửa hàng loạt `isEditMode` (lưu Yêu thích / Xóa `WriteBatch`), BottomSheet xác nhận xóa | `CartRepository`, `FavoriteRepository.addFavoritesBatch()`, `CheckoutSessionHolder` |
| **Mô hình Voucher** | `model/order/Voucher.kt` | `calculateStatus()`, `calculateDiscountAmount()` (`:74-99`), `VoucherUsage` | `vouchers/{voucherId}`, `users/{uid}/voucherUsages/{usageId}` |
| **Động cơ 9 bước** | `repository/VoucherRepository.kt` | `VoucherScopeRules` (`isProductMatchingVoucherScope`, `getApplicableItems`, `calculateApplicableSubtotal`), `validateVoucher()` (`:172-281`), `checkIfNewCustomer()`, `recordVoucherUsage()` | `vouchers`, `voucherUsages`, `products`, `orders` |
| **Quản trị Voucher** | `ui/admin/voucher/AdminVoucherManagementScreen.kt` | Tạo/sửa voucher 5 nhóm cấu hình, `toggleVoucherStatus()` (đồng bộ `isEnabled` & `enabled`) | `vouchers/{voucherId}` |

### 7.2. Đồng bộ giỏ hàng thời gian thực & sửa hàng loạt (`CartRepository` & `CartScreen`)

- Dùng `variantId` làm document ID trong `carts/{uid}/items/{itemId}` để thao tác thêm trùng biến thể tự cộng dồn nhưng luôn chặn trần `coerceAtMost(maxAllowed)`.
- Mỗi khi mở giỏ (`CartRepository.getCartItems()`, `:20-57`), ứng dụng gọi `fetchVariantStockAndPrice()` lấy lại `unitPrice` và `maxStock` mới nhất từ Firestore (kẹp `safeQty = item.quantity.coerceIn(1, safeMax)`). Bộ đếm `_distinctCartItemCount` chỉ đếm số dòng biến thể (`syncedItems.size`).
- Trên `CartScreen.kt:79`, chỉ tự tích các mục còn hàng (`maxStock > 0`); nút *"Chọn tất cả"* bỏ qua món hết hàng ở chế độ mua, nhưng cho phép chọn mọi món khi bật chế độ **`Sửa` (`isEditMode = true`)** để chuyển sang yêu thích hoặc xóa hàng loạt bằng `WriteBatch`.

### 7.3. Sơ đồ thuật toán thẩm định Voucher 9 bước (`flowchart TD`)

```mermaid
flowchart TD
    Start["validateVoucher(codeOrVoucher, cartItems, userId, shippingFee)"] --> Step1{"Bước 1: Tìm mã trong collection 'vouchers' (trim + uppercase)?"}
    Step1 -->|"Không tồn tại / Rỗng"| Err1["Invalid: 'Mã giảm giá không hợp lệ'"]
    Step1 -->|"Tồn tại"| Step2{"Bước 2: voucher.isEnabled == true?"}

    Step2 -->|"false"| Err2["Invalid: 'Voucher đã bị tạm ngưng'"]
    Step2 -->|"true"| Step3{"Bước 3: now.seconds >= startAt.seconds?"}

    Step3 -->|"Chưa tới giờ"| Err3["Invalid: 'Voucher chưa bắt đầu'"]
    Step3 -->|"Đã mở"| Step4{"Bước 4: now.seconds <= endAt.seconds?"}

    Step4 -->|"Quá hạn"| Err4["Invalid: 'Voucher đã hết hạn'"]
    Step4 -->|"Còn hạn"| Step5{"Bước 5: Tổng lượt (usageLimit <= 0 hoặc usedCount + reservedCount < usageLimit)?"}

    Step5 -->|"Hết lượt"| Err5["Invalid: 'Voucher đã hết lượt sử dụng'"]
    Step5 -->|"Còn lượt"| Step6{"Bước 6: getUserUsageCount(userId) < perUserLimit?"}

    Step6 -->|"Đạt trần cá nhân"| Err6["Invalid: 'Bạn đã sử dụng hết số lượt cho phép'"]
    Step6 -->|"Hợp lệ"| PrepScope["Nếu scope là BRAND/CATEGORY: tải products/{pid} lấy brandId & categoryId"]

    PrepScope --> Step7{"Bước 7 (Scope): VoucherScopeRules.getApplicableItems() có SP hợp lệ?"}
    Step7 -->|"Rỗng"| Err7["Invalid: 'Sản phẩm trong giỏ không thuộc phạm vi áp dụng'"]
    Step7 -->|"Hợp lệ"| CalcSub["Tính applicableSubtotal = Tổng (unitPrice * quantity) CHỈ của SP thuộc phạm vi"]

    CalcSub --> Step8{"Bước 8 (Min Order): applicableSubtotal >= voucher.minOrderValue?"}
    Step8 -->|"Chưa đủ"| Err8["Invalid: 'Cần mua thêm {minOrderValue - applicableSubtotal}đ để áp dụng'"]
    Step8 -->|"Đạt tối thiểu"| Step9{"Bước 9 (Audience): targetAudience == 'ALL' hoặc checkIfNewCustomer() == true?"}

    Step9 -->|"Đã có đơn cũ"| Err9["Invalid: 'Voucher chỉ áp dụng cho khách hàng mới'"]
    Step9 -->|"Đạt cả 9 bước"| CalcDisc["Valid: discountAmount = calculateDiscountAmount(applicableSubtotal, shippingFee)"]
```

> **Điểm nhấn tại Bước 7 & Bước 8 (`VoucherRepository.kt:232-264`):** `validateVoucher()` giải quyết `VoucherScopeRules.getApplicableItems()` trước để tính chính xác **`applicableSubtotal`** (tổng riêng các mặt hàng khớp `applicableBrandIds`/`applicableCategoryIds`/`applicableProductIds`), sau đó mới đem `applicableSubtotal` so sánh với `minOrderValue`. Nhờ đó khách không thể mua kèm sản phẩm khác ngành để lách mức đơn tối thiểu của mã chuyên biệt như `RUNNING15`.

### 7.4. Công thức tính chiết khấu (`Voucher.kt:74-99`) & thẩm định 3 tầng

| Loại `discountType` | Công thức tính thực tế | Cơ chế chặn trần | Ví dụ trên SoleSense |
|---|---|---|---|
| **`FIXED`** | $\text{discount} = \min(\max(0, \text{discountValue}), \text{applicableSubtotal})$ | Không giảm vượt quá tiền hàng hợp lệ | `SOLE200`: giảm `200.000đ` đơn từ `1.000.000đ`. |
| **`PERCENT`** | $\text{raw} = \frac{\text{applicableSubtotal} \times \text{discountValue}}{100}$, kẹp $\min(\text{raw}, \text{maxDiscountAmount})$ nếu trần $> 0$ | Khóa mức giảm tối đa theo `maxDiscountAmount` | `SOLE10` (10%, tối đa `300.000đ`): đơn `3.200.000đ` bị kẹp đúng `300.000đ`. |
| **`FREE_SHIPPING`** | $\text{discount} = \min(\max(0, \text{discountValue}), \max(0, \text{shippingFee}))$ | Không trừ lẹm vào tiền hàng nếu mã ship lớn hơn phí ship | Mã ship `50.000đ` chọn giao Tiêu chuẩn (`30.000đ`) chỉ giảm đúng `30.000đ`. |

Hệ thống kiểm tra voucher qua **3 tầng**: (1) Chọn mã trên UI (`applyVoucherCode`), (2) Tái thẩm định trong `placeOrder()` (`CheckoutViewModel.kt:503-529`), và (3) Kiểm tra trực tiếp document `vouchers/{vid}` bên trong Transaction `createOrderWithTransaction()` (`OrderRepository.kt:799-830`), đồng thời lưu lịch sử dùng với khóa tất định **`usage_{orderId}_{voucherId}`** để xóa hoàn trả chính xác khi đơn hàng bị hủy.

---

## 8. LUỒNG `L08` — ĐẶT HÀNG NGUYÊN TỬ (`FIRESTORE TRANSACTION`) & THANH TOÁN (`COD` VS `VIETQR` GIỮ CHỖ 5 PHÚT)

### 8.1. Bảng ánh xạ thành phần (`L08`)

| Tầng kiến trúc | Lớp / Tệp mã nguồn | Thành phần trọng tâm | Collection Firestore liên quan |
|---|---|---|---|
| **UI — Thanh toán & QR** | `ui/checkout/CheckoutScreen.kt`, `CheckoutUiState.kt`, `components/QrPaymentDialog.kt` | `CheckoutScreen()` (`LifecycleEventObserver(ON_RESUME)` `:57-67`), `OrderSuccessScreen()`, `CheckoutSessionHolder`, `QrPaymentDialog()` (`MM:SS` & màn hết hạn `00:00` `ic_time_expire`) | Hiển thị thông tin đơn, đồng hồ giữ đơn 5 phút |
| **ViewModel** | `ui/checkout/CheckoutViewModel.kt` | `placeOrder()`, `startQrCountdownAndRealtimeListener()`, `syncQrTimerWithWallClock()`, `handleQrExpiredAutomatically()`, `confirmQrPaymentDemo()`, `cancelQrPayment()` | `OrderRepository`, `VoucherRepository`, `CartRepository`, `AddressRepository`, `NotificationRepository` |
| **Repository & Quy tắc thuần** | `repository/OrderRepository.kt` | `OrderFlowRules` (`canCancelOrder`, `isPaidOrderRequiringRefundOnCancel`, `resolveCancelOutcome`, `canAdminConfirmQrPayment`, `canAdminUpdateOrderStatus`), `createOrderWithTransaction()` (`:649-922`), `confirmQrPayment()` (`:927-995`), `adminConfirmQrPaymentAndOrder()` (`:1002-1107`), `cancelOrExpireQrOrder()` (`:1112-1250`), `cancelOrderWithTransaction()` (`:1305-1520`), `updateOrderStatus()` (`:2050-2082`), `observePaymentStatus()` (`:4722-4733`) | `products`, `variants`, `vouchers`, `voucherUsages`, `orders`, `orders/items`, `payments`, `inventory_logs` |
| **UI — Quản trị & Theo dõi** | `ui/admin/order/AdminOrderManagementScreen.kt`, `ui/order/MyOrdersScreen.kt` | Duyệt VietQR, cập nhật tiến độ giao hàng, hủy đơn cảnh báo tài chính, `TrackOrderScreen` | `orders`, `payments`, `notifications` |

### 8.2. Sơ đồ trình tự đặt hàng nguyên tử & 3 ngã rẽ thanh toán VietQR 5 phút (`sequenceDiagram`)

```mermaid
sequenceDiagram
    actor K as "Khách hàng (CheckoutScreen)"
    participant VM as "CheckoutViewModel"
    participant OR as "OrderRepository"
    participant FS as "Cloud Firestore (runTransaction)"
    participant QRD as "QrPaymentDialog (Wall-Clock)"
    actor Admin as "Admin (AdminOrderManagementScreen)"

    K->>VM: "Chọn Địa chỉ, Gói ship (30k/60k), COD hoặc QR_CODE -> Bấm Đặt hàng"
    VM->>VM: "Tái thẩm định validateVoucher() lần cuối ngay trước khi tạo đơn"
    VM->>OR: "createOrderWithTransaction(items, subtotal, shippingFee, voucherId, discount, totalAmount, paymentMethod)"

    Note over OR,FS: "PHA 1 (READ-before-WRITE): transaction.get() toàn bộ variants, products cha & vouchers"
    Note over OR,FS: "PHA 2 (VALIDATE): Chặn DISABLED, chặn stock < qty (chống Race stock=1), chặn Voucher hết hạn/hết lượt"
    OR->>FS: "PHA 3 (WRITE): Trừ ngay variants.stock (-qty), cộng soldCount (+qty), đồng bộ products cha (cả COD & QR)"
    OR->>FS: "Ghi inventory_logs (type='SALE', quantity=-qty)"
    OR->>FS: "COD -> tăng vouchers.usedCount + 1 | QR_CODE -> tăng vouchers.reservedCount + 1"
    OR->>FS: "Tạo orders/{orderId} (PENDING hoặc AWAITING_PAYMENT) + Snapshot bất biến orders/{orderId}/items"
    opt "Nếu paymentMethod == 'QR_CODE'"
        OR->>FS: "Tạo payments/{paymentId} (provider='VIETQR', status='PENDING', expiresAt = now + 300s, qrCodeUrl)"
    end
    FS-->>VM: "Trả về CreatedOrderResult(order, payment) + Cảnh báo LowStock/ExhaustedVoucher cho Admin"

    alt "Đơn hàng COD"
        VM->>FS: "recordVoucherUsage(usage_{orderId}_{voucherId}) + xóa SP đã mua khỏi carts/{uid}/items"
        VM-->>K: "Mở ngay OrderSuccessScreen (orderStatus='PENDING')"
    else "Đơn hàng VietQR (Giữ chỗ 5 phút = 300 giây)"
        VM-->>QRD: "Mở QrPaymentDialog + chạy song song observePaymentStatus(paymentId) & đồng hồ Wall-Clock 500ms"
        Note over K,QRD: "Ẩn app sang Ngân hàng rồi quay lại (ON_RESUME) -> syncQrTimerWithWallClock() tính lại từ System.currentTimeMillis()"

        alt "Ngã rẽ (a): Thanh toán thành công trong 5 phút"
            K->>OR: "confirmQrPayment(orderId, paymentId) (hoặc Admin gọi adminConfirmQrPaymentAndOrder)"
            OR->>FS: "Transaction Idempotent: kiểm tra chưa CANCELLED & còn hạn expiresAt"
            OR->>FS: "payments.status='SUCCESS' (paidAt=now) | orders(paymentStatus='SUCCESS', orderStatus='CONFIRMED')"
            OR->>FS: "Chuyển vouchers: reservedCount - 1, usedCount + 1"
            VM->>FS: "recordVoucherUsage(usage_{oid}_{vid}) + xóa SP khỏi giỏ + notifyQrPaymentSuccess"
            VM-->>K: "observePaymentStatus tự đóng Dialog -> OrderSuccessScreen"

        else "Ngã rẽ (b): Quá hạn 5 phút chưa thanh toán (hoặc Khách hủy trên QrPaymentDialog)"
            QRD->>VM: "Đếm ngược chạm 00:00 -> handleQrExpiredAutomatically()"
            VM->>OR: "cancelOrExpireQrOrder(orderId, paymentId, items)"
            OR->>FS: "Transaction Idempotent (thoát nếu Admin vừa duyệt SUCCESS): hoàn variants.stock + qty, giảm soldCount"
            OR->>FS: "Ghi inventory_logs (type='RETURN', quantity=+qty) & giảm vouchers.reservedCount - 1"
            OR->>FS: "payments.status='EXPIRED' | orders(paymentStatus='FAILED', orderStatus='CANCELLED', completedAt=now)"
            VM-->>QRD: "Hiển thị màn quá hạn 00:00 (ic_time_expire) & nút 'Tạo đơn hàng mới'"

        else "Ngã rẽ (c): Khách hủy đơn (tới CONFIRMED) hoặc Admin hủy (tới PACKING)"
            K->>OR: "cancelOrderWithTransaction(orderId, items, reason, isAdminOverride, bankInfo?)"
            OR->>FS: "Hoàn kho variants & products + ghi inventory_logs (type='ORDER_CANCEL_RETURN', quantity=+qty)"
            OR->>FS: "Hoàn reservedCount - 1 (QR chưa trả) hoặc giảm usedCount - 1 & xóa voucherUsages"
            OR->>FS: "Chưa thu tiền -> CANCELLED | QR đã thu tiền -> AWAITING_BANK_INFO / READY_FOR_REFUND"
        end
    end
```

### 8.3. Sơ đồ máy trạng thái vòng đời đơn hàng & thanh toán (`stateDiagram-v2`)

```mermaid
stateDiagram-v2
    state "PENDING (Đơn COD mới đặt)" as PENDING
    state "AWAITING_PAYMENT (Giữ chỗ VietQR 5 phút)" as AWAITING_PAYMENT
    state "CONFIRMED (Đã xác nhận / Đã thu tiền QR)" as CONFIRMED
    state "PACKING (Đang đóng gói tại kho)" as PACKING
    state "SHIPPING / IN_DELIVERY (Đang vận chuyển)" as SHIPPING
    state "DELIVERED / COMPLETED (Giao thành công)" as DELIVERED
    state "CANCELLED (Đã hủy - Đóng đơn ngay)" as CANCELLED_CLOSED
    state "CANCELLED + AWAITING_BANK_INFO / READY_FOR_REFUND (Chờ hoàn tiền QR)" as CANCELLED_REFUND
    state "CANCELLED + REFUNDED (Đã hoàn tiền đơn hủy QR)" as CANCELLED_REFUNDED

    [*] --> PENDING : Đặt đơn COD - trừ stock, tăng usedCount
    [*] --> AWAITING_PAYMENT : Đặt đơn VietQR - trừ stock, tăng reservedCount, giữ 300s

    AWAITING_PAYMENT --> CONFIRMED : Thanh toán QR hợp lệ trong 5 phút - SUCCESS
    AWAITING_PAYMENT --> CANCELLED_CLOSED : Quá hạn 5 phút EXPIRED và FAILED - hoàn kho RETURN
    AWAITING_PAYMENT --> CANCELLED_CLOSED : Hủy khi chưa trả tiền - hoàn kho ORDER_CANCEL_RETURN

    PENDING --> CONFIRMED : Admin xác nhận đơn COD
    PENDING --> CANCELLED_CLOSED : Khách hoặc Admin hủy đơn COD - hoàn kho ORDER_CANCEL_RETURN

    CONFIRMED --> PACKING : Admin chuyển đóng gói
    CONFIRMED --> CANCELLED_CLOSED : Hủy đơn COD trước khi giao
    CONFIRMED --> CANCELLED_REFUND : Hủy đơn VietQR đã thu tiền - hoàn kho và mở hoàn tiền

    PACKING --> SHIPPING : Admin bàn giao vận chuyển
    PACKING --> CANCELLED_REFUND : Admin hủy đơn VietQR đã thu tiền do sự cố kho
    PACKING --> CANCELLED_CLOSED : Admin hủy đơn COD trước khi xuất giao

    CANCELLED_REFUND --> CANCELLED_REFUNDED : Admin chuyển khoản kèm biên lai và Khách xác nhận hoặc Auto 72h

    SHIPPING --> DELIVERED : Giao hàng thành công - chốt SUCCESS và completedAt
```

### 8.4. Chốt chặn kỹ thuật trọng tâm trong `L08`

1. **`READ-before-WRITE` & Historical Snapshot (`OrderRepository.kt:677-889`):** Toàn bộ lệnh `transaction.get()` đọc `variants`, `products` và `vouchers` trước khi ghi. `orders/{oid}/items` chụp cứng `skuSnapshot`, `productName`, `imageSnapshot`, `size`, `color`, `unitPrice`, `subtotal` và chuỗi địa chỉ `toFullSingleLineAddress()`, bảo đảm hóa đơn lịch sử không bị biến dạng nếu Admin sửa giá sau này. Mã QR sử dụng VietQR QuickLink động `MB-0336281812-compact2.png`.
2. **Đồng hồ `Wall-Clock Time` (`CheckoutScreen.kt:56-67`, `CheckoutViewModel.kt:626-643`):** Tính `((qrExpireAtMillis - System.currentTimeMillis()) / 1000L)` tại sự kiện `ON_RESUME` nên không bị lệch thời gian khi Android đóng băng ứng dụng nền lúc khách sang Mobile Banking.
3. **Tính lũy đẳng hai chiều giữa Hết hạn Client và Duyệt Admin:** Nếu Admin duyệt thành công đúng giây thứ 299 trước khi `cancelOrExpireQrOrder()` kịp chạy, Transaction hủy tự thoát êm (`return@runTransaction` ở `:1134-1141`) không hoàn kho hai lần; ngược lại `OrderFlowRules.canAdminConfirmQrPayment()` (`:547-560`) chặn Admin duyệt đơn đã hủy hoặc đã quá hạn.

---

## 9. LUỒNG `L09` — HẬU MÃI KHÉP KÍN: ĐÁNH GIÁ CLOUDINARY, TÁCH BIỆT ĐỔI HÀNG VS TRẢ HÀNG, WAREHOUSE QC GATE & HOÀN TIỀN 2 CHIỀU

### 9.1. Bảng ánh xạ thành phần (`L09`)

| Tầng kiến trúc | Lớp / Tệp mã nguồn | Thành phần trọng tâm | Collection / dịch vụ liên quan |
|---|---|---|---|
| **Đánh giá & Cloudinary** | `repository/ReviewRepository.kt`, `utils/CloudinaryHelper.kt`, `ui/order/MyOrdersScreen.kt` | `uploadMultipleReviewImages()` (`MAX_REVIEW_IMAGES = 4`), `submitProductReview()`, `recalculateProductRating()`, `getReviewedOrderProductKeys()`, `LeaveReviewBottomSheet()` | Cloudinary (`hbxjrmsz`, `solesense_unsigned`); `reviews/rev_{oid}_{pid}_{uid}`, `products/{pid}` |
| **Quy tắc hậu mãi & ngân hàng** | `repository/OrderRepository.kt`, `ui/components/VietnamBankSelector.kt`, `DualModeImagePicker.kt` | `OrderFlowRules` (`canSubmitReturnRequest`, `isExchangeVariantEligible`, `calculateReturnRefundAmount`, `hasCompleteBankInfo`, `canSendBankReminder`, `getMissingBankSlaBadge`, `isOrderInActiveTab`), `VietnamBankInputSection()`, `RefundQuickCopyChips()` | 17 ngân hàng NAPAS, STK 6–20 chữ số, chủ TK in hoa không dấu, chọn ảnh XOR |
| **Giao dịch Đổi hàng (`EXCHANGE`)** | `repository/OrderRepository.kt` | `submitReturnRequestWithTransaction()`, `reviewReturnRequestWithTransaction()` (`EXCHANGE_RESERVE`), `convertExchangeToReturnWithTransaction()`, `cancelExpiredExchangeWithTransaction()` (`EXCHANGE_RESERVE_RELEASE`), `inspectReturnedItemWithTransaction()`, `shipExchangeReplacementWithTransaction()` (`EXCHANGE_OUT`), `customerConfirmExchangeReceived()`, `customerDisputeExchange()`, `resolveExchangeDisputeWithTransaction()` | `returnRequests`, `orders`, `orders/items`, `variants`, `inventory_logs`, `supportRequests`, `chats` |
| **Giao dịch Trả hàng & hoàn tiền (`RETURN` & hủy QR)** | `repository/OrderRepository.kt` | `submitCustomerRefundBankInfo()`, `remindCustomerBankInfo()`, `createBankEscalationSupportTicket()`, `reportInvalidRefundBankInfo()`, `sendReturnRefundWithTransaction()`, `adminSendOrderRefundWithTransaction()`, `customerConfirmRefundReceived()`, `customerDisputeRefund()`, `autoConfirmExpiredRefundsAndExchanges()` (`:4374-4445`) | Đồng bộ nguyên tử 3 bảng: `returnRequests` ↔ `orders` ↔ `payments`, kèm `notifications`, `supportRequests` |
| **UI Khách hàng & Vận hành** | `ui/order/MyOrdersScreen.kt`, `ui/admin/ops/AdminCustomerOpsScreen.kt`, `ui/admin/order/AdminOrderManagementScreen.kt` | `TrackOrderScreen()`, `ReturnRequestBottomSheet()`, `RefundBankManagementCard()`, `RefundSentTwoWayCard()`, `RefundDisputedCard()`, `AdminCustomerOpsScreen()`, `CancelledOrderRefundPanel()`, `ZoomableImageDialog()` | Phân loại tự động Tab `Đang xử lý` vs `Hoàn thành` (`Đơn lẻ` / `Đơn gộp`) |

### 9.2. Đánh giá Cloudinary & điều kiện cửa sổ Đổi/Trả 7 ngày

1. **Đánh giá sản phẩm chống trùng & cảnh báo tiêu cực (`ReviewRepository.kt:69-173`):** Với đơn `DELIVERED`/`COMPLETED`/`EXCHANGED`, khách đánh giá từng đôi chưa review (`multiItemReviewPicker`), đính kèm tối đa `4` ảnh Cloudinary. Bản ghi lưu khóa `rev_{orderId}_{productId}_{uid}` (`status = "APPROVED"`), lập tức tính lại sao trung bình qua `recalculateProductRating()` (tính lại cả khi Admin/Support ẩn/hiện review trên `AdminCustomerOpsScreen:674-684`). Đánh giá `1–2 sao` tự động phát cảnh báo khẩn `notifyNegativeReviewToStaff()`.
2. **Cửa sổ 7 ngày & tối đa 2 lần gửi (`OrderFlowRules.canSubmitReturnRequest`, `:235-281`):** Áp dụng trong 7 ngày từ `completedAt` (`RETURN_WINDOW_SECONDS = 7 * 86.400s`), bắt buộc đính kèm **2–5 ảnh thực tế** (gồm thân giày và mặt đế chưa mòn). Nếu lần đầu bị từ chối sơ bộ (`REJECTED` và `attemptCount < 2`), khách được **gửi bổ sung tối đa 1 lần** trong hạn 7 ngày.

### 9.3. Sơ đồ 1 (`L09`) — Vòng đời Đổi hàng đồng giá (`EXCHANGE`), giữ kho 7 ngày & Warehouse QC Gate (`flowchart TD`)

```mermaid
flowchart TD
    StartEx["Khách chọn Đổi hàng (EXCHANGE) trên ReturnRequestBottomSheet"] --> FilterVar["Lọc biến thể: Cùng mẫu, khác variant cũ, stock >= qty, đồng giá (chênh < 1đ)"]
    FilterVar --> SubmitEx["submitReturnRequestWithTransaction(type='EXCHANGE', 2..5 ảnh) -> returnRequests: PENDING | orders: EXCHANGE_REQUESTED"]

    SubmitEx --> ReviewEx{"Support / Admin xét duyệt?"}
    ReviewEx -->|"Từ chối (REJECTED)"| RejEx["returnRequests: REJECTED | orders: DELIVERED (cho phép bổ sung 1 lần nếu attemptCount < 2 & còn hạn 7 ngày)"]
    ReviewEx -->|"Duyệt nhưng biến thể mới vừa hết kho"| ConvertRet["convertExchangeToReturnWithTransaction(): chuyển sang RETURN / RETURN_APPROVED, tính Prorated & mời nhập STK"]
    ReviewEx -->|"Duyệt & kho còn hàng"| ReserveEx["Giữ chỗ ngay biến thể mới: variants.stock - qty (chưa tăng soldCount), ghi EXCHANGE_RESERVE, hạn thu hồi 7 ngày"]

    ReserveEx --> WaitReturn{"Khách gửi đôi cũ về kho trong 7 ngày?"}
    WaitReturn -->|"Quá hạn 7 ngày"| ExpireEx["cancelExpiredExchangeWithTransaction(): Hoàn kho giữ chỗ +qty (EXCHANGE_RESERVE_RELEASE) -> REJECTED / DELIVERED"]
    WaitReturn -->|"Kho nhận được đôi cũ"| QcEx{"Warehouse QC Gate: inspectReturnedItemWithTransaction()?"}

    QcEx -->|"FAILED (Ghi chú + >= 2 ảnh tại kho)"| QcFailEx["Giải phóng biến thể giữ chỗ +qty (EXCHANGE_RESERVE_RELEASE), lưu warehouseQcImageUrls -> INSPECTION_FAILED / DELIVERED"]
    QcEx -->|"PASSED_RESTOCK (Nguyên vẹn)"| QcOkRestock["Đôi cũ: +stock, -soldCount, ghi RETURN_RESTOCK -> INSPECTED_PASSED / EXCHANGE_PROCESSING"]
    QcEx -->|"PASSED_DEFECTIVE (Lỗi NSX)"| QcOkDefect["Đôi cũ: KHÔNG +stock bán lại, -soldCount, ghi RETURN_DEFECTIVE (qty=0) -> INSPECTED_PASSED / EXCHANGE_PROCESSING"]

    QcOkRestock --> ShipEx["shipExchangeReplacementWithTransaction(): Xuất giao đôi mới (EXCHANGE_OUT, qty=0 chống trừ kho 2 lần, +soldCount)"]
    QcOkDefect --> ShipEx
    ShipEx --> ShippingState["EXCHANGE_SHIPPING (mốc Lazy Auto-Confirm = +5 ngày)"]

    ShippingState --> ConfirmEx{"Phản hồi 2 chiều từ Khách hàng?"}
    ConfirmEx -->|"Khách xác nhận HOẶC Auto-Confirm sau 5 ngày"| DoneEx["COMPLETED / EXCHANGED + Cập nhật variantId, size, color mới vào orders/items để mở Đánh giá đôi mới"]
    ConfirmEx -->|"Khách báo sai mẫu/lỗi"| DisputeEx["EXCHANGE_DISPUTED, xóa mốc auto-confirm, mở Ticket CSKH priority='HIGH'"]
    DisputeEx -->|"CSKH xử lý xong"| ResolveEx["resolveExchangeDisputeWithTransaction(STAFF_RESOLVED) -> COMPLETED / EXCHANGED"]
```

### 9.4. Sơ đồ 2 (`L09`) — Vòng đời Trả hàng hoàn tiền (`RETURN`) & hủy đơn VietQR hoàn tiền 2 chiều (`flowchart TD`)

```mermaid
flowchart TD
    EntryReturn["Luồng 1: Đơn đã giao -> Khách gửi Trả hàng (RETURN, 2..5 ảnh, trả cả đơn hoặc trả lẻ)"] --> CalcProrate["OrderFlowRules.calculateReturnRefundAmount(): STORE_FAULT cả đơn = 100% | CUSTOMER_NEED = total - ship | Trả lẻ = subtotal - Prorated Voucher"]
    CalcProrate --> SubmitRet["submitReturnRequestWithTransaction(RETURN): PENDING / RETURN_REQUESTED (chưa ép STK lúc nộp)"]
    SubmitRet --> ApproveRet{"Support / Admin duyệt yêu cầu?"}
    ApproveRet -->|"Từ chối"| RejRet["REJECTED / DELIVERED"]
    ApproveRet -->|"Duyệt (RETURN_APPROVED)"| InviteBankRet["Mời khách nhập STK (VietnamBankInputSection) song song quá trình gửi giày về kho"]
    InviteBankRet --> QcRet{"Warehouse QC Gate?"}
    QcRet -->|"FAILED (>= 2 ảnh kho)"| QcFailRet["INSPECTION_FAILED / DELIVERED (Không hoàn tiền)"]
    QcRet -->|"PASSED_RESTOCK (+stock) hoặc PASSED_DEFECTIVE (qty=0)"| CheckBankGate{"Đã có STK hợp lệ (6..20 số, Chủ TK IN HOA)?"}

    EntryCancelQr["Luồng 2: Hủy đơn VietQR đã thu tiền -> cancelOrderWithTransaction() hoàn kho ORDER_CANCEL_RETURN"] --> CheckBankGate

    CheckBankGate -->|"Chưa có STK"| GateAwait["Cổng chặn cứng AWAITING_BANK_INFO (Khóa nút hoàn tiền Admin)"]
    GateAwait --> SlaOps["SLA thiếu STK: Badge >= 24h & >= 72h | Nhắc STK cooldown 6h | >= 72h mở Ticket CSKH priority='HIGH'"]
    SlaOps -->|"Khách nhập STK trên TrackOrderScreen"| ReadyRefund["READY_FOR_REFUND"]
    CheckBankGate -->|"Đã có đủ STK"| ReadyRefund

    ReadyRefund --> AdminGate{"Kiểm tra RBAC: isAdmin?"}
    AdminGate -->|"SUPPORT"| BlockSupport["UI ẩn nút + firestore.rules cấm tuyệt đối ghi chứng từ hoàn tiền"]
    AdminGate -->|"ADMIN"| AdminTransfer["Hộp thoại Chuyển khoản Admin: RefundQuickCopyChips + Bắt buộc tải Ảnh biên lai (DualModeImagePicker)"]

    AdminTransfer --> CheckBankValid{"Ngân hàng báo sai STK?"}
    CheckBankValid -->|"Sai STK: reportInvalidRefundBankInfo()"| UnlockBank["Mở bankInfoLocked=false, ghi bankErrorNote -> Quay về AWAITING_BANK_INFO"]
    UnlockBank --> GateAwait

    CheckBankValid -->|"Đã chuyển tiền: sendReturnRefundWithTransaction / adminSendOrderRefundWithTransaction"| ConcurrencyCheck{"Kiểm tra expectedBankName & expectedAccountNumber khớp live DB?"}
    ConcurrencyCheck -->|"Lệch (TOCTOU)"| AbortTx["Hủy Transaction cảnh báo Admin đối chiếu lại"]
    ConcurrencyCheck -->|"Khớp 100%"| SentState["Khóa bankInfoLocked=true, lưu refundedToBankSnapshot & refundProofUrl, +72h autoConfirm -> REFUND_SENT trên 3 bảng"]

    SentState --> TwoWayConfirm{"Xác nhận 2 chiều trong 72 giờ?"}
    TwoWayConfirm -->|"Khách bấm 'Đã nhận đủ tiền' HOẶC Auto-Confirm 72h"| FinalRefunded["paymentStatus='REFUNDED', orderStatus='RETURNED' (hoặc giữ 'CANCELLED'), completedAt=now"]
    TwoWayConfirm -->|"Khách khiếu nại"| DisputeRefund["REFUND_DISPUTED, xóa auto-confirm, mở Ticket CSKH priority='HIGH'"]
    DisputeRefund -->|"Đối soát & giải ngân lại / mở sửa STK"| AdminTransfer
```

### 9.5. Ba cơ chế tài chính & vận hành đặc sắc trong `L09`

1. **Hoàn tiền phân bổ Voucher theo tỷ trọng (`Prorated Voucher`, `OrderFlowRules.calculateReturnRefundAmount`, `:306-337`):** Ví dụ đơn gộp gồm Đôi A (`2.000.000đ`) + Đôi B (`3.000.000đ`), tổng hàng `5.000.000đ`, voucher giảm `500.000đ`, ship `30.000đ`. Khi trả lẻ Đôi A, phần giảm giá phân bổ cho Đôi A là $\text{round}(500.000 \times \frac{2.000.000}{5.000.000}) = 200.000\text{đ}$, do đó tiền hoàn thực tế cho Đôi A là **`1.800.000đ`** (chống mua gộp vượt `minOrderValue` rồi trả lẻ để hưởng trọn voucher).
2. **Chống tương tranh lạc quan STK (`Optimistic Concurrency Check` — `:1977-1982, 3916-3921`):** Bên trong Transaction chi tiền, hệ thống kiểm tra `expectedBankName` & `expectedAccountNumber` Admin vừa nhìn thấy để chuyển khoản khớp với bản ghi live trên Firestore, rồi khóa cứng `bankInfoLocked = true` (ngăn khách đổi STK ở mili-giây cuối).
3. **`Lazy Auto-Confirm` không cần Cron trả phí (`autoConfirmExpiredRefundsAndExchanges`, `:4374-4445`):** Tự động rà soát khi khách hoặc nhân sự mở danh sách đơn: đơn `REFUND_SENT` quá **72 giờ** tự chốt `REFUNDED`, đơn `EXCHANGE_SHIPPING` quá **5 ngày** tự chốt `EXCHANGED` — đồng thời chặn `SUPPORT` không tự động kích hoạt nhánh hoàn tiền tài chính (`canAutoConfirmRefunds = currentRole != "SUPPORT"`).

---

## 10. LUỒNG `L10` — VẬN HÀNH BACKOFFICE, HỒ SƠ CÁ NHÂN, SỔ CÁI `INVENTORYLOG` 11 LOẠI, KIỂM KÊ KHO CÁCH A & XUẤT CSV, THÔNG BÁO CHỐNG TRÙNG & BẢO MẬT `FIRESTORE.RULES`

### 10.1. Phân hệ vận hành Backoffice, Hồ sơ & Hộp thư (`L10` — Phần giao diện & quản trị)

1. **Bảng điều khiển Quản trị & 6 phân hệ (`AdminDashboardScreen.kt`):**
   - Nạp KPI thực tế mỗi lần quay về Dashboard (`LaunchedEffect(activeSubScreen)`): kiểm tra `ensureRichCatalogSeeded()`, đọc `orders`, `products`, `returnRequests` và tổng hợp phễu tài chính chuẩn xác qua `AdminReportAnalyticsEngine.computeBusinessReport()` gồm **Tổng đặt hàng (`GMV`) → Tiền đã thu (`Gross Collected`) → Tiền đã hoàn (`Refunds`, khử trùng lặp 1–1 theo `orderId`) → Doanh thu thuần (`Net Revenue = Tiền đã thu - Tiền đã hoàn`)**, **Tổng đơn / Hôm nay / Tỷ lệ hủy**, **Sản phẩm đang bán / Tồn kho / Sắp hết (`<= 10` ở danh sách SP; `<= 3` đôi/SKU trong kiểm kê)**, **Đơn chờ / Chờ hoàn tiền QR / Đổi trả mở**, **Top 3 sản phẩm bán chạy thực tế** (`AdminReportRepository.fetchRealTopSellingProducts()` khấu trừ hàng trả, loại bỏ hoàn toàn số mẫu `totalSoldCount`), và nút *"Xem giao diện cửa hàng (Chế độ chỉ xem)"*.
   - Điều phối 6 màn hình: (1) `AdminOrderManagementScreen`, (2) `AdminProductManagementScreen` (có nút `Đồng bộ 48 mẫu`), (3) `AdminVoucherManagementScreen`, (4) `AdminNotificationManagementScreen` (tab log tự động + phát chiến dịch theo `ALL` / `NEW_CUSTOMER` + nút **Xóa** chiến dịch đã gửi qua `deleteCampaign()`), (5) `AdminCustomerOpsScreen` (`3` tab cho `ADMIN`, ẩn tab `Người dùng` và khóa hoàn tiền với `SUPPORT`), (6) `AdminInventoryReportScreen` (Báo cáo dữ liệu thực theo 6 mốc thời gian, Kiểm kê kho thực tế Cách A theo 4 phạm vi chống xung đột đồng thời `TOCTOU` lưu biên bản bất biến `inventoryAudits` & Xuất/chia sẻ 3 biểu mẫu CSV chuẩn `UTF-8 BOM` qua `FileProvider`).
2. **Trung tâm Thông báo Khách hàng (`NotificationScreen.kt:40-473`, `CampaignEligibilityRules.kt`):** Lọc 2 chiều trạng thái (`Tất cả` / `Chưa đọc`) × `5` nhóm (`ORDER`, `PAYMENT`, `PROMOTION`, `SUPPORT`, `SYSTEM`), nút *"Đọc tất cả"*, và chạm vào thông báo đơn hàng sẽ đánh dấu đã đọc hàng loạt bằng `WriteBatch` (`markOrderNotificationsAsRead`) rồi mở `TrackOrderScreen`. Khi đồng bộ chiến dịch vào hộp thư, `CampaignEligibilityRules` tự động chặn các chiến dịch cũ phát trước thời điểm đăng ký tài khoản (`user.createdAt`), lọc đúng nhóm `NEW_CUSTOMER` và ẩn ngay thông báo thuộc chiến dịch đã bị Admin xóa.
3. **Hồ sơ & Hoàn thiện thông tin (`ProfileScreen.kt:44-552`, `SetupProfileScreen.kt`):** Hỗ trợ chọn 1 trong **7 avatar GitHub (`AssetConfig.PRESET_AVATARS`)**, điền ngày sinh (`DatePickerDialog`), SĐT, địa chỉ mặc định (tự cuộn đẩy lên trên bàn phím ảo qua `WindowInsets.ime` + `BringIntoViewRequester`); khi bấm *"Tiếp tục"* đồng thời hợp nhất `users/{uid}` (`isProfileCompleted = true`) và gọi `AddressRepository.saveAddress(..., isDefault = true)`.

### 10.2. Sổ cái kiểm toán tồn kho bất biến (`inventory_logs` — đầy đủ 11 loại `type` qua 26 `runTransaction`)

Toàn bộ **26 khối `db.runTransaction`** (`OrderRepository.kt`: **22**, `ProductRepository.kt`: **2**, `ChatRepository.kt`: **1**, `AdminReportRepository.kt`: **1**) giữ nhất quán tuyệt đối giữa `variants/{vid}` và `products/{pid}`, đồng thời ghi log kiểm toán chỉ thêm (`Append-only` — `firestore.rules` cấm sửa/xóa) với đầy đủ **11 loại `InventoryLog.type` thực tế**:

| STT | `InventoryLog.type` | Nơi phát sinh (Lớp & dòng code) | Biến thiên `quantity` | Tác động `variants` & `products` cha | Quyền `firestore.rules` |
|---:|---|---|---|---|---|
| 1 | **`SALE`** | `OrderRepository.createOrderWithTransaction()` (`:755`) | `-qty` *(Âm)* | Trừ `stock`, cộng `soldCount` ngay khi đặt `COD` lẫn `QR_CODE` | `CUSTOMER` (`createdBy == uid`) / `SUPPORT` / `ADMIN` |
| 2 | **`RETURN`** | `OrderRepository.cancelOrExpireQrOrder()` (`:1182`) | `+qty` *(Dương)* | Hoàn `stock`, giảm `soldCount` khi VietQR hết hạn 5p hoặc hủy | `CUSTOMER` (`createdBy == uid`) / `SUPPORT` / `ADMIN` |
| 3 | **`ORDER_CANCEL_RETURN`** | `OrderRepository.cancelOrderWithTransaction()` (`:1437`) | `+qty` *(Dương)* | Hoàn `stock`, giảm `soldCount` khi Khách/Admin hủy đơn hợp lệ | `CUSTOMER` (`createdBy == uid`) / `SUPPORT` / `ADMIN` |
| 4 | **`EXCHANGE_RESERVE`** | `OrderRepository.reviewReturnRequestWithTransaction()` (`:2534`) | `-qty` *(Âm)* | Giữ chỗ biến thể mới ngay khi duyệt `EXCHANGE` (không tăng `soldCount`) | Chỉ `SUPPORT` / `ADMIN` |
| 5 | **`EXCHANGE_RESERVE_RELEASE`** | `cancelExpiredExchangeWithTransaction()` (`:2849`) & `inspectReturnedItemWithTransaction()` (`:3072`) | `+qty` *(Dương)* | Hoàn trả giữ chỗ khi quá 7 ngày không gửi hàng hoặc hàng cũ rớt QC (`FAILED`) | Chỉ `SUPPORT` / `ADMIN` |
| 6 | **`RETURN_RESTOCK`** | `OrderRepository.inspectReturnedItemWithTransaction()` (`:3154`) | `+qty` *(Dương)* | Hàng hoàn đạt QC nguyên vẹn (`PASSED_RESTOCK`): nhập lại kho bán & giảm `soldCount` | Chỉ `SUPPORT` / `ADMIN` |
| 7 | **`RETURN_DEFECTIVE`** | `OrderRepository.inspectReturnedItemWithTransaction()` (`:3182`) | `0` *(`prev == new`)* | Hàng hoàn lỗi NSX (`PASSED_DEFECTIVE`): giảm `soldCount`, **tuyệt đối không cộng lại `stock`** | Chỉ `SUPPORT` / `ADMIN` |
| 8 | **`EXCHANGE_OUT`** | `OrderRepository.shipExchangeReplacementWithTransaction()` (`:3427, 3476`) | `0` *(đã giữ)* / `-qty` | Xuất giao đôi đổi mới: nếu `exchangeReserved == true` thì ghi `qty = 0` chống trừ kho 2 lần, cộng `soldCount` | Chỉ `SUPPORT` / `ADMIN` |
| 9 | **`STOCK_IN`** | `ProductRepository.adjustVariantStockWithTransaction()` (`:198`) & `addVariantToProduct()` (`:282`) | `+deltaStock` *(Dương)* | Admin nhập hàng bổ sung hoặc tạo biến thể mới có tồn dương (tự mở `ACTIVE`) | Chỉ `ADMIN` / `SUPPORT` (UI khóa `ADMIN`) |
| 10 | **`MANUAL_ADJUSTMENT`** | `ProductRepository.adjustVariantStockWithTransaction()` (`:198`) | `actualDelta` *(Âm)* | Admin giảm tồn lẻ thủ công khi hao hụt / xuất hủy trưng bày | Chỉ `ADMIN` / `SUPPORT` |
| 11 | **`AUDIT_ADJUSTMENT`** | `AdminReportRepository.commitStocktakeAudit()` (`:468`) | `liveDelta` *(+/-)* | Chốt phiếu kiểm kê kho thực tế Cách A (4 phạm vi, `<= 3` đôi/SKU, chia lô `<= 400` writes theo SP cha, chống TOCTOU, lưu biên bản bất biến `inventoryAudits`) | Chỉ `ADMIN` |

### 10.3. Thông báo chống trùng ID (`Lazy Fan-out`) & Push Relay Server 7 kênh 4 vai trò

```mermaid
sequenceDiagram
    actor Sender as "Tác nhân phát sự kiện (Customer / Support / Admin)"
    participant NR as "NotificationRepository"
    participant FS as "Cloud Firestore (notifications & campaigns)"
    participant PDC as "PushDispatchClient (Android)"
    participant Relay as "Push Relay Server (pushHandler.js - Firebase Admin)"
    participant Service as "SoleSenseMessagingService"
    participant Bus as "MainActivity -> PushNavigationBus"

    alt "Chiến dịch quảng bá (Admin phát hành / xóa)"
        Sender->>NR: "createAndSendCampaign(title, content, type, targetType)"
        NR->>FS: "Ghi đúng 1 doc notification_campaigns/{campId} (status='SENT')"
        alt "targetType == ALL"
            NR->>PDC: "pushToTopic(topic='all_customers', notificationId='camp_{campId}')"
        else "targetType == NEW_CUSTOMER"
            NR->>PDC: "pushToUser chọn lọc cho tài khoản chưa có đơn hợp lệ"
        end
        Note over NR,FS: "Lazy Fan-out + CampaignEligibilityRules: getUserNotifications(uid) chặn chiến dịch cũ trước user.createdAt, lọc NEW_CUSTOMER & ẩn chiến dịch đã xóa"
        opt "Admin xóa chiến dịch đã gửi"
            Sender->>NR: "deleteCampaign(campId) -> xóa notification_campaigns/{campId} & notifications liên quan"
        end
    else "Sự kiện nghiệp vụ Đơn hàng / VietQR / Đổi trả / CSKH"
        Sender->>NR: "notifyOrderStatusChanged / notifyReturnStepUpdated / notifyOrderRefundSent..."
        NR->>FS: "set() với Deterministic Doc ID (VD: 'notif_{uid}_{orderId}_STATUS_CONFIRMED')"
        NR->>PDC: "pushToUser(targetUserId) hoặc pushToTopic('role_admin' / 'role_support')"
    end

    PDC->>PDC: "Đính kèm Firebase ID Token (Bearer) + channelId & deepLinkRoute theo targetRole"
    PDC->>Relay: "POST /api/push (Authorization: Bearer {idToken}, JSON)"
    Relay->>Relay: "verifyIdToken() -> đọc users/{callerUid} chặn BLOCKED -> authorizeDispatch()"
    Relay->>Service: "FCM HTTP v1 Data-Only (android.priority='high') đánh thức cả khi app bị Force Killed"
    Relay->>FS: "arrayRemove(staleTokens) nếu token không còn hợp lệ"

    Service->>Service: "Lọc 1 (Role Guard): Bỏ qua nếu activeRole != targetRole (chống rò rỉ chéo vai trò)"
    Service->>Service: "Lọc 2 (Chat Guard): Bỏ qua nếu PushForegroundTracker.activeChatId == chatId"
    Service->>Service: "showSystemNotification() trên đúng 1 trong 7 NotificationChannel"
    Sender->>Bus: "Chạm Notification -> Intent Extras -> PushNavigationBus.emit() mở thẳng màn đích"
```

- **Phân tách Topic & 7 kênh thông báo Android:** `Guest` (không đăng ký token/topic); `CUSTOMER` (topic `all_customers`, 3 kênh `channel_orders`, `channel_chat`, `channel_promotions`); `SUPPORT` (topic `role_support`, 2 kênh `channel_support_queue`, `channel_support_chat`); `ADMIN` (topic `role_admin`, 2 kênh `channel_admin_orders`, `channel_admin_alerts`).
- **Bảo mật máy chủ `d:\SoleSense\firestore.rules` (680 dòng):** Áp dụng RBAC kết hợp kiểm soát trường (`affectedKeys().hasOnly(...)`) trên toàn bộ 24 nút Firestore: khóa cứng tài khoản `BLOCKED` ở mọi helper (`:21-38`); tách `SUPPORT` khỏi tab `users` và cấm chạm 7 trường tài chính hoàn tiền trên `orders` (`:40-91`) cùng 5 trường chứng từ trên `returnRequests` (`:513-528`); khóa `products`/`variants`/`vouchers` chỉ cho cập nhật tồn/lượt dùng không âm; liệt kê tường minh **9 nhánh Whitelist trạng thái** trong `isCustomerValidOrderUpdate()` (`:93-262`); và cấp quyền `allow delete: if isAdmin();` trên `notifications` (`:605`).

---

## BẢNG TỔNG HỢP ĐỐI CHIẾU TOÀN DIỆN 10 LUỒNG NGHIỆP VỤ (`L01–L10`)

| Mã | Tên luồng nghiệp vụ | Sơ đồ Mermaid trong tài liệu này | Ảnh PNG sẵn có (`report_assets/diagrams/`) | Tệp mã nguồn trọng tâm (`app/src/main/java/com/example/solesense/...`) | Bảng / Collection CSDL liên quan |
|---|---|---|---|---|---|
| **`L01`** | Khởi động, Onboarding, Giám sát mạng & Seeder `v11` | `1 flowchart TD` | `fig_2_1`, `fig_3_7` | `SoleSenseApplication.kt`, `MainScreen.kt`, `SplashScreen.kt`, `WelcomeScreen.kt`, `OnboardingScreen.kt`, `NetworkConnectivityObserver.kt`, `DatabaseSeeder.kt`, `AssetConfig.kt` | `config/catalog` (3 trường), `products` (48), `brands` (7), `categories` (4), `SharedPreferences` |
| **`L02`** | Xác thực đa phương thức, RBAC 4 vai trò & Thu hồi `BLOCKED` | `1 sequenceDiagram` + `1 flowchart TD` | `fig_3_1`, `fig_3_8` | `AuthOptionsRoute.kt`, `EmailLoginScreen.kt`, `AuthViewModel.kt`, `AuthRepositoryImpl.kt`, `UserSessionManager.kt`, `FcmTokenManager.kt`, `MainScreen.kt` | `users/{uid}`, `SharedPreferences`, 3 FCM Topics |
| **`L03`** | Trang chủ, Khám phá đa tiêu chí, Tìm kiếm không dấu & SQLite | `1 flowchart TD` | `fig_3_6` | `HomeViewModel.kt`, `HomeScreen.kt`, `ExploreScreen.kt`, `ProductMapper.kt`, `SearchHistoryDatabase.kt` | `products`, `brands`, SQLite `search_history` (8 seed, max 15) |
| **`L04`** | Chi tiết sản phẩm, Biến thể Màu→Size, Size Guide, Yêu thích & Địa chỉ | `1 sequenceDiagram` | `fig_3_6` | `ProductDetailViewModel.kt`, `ProductDetailScreen.kt`, `SizeGuideBottomSheet.kt`, `FavoriteRepository.kt`, `AddressRepository.kt` | `products`, `variants` (270), `reviews`, `users/favorites`, `users/addresses` |
| **`L05`** | Trợ lý AI ngữ nghĩa (`Gemini` + `CatalogQueryAnalyzer`) & Ghim SP | `1 sequenceDiagram` | `fig_3_2`, `fig_3_9` | `SoleSenseApplication.kt`, `ChatViewModel.kt`, `ChatRepository.kt`, `ai/CatalogQueryAnalyzer.kt`, `ChatScreen.kt` | `products` (48), `variants` (270), `vouchers` (11), `chats`, `messages` |
| **`L06`** | Chuyển giao Hỗ trợ người thật (`Human Handoff` 1–1 & Live Chat) | `1 sequenceDiagram` | `fig_3_3`, `fig_3_10` | `ChatViewModel.kt`, `ChatRepository.kt`, `ChatScreen.kt`, `SupportDashboardScreen.kt` | `chats`, `messages`, `supportRequests`, `orders`, `products` |
| **`L07`** | Giỏ hàng đồng bộ tồn kho & Thẩm định Voucher 9 bước | `1 flowchart TD` | `fig_3_4` | `CartRepository.kt`, `CartScreen.kt`, `VoucherRepository.kt` (`VoucherScopeRules`), `Voucher.kt`, `AdminVoucherManagementScreen.kt` | `carts`, `carts/items`, `variants`, `vouchers`, `users/voucherUsages`, `orders` |
| **`L08`** | Đặt hàng nguyên tử (`Transaction`) & `COD` vs `VietQR` giữ 5p | `1 sequenceDiagram` + `1 stateDiagram-v2` | `fig_3_4`, `fig_3_11` | `CheckoutViewModel.kt`, `CheckoutScreen.kt`, `QrPaymentDialog.kt`, `OrderRepository.kt` (`OrderFlowRules`), `AdminOrderManagementScreen.kt` | `products`, `variants`, `vouchers`, `voucherUsages`, `orders`, `orders/items`, `payments`, `inventory_logs` |
| **`L09`** | Hậu mãi khép kín: Đánh giá Cloudinary, Đổi vs Trả, QC & Hoàn tiền 2 chiều | `2 flowchart TD` (`EXCHANGE` vs `RETURN & QR`) | `fig_3_5` | `ReviewRepository.kt`, `CloudinaryHelper.kt`, `OrderRepository.kt`, `VietnamBankSelector.kt`, `MyOrdersScreen.kt`, `AdminCustomerOpsScreen.kt` | `reviews`, `returnRequests`, `orders`, `orders/items`, `payments`, `inventory_logs`, `supportRequests` |
| **`L10`** | Backoffice 6 phân hệ, Hồ sơ, Sổ cái `InventoryLog` 11 loại & Kiểm kê CSV, Push & Rules | `1 sequenceDiagram` *(+ `L10-nhẹ` tích hợp)* | `fig_3_12`, `fig_3_13` | `AdminDashboardScreen.kt`, `AdminInventoryReportScreen.kt`, `AdminStocktakeTab.kt`, `AdminReportRepository.kt`, `AdminReportAnalyticsEngine.kt`, `CsvExportHelper.kt`, `AdminNotificationManagementScreen.kt`, `ProfileScreen.kt`, `SetupProfileScreen.kt`, `NotificationScreen.kt`, `CampaignEligibilityRules.kt`, `ProductRepository.kt`, `NotificationRepository.kt`, `push/*`, `pushHandler.js`, `firestore.rules` | Toàn bộ **17 root + 7 subcollections** Firestore (gồm `inventoryAudits`, `680` dòng rules) & Vercel Push Relay |
