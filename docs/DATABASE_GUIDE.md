# TÀI LIỆU GIẢI THÍCH CHI TIẾT CƠ SỞ DỮ LIỆU SOLESENSE (`DATABASE_GUIDE.md`)

- **Hệ thống:** Ứng dụng Thương mại Điện tử Giày Thể thao & Tư vấn AI — **SoleSense**
- **Phiên bản Schema chuẩn (SSOT):** `SSOT v1.1` — Đồng nhất 100% với `Database.docx` (Chương 1–4) và `d:\SoleSense\firestore.rules` (680 dòng sau bản vá bảo mật A1, quyền xóa thông báo chiến dịch và khóa bất biến biên bản kiểm kê `inventoryAudits`)
- **Dự án Firebase:** `sneakerai-b4f26` (Cloud Firestore NoSQL + Firebase Auth + Firebase AI Logic + FCM)
- **CSDL Cục bộ Android:** SQLite `solesense_search_history.db` (v1) + `SharedPreferences("solesense_prefs")`
- **Lưu trữ Đa phương tiện:** Cloudinary (`cloud_name = hbxjrmsz`, `upload_preset = solesense_unsigned`)

---

## PHẦN 1. TỔNG QUAN KIẾN TRÚC DỮ LIỆU LAI (HYBRID DATA ARCHITECTURE)

### 1.1. Mô hình lưu trữ 3 tầng trên SoleSense

Thay vì đẩy toàn bộ dữ liệu lên máy chủ đám mây hoặc lưu toàn bộ xuống bộ nhớ cục bộ, **SoleSense** áp dụng **Kiến trúc Dữ liệu Lai (Hybrid Data Architecture)** kết hợp 3 tầng lưu trữ theo đúng đặc tính truy cập và chi phí vận hành:

| Tầng lưu trữ | Công nghệ / Định danh | Phạm vi dữ liệu | Đặc tính kỹ thuật & Vai trò |
|---|---|---|---|
| **Tầng 1 — Đám mây thời gian thực (Remote Cloud)** | **Cloud Firestore NoSQL** (`sneakerai-b4f26`) | **17 Root Collections + 7 Subcollections = 24 nút dữ liệu** | Đồng bộ thời gian thực (`addSnapshotListener`), hỗ trợ Offline Persistence tự động của SDK, giao dịch nguyên tử `runTransaction`, và bảo mật cấp tài liệu bằng `firestore.rules` (RBAC 4 vai trò). |
| **Tầng 2 — CSDL Quan hệ cục bộ (Local SQLite)** | **SQLite** (`solesense_search_history.db`, `version = 1`) | **1 bảng `search_history`** (`keyword`, `searched_at`) | Truy vấn lịch sử tìm kiếm với độ trễ **0ms**, hoạt động hoàn toàn ngoại tuyến, **không tiêu tốn Read/Write Quota của Firestore**, tự động cắt tỉa giữ tối đa 15 từ khóa mới nhất. |
| **Tầng 3 — Cấu hình nhẹ cục bộ (Key-Value & RAM)** | **`SharedPreferences`** (`solesense_prefs`) & **Pure UI Model** (`ProductModel`) | Khóa `has_seen_onboarding` (`Boolean`); `ProductModel` + `ProductBadge` | Lưu cờ trải nghiệm Onboarding trên máy khách và chuẩn hóa tìm kiếm tiếng Việt không dấu (`ProductMapper.removeVietnameseAccents()`) ngay trên RAM khi hiển thị danh sách sản phẩm. |

### 1.2. Lý do chọn Kiến trúc Lai (Cloud Firestore vs SQLite cục bộ)

1. **Tại sao dữ liệu nghiệp vụ chính đặt trên Cloud Firestore?**
   - **Đồng bộ thời gian thực (Real-time Sync):** Phục vụ các luồng sống còn như đếm ngược thanh toán VietQR 5 phút (`observePaymentStatus`), cập nhật trạng thái đơn hàng/đổi trả tức thì, phòng chat AI & CSKH 1–1 (`getChatFlow`, `getMessagesFlow`, `isStaffTyping`/`isUserTyping`), và **thu hồi phiên đăng nhập tức thì khi Admin khóa tài khoản** (`UserSessionManager.attachRealtimeUserListener` phát hiện `users/{uid}.status == "BLOCKED"`).
   - **Giao dịch nguyên tử chống Race Condition (`runTransaction`):** Toàn bộ dự án sử dụng **26 khối `db.runTransaction`** (`22` trong `OrderRepository.kt`, `2` trong `ProductRepository.kt`, `1` trong `ChatRepository.kt` và `1` trong `AdminReportRepository.kt` tại `commitStocktakeAudit`) tuân thủ nguyên tắc **READ-before-WRITE** để bảo vệ tồn kho (`variants.stock`), hạn mức voucher (`usedCount + reservedCount <= usageLimit`), và tiếp nhận phiếu CSKH 1–1.
   - **Offline Cache & Bảo mật tập trung:** SDK Firestore tự lưu cache phục vụ xem lại catalog/đơn hàng khi mạng chập chờn, kết hợp chặt chẽ với Firebase Authentication và `firestore.rules` (680 dòng) kiểm soát quyền theo từng vai trò (`Guest`, `CUSTOMER`, `SUPPORT`, `ADMIN`).
2. **Tại sao Lịch sử tìm kiếm tách riêng sang SQLite (`solesense_search_history.db`)?**
   - **Độ trễ 0ms & Trải nghiệm gõ phím mượt mà:** Mỗi lần người dùng chạm vào thanh tìm kiếm hoặc nhập từ khóa, ứng dụng đọc/cập nhật ngay `StateFlow<List<String>>` từ SQLite qua `SearchHistoryDatabase` (`@Synchronized`) mà không phải chờ RTT mạng.
   - **Tiết kiệm 100% Quota Firestore:** Nếu lưu mỗi lần tìm kiếm của hàng nghìn người dùng thành document trên Firestore, chi phí Read/Write sẽ tăng đột biến mà dữ liệu này chỉ mang tính tiện ích cá nhân trên từng thiết bị.
   - **Khởi tạo sẵn từ khóa gợi ý & Cắt tỉa tự động:** `onCreate()` nạp sẵn 8 từ khóa giày phổ biến (`Nike Air Force 1`, `Nike Pegasus 41`, `Adidas Ultraboost 5`, `Asics Novablast 4`, `New Balance 550`, `Converse Chuck 70`, `Puma Velocity Nitro 3`, `Reebok Club C 85`), mỗi lần `addSearchKeyword()` dùng `CONFLICT_REPLACE` và chạy câu lệnh `DELETE ... NOT IN (... LIMIT 15)` để bảng không bao giờ phình to.

### 1.3. Lý do thiết kế Subcollection vs Root Collection

Trong thiết kế NoSQL của Cloud Firestore, quyết định đặt một thực thể làm **Subcollection** (lồng dưới document cha) hay **Root Collection** (cấp gốc) dựa trên 3 tiêu chí: **(1) Vòng đời sở hữu dữ liệu**, **(2) Phạm vi truy vấn xuyên người dùng của Admin/Support**, và **(3) Giới hạn 1 MB/document của Firestore**.

#### A. Khi nào chọn Subcollection (7 Subcollections)

| Subcollection | Đường dẫn đầy đủ | Lý do thiết kế lồng cấp |
|---|---|---|
| `addresses` | `users/{userId}/addresses/{addressId}` | Gắn chặt vòng đời với từng `userId`; chỉ chủ tài khoản (`request.auth.uid == userId`) hoặc `ADMIN` mới truy cập; tránh phình to document `users/{uid}`. |
| `favorites` | `users/{userId}/favorites/{productId}` | Dùng `productId` làm Doc ID giúp kiểm tra yêu thích O(1) theo đường dẫn trực tiếp (`favRef.get()`), đồng thời không làm vượt giới hạn 1 MB của document `users`. |
| `voucherUsages` | `users/{userId}/voucherUsages/{usageId}` | Theo dõi giới hạn cá nhân `perUserLimit` của từng khách (`usage_{orderId}_{voucherId}`); tách khỏi `vouchers` để không chạm giới hạn mảng trong 1 document voucher có hàng chục nghìn lượt dùng. |
| `variants` | `products/{productId}/variants/{variantId}` | Mỗi mẫu giày có nhiều biến thể Màu × Size với `stock`, `soldCount`, `price` thay đổi liên tục qua `runTransaction`; tách subcollection tránh xung đột ghi đồng thời (write contention) lên document `products/{productId}` cha khi nhiều khách cùng đặt các size khác nhau. |
| `items` *(carts)* | `carts/{userId}/items/{itemId}` | Sử dụng `variantId` làm `itemId` cho phép thêm/cộng dồn số lượng hoặc xóa từng biến thể độc lập mà không phải đọc/ghi đè cả mảng giỏ hàng. |
| `items` *(orders)* | `orders/{orderId}/items/{itemId}` | Lưu danh sách mặt hàng đã snapshot của từng đơn hàng; giữ nhẹ document `orders/{orderId}` khi danh sách `MyOrdersScreen` tải nhiều đơn hàng cùng lúc. |
| `messages` | `chats/{chatId}/messages/{messageId}` | Lịch sử hội thoại có thể dài hàng trăm/nghìn tin nhắn kèm metadata gợi ý AI (`recommendationExplanations`); tách subcollection giúp không bao giờ chạm ngưỡng 1 MB của `chats/{chatId}` và dễ dàng lấy Sliding Window 12 tin mới nhất. |

#### B. Khi nào chọn Root Collection (17 Root Collections)

| Nhóm Root Collection | Danh sách thực thể | Lý do đặt ở cấp Root |
|---|---|---|
| **Vận hành đơn, thanh toán & kho** | `orders`, `payments`, `inventory_logs`, `inventoryAudits`, `returnRequests` | Màn hình **Admin Dashboard**, **Quản lý đơn hàng**, **Quản lý Đổi/Trả & Hoàn tiền** cần truy vấn **xuyên toàn bộ người dùng** (ví dụ `getAllOrdersForAdmin()`, lọc đơn chờ duyệt hoàn tiền `READY_FOR_REFUND`, truy vết lịch sử biến động kho `inventory_logs`) bằng truy vấn phẳng cấp collection mà **không phải khai báo Collection Group Index phức tạp**. |
| **Danh mục công khai & Cấu hình** | `config`, `brands`, `categories`, `products`, `vouchers` | Cho phép `Guest` và mọi vai trò đọc trực tiếp tại gốc (`allow read: if true`), chia sẻ dùng chung toàn hệ thống và tham chiếu khóa ngoại logic qua `brandId`, `categoryId`, `productId`, `voucherId`. |
| **Tương tác & Thông báo** | `reviews`, `notifications`, `notification_campaigns` | `reviews` cần query nhanh theo `productId` (trang chi tiết SP) lẫn theo `userId` (kiểm tra đã đánh giá) và duyệt kiểm duyệt bởi Support/Admin. `notifications` đặt ở Root (thay vì `users/{uid}/notifications`) giúp ghi nhận cả thông báo gửi tới `"ADMIN"` (`userId = "ADMIN"`), quản lý ID tất định chống trùng tập trung (`camp_{uid}_{campId}`, `notif_{uid}_{orderId}_STATUS_{STATUS}`), và dễ thống kê trên toàn hệ thống. |
| **CSKH & Hồ sơ** | `users`, `carts`, `chats`, `supportRequests` | `supportRequests` bắt buộc là Root Collection để `SupportDashboardScreen` lắng nghe hàng chờ `WAITING` / `ASSIGNED` / `RESOLVED` xuyên mọi khách hàng (`getWaitingSupportRequestsFlow`) và thực hiện `staffAssignTicketTransaction` 1–1. `chats` đặt ở Root với Doc ID tất định `chat_{userId}` giúp nhân viên CSKH mở thẳng phòng chat từ `supportRequests.chatId`. |

### 1.4. Chiến lược Snapshot và Phi chuẩn hóa (Denormalization Strategy)

Firestore không hỗ trợ phép `JOIN` phía máy chủ như SQL. Để đảm bảo **tính bất biến lịch sử** và **tối ưu tốc độ đọc (tránh N+1 queries)**, SoleSense chủ động phi chuẩn hóa tại 5 điểm kiến trúc:

1. **Snapshot bất biến trên Hóa đơn (`orders` & `orders/{orderId}/items`):**
   - `Order` sao chép cứng `receiverName`, `receiverPhone`, `shippingAddress` (chuỗi ghép 1 dòng), cùng các trường hoàn tiền (`refundedToBankSnapshot`, `refundAmount`, `refundProofUrl`, `refundTransactionRef`).
   - `OrderItem` sao chép cứng `skuSnapshot`, `productName`, `imageSnapshot`, `size`, `color`, `unitPrice`, `subtotal`.
   - **Ý nghĩa:** Nếu ngày mai Admin sửa giá, đổi tên hoặc ẩn mẫu *Nike Pegasus 41*, toàn bộ hóa đơn cũ của khách hàng và báo cáo doanh thu vẫn giữ nguyên giá trị lịch sử chính xác tại thời điểm mua.
2. **Bộ đếm tổng hợp trên Sản phẩm (`products/{productId}`):**
   - Lưu trực tiếp `totalStockQuantity`, `totalSoldCount`, `rating`, `reviewCount` trên document `products/{productId}` và cập nhật đồng bộ trong `runTransaction` (khi đặt hàng/hủy đơn/nhập kho/kiểm định QC) hoặc `ReviewRepository.recalculateProductRating()`.
   - **Ý nghĩa:** Màn hình `HomeScreen` và `ExploreScreen` chỉ cần **1 truy vấn** `db.collection("products").get()` để hiển thị đủ tồn kho, số đã bán, sao trung bình và nhãn `LOW_STOCK`/`BESTSELLER` mà không cần đọc hàng trăm subcollection `variants` hay `reviews`.
3. **Đồng bộ trạng thái hoàn tiền 3 chiều (`orders` ↔ `returnRequests` ↔ `payments`):**
   - Các trường `activeReturnId`, `returnStatus`, `refundAmount`, `refundBankName`, `refundAccountNumber`, `refundAccountHolder`, `bankInfoLocked`, `refundedToBankSnapshot`, `refundProofUrl`, `refundTransactionRef`, `refundSentAt`, `refundAutoConfirmAt` được đồng bộ trong cùng Transaction trên cả `returnRequests`, `orders`, và `payments`.
   - **Ý nghĩa:** Danh sách `MyOrdersScreen` và `AdminCustomerOpsScreen` hiển thị ngay tiến độ Đổi/Trả và Hoàn tiền chỉ bằng việc đọc `orders` hoặc `returnRequests`, không phát sinh N+1 query.
4. **Ngữ cảnh hội thoại & Ghim sản phẩm (`chats` & `messages`):**
   - `chats/{chatId}` lưu `contextSummary` (tóm tắt ngữ cảnh AI) và `lastMessage`; mỗi `Message` có 6 trường ghim sản phẩm (`productId`, `productName`, `productPrice`, `productImage`, `productColor`, `productSize`).
   - **Ý nghĩa:** Khi chuyển từ AI sang Nhân viên hỗ trợ (`Human Handoff`), CSKH nhìn thấy ngay đôi giày khách đang hỏi (màu, size, giá) ngay trong khung chat mà không phải tra cứu chéo bảng.
5. **Snapshot người dùng trong `reviews` & `supportRequests`:**
   - `Review` snapshot `userName`, `userAvatarUrl`, `variantInfo`; `SupportRequest` snapshot `customerName`, `customerEmail`. Điều này cho phép `Guest` đọc đánh giá sản phẩm và `SUPPORT` xử lý hàng chờ CSKH mà **không cần quyền đọc collection `users`** (bảo vệ PII theo `firestore.rules`).
---

## PHẦN 2. SƠ ĐỒ QUAN HỆ TỔNG THỂ (MERMAID `erDiagram` & KHÓA LIÊN KẾT LOGIC)

### 2.1. Sơ đồ Thực thể — Liên kết Tổng thể (25 Thực thể: 17 Root + 7 Subcollections + 1 SQLite)

> **Lưu ý đọc sơ đồ:** Cloud Firestore là CSDL NoSQL hướng tài liệu, do đó các đường liên kết trong `erDiagram` dưới đây biểu diễn **quan hệ phân cấp cha–con (Subcollection)** và **khóa ngoại logic (Logical Foreign Keys)** thông qua 12 nhóm khóa: `userId`, `productId`, `variantId`, `orderId`, `voucherId`, `paymentId`, `chatId`, `campaignId`, `requestId`, `returnId`, `brandId`, `categoryId`.

```mermaid
erDiagram
    CONFIG_CATALOG {
        number version
        timestamp updatedAt
    }

    USERS {
        string userId PK
        string fullName
        string email
        string role
        string status
        boolean isVerified
        boolean isProfileCompleted
        string fcmToken
        array fcmTokens
        timestamp createdAt
    }

    USER_ADDRESSES {
        string addressId PK
        string receiverName
        string phone
        string province
        string district
        string ward
        string detail
        boolean isDefault
    }

    USER_FAVORITES {
        string productId PK
        timestamp createdAt
    }

    USER_VOUCHER_USAGES {
        string usageId PK
        string voucherId FK
        string code
        string orderId FK
        number discountAmount
        timestamp usedAt
    }

    BRANDS {
        string brandId PK
        string name
        string logoUrl
        string status
    }

    CATEGORIES {
        string categoryId PK
        string name
        string imageUrl
        string status
    }

    PRODUCTS {
        string productId PK
        string name
        string brandId FK
        string categoryId FK
        number basePrice
        number salePrice
        number rating
        number reviewCount
        number totalSoldCount
        number totalStockQuantity
        string status
    }

    PRODUCT_VARIANTS {
        string variantId PK
        string sku
        string color
        string size
        number price
        number stock
        number soldCount
        string status
    }

    INVENTORY_LOGS {
        string logId PK
        string productId FK
        string variantId FK
        string type
        number quantity
        number previousStock
        number newStock
        string createdBy FK
        timestamp createdAt
    }

    CARTS {
        string userId PK
        timestamp updatedAt
    }

    CART_ITEMS {
        string itemId PK
        string productId FK
        string variantId FK
        string productName
        string size
        string color
        number unitPrice
        number quantity
        number maxStock
    }

    VOUCHERS {
        string voucherId PK
        string code
        string discountType
        number discountValue
        number maxDiscountAmount
        number minOrderValue
        string scope
        string targetAudience
        number usageLimit
        number usedCount
        number reservedCount
        number perUserLimit
        boolean isEnabled
    }

    ORDERS {
        string orderId PK
        string orderCode
        string userId FK
        string voucherId FK
        number subtotal
        number shippingFee
        number discount
        number totalAmount
        string paymentMethod
        string paymentStatus
        string orderStatus
        string activeReturnId FK
        string returnStatus
        timestamp createdAt
    }

    ORDER_ITEMS {
        string itemId PK
        string productId FK
        string variantId FK
        string skuSnapshot
        string productName
        string size
        string color
        number unitPrice
        number quantity
        number subtotal
    }

    PAYMENTS {
        string paymentId PK
        string orderId FK
        string userId FK
        string provider
        number amount
        string status
        string qrCodeUrl
        timestamp expiresAt
        timestamp paidAt
    }

    REVIEWS {
        string reviewId PK
        string productId FK
        string userId FK
        string orderId FK
        string orderItemId
        number rating
        string comment
        array imageUrls
        string status
    }

    RETURN_REQUESTS {
        string returnId PK
        string orderId FK
        string userId FK
        string productId FK
        string currentVariantId FK
        string requestedVariantId FK
        string type
        string qcOutcome
        number refundAmount
        string status
    }

    NOTIFICATIONS {
        string notificationId PK
        string userId FK
        string title
        string type
        string category
        string referenceId
        string referenceType
        boolean isRead
        timestamp createdAt
    }

    NOTIFICATION_CAMPAIGNS {
        string campaignId PK
        string title
        string type
        string targetType
        string status
        string createdBy FK
        timestamp sentAt
    }

    CHATS {
        string chatId PK
        string userId FK
        string mode
        string status
        string assignedStaffId FK
        string currentRequestId FK
        number schemaVersion
    }

    CHAT_MESSAGES {
        string messageId PK
        string senderType
        string senderId FK
        string content
        string productId FK
        array recommendedProductIds
        string sendStatus
        string eventCode
    }

    SUPPORT_REQUESTS {
        string requestId PK
        string chatId FK
        string userId FK
        string status
        string assignedStaffId FK
        string priority
        number handoffCount
    }

    SQLITE_SEARCH_HISTORY {
        string keyword PK
        number searched_at
    }

    USERS ||--o{ USER_ADDRESSES : "subcollection addresses"
    USERS ||--o{ USER_FAVORITES : "subcollection favorites"
    USERS ||--o{ USER_VOUCHER_USAGES : "subcollection voucherUsages"
    USERS ||--o| CARTS : "userId"
    USERS ||--o| CHATS : "chat_{userId}"
    USERS ||--o{ ORDERS : "userId"
    USERS ||--o{ PAYMENTS : "userId"
    USERS ||--o{ REVIEWS : "userId"
    USERS ||--o{ RETURN_REQUESTS : "userId"
    USERS ||--o{ NOTIFICATIONS : "userId or ADMIN"
    USERS ||--o{ SUPPORT_REQUESTS : "userId / assignedStaffId"
    USERS ||--o{ NOTIFICATION_CAMPAIGNS : "createdBy"
    USERS ||--o{ INVENTORY_LOGS : "createdBy"

    BRANDS ||--o{ PRODUCTS : "brandId"
    CATEGORIES ||--o{ PRODUCTS : "categoryId"
    PRODUCTS ||--o{ PRODUCT_VARIANTS : "subcollection variants"
    PRODUCTS ||--o{ USER_FAVORITES : "productId"
    PRODUCTS ||--o{ INVENTORY_LOGS : "productId"
    PRODUCTS ||--o{ REVIEWS : "productId"
    PRODUCTS ||--o{ CART_ITEMS : "productId"
    PRODUCTS ||--o{ ORDER_ITEMS : "productId"
    PRODUCTS ||--o{ RETURN_REQUESTS : "productId"
    PRODUCTS ||--o{ CHAT_MESSAGES : "productId pinned"

    PRODUCT_VARIANTS ||--o{ INVENTORY_LOGS : "variantId"
    PRODUCT_VARIANTS ||--o{ CART_ITEMS : "variantId"
    PRODUCT_VARIANTS ||--o{ ORDER_ITEMS : "variantId"
    PRODUCT_VARIANTS ||--o{ RETURN_REQUESTS : "currentVariantId / requestedVariantId"

    CARTS ||--o{ CART_ITEMS : "subcollection items"
    ORDERS ||--o{ ORDER_ITEMS : "subcollection items"
    ORDERS ||--o| PAYMENTS : "orderId (paymentId)"
    ORDERS ||--o{ REVIEWS : "orderId"
    ORDERS ||--o{ RETURN_REQUESTS : "orderId / activeReturnId"
    ORDERS ||--o{ USER_VOUCHER_USAGES : "orderId"

    VOUCHERS ||--o{ ORDERS : "voucherId"
    VOUCHERS ||--o{ USER_VOUCHER_USAGES : "voucherId"

    CHATS ||--o{ CHAT_MESSAGES : "subcollection messages"
    CHATS ||--o| SUPPORT_REQUESTS : "chatId / currentRequestId"

    NOTIFICATION_CAMPAIGNS ||--o{ NOTIFICATIONS : "campaignId -> camp_{uid}_{campId}"
```

> **Ghi chú độc lập cục bộ:** `CONFIG_CATALOG` (`config/catalog`) lưu metadata phiên bản catalog seed toàn cục (`version = 11`) và `SQLITE_SEARCH_HISTORY` (`solesense_search_history.db -> search_history`) lưu cục bộ trên từng thiết bị Android nên không có khóa ngoại gắn trực tiếp với `USERS` trên Firestore.

### 2.2. Bảng tra cứu nhanh 24 Thực thể & 12 Nhóm khóa liên kết

| STT | Mục `Database.docx` | Thực thể | Loại lưu trữ | Đường dẫn chuẩn | Số trường |
|---:|---|---|---|---|---:|
| 1 | `2.1` | `config` | Firestore Root | `config/{docId}` (chuẩn: `config/catalog`) | 2 |
| 2 | `2.2` | `users` | Firestore Root | `users/{userId}` | 21 (16+5 động) |
| 3 | `2.2.1` | `addresses` | Subcollection | `users/{userId}/addresses/{addressId}` | 10 |
| 4 | `2.2.2` | `favorites` | Subcollection | `users/{userId}/favorites/{productId}` | 2 |
| 5 | `2.2.3` | `voucherUsages` | Subcollection | `users/{userId}/voucherUsages/{usageId}` | 6 |
| 6 | `2.3` | `brands` | Firestore Root | `brands/{brandId}` | 7 |
| 7 | `2.4` | `categories` | Firestore Root | `categories/{categoryId}` | 7 |
| 8 | `2.5` | `products` | Firestore Root | `products/{productId}` | 21 |
| 9 | `2.5.1` | `variants` | Subcollection | `products/{productId}/variants/{variantId}` | 11 |
| 10 | `2.6` | `inventory_logs` | Firestore Root | `inventory_logs/{logId}` | 10 |
| 11 | `2.7` | `carts` | Firestore Root | `carts/{userId}` | 2 |
| 12 | `2.7.1` | `items` *(carts)* | Subcollection | `carts/{userId}/items/{itemId}` | 11 |
| 13 | `2.8` | `vouchers` | Firestore Root | `vouchers/{voucherId}` | 23 (22+1 động) |
| 14 | `2.9` | `orders` | Firestore Root | `orders/{orderId}` | 39 |
| 15 | `2.9.1` | `items` *(orders)* | Subcollection | `orders/{orderId}/items/{itemId}` | 11 |
| 16 | `2.10` | `payments` | Firestore Root | `payments/{paymentId}` | 18 |
| 17 | `2.11` | `reviews` | Firestore Root | `reviews/{reviewId}` | 15 |
| 18 | `2.12` | `returnRequests` | Firestore Root | `returnRequests/{returnId}` | 54 |
| 19 | `2.13` | `notifications` | Firestore Root | `notifications/{notificationId}` | 14 (13+1 động) |
| 20 | `2.14` | `notification_campaigns` | Firestore Root | `notification_campaigns/{campaignId}` | 10 |
| 21 | `2.15` | `chats` | Firestore Root | `chats/{chatId}` (`chat_{userId}`) | 15 |
| 22 | `2.15.1` | `messages` | Subcollection | `chats/{chatId}/messages/{messageId}` | 19 |
| 23 | `2.16` | `supportRequests` | Firestore Root | `supportRequests/{requestId}` | 17 |
| 24 | `2.17` | `search_history` | SQLite Table | `solesense_search_history.db -> search_history` | 2 |

**Tổng hợp 12 nhóm khóa liên kết logic:**
1. `userId` (`users/{userId}`) -> `addresses`, `favorites`, `voucherUsages`, `carts/{userId}`, `chats/chat_{userId}`, `orders`, `payments`, `reviews`, `returnRequests`, `notifications`, `supportRequests`, `notification_campaigns.createdBy`, `inventory_logs.createdBy`.
2. `brandId` (`brands/{brandId}`) -> `products.brandId`, `vouchers.applicableBrandIds`.
3. `categoryId` (`categories/{categoryId}`) -> `products.categoryId`, `vouchers.applicableCategoryIds`.
4. `productId` (`products/{productId}`) -> `variants`, `favorites`, `inventory_logs`, `carts/.../items`, `orders/.../items`, `reviews`, `returnRequests`, `messages` (SP ghim & `recommendedProductIds`), `vouchers.applicableProductIds`.
5. `variantId` (`products/{productId}/variants/{variantId}`) -> `carts/.../items.variantId` (và làm Doc ID `itemId`), `orders/.../items.variantId`, `inventory_logs.variantId`, `returnRequests.currentVariantId` & `requestedVariantId`.
6. `orderId` (`orders/{orderId}`) -> `orders/{orderId}/items`, `payments.orderId`, `returnRequests.orderId`, `reviews.orderId`, `voucherUsages.orderId`, `notifications.referenceId` (khi `referenceType = "ORDER"`).
7. `voucherId` (`vouchers/{voucherId}`) -> `orders.voucherId`, `voucherUsages.voucherId`.
8. `paymentId` (`payments/{paymentId}`) -> tham chiếu 1–1 tới `orders.orderId` (được `OrderRepository` tạo & cập nhật đồng thời với `orderId`).
9. `chatId` (`chats/chat_{userId}`) -> `chats/{chatId}/messages`, `supportRequests.chatId`.
10. `requestId` (`supportRequests/{requestId}`) -> `chats.currentRequestId`, `notifications.referenceId` (push `SUPPORT_WAITING` / `CHAT`).
11. `returnId` (`returnRequests/{returnId}`) -> `orders.activeReturnId`, `notifications.referenceId` (`notif_{uid}_RETURN_{returnId}_{STEP}`).
12. `campaignId` (`notification_campaigns/{campaignId}`) -> `notifications.referenceId` (khi `category = "CAMPAIGN"`, Doc ID tất định `camp_{uid}_{campId}`).
---

## PHẦN 3. GIẢI THÍCH CHI TIẾT TỪNG COLLECTION, SUBCOLLECTION VÀ BẢNG SQLITE

> **Quy ước trình bày:** Mỗi mục được đánh số `3.x` kèm mã tham chiếu `[Docx 2.x]` khớp 1–1 với cấu trúc **Chương 2 của `Database.docx`**. Toàn bộ tên trường, kiểu dữ liệu và giá trị enum tuân thủ 100% **`Database.docx` (`SSOT v1.1`)** và **`d:\SoleSense\firestore.rules`** (680 dòng sau bản vá A1 và bổ sung quyền xóa thông báo chiến dịch).

---

### 3.1. `[Docx 2.1]` Collection `config` — Cấu hình phiên bản Catalog

- **Đường dẫn & Quy ước Doc ID:** `config/{docId}` — Doc ID cố định: **`config/catalog`**.
- **Vai trò nghiệp vụ:** Lưu phiên bản bộ dữ liệu mẫu (catalog seed) trên Firestore để ứng dụng kiểm tra khi khởi chạy xem dữ liệu hãng, danh mục, voucher và 48 mẫu giày đã được cập nhật lên phiên bản mới nhất (`CURRENT_CATALOG_VERSION = 11`) hay chưa, đồng thời tránh tự động ghi đè nhiều lần hoặc gây lỗi `PERMISSION_DENIED` khi người dùng thường mở ứng dụng.
- **Ví dụ Document JSON thực tế (`config/catalog` — đủ 3 trường):**

```json
{
  "version": 11,
  "catalogCount": 48,
  "updatedAt": "2026-12-02T12:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 265–268):**

| Vai trò | Read | Create / Update / Delete | Ràng buộc chi tiết |
|---|---|---|---|
| **Guest** (`auth == null`) | ✅ Có | ❌ Không | Đọc tự do để kiểm tra metadata catalog. |
| **CUSTOMER** (`ACTIVE`) | ✅ Có | ❌ Không | Chỉ đọc (`allow read: if true`). |
| **SUPPORT** (`ACTIVE`) | ✅ Có | ❌ Không | Chỉ đọc. |
| **ADMIN** (`ACTIVE`) | ✅ Có | ✅ Toàn quyền | `allow write: if isAdmin()` (`role == "ADMIN"` và `status != "BLOCKED"`). |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.utils.DatabaseSeeder` (`DatabaseSeeder.kt`): `ensureRichCatalogSeeded()`, `seedMockDataToFirestore()`. *(Ghi chú: Bản vá A1/NA-01 đã siết chặt chỉ cho phép gọi ghi khi `isCurrentUserAdmin()` trả về `true`.)*

---

### 3.2. `[Docx 2.2]` Collection `users` — Tài khoản người dùng

- **Đường dẫn & Quy ước Doc ID:** `users/{userId}` — Doc ID trùng khớp 100% với **Firebase Auth UID** (ví dụ: `uid_khach_01`).
- **Vai trò nghiệp vụ:** Lưu hồ sơ cá nhân, vai trò phân quyền RBAC (`CUSTOMER`, `SUPPORT`, `ADMIN`), trạng thái tài khoản (`ACTIVE`, `BLOCKED`), phương thức đăng nhập (`password`, `google`, `facebook`), cùng các trường động quản lý đa thiết bị nhận thông báo đẩy FCM (`fcmToken`, `fcmTokens`, `fcmUpdatedAt`) và ảnh đại diện tương thích (`photoUrl`, `avatar`).
- **Ví dụ Document JSON thực tế (`users/uid_minh_khach_01` — đủ 16 trường model + 5 trường động = 21 trường):**

```json
{
  "userId": "uid_minh_khach_01",
  "fullName": "Nguyễn Nhật Minh",
  "nickname": "Minh Runner",
  "email": "minh.runner@gmail.com",
  "phone": "0912345678",
  "dateOfBirth": "1999-08-15",
  "gender": "Nam",
  "defaultAddress": "144 Xuân Thủy, Dịch Vọng Hậu, Cầu Giấy, Hà Nội",
  "avatarUrl": "https://res.cloudinary.com/hbxjrmsz/image/upload/v1732000100/avatar_minh.jpg",
  "role": "CUSTOMER",
  "status": "ACTIVE",
  "isVerified": true,
  "isProfileCompleted": true,
  "provider": "google",
  "createdAt": "2026-11-10T09:15:00Z",
  "updatedAt": "2026-12-01T10:30:00Z",
  "fcmToken": "fcm_tok_android_pixel8_9a8b7c",
  "fcmTokens": [
    "fcm_tok_android_pixel8_9a8b7c"
  ],
  "fcmUpdatedAt": "2026-12-01T10:30:00Z",
  "photoUrl": "https://res.cloudinary.com/hbxjrmsz/image/upload/v1732000100/avatar_minh.jpg",
  "avatar": "https://res.cloudinary.com/hbxjrmsz/image/upload/v1732000100/avatar_minh.jpg"
}
```

> *(Ghi chú tương thích đọc cũ trong `User.kt:38-58`: `toSafeUser()` hỗ trợ fallback đọc các khóa legacy `name`, `photoURL`, `verified`, `profileCompleted`.)*

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 272–287):**

| Vai trò | Read | Create | Update | Delete |
|---|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Chỉ đọc document của chính mình (`uid == userId`) | ✅ Chỉ tạo doc của chính mình với `role == "CUSTOMER"` và `status == "ACTIVE"` | ✅ Chỉ sửa doc của chính mình và **bị cấm sửa `role`, `status`** | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Chỉ đọc doc của chính mình (tuyệt đối không đọc danh sách khách hàng) | ✅ Như Customer nếu tự tạo | ✅ Chỉ sửa doc của chính mình ngoài `role`, `status` | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Đọc toàn bộ `users` | ✅ Nếu tạo doc với `uid == userId` | ✅ Sửa mọi user khác (kể cả `role`, `status`); với chính mình **không được tự đổi `role`/`status`** | ❌ Không |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.AuthRepositoryImpl` (`AuthRepositoryImpl.kt`): `getCurrentSessionUser()`, `authWithGoogle()`, `authWithFacebook()`, `loginWithEmail()`, `registerWithEmail()`, `signOut()`.
  - `com.example.solesense.utils.UserSessionManager` (`UserSessionManager.kt`): `attachRealtimeUserListener()`, `refreshSession()`, `refreshCurrentUser()`, `updateAvatar()`, `signOut()`.
  - `com.example.solesense.push.FcmTokenManager` (`FcmTokenManager.kt`): `saveTokenToFirestore()`, `clearTokenAndTopicsOnSignOut()`.
  - `com.example.solesense.ui.profile.SetupProfileScreen` & `com.example.solesense.ui.admin.ops.AdminCustomerOpsScreen` (cập nhật hồ sơ và đổi `role`/`status`).

---

#### 3.2.1. `[Docx 2.2.1]` Subcollection `users/{userId}/addresses/{addressId}` — Địa chỉ giao hàng

- **Đường dẫn & Quy ước Doc ID:** `users/{userId}/addresses/{addressId}` — Auto ID của Firestore hoặc ID chỉ định (tự động dọn `addr_default` hardcode cũ nếu gặp).
- **Vai trò nghiệp vụ:** Lưu danh bạ địa chỉ nhận hàng của từng tài khoản, hỗ trợ đặt 1 địa chỉ mặc định (`isDefault = true`). Khi người dùng đặt hàng, địa chỉ được chọn sẽ được ghép thành 1 chuỗi duy nhất snapshot vào `orders/{orderId}.shippingAddress`.
- **Ví dụ Document JSON thực tế (`users/uid_minh_khach_01/addresses/addr_hn_01` — đủ 10 trường):**

```json
{
  "addressId": "addr_hn_01",
  "receiverName": "Nguyễn Nhật Minh",
  "phone": "0912345678",
  "province": "Thành phố Hà Nội",
  "district": "Quận Cầu Giấy",
  "ward": "Phường Dịch Vọng Hậu",
  "detail": "Số 144 Đường Xuân Thủy",
  "isDefault": true,
  "createdAt": "2026-11-10T09:20:00Z",
  "updatedAt": "2026-11-10T09:20:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 289–291):**

| Vai trò | Read | Create / Update / Delete | Ràng buộc chi tiết |
|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | — |
| **CUSTOMER** (`ACTIVE`) | ✅ Chủ sở hữu (`uid == userId`) | ✅ Chủ sở hữu (`isNotBlocked() && uid == userId`) | Tài khoản bị `BLOCKED` bị từ chối hoàn toàn. |
| **SUPPORT** (`ACTIVE`) | ✅ Chỉ của chính mình (`uid == userId`) | ✅ Chỉ của chính mình | Không truy cập địa chỉ khách hàng khác. |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền | ✅ Toàn quyền (`isAdmin()`) | Dùng cho kiểm tra/hỗ trợ vận hành. |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.AddressRepository` (`AddressRepository.kt`): `getAddresses()`, `getDefaultAddress()`, `saveAddress()` (batch cập nhật cờ `isDefault`), `deleteAddress()`.

---

#### 3.2.2. `[Docx 2.2.2]` Subcollection `users/{userId}/favorites/{productId}` — Sản phẩm yêu thích

- **Đường dẫn & Quy ước Doc ID:** `users/{userId}/favorites/{productId}` — **Doc ID chính là `productId`** để tra cứu tồn tại với độ phức tạp O(1). *(Lưu ý: Nhánh rule thừa `favorites/{userId}/items/{productId}` ở bản cũ đã được gỡ bỏ trong bản vá A1).*
- **Vai trò nghiệp vụ:** Lưu danh sách sản phẩm khách hàng thả tim; kết hợp cơ chế Optimistic UI Update qua `StateFlow<Set<String>>` giúp biểu tượng trái tim đồng bộ tức thì trên `HomeScreen`, `ExploreScreen`, `ProductDetailScreen` và `FavoriteScreen`.
- **Ví dụ Document JSON thực tế (`users/uid_minh_khach_01/favorites/nike_pegasus_41_fd2722_102` — đủ 2 trường):**

```json
{
  "productId": "nike_pegasus_41_fd2722_102",
  "createdAt": "2026-11-28T14:05:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 293–295):**

| Vai trò | Read | Create / Update / Delete | Ràng buộc chi tiết |
|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | UI hiển thị `LoginRequiredDialog`. |
| **CUSTOMER** (`ACTIVE`) | ✅ Chủ sở hữu (`uid == userId`) | ✅ Chủ sở hữu (`isNotBlocked() && uid == userId`) | Kiểm soát hoàn toàn danh sách yêu thích của mình. |
| **SUPPORT** (`ACTIVE`) | ✅ Chỉ của chính mình | ✅ Chỉ của chính mình | — |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền | ✅ Toàn quyền (`isAdmin()`) | — |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.FavoriteRepository` (`FavoriteRepository.kt`): `loadFavoriteProductIds()`, `isFavorite()`, `toggleFavorite()`, `addFavoritesBatch()`, `clearFavoritesState()`.

---

#### 3.2.3. `[Docx 2.2.3]` Subcollection `users/{userId}/voucherUsages/{usageId}` — Lịch sử dùng Voucher cá nhân

- **Đường dẫn & Quy ước Doc ID:** `users/{userId}/voucherUsages/{usageId}` — Doc ID tất định **`usage_{orderId}_{voucherId}`** (hoặc `UUID` nếu `orderId` rỗng).
- **Vai trò nghiệp vụ:** Kiểm soát hạn mức sử dụng cá nhân (`perUserLimit`) trong bước 6 của `VoucherRepository.validateVoucher()`. Việc dùng Doc ID tất định `usage_{orderId}_{voucherId}` đảm bảo **tính lũy đẳng (Idempotency)** (không tạo trùng 2 bản ghi cho 1 đơn hàng) và cho phép Transaction hủy đơn (`cancelOrderWithTransaction`) xóa chính xác bản ghi này để hoàn trả lượt dùng cho khách.
- **Ví dụ Document JSON thực tế (`users/uid_minh_khach_01/voucherUsages/usage_ord_48291_vc_sole200` — đủ 6 trường):**

```json
{
  "usageId": "usage_ord_48291_vc_sole200",
  "voucherId": "vc_sole200",
  "code": "SOLE200",
  "orderId": "ord_48291",
  "discountAmount": 200000.0,
  "usedAt": "2026-12-01T11:02:15Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 297–314):**

| Vai trò | Read | Create / Update | Delete |
|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Chủ sở hữu (`uid == userId`) | ✅ Chủ sở hữu (`isNotBlocked() && uid == userId`) | ✅ Chỉ được xóa khi đơn hàng liên quan (`resource.data.orderId`) đã hoặc đang chuyển sang `orderStatus == "CANCELLED"` (`get`/`getAfter`) |
| **SUPPORT** (`ACTIVE`) | ✅ Chỉ của chính mình | ✅ Chỉ của chính mình | ✅ Như Customer |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền | ✅ Toàn quyền | ✅ Toàn quyền (`isAdmin()`) |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.VoucherRepository` (`VoucherRepository.kt`): `getUserUsageCount()`, `recordVoucherUsage()`.
  - `com.example.solesense.repository.OrderRepository` (`OrderRepository.kt`): `cancelOrderWithTransaction()` (đọc `usageSnap` ở pha READ và `transaction.delete(usageDocRef)` ở pha WRITE).

---

### 3.3. `[Docx 2.3]` Collection `brands` — Thương hiệu giày

- **Đường dẫn & Quy ước Doc ID:** `brands/{brandId}` — 7 Doc ID slug chuẩn seed từ `DatabaseSeeder.kt`: `nike`, `adidas`, `asics`, `newbalance`, `converse`, `puma`, `reebok` (Admin có thể tạo thêm hãng mới).
- **Vai trò nghiệp vụ:** Lưu danh mục thương hiệu giày hiển thị trên thanh lọc `HomeScreen` / `ExploreScreen` và phục vụ áp dụng voucher theo phạm vi `BRAND` (`applicableBrandIds`).
- **Ví dụ Document JSON thực tế (`brands/nike` — đủ 7 trường):**

```json
{
  "brandId": "nike",
  "name": "Nike",
  "logoUrl": "https://raw.githubusercontent.com/Ke-huy-diet-1234/solesense-assets/main/Logo_NIKE.svg",
  "description": "Thương hiệu thể thao số 1 thế giới với khẩu hiệu Just Do It",
  "status": "ACTIVE",
  "createdAt": "2026-11-01T00:00:00Z",
  "updatedAt": "2026-12-01T08:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 350–353):**

| Vai trò | Read | Create / Update / Delete |
|---|---|---|
| **Guest / CUSTOMER / SUPPORT** | ✅ Công khai (`allow read: if true`) | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Có | ✅ Toàn quyền (`allow write: if isAdmin()`) |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.BrandRepository` (`BrandRepository.kt`): `getActiveBrands()` *(lọc `status == "ACTIVE"` và sắp xếp theo `OFFICIAL_BRAND_ORDER`, đã gỡ lệnh tự xóa ở bản vá NA-02)*.
  - `com.example.solesense.utils.DatabaseSeeder` (`DatabaseSeeder.kt`).

---

### 3.4. `[Docx 2.4]` Collection `categories` — Danh mục giày

- **Đường dẫn & Quy ước Doc ID:** `categories/{categoryId}` — 4 Doc ID slug chuẩn: `running`, `lifestyle`, `basketball`, `training`.
- **Vai trò nghiệp vụ:** Phân nhóm dòng giày theo mục đích vận động, phục vụ lọc sản phẩm trên `ExploreScreen`, phân tích ngữ cảnh AI (`ChatRepository.buildSystemInstruction`) và kiểm tra phạm vi voucher `CATEGORY` (`applicableCategoryIds`).
- **Ví dụ Document JSON thực tế (`categories/running` — đủ 7 trường):**

```json
{
  "categoryId": "running",
  "name": "Giày Chạy Bộ",
  "imageUrl": "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/887859e5-9b50-4c19-a9bb-733f55f88cb2/AIR+ZOOM+PEGASUS+41.png",
  "description": "Giày chạy bộ êm ái, bứt tốc và bảo vệ khớp gối tối ưu",
  "status": "ACTIVE",
  "createdAt": "2026-11-01T00:00:00Z",
  "updatedAt": "2026-12-01T08:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 355–358):**

| Vai trò | Read | Create / Update / Delete |
|---|---|---|
| **Guest / CUSTOMER / SUPPORT** | ✅ Công khai (`allow read: if true`) | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Có | ✅ Toàn quyền (`allow write: if isAdmin()`) |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.CategoryRepository` (`CategoryRepository.kt`): `getActiveCategories()` (`whereEqualTo("status", "ACTIVE")`).
  - `com.example.solesense.utils.DatabaseSeeder` (`DatabaseSeeder.kt`).

---

### 3.5. `[Docx 2.5]` Collection `products` — Sản phẩm giày

- **Đường dẫn & Quy ước Doc ID:** `products/{productId}` — Slug có cấu trúc (vd: `nike_pegasus_41_fd2722_102`) hoặc Auto ID do Admin tạo mới.
- **Vai trò nghiệp vụ:** Thực thể trung tâm của danh mục hàng hóa, lưu thông tin mô tả, thông số kỹ thuật chạy bộ (`material`, `weight`, `cushioning`, `terrain`), giá niêm yết/khuyến mãi, và các **bộ đếm phi chuẩn hóa** (`totalStockQuantity`, `totalSoldCount`, `rating`, `reviewCount`) giúp hiển thị ngay danh sách sản phẩm mà không cần quét N+1 subcollection.
- **Ví dụ Document JSON thực tế (`products/nike_pegasus_41_fd2722_102` — đủ 21 trường theo `Product.kt:7-37`):**

```json
{
  "productId": "nike_pegasus_41_fd2722_102",
  "name": "Nike Pegasus 41",
  "brandId": "nike",
  "categoryId": "running",
  "description": "Giày chạy bộ đường nhựa huyền thoại, trang bị đệm bọt ReactX cải tiến tăng 13% hoàn trả năng lượng cùng bộ đôi đệm Air Zoom ở mũi và gót chân.",
  "basePrice": 3829000.0,
  "salePrice": 3200000.0,
  "gender": "UNISEX",
  "purpose": "Chạy bộ hàng ngày, luyện tập cự ly 5km - 21km",
  "material": "Engineered Mesh thoáng khí",
  "weight": 0.297,
  "cushioning": "ReactX Foam + Dual Air Zoom",
  "terrain": "Đường nhựa (Road)",
  "imageUrls": [
    "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/887859e5-9b50-4c19-a9bb-733f55f88cb2/AIR+ZOOM+PEGASUS+41.png",
    "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/350e7f3a-979a-402b-9396-a8a998dd76ab/AIR+ZOOM+PEGASUS+41.png"
  ],
  "rating": 4.8,
  "reviewCount": 142,
  "totalSoldCount": 310,
  "totalStockQuantity": 24,
  "status": "ACTIVE",
  "createdAt": "2026-11-01T00:00:00Z",
  "updatedAt": "2026-12-01T08:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 318–333):**

| Vai trò | Read | Create / Delete | Update |
|---|---|---|---|
| **Guest** | ✅ Công khai | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Công khai | ❌ Không | ✅ **Giới hạn chặt `affectedKeys()`:** Chỉ được phép cập nhật `["totalStockQuantity", "totalSoldCount", "status", "rating", "reviewCount", "updatedAt"]` trong Transaction đặt/hủy/đánh giá với điều kiện `totalStockQuantity >= 0`, `totalSoldCount >= 0`, `0 <= rating <= 5`, không được tự mở lại sản phẩm `DISABLED`. |
| **SUPPORT** (`ACTIVE`) | ✅ Công khai | ❌ Không | ✅ Trong giới hạn `affectedKeys()` như trên (khi kiểm định QC nhập lại kho). |
| **ADMIN** (`ACTIVE`) | ✅ Công khai | ✅ Toàn quyền | ✅ Toàn quyền chỉnh sửa mọi trường (`isAdmin()`). |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.data.repository.ProductRepository` (`ProductRepository.kt`): `getProducts()`, `getAllProductsForAdmin()`, `getTrendingProducts()`, `getProductById()`, `saveOrUpdateProduct()`, `toggleProductStatus()`, `adjustVariantStockWithTransaction()`, `addVariantToProduct()`.
  - `com.example.solesense.repository.OrderRepository`, `com.example.solesense.repository.ReviewRepository`.

---

#### 3.5.1. `[Docx 2.5.1]` Subcollection `products/{productId}/variants/{variantId}` — Biến thể Màu & Size

- **Đường dẫn & Quy ước Doc ID:** `products/{productId}/variants/{variantId}` — Slug kết hợp mẫu + màu + size (vd: `peg41_white_42`) hoặc Auto ID khi Admin thêm biến thể mới.
- **Vai trò nghiệp vụ:** Lưu chi tiết từng phân loại hàng hóa theo cặp `(color, size)` cùng `sku`, `price`, `stock` và `soldCount`. Toàn bộ giao dịch trừ kho khi mua, giữ chỗ đổi hàng và hoàn kho khi hủy đơn đều khóa trực tiếp trên document `variants/{variantId}` trong `runTransaction`.
- **Ví dụ Document JSON thực tế (`products/nike_pegasus_41_fd2722_102/variants/peg41_white_42` — đủ 11 trường):**

```json
{
  "variantId": "peg41_white_42",
  "sku": "FD2722-102-42",
  "color": "Trắng Bạc",
  "size": "42",
  "imageUrls": [
    "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/887859e5-9b50-4c19-a9bb-733f55f88cb2/AIR+ZOOM+PEGASUS+41.png"
  ],
  "price": 3200000.0,
  "stock": 5,
  "soldCount": 70,
  "status": "ACTIVE",
  "createdAt": "2026-11-01T00:00:00Z",
  "updatedAt": "2026-12-01T08:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 335–347):**

| Vai trò | Read | Create / Delete | Update |
|---|---|---|---|
| **Guest** | ✅ Công khai | ❌ Không | ❌ Không |
| **CUSTOMER / SUPPORT** (`ACTIVE`) | ✅ Công khai | ❌ Không | ✅ **Giới hạn chặt `affectedKeys()`:** Chỉ được cập nhật `["stock", "soldCount", "status", "updatedAt"]`, `stock >= 0`, `soldCount >= 0`, không được đổi `price`/`sku` hay mở lại biến thể `DISABLED`. |
| **ADMIN** (`ACTIVE`) | ✅ Công khai | ✅ Toàn quyền | ✅ Toàn quyền (`isAdmin()`). |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.data.repository.ProductRepository`: `getVariantsByProductId()`, `adjustVariantStockWithTransaction()`, `addVariantToProduct()`.
  - `com.example.solesense.repository.OrderRepository`, `com.example.solesense.repository.CartRepository` (`fetchVariantStockAndPrice()`).

---

### 3.6. `[Docx 2.6]` Collection `inventory_logs` — Nhật ký biến động tồn kho

- **Đường dẫn & Quy ước Doc ID:** `inventory_logs/{logId}` — Auto ID sinh trong mỗi `runTransaction`.
- **Vai trò nghiệp vụ:** Bảng sổ cái kiểm toán bất biến (Append-only Audit Ledger) ghi lại mọi biến động số lượng tồn kho (`previousStock` -> `newStock`, `quantity` âm/dương/`0`), lý do và người thực hiện (`createdBy`).
- **10 giá trị `type` thực tế được ghi trong code** *(mặc định của model `InventoryLog.kt` là `"IMPORT"`)*:
  `SALE`, `RETURN`, `ORDER_CANCEL_RETURN`, `EXCHANGE_RESERVE`, `EXCHANGE_RESERVE_RELEASE`, `RETURN_RESTOCK`, `RETURN_DEFECTIVE`, `EXCHANGE_OUT`, `STOCK_IN`, `MANUAL_ADJUSTMENT`.
- **Ví dụ Document JSON thực tế (`inventory_logs/log_9001` — đủ 10 trường):**

```json
{
  "logId": "log_9001",
  "variantId": "peg41_white_42",
  "productId": "nike_pegasus_41_fd2722_102",
  "type": "SALE",
  "quantity": -1,
  "previousStock": 5,
  "newStock": 4,
  "reason": "Giữ hàng 5 phút chờ thanh toán QR đơn #SOLE48291",
  "createdBy": "uid_minh_khach_01",
  "createdAt": "2026-12-01T11:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 452–459):**

| Vai trò | Read | Create | Update / Delete |
|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không (Sổ cái bất biến) |
| **CUSTOMER** (`ACTIVE`) | ❌ Không | ✅ Chỉ được tạo log khi `createdBy == request.auth.uid` và `type in ["SALE", "RETURN", "ORDER_CANCEL_RETURN"]` | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Toàn quyền đọc | ✅ Toàn quyền tạo mọi `type` (`isSupportOrAdmin()`) | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền đọc | ✅ Toàn quyền tạo mọi `type` (`isSupportOrAdmin()`) | ❌ Không |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.OrderRepository`: ghi `SALE`, `RETURN`, `ORDER_CANCEL_RETURN`, `EXCHANGE_RESERVE`, `EXCHANGE_RESERVE_RELEASE`, `RETURN_RESTOCK`, `RETURN_DEFECTIVE`, `EXCHANGE_OUT`.
  - `com.example.solesense.data.repository.ProductRepository`: ghi `STOCK_IN`, `MANUAL_ADJUSTMENT`.

---

### 3.7. `[Docx 2.7]` Collection `carts` & `[Docx 2.7.1]` Subcollection `carts/{userId}/items/{itemId}`

#### A. Root `carts/{userId}` — Vỏ giỏ hàng cá nhân (2 trường)
- **Đường dẫn & Quy ước Doc ID:** `carts/{userId}` — **Doc ID = Firebase Auth UID**.
- **Vai trò nghiệp vụ:** Đánh dấu giỏ hàng đang hoạt động và thời điểm cập nhật gần nhất (`updatedAt`) của mỗi người dùng.

```json
{
  "userId": "uid_minh_khach_01",
  "updatedAt": "2026-12-01T10:55:00Z"
}
```

#### B. Subcollection `carts/{userId}/items/{itemId}` — Mặt hàng trong giỏ (11 trường)
- **Đường dẫn & Quy ước Doc ID:** `carts/{userId}/items/{itemId}` — Mặc định dùng **`variantId`** làm `itemId` (subcollection tên **`items`**, không phải `cart_items`).
- **Vai trò nghiệp vụ:** Lưu biến thể người dùng chọn mua (`productId`, `variantId`, `size`, `color`, `quantity`, `unitPrice`, `maxStock`). Khi `CartRepository.getCartItems()` tải dữ liệu, repository đồng bộ lại `maxStock` và `unitPrice` mới nhất từ `variants/{variantId}` trên Firestore.
- **Ví dụ Document JSON thực tế (`carts/uid_minh_khach_01/items/peg41_white_42` — đủ 11 trường):**

```json
{
  "itemId": "peg41_white_42",
  "productId": "nike_pegasus_41_fd2722_102",
  "variantId": "peg41_white_42",
  "productName": "Nike Pegasus 41",
  "imageUrl": "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/887859e5-9b50-4c19-a9bb-733f55f88cb2/AIR+ZOOM+PEGASUS+41.png",
  "size": "42",
  "color": "Trắng Bạc",
  "unitPrice": 3200000.0,
  "quantity": 1,
  "maxStock": 5,
  "addedAt": "2026-12-01T10:55:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 361–366):**

| Vai trò | Read | Create / Update / Delete | Ràng buộc chi tiết |
|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | Yêu cầu đăng nhập. |
| **CUSTOMER / SUPPORT / ADMIN** (`ACTIVE`) | ✅ Chỉ chủ giỏ hàng (`isNotBlocked() && uid == userId`) | ✅ Chỉ chủ giỏ hàng (`isNotBlocked() && uid == userId`) | Áp dụng đồng nhất cho cả `carts/{userId}` và `carts/{userId}/items/{itemId}`. |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.CartRepository` (`CartRepository.kt`): `getCartItems()`, `fetchVariantStockAndPrice()`, `addOrUpdateCartItem()`, `updateItemQuantity()`, `removeCartItem()`, `removeMultipleCartItems()`, `resetBadgeCounts()`.

---

### 3.8. `[Docx 2.8]` Collection `vouchers` — Mã giảm giá & Khuyến mãi

- **Đường dẫn & Quy ước Doc ID:** `vouchers/{voucherId}` — Slug (vd: `vc_sole200`, `vc_running15`) hoặc Auto ID khi Admin tạo mới.
- **Vai trò nghiệp vụ:** Lưu cấu hình toàn bộ chương trình khuyến mãi: hình thức giảm (`FIXED`, `PERCENT`, `FREE_SHIPPING`), phạm vi (`ALL`, `BRAND`, `CATEGORY`, `PRODUCT`), đối tượng (`ALL`, `NEW_CUSTOMER`), giới hạn ngân sách lượt dùng (`usageLimit`, `usedCount`, `reservedCount`), và giới hạn mỗi khách (`perUserLimit`).
- **Lưu ý đặc biệt của SSOT:** **KHÔNG lưu trường `status` trên Firestore**. Trạng thái hiển thị (`DISABLED`, `SCHEDULED`, `EXPIRED`, `EXHAUSTED`, `ACTIVE`) được tính động tại client bằng `Voucher.calculateStatus()`. Trường động `enabled` được ghi song song với `isEnabled` để tương thích ngược.
- **Ví dụ Document JSON thực tế (`vouchers/vc_sole200` — đủ 22 trường model + 1 trường động `enabled` = 23 trường):**

```json
{
  "voucherId": "vc_sole200",
  "code": "SOLE200",
  "name": "Khuyến mãi SoleSense 200K",
  "description": "Giảm trực tiếp 200.000₫ cho đơn từ 1.000.000₫",
  "discountType": "FIXED",
  "discountValue": 200000.0,
  "maxDiscountAmount": null,
  "minOrderValue": 1000000.0,
  "scope": "ALL",
  "applicableBrandIds": [],
  "applicableCategoryIds": [],
  "applicableProductIds": [],
  "targetAudience": "ALL",
  "usageLimit": 100,
  "usedCount": 15,
  "reservedCount": 0,
  "perUserLimit": 1,
  "startAt": "2026-12-01T00:00:00Z",
  "endAt": "2026-12-31T23:59:59Z",
  "isEnabled": true,
  "enabled": true,
  "createdAt": "2026-11-01T00:00:00Z",
  "updatedAt": "2026-12-01T08:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 462–477):**

| Vai trò | Read | Create / Delete | Update |
|---|---|---|---|
| **Guest** | ✅ Công khai | ❌ Không | ❌ Không |
| **CUSTOMER / SUPPORT** (`ACTIVE`) | ✅ Công khai | ❌ Không | ✅ **Giới hạn chặt `affectedKeys()`:** Chỉ được phép cập nhật `["usedCount", "reservedCount"]` trong Transaction đặt/thanh toán/hủy đơn; giá trị không âm và `(usedCount + reservedCount) <= usageLimit` (hoặc không tăng vượt hạn mức cũ). |
| **ADMIN** (`ACTIVE`) | ✅ Công khai | ✅ Toàn quyền | ✅ Toàn quyền (`isAdmin()`). |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.VoucherRepository` (`VoucherRepository.kt`): `getAllVouchers()`, `getActiveVouchers()`, `checkIfNewCustomer()`, `getUserUsageCount()`, `validateVoucher()` (9 bước), `createVoucher()`, `updateVoucher()`, `toggleVoucherStatus()`, `saveEditedVoucher()`, `recordVoucherUsage()`.
  - `com.example.solesense.repository.VoucherScopeRules`: `isProductMatchingVoucherScope()`, `getApplicableItems()`, `calculateApplicableSubtotal()`.
  - `com.example.solesense.repository.OrderRepository`: `createOrderWithTransaction()`, `confirmQrPayment()`, `adminConfirmQrPaymentAndOrder()`, `cancelOrExpireQrOrder()`, `cancelOrderWithTransaction()`.
---

### 3.9. `[Docx 2.9]` Collection `orders` — Đơn hàng & Theo dõi Hoàn tiền

- **Đường dẫn & Quy ước Doc ID:** `orders/{orderId}` — Auto ID Firestore (hiển thị cho người dùng qua `orderCode` dạng `"SOLE48291"`).
- **Vai trò nghiệp vụ:** Lưu toàn bộ thông tin hóa đơn snapshot (`subtotal`, `shippingFee`, `discount`, `totalAmount`, `receiverName`, `receiverPhone`, `shippingAddress` kiểu `String`), trạng thái thanh toán (**11 giá trị `paymentStatus`**, bao gồm `FAILED`), vòng đời vận hành (**21 giá trị `orderStatus`**), và các trường đồng bộ hoàn tiền/đổi trả (`activeReturnId`, `returnStatus`, `refundBankName`, `refundProofUrl`, `bankInfoLocked`, `refundAutoConfirmAt`).
- **Ví dụ Document JSON thực tế (`orders/ord_48291` — đủ 39 trường theo `Order.kt:6-46`):**

```json
{
  "orderId": "ord_48291",
  "orderCode": "SOLE48291",
  "userId": "uid_minh_khach_01",
  "subtotal": 3200000.0,
  "shippingFee": 30000.0,
  "voucherId": "vc_sole200",
  "discount": 200000.0,
  "totalAmount": 3030000.0,
  "currency": "VND",
  "receiverName": "Nguyễn Nhật Minh",
  "receiverPhone": "0912345678",
  "shippingAddress": "Số 144 Đường Xuân Thủy, Phường Dịch Vọng Hậu, Quận Cầu Giấy, Thành phố Hà Nội",
  "note": "Giao giờ hành chính, gọi trước khi đến",
  "cancelReason": null,
  "paymentMethod": "QR_CODE",
  "paymentStatus": "SUCCESS",
  "orderStatus": "CONFIRMED",
  "completedAt": null,
  "refundAmount": 0.0,
  "refundBankName": null,
  "refundAccountNumber": null,
  "refundAccountHolder": null,
  "refundTransactionRef": null,
  "refundProofUrl": null,
  "refundedAt": null,
  "bankInfoLocked": false,
  "bankErrorNote": null,
  "refundedToBankSnapshot": null,
  "refundSentAt": null,
  "refundAutoConfirmAt": null,
  "refundConfirmSource": null,
  "refundDisputeReason": null,
  "refundDisputeNote": null,
  "refundDisputedAt": null,
  "lastBankReminderAt": null,
  "activeReturnId": null,
  "returnStatus": null,
  "createdAt": "2026-12-01T11:00:00Z",
  "updatedAt": "2026-12-01T11:02:15Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 40–262, 369–385):**

| Vai trò | Read | Create | Update | Delete |
|---|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Chỉ đơn của mình (`resource.data.userId == uid`) | ✅ Chỉ tạo cho chính mình với `paymentStatus == "PENDING"`, `orderStatus in ["PENDING", "AWAITING_PAYMENT"]`, `refundAmount == 0` | ✅ **`isCustomerValidOrderUpdate()` (9 nhánh whitelist):** Xác nhận QR demo; tự hủy quá hạn 5p (`FAILED`/`CANCELLED`); hủy đơn trước giao; nhập/sửa STK khi `!bankInfoLocked`; gửi yêu cầu Đổi/Trả; xác nhận/khiếu nại hàng đổi hoặc tiền hoàn (`REFUND_SENT -> REFUNDED`/`REFUND_DISPUTED`) | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Đọc toàn bộ đơn phục vụ CSKH | ❌ Không | ✅ **`isSupportOrderReturnUpdate()`:** Chỉ được nhắc STK (`lastBankReminderAt`) và xử lý nghiệp vụ Đổi/Trả/QC (`orderStatus` không vượt sang `RETURNED`); **tuyệt đối bị chặn sửa `paymentStatus`, `refundProofUrl`, `refundTransactionRef`, `refundSentAt`, `refundedAt`** | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền | ✅ Như rule create | ✅ Toàn quyền (`isAdmin()`), bao gồm chuyển khoản hoàn tiền tài chính | ❌ Không |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.OrderRepository` (`OrderRepository.kt`): `createOrderWithTransaction()`, `confirmQrPayment()`, `adminConfirmQrPaymentAndOrder()`, `cancelOrExpireQrOrder()`, `cancelOrderWithTransaction()`, `submitCustomerRefundBankInfo()`, `adminSendOrderRefundWithTransaction()`, `updateOrderStatus()`, `getUserOrdersWithItems()`, `getAllOrdersForAdmin()`.
  - `com.example.solesense.ui.checkout.CheckoutViewModel`, `com.example.solesense.ui.order.MyOrdersScreen`, `com.example.solesense.ui.admin.order.AdminOrderManagementScreen`.

---

#### 3.9.1. `[Docx 2.9.1]` Subcollection `orders/{orderId}/items/{itemId}` — Chi tiết dòng sản phẩm đơn hàng

- **Đường dẫn & Quy ước Doc ID:** `orders/{orderId}/items/{itemId}` — Auto ID sinh trong `createOrderWithTransaction()` *(tên subcollection là **`items`**, không phải `order_items`)*.
- **Vai trò nghiệp vụ:** Lưu từng mặt hàng thuộc đơn hàng ở trạng thái snapshot bất biến (`skuSnapshot`, `productName`, `imageSnapshot`, `size`, `color`, `unitPrice`, `quantity`, `subtotal`), giúp hóa đơn không bị sai lệch khi catalog thay đổi.
- **Ví dụ Document JSON thực tế (`orders/ord_48291/items/oi_01` — đủ 11 trường):**

```json
{
  "itemId": "oi_01",
  "productId": "nike_pegasus_41_fd2722_102",
  "variantId": "peg41_white_42",
  "skuSnapshot": "FD2722-102-42",
  "productName": "Nike Pegasus 41",
  "imageSnapshot": "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/887859e5-9b50-4c19-a9bb-733f55f88cb2/AIR+ZOOM+PEGASUS+41.png",
  "size": "42",
  "color": "Trắng Bạc",
  "unitPrice": 3200000.0,
  "quantity": 1,
  "subtotal": 3200000.0
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 387–409):**

| Vai trò | Read | Create | Update | Delete |
|---|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Nếu `orders/{orderId}.userId == uid` | ✅ Trong Transaction tạo đơn (`get` hoặc `getAfter` đơn cha thuộc `uid`) | ✅ Chỉ được sửa `["variantId", "size", "color"]` khi đổi size/màu | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Toàn quyền (`isSupportOrAdmin()`) | ❌ Không | ✅ Toàn quyền (`isSupportOrAdmin()`) | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền | ✅ Toàn quyền | ✅ Toàn quyền | ❌ Không |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.OrderRepository`: `createOrderWithTransaction()`, `getUserOrdersWithItems()`, `getOrderDetailWithItems()`, `cancelOrderWithTransaction()`.

---

### 3.10. `[Docx 2.10]` Collection `payments` — Giao dịch thanh toán & Hoàn tiền VietQR

- **Đường dẫn & Quy ước Doc ID:** `payments/{paymentId}` — Auto ID Firestore, liên kết 1–1 tới `orders/{orderId}` qua `orderId`.
- **Vai trò nghiệp vụ:** Lưu thông tin phiên thanh toán VietQR (URL mã QR động, thời hạn giữ chỗ 5 phút `expiresAt`, mã tham chiếu `transactionRef`), trạng thái giao dịch (`PENDING`, `SUCCESS`, `EXPIRED`, `CANCELLED`, `AWAITING_BANK_INFO`, `READY_FOR_REFUND`, `REFUND_SENT`, `REFUND_DISPUTED`, `REFUNDED`) và chứng từ hoàn tiền từ Admin. *(Lưu ý SSOT: **KHÔNG có trường `gatewayResponse`**).*
- **Ví dụ Document JSON thực tế (`payments/pay_48291` — đủ 18 trường theo `Payment.kt:6-25`):**

```json
{
  "paymentId": "pay_48291",
  "orderId": "ord_48291",
  "userId": "uid_minh_khach_01",
  "provider": "VIETQR",
  "amount": 3030000.0,
  "status": "SUCCESS",
  "transactionId": null,
  "transactionRef": "SOLE48291",
  "qrCodeUrl": "https://img.vietqr.io/image/MB-0912345678-compact2.png?amount=3030000&addInfo=THANH%20TOAN%20SOLE48291&accountName=SOLESENSE",
  "expiresAt": "2026-12-01T11:05:00Z",
  "refundedAt": null,
  "refundSentAt": null,
  "refundedToBankSnapshot": null,
  "refundTransactionRef": null,
  "refundProofUrl": null,
  "createdAt": "2026-12-01T11:00:00Z",
  "paidAt": "2026-12-01T11:02:15Z",
  "updatedAt": "2026-12-01T11:02:15Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 412–450):**

| Vai trò | Read | Create | Update | Delete |
|---|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Chủ giao dịch (`resource.data.userId == uid`) | ✅ `userId == uid`, `status == "PENDING"`, `amount >= 0` | ✅ **Whitelist nghiêm ngặt:** Chỉ được chuyển trạng thái hợp lệ (`PENDING -> SUCCESS/EXPIRED/CANCELLED`, `SUCCESS -> AWAITING_BANK_INFO/READY_FOR_REFUND`, `REFUND_SENT -> REFUNDED/REFUND_DISPUTED`); **bị cấm sửa `amount`, `orderId`, `userId`, `provider`, hay chứng từ hoàn tiền** | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Toàn quyền đọc (`isSupportOrAdmin()`) | ❌ Không | ❌ **Không được cập nhật tài chính trên `payments`** | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền đọc | ✅ Toàn quyền nếu tự tạo | ✅ Toàn quyền (phát hành `REFUND_SENT`, đính kèm `refundProofUrl`, `refundTransactionRef`, `refundedToBankSnapshot`) | ❌ Không |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.OrderRepository`: `createOrderWithTransaction()`, `confirmQrPayment()`, `adminConfirmQrPaymentAndOrder()`, `cancelOrExpireQrOrder()`, `cancelOrderWithTransaction()`, `sendReturnRefundWithTransaction()`, `adminSendOrderRefundWithTransaction()`, `customerConfirmRefundReceived()`, `observePaymentStatus()`.

---

### 3.11. `[Docx 2.11]` Collection `reviews` — Đánh giá sản phẩm kèm ảnh Cloudinary

- **Đường dẫn & Quy ước Doc ID:** `reviews/{reviewId}` — Doc ID tất định **`rev_{orderId}_{productId}_{uid}`** (`ReviewRepository.kt:104`) giúp mỗi khách chỉ đánh giá 1 lần trên 1 sản phẩm của 1 đơn hàng.
- **Vai trò nghiệp vụ:** Lưu đánh giá 1–5 sao, bình luận, tối đa 4 ảnh thực tế tải lên Cloudinary, trạng thái kiểm duyệt (`APPROVED`, `PENDING`, `HIDDEN`, `REJECTED`) và phản hồi chính thức từ cửa hàng (`storeReply`).
- **Ví dụ Document JSON thực tế (`reviews/rev_ord_48291_nike_pegasus_41_fd2722_102_uid_minh_khach_01` — đủ 15 trường):**

```json
{
  "reviewId": "rev_ord_48291_nike_pegasus_41_fd2722_102_uid_minh_khach_01",
  "productId": "nike_pegasus_41_fd2722_102",
  "userId": "uid_minh_khach_01",
  "userName": "Nguyễn Nhật Minh",
  "userAvatarUrl": "https://res.cloudinary.com/hbxjrmsz/image/upload/v1732000100/avatar_minh.jpg",
  "orderId": "ord_48291",
  "orderItemId": "oi_01",
  "variantInfo": "Màu Trắng Bạc - Size 42",
  "rating": 5,
  "comment": "Đệm ReactX rất êm, chạy 10km không bị đau gót, form ôm chân chuẩn size 42.",
  "imageUrls": [
    "https://res.cloudinary.com/hbxjrmsz/image/upload/v1733050001/pegasus41_onfoot_1.jpg",
    "https://res.cloudinary.com/hbxjrmsz/image/upload/v1733050002/pegasus41_box_2.jpg"
  ],
  "status": "APPROVED",
  "storeReply": "SoleSense cảm ơn anh Minh đã tin tưởng đồng hành cùng Nike Pegasus 41!",
  "createdAt": "2026-12-03T18:10:00Z",
  "updatedAt": "2026-12-03T19:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 480–498):**

| Vai trò | Read | Create | Update | Delete |
|---|---|---|---|---|
| **Guest** | ✅ Công khai (`allow read: if true`) | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Công khai | ✅ `userId == uid`, `1 <= rating <= 5`, `status == "APPROVED"` | ✅ Chỉ sửa đánh giá của mình khi chưa bị `HIDDEN`/`REJECTED` và chỉ sửa `["rating", "comment", "imageUrls", "updatedAt"]` | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Công khai | ❌ Không (nếu không phải đơn mình mua) | ✅ Toàn quyền kiểm duyệt (`status`, `storeReply`) (`isSupportOrAdmin()`) | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Công khai | ✅ Như trên | ✅ Toàn quyền (`isSupportOrAdmin()`) | ❌ Không |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.ReviewRepository` (`ReviewRepository.kt`): `getProductReviews()`, `getReviewedOrderProductKeys()`, `submitProductReview()`, `recalculateProductRating()`.
  - `com.example.solesense.utils.CloudinaryHelper` (`CloudinaryHelper.kt`): `uploadMultipleReviewImages()` (`MAX_REVIEW_IMAGES = 4`).
  - `com.example.solesense.ui.admin.ops.AdminCustomerOpsScreen` (ẩn/hiện review, trả lời `storeReply` và gọi `recalculateProductRating()`).

---

### 3.12. `[Docx 2.12]` Collection `returnRequests` — Yêu cầu Đổi / Trả hàng & Kiểm định QC

- **Đường dẫn & Quy ước Doc ID:** `returnRequests/{returnId}` — Auto ID Firestore *(chú ý tên collection là camelCase **`returnRequests`**, không phải `return_requests`)*.
- **Vai trò nghiệp vụ:** Điều phối toàn bộ chu trình hậu mãi phức tạp gồm 13 trạng thái (`PENDING` -> `APPROVED` -> `INSPECTED_PASSED`/`INSPECTION_FAILED` -> `AWAITING_BANK_INFO` -> `READY_FOR_REFUND` -> `REFUND_SENT` -> `COMPLETED` hoặc nhánh `EXCHANGE_SHIPPING` -> `EXCHANGE_DISPUTED` -> `COMPLETED`), lưu bằng chứng ảnh khách gửi (2–5 ảnh), kết quả kiểm định kho QC (`PASSED_RESTOCK`, `PASSED_DEFECTIVE`, `FAILED` kèm `>= 2` ảnh kho), giữ chỗ biến thể đổi (`exchangeReserved`), phân bổ hoàn tiền theo tỷ lệ voucher (`refundAmount`), khóa STK (`bankInfoLocked`) và bằng chứng chuyển khoản hoàn (`refundProofUrl`, `refundTransactionRef`).
- **Ví dụ Document JSON thực tế (`returnRequests/ret_48291_01` — đủ 54 trường theo `ReturnRequest.kt:7-64`):**

```json
{
  "returnId": "ret_48291_01",
  "orderId": "ord_48291",
  "orderCode": "SOLE48291",
  "orderItemId": "oi_01",
  "userId": "uid_minh_khach_01",
  "productId": "nike_pegasus_41_fd2722_102",
  "productName": "Nike Pegasus 41",
  "currentVariantId": "peg41_white_42",
  "requestedVariantId": null,
  "itemQuantity": 1,
  "type": "RETURN",
  "reason": "Sản phẩm có vết keo hở ở mũi giày",
  "description": "Mở hộp phát hiện vết hở keo nhẹ bên mũi chiếc phải, chưa qua sử dụng ngoài trời.",
  "imageUrls": [
    "https://res.cloudinary.com/hbxjrmsz/image/upload/v1733100001/ret_48291_1.jpg",
    "https://res.cloudinary.com/hbxjrmsz/image/upload/v1733100002/ret_48291_2.jpg"
  ],
  "currentSize": "42",
  "requestedSize": null,
  "currentColor": "Trắng Bạc",
  "requestedColor": null,
  "isFullOrderReturn": true,
  "returnedItemIds": ["oi_01"],
  "faultParty": "STORE_FAULT",
  "attemptCount": 1,
  "exchangeReserved": false,
  "exchangeReturnDeadlineAt": null,
  "exchangeShippedAt": null,
  "exchangeAutoConfirmAt": null,
  "exchangeConfirmSource": null,
  "qcOutcome": "PASSED_DEFECTIVE",
  "warehouseQcNote": "Xác nhận lỗi keo từ nhà sản xuất, chuyển kho hàng lỗi không tái nhập bán mới.",
  "warehouseQcImageUrls": [
    "https://res.cloudinary.com/hbxjrmsz/image/upload/v1733150001/qc_48291_1.jpg"
  ],
  "inspectedAt": "2026-12-04T14:20:00Z",
  "inspectedBy": "uid_support_linh_01",
  "refundAmount": 3030000.0,
  "refundBankName": "MB Bank",
  "refundAccountNumber": "0912345678",
  "refundAccountHolder": "NGUYEN NHAT MINH",
  "refundTransactionRef": "FT26339881234",
  "refundProofUrl": "https://res.cloudinary.com/hbxjrmsz/image/upload/v1733200001/refund_receipt_48291.jpg",
  "bankInfoLocked": true,
  "bankErrorNote": null,
  "refundedToBankSnapshot": "MB Bank - 0912345678 - NGUYEN NHAT MINH",
  "refundSentAt": "2026-12-05T09:15:00Z",
  "refundAutoConfirmAt": "2026-12-08T09:15:00Z",
  "refundConfirmSource": "CUSTOMER",
  "lastBankReminderAt": null,
  "disputeReason": null,
  "disputeNote": null,
  "disputedAt": null,
  "restockedToInventory": false,
  "status": "COMPLETED",
  "adminNote": "Đã hoàn đủ 3.030.000đ qua MB Bank.",
  "completedAt": "2026-12-05T10:00:00Z",
  "createdAt": "2026-12-03T20:00:00Z",
  "updatedAt": "2026-12-05T10:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 500–590):**

| Vai trò | Read | Create | Update | Delete |
|---|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Chỉ phiếu của mình (`userId == uid`) | ✅ `userId == uid`, `status == "PENDING"`, `bankInfoLocked == false`, `restockedToInventory == false`, `type in ["RETURN", "EXCHANGE"]` | ✅ Chỉ được cập nhật STK khi `!bankInfoLocked`, xác nhận nhận tiền / khiếu nại ở `REFUND_SENT`, và xác nhận nhận hàng đổi / khiếu nại ở `EXCHANGE_SHIPPING` | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Toàn quyền đọc (`isSupportOrAdmin()`) | ❌ Không | ✅ Duyệt/từ chối, kiểm định QC, xuất hàng đổi `EXCHANGE`, chuyển `EXCHANGE -> RETURN (APPROVED)`; **bị cấm sửa `refundTransactionRef`, `refundProofUrl`, `refundSentAt`, `refundedToBankSnapshot` và cấm chốt `REFUND_SENT`/`COMPLETED` cho phiếu `RETURN`** | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền đọc | ✅ Nếu tạo thay | ✅ Toàn quyền (`isAdmin()`), độc quyền chuyển khoản hoàn tiền tài chính | ❌ Không |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.OrderRepository`: `submitReturnRequestWithTransaction()`, `reviewReturnRequestWithTransaction()`, `convertExchangeToReturnWithTransaction()`, `inspectReturnedItemWithTransaction()`, `shipExchangeReplacementWithTransaction()`, `customerConfirmExchangeReceived()`, `customerDisputeExchange()`, `sendReturnRefundWithTransaction()`, `customerConfirmRefundReceived()`, `customerDisputeRefund()`, `autoConfirmExpiredRefundsAndExchanges()`.

---

### 3.13. `[Docx 2.13]` Collection `notifications` — Thông báo người dùng & Quản trị

- **Đường dẫn & Quy ước Doc ID:** `notifications/{notificationId}` — **Root Collection** (chứa trường `userId`, nhận cả `userId = "ADMIN"`).
- **Quy ước ID tất định chống trùng (Deterministic IDs):**
  - Chiến dịch fan-out: `camp_{uid}_{campId}`
  - Khởi tạo tài khoản: `notif_{uid}_welcome`, `notif_{uid}_sole200`
  - Đơn hàng & Thanh toán: `notif_{uid}_{orderId}_CREATED`, `notif_{uid}_{orderId}_QR_PAID`, `notif_{uid}_{orderId}_STATUS_{NEW_STATUS}`, `notif_ADMIN_{orderId}_NEW`
  - Đổi/Trả & Kho & Review: `notif_{uid}_RETURN_{returnId}_{STEP}`, `notif_ADMIN_LOW_STOCK_{productId}`, ...
- **Vai trò nghiệp vụ:** Lưu hộp thư thông báo trong ứng dụng (In-app Notification) với **12 giá trị `type`** trên toàn hệ thống (`ORDER`, `PAYMENT`, `PROMOTION`, `SYSTEM`, `ADMIN_ORDER`, `ADMIN_PRODUCT`, `ADMIN_VOUCHER`, `PRODUCT_REVIEW`, `RETURN_REQUEST`, `RETURN_REVIEWED`, `REVIEW_ALERT`, `SUPPORT_WAITING`), **>20 mã `category`** chi tiết, và 5 giá trị `referenceType` (`ORDER`, `PRODUCT`, `SYSTEM`, `VOUCHER`, `PROMOTION`) phục vụ deep-link điều hướng. Trường động `read` được ghi song song với `isRead`.
- **Ví dụ Document JSON thực tế (`notifications/notif_uid_minh_khach_01_ord_48291_STATUS_CONFIRMED` — đủ 13 trường model + 1 trường động `read` = 14 trường):**

```json
{
  "notificationId": "notif_uid_minh_khach_01_ord_48291_STATUS_CONFIRMED",
  "userId": "uid_minh_khach_01",
  "title": "Đơn hàng đã được xác nhận",
  "content": "Đơn hàng #SOLE48291 đã được xác nhận và đang được đóng gói.",
  "body": "",
  "type": "ORDER",
  "category": "ORDER_STATUS_CONFIRMED",
  "referenceId": "ord_48291",
  "referenceType": "ORDER",
  "imageUrl": null,
  "isRead": false,
  "read": false,
  "createdAt": "2026-12-01T11:02:20Z",
  "readAt": null
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 593–606):**

| Vai trò | Read | Create | Update | Delete |
|---|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Chỉ đọc thông báo có `userId == uid` | ✅ Chỉ tạo thông báo cho chính mình (`uid`) hoặc cảnh báo gửi `"ADMIN"` | ✅ Chỉ được đánh dấu đã đọc (`affectedKeys().hasOnly(["isRead", "read", "readAt"])`) trên thông báo của mình | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Toàn quyền đọc (`isSupportOrAdmin()`) | ✅ Toàn quyền (`isSupportOrAdmin()`) | ✅ Toàn quyền (`isSupportOrAdmin()`) | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền đọc (`isSupportOrAdmin()`) | ✅ Toàn quyền (`isSupportOrAdmin()`) | ✅ Toàn quyền (`isSupportOrAdmin()`) | ✅ Toàn quyền (`allow delete: if isAdmin()`) |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.NotificationRepository` (`NotificationRepository.kt`): `observeUserNotifications()`, `getUserNotifications()`, `markAsRead()`, `markOrderNotificationsAsRead()`, `markAllAsRead()`, `deleteCampaign()`, `notifyOrderCreated()`, `notifyQrPaymentSuccess()`, `notifyOrderStatusChanged()`, `notifyReturnStepUpdated()`, `getAdminNotifications()`, ...
  - `com.example.solesense.utils.CampaignEligibilityRules` (`CampaignEligibilityRules.kt`): lọc loại bỏ chiến dịch cũ phát trước thời điểm đăng ký tài khoản (`sentAt/createdAt < user.createdAt`), lọc nhóm `NEW_CUSTOMER` và ẩn ngay thông báo thuộc chiến dịch đã bị Admin xóa.
  - `com.example.solesense.push.PushDispatchClient` & `push-server/lib/pushHandler.js` (gửi FCM tương ứng).

---

### 3.14. `[Docx 2.14]` Collection `notification_campaigns` — Chiến dịch phát thông báo

- **Đường dẫn & Quy ước Doc ID:** `notification_campaigns/{campaignId}` — Auto ID Firestore.
- **Vai trò nghiệp vụ:** Lưu thông tin các chiến dịch truyền thông/khuyến mãi do Admin tạo và phát hành (`DRAFT` / `SCHEDULED` / `SENT`). Thay vì vòng lặp ghi N document vào `notifications` cho hàng nghìn user lúc Admin bấm gửi, chiến dịch `ALL` được lưu tại đây kết hợp đẩy FCM Topic `all_customers`, còn chiến dịch `NEW_CUSTOMER` đẩy FCM chọn lọc theo từng tài khoản qua `pushToUser`; sau đó `NotificationRepository.getUserNotifications()` đồng bộ lười (lazy fan-out) sang `notifications/camp_{uid}_{campId}` dựa theo `CampaignEligibilityRules` (không phát hồi tố chiến dịch phát trước thời điểm khách đăng ký, đồng thời tự động ẩn/dọn các bản ghi thuộc chiến dịch đã bị Admin xóa qua `deleteCampaign()`).
- **Ví dụ Document JSON thực tế (`notification_campaigns/camp_tet_2027` — đủ 10 trường):**

```json
{
  "campaignId": "camp_tet_2027",
  "title": "Flash Sale Chạy Bộ — Giảm thêm 200K",
  "content": "Nhập ngay mã SOLE200 khi mua Nike Pegasus 41 hoặc Adidas Ultraboost 5 trong tuần này!",
  "imageUrl": "https://res.cloudinary.com/hbxjrmsz/image/upload/v1733000999/campaign_runner.jpg",
  "type": "PROMOTION",
  "targetType": "ALL",
  "status": "SENT",
  "createdBy": "uid_admin_01",
  "createdAt": "2026-12-01T09:00:00Z",
  "sentAt": "2026-12-01T09:00:00Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 608–611):**

| Vai trò | Read | Create / Update / Delete |
|---|---|---|
| **Guest** | ❌ Không | ❌ Không |
| **CUSTOMER / SUPPORT** (`ACTIVE`) | ✅ Đọc các chiến dịch đã đăng nhập (`isSignedIn()`) | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Có | ✅ Toàn quyền (`allow write: if isAdmin()`) |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.NotificationRepository`: `getAllCampaigns()`, `createAndSendCampaign()`, `deleteCampaign()`, `getUserNotifications()`.
  - `com.example.solesense.utils.CampaignEligibilityRules` (`CampaignEligibilityRules.kt`).
  - `com.example.solesense.ui.admin.notification.AdminNotificationManagementScreen`.

---

### 3.15. `[Docx 2.15]` Collection `chats` & `[Docx 2.15.1]` Subcollection `chats/{chatId}/messages/{messageId}`

#### A. Root `chats/{chatId}` — Phòng hội thoại AI & CSKH 1–1 (15 trường)
- **Đường dẫn & Quy ước Doc ID:** `chats/{chatId}` — Doc ID tất định **`chat_{userId}`** (mỗi khách hàng có đúng 1 phòng chat xuyên suốt).
- **Vai trò nghiệp vụ:** Điều phối chế độ hội thoại (`mode`: `AI` / `HUMAN`), trạng thái phiên (**5 giá trị `status`**: `ACTIVE`, `WAITING`, `ASSIGNED`, `RESOLVED`, `CLOSED`), nhân viên phụ trách (`assignedStaffId`, `assignedStaffName`), phiếu hỗ trợ hiện hành (`currentRequestId`), cờ đang gõ (`isStaffTyping`, `isUserTyping`), tóm tắt ngữ cảnh AI (`contextSummary`) và phiên bản schema (`schemaVersion = 4`).
- **Ví dụ Document JSON thực tế (`chats/chat_uid_minh_khach_01` — đủ 15 trường):**

```json
{
  "chatId": "chat_uid_minh_khach_01",
  "userId": "uid_minh_khach_01",
  "mode": "HUMAN",
  "status": "ASSIGNED",
  "assignedStaffId": "uid_support_linh_01",
  "assignedStaffName": "Trần Khánh Linh",
  "currentRequestId": "req_handoff_7701",
  "isStaffTyping": false,
  "isUserTyping": false,
  "lastMessage": "Nhân viên Trần Khánh Linh đã tham gia hỗ trợ size Nike Pegasus 41 cho bạn.",
  "lastMessageAt": "2026-12-01T10:15:30Z",
  "createdAt": "2026-11-15T08:00:00Z",
  "updatedAt": "2026-12-01T10:15:30Z",
  "contextSummary": "Khách quan tâm Nike Pegasus 41 màu Trắng Bạc, chân hơi bè, hỏi chọn size 42 hay 42.5.",
  "schemaVersion": 4
}
```

#### B. Subcollection `chats/{chatId}/messages/{messageId}` — Tin nhắn hội thoại (19 trường)
- **Đường dẫn & Quy ước Doc ID:** `chats/{chatId}/messages/{messageId}` — Auto ID / UUID.
- **Vai trò nghiệp vụ:** Lưu từng tin nhắn từ `USER`, `AI`, `STAFF`, hoặc `SYSTEM`, kèm 6 trường ghim ngữ cảnh sản phẩm từ `ProductDetailScreen` (`productId`..`productSize`), 4 trường gợi ý có cấu trúc từ Gemini JSON (`recommendedProductIds`, `recommendationReasons`, `recommendationExplanations`, `suggestedQuestions`), trạng thái xử lý (`sendStatus` gồm `SENDING`, `SENT`, `PROCESSING`, `COMPLETED`, `FAILED`, **`CANCELLED`**) và mã sự kiện chuyển giao (`eventCode`: `HANDOFF_REQUESTED`, `HANDOFF_ACCEPTED`, `RETURNED_TO_AI`, `RESOLVED`).
- **Ví dụ Document JSON thực tế (`chats/chat_uid_minh_khach_01/messages/msg_ai_02` — đủ 19 trường):**

```json
{
  "messageId": "msg_ai_02",
  "senderType": "AI",
  "senderId": "solesense_ai",
  "senderName": "SoleSense AI",
  "content": "Với Nike Pegasus 41 (đệm ReactX + Dual Air Zoom) và bàn chân hơi bè, bạn nên chọn Size 42 (mũi rộng vừa phải, hiện còn 5 đôi tại kho).",
  "messageType": "PRODUCT",
  "productId": "nike_pegasus_41_fd2722_102",
  "productName": "Nike Pegasus 41",
  "productPrice": 3200000.0,
  "productImage": "https://static.nike.com/a/images/t_PDP_1728_v1/f_auto,q_auto:eco/887859e5-9b50-4c19-a9bb-733f55f88cb2/AIR+ZOOM+PEGASUS+41.png",
  "productColor": "Trắng Bạc",
  "productSize": "42",
  "recommendedProductIds": ["nike_pegasus_41_fd2722_102"],
  "recommendationReasons": {
    "nike_pegasus_41_fd2722_102": "Đệm ReactX êm và phù hợp chạy road 5-21km"
  },
  "recommendationExplanations": {
    "nike_pegasus_41_fd2722_102": [
      "Size 42 màu Trắng Bạc hiện sẵn hàng (tồn kho: 5)",
      "Thân Engineered Mesh co giãn tốt cho chân hơi bè"
    ]
  },
  "suggestedQuestions": [
    "Tôi muốn so sánh Pegasus 41 với Asics Gel-Nimbus?",
    "Chính sách đổi size nếu đi bị kích mũi?"
  ],
  "sendStatus": "COMPLETED",
  "eventCode": null,
  "createdAt": "2026-12-01T10:12:08Z"
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 613–638):**

| Vai trò | `chats` (Read / Create / Update / Delete) | `messages` (Read / Create / Update / Delete) |
|---|---|---|
| **Guest** | ❌ Không (UI chặn đăng nhập) | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Read/Create/Update duy nhất phòng `chat_{uid}` của mình (`userId == uid`); ❌ không được Delete | ✅ Read/Create/Update tin nhắn trong `chat_{uid}` với `senderType in ["USER", "AI", "SYSTEM"]` (cấm giả mạo `STAFF`); ❌ không được Delete |
| **SUPPORT** (`ACTIVE`) | ✅ Read/Create/Update mọi phòng chat; ❌ không được Delete phòng chat | ✅ Toàn quyền Read/Create/Update/Delete (`isSupportOrAdmin()`) |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền (bao gồm Delete) | ✅ Toàn quyền (`isSupportOrAdmin()`) |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.ChatRepository` (`ChatRepository.kt`): `ensureCleanHistoryMigration()`, `getOrCreateChat()`, `getChatFlow()`, `getMessagesFlow()`, `sendMessage()`, `updateMessage()`, `processAiResponse()`, `retryAiResponse()`, `cancelPendingAiMessages()`, `requestHumanSupport()`, `staffAssignTicketTransaction()`, `staffResolveTicket()`, `setTypingStatus()`.
  - `com.example.solesense.ai.CatalogQueryAnalyzer`, `com.example.solesense.ui.chat.ChatViewModel`, `com.example.solesense.ui.product.components.ProductChatBottomSheet`.

---

### 3.16. `[Docx 2.16]` Collection `supportRequests` — Phiếu yêu cầu hỗ trợ 1–1 (CSKH)

- **Đường dẫn & Quy ước Doc ID:** `supportRequests/{requestId}` — UUID / Auto ID Firestore *(camelCase **`supportRequests`**)*.
- **Vai trò nghiệp vụ:** Đóng vai trò hàng đợi phiếu yêu cầu hỗ trợ 1–1 giữa Khách hàng và Nhân viên CSKH (`WAITING`, `ASSIGNED`, `RESOLVED`, `CANCELLED`). Giúp nhiều nhân viên hỗ trợ đồng thời mở `SupportDashboardScreen` mà không xung đột nhờ Transaction tiếp nhận `staffAssignTicketTransaction()`, đồng thời hỗ trợ escalations khiếu nại hoàn tiền/STK mức ưu tiên `HIGH`.
- **Ví dụ Document JSON thực tế (`supportRequests/req_handoff_7701` — đủ 17 trường):**

```json
{
  "requestId": "req_handoff_7701",
  "chatId": "chat_uid_minh_khach_01",
  "userId": "uid_minh_khach_01",
  "customerName": "Nguyễn Nhật Minh",
  "customerEmail": "minh.runner@gmail.com",
  "status": "ASSIGNED",
  "assignedStaffId": "uid_support_linh_01",
  "assignedStaffName": "Trần Khánh Linh",
  "assignedAt": "2026-12-01T10:15:30Z",
  "lastStaffActivityAt": "2026-12-01T10:16:10Z",
  "topic": "Tư vấn sản phẩm & Hỗ trợ khách hàng",
  "previewMessage": "Tôi cần tư vấn chọn size Nike Pegasus 41 cho bàn chân bè.",
  "priority": "NORMAL",
  "handoffCount": 1,
  "createdAt": "2026-12-01T10:14:50Z",
  "resolvedAt": null,
  "closedAt": null
}
```

- **Quyền đọc/ghi theo `d:\SoleSense\firestore.rules` (dòng 640–664):**

| Vai trò | Read | Create | Update | Delete |
|---|---|---|---|---|
| **Guest** | ❌ Không | ❌ Không | ❌ Không | ❌ Không |
| **CUSTOMER** (`ACTIVE`) | ✅ Chỉ phiếu của chính mình (`resource.data.userId == uid`) | ✅ Chỉ tạo phiếu của mình với `status == "WAITING"` | ✅ Chỉ được sửa `["previewMessage", "status", "closedAt", "resolvedAt", "topic", "priority"]` với `status in ["WAITING", "CANCELLED", "RESOLVED"]` (cấm tự gán `ASSIGNED`/`assignedStaffId`) | ❌ Không |
| **SUPPORT** (`ACTIVE`) | ✅ Toàn quyền đọc hàng chờ (`isSupportOrAdmin()`) | ✅ Toàn quyền | ✅ Toàn quyền nhận phiếu, xử lý & chốt (`isSupportOrAdmin()`) | ❌ Không |
| **ADMIN** (`ACTIVE`) | ✅ Toàn quyền đọc | ✅ Toàn quyền | ✅ Toàn quyền | ✅ Toàn quyền (`isAdmin()`) |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.repository.ChatRepository`: `requestHumanSupport()`, `cancelSupportRequestAndReturnToAI()`, `returnToAIFromAssigned()`, `staffAssignTicketTransaction()`, `staffResolveTicket()`, `getWaitingSupportRequestsFlow()`, `getAssignedSupportRequestsFlow()`, `getResolvedSupportRequestsFlow()`, `staffReleaseTicketToWaiting()`.
  - `com.example.solesense.repository.OrderRepository`: `createBankEscalationSupportTicket()` (`priority = "HIGH"`).
  - `com.example.solesense.ui.support.SupportDashboardScreen`.

---

### 3.17. `[Docx 2.17]` Bảng SQLite cục bộ `search_history` — Lịch sử tìm kiếm trên thiết bị

- **Đường dẫn & Định danh:** CSDL SQLite nội bộ Android **`solesense_search_history.db`** (`DB_VERSION = 1`) -> Bảng **`search_history`** (2 cột).
- **Vai trò nghiệp vụ:** Lưu tối đa 15 từ khóa tìm kiếm gần nhất của người dùng ngay trên thiết bị, phát hành qua `StateFlow<List<String>>` với tốc độ 0ms, khởi tạo sẵn 8 từ khóa giày thể thao tiêu biểu trong `onCreate()` và không tốn bất kỳ lượt đọc/ghi Firestore nào.
- **Định nghĩa DDL (`CREATE TABLE`) chính xác từ `SearchHistoryDatabase.kt:42-48`:**

```sql
CREATE TABLE IF NOT EXISTS search_history (
    keyword TEXT PRIMARY KEY,
    searched_at INTEGER NOT NULL
);
```

- **Ví dụ dữ liệu Row / JSON minh họa (8 dòng seed + từ khóa mới, truy vấn `ORDER BY searched_at DESC LIMIT 15`):**

```json
[
  { "keyword": "giay chay bo", "searched_at": 1764586850000 },
  { "keyword": "Nike Air Force 1", "searched_at": 1764586800000 },
  { "keyword": "Nike Pegasus 41", "searched_at": 1764586799000 },
  { "keyword": "Adidas Ultraboost 5", "searched_at": 1764586798000 },
  { "keyword": "Asics Novablast 4", "searched_at": 1764586797000 },
  { "keyword": "New Balance 550", "searched_at": 1764586796000 },
  { "keyword": "Converse Chuck 70", "searched_at": 1764586795000 },
  { "keyword": "Puma Velocity Nitro 3", "searched_at": 1764586794000 },
  { "keyword": "Reebok Club C 85", "searched_at": 1764586793000 }
]
```

- **Quyền đọc/ghi & Bảo mật cục bộ:**

| Vai trò | Phạm vi truy cập | Cơ chế bảo vệ |
|---|---|---|
| **Guest / CUSTOMER / SUPPORT / ADMIN** | ✅ Đọc/Ghi cục bộ trên thiết bị đang dùng (không phụ thuộc đăng nhập Firebase) | Lưu trong sandbox private internal storage của ứng dụng Android (`/data/data/com.example.solesense/databases/solesense_search_history.db`); các hàm thao tác trong `SearchHistoryDatabase` đều gắn `@Synchronized` tránh xung đột luồng SQLite. |

- **Repository / Lớp Kotlin thao tác trực tiếp:**
  - `com.example.solesense.utils.SearchHistoryDatabase` (`SearchHistoryDatabase.kt`): `getInstance()`, `onCreate()`, `addSearchKeyword()`, `deleteSearchKeyword()`, `clearAllHistory()`, `refreshState()`, `recentSearches: StateFlow<List<String>>`.
  - `com.example.solesense.utils.ProductMapper` (`ProductMapper.kt`): `toProductModel()`, `removeVietnameseAccents()` (tạo chỉ mục tìm kiếm không dấu trên RAM).

---

### 3.18. `[Docx 2.18]` Ghi chú `SharedPreferences` cục bộ & Pure UI Model

1. **`SharedPreferences` (`solesense_prefs`, `Context.MODE_PRIVATE`):**
   - Khóa duy nhất: **`has_seen_onboarding`** (`Boolean`, mặc định `false`, được đặt thành `true` khi người dùng hoàn tất hoặc bỏ qua 3 màn hình giới thiệu).
   - Nguồn code: `ui/navigation/MainScreen.kt:74,78,115`, `WelcomeScreen.kt`, `OnboardingScreen.kt`.
2. **Pure UI Model (`ProductModel` & `ProductBadge` — không lưu trữ xuống DB):**
   - Định nghĩa tại `model/catalog/ProductModel.kt:3-28`.
   - Được tạo động trên RAM thông qua `ProductMapper.toProductModel()` để tính sẵn `discountPercent`, định dạng `soldCount` (`"1,2k"`), gán nhãn `ProductBadge` (`NONE`, `NEW`, `SALE`, `BESTSELLER`, `LOW_STOCK`) và tạo chuỗi `searchKeywords` hỗ trợ tìm kiếm tiếng Việt có dấu lẫn không dấu.
---

## PHẦN 4. PHÂN TÍCH QUAN HỆ GIỮA CÁC COLLECTION QUA 06 KỊCH BẢN VẬN HÀNH CỤ THỂ

Phần này chứng minh cách **17 Root Collections, 7 Subcollections và 1 bảng SQLite** phối hợp đồng bộ trong thực tế thông qua **06 kịch bản vận hành chuẩn** của SoleSense. Mỗi kịch bản đều đi kèm sơ đồ luồng Mermaid và bảng biến đổi dữ liệu cụ thể từng bước.

---

### 4.1. Kịch bản 1 — Đặt hàng VietQR có áp Voucher (`SOLE200` / `RUNNING15`)

#### A. Sơ đồ trình tự luồng dữ liệu

```mermaid
sequenceDiagram
    actor K as Khách hàng
    participant VM as CheckoutViewModel
    participant VR as VoucherRepository
    participant OR as OrderRepository
    participant FS as Cloud Firestore
    participant CR as CartRepository
    participant NR as NotificationRepository

    K->>VM: Chọn sản phẩm từ giỏ hàng và nhập mã SOLE200 hoặc RUNNING15
    VM->>VR: validateVoucher(code, cartItems, uid)
    VR->>FS: Đọc vouchers, users/uid/voucherUsages, products (nếu scope BRAND/CATEGORY), orders (nếu NEW_CUSTOMER)
    FS-->>VR: Hợp lệ cả 9 bước -> Trả discountAmount
    K->>VM: Bấm Đặt hàng (paymentMethod = QR_CODE)
    VM->>OR: createOrderWithTransaction(...)
    Note over OR,FS: READ PHASE: đọc variants, products, vouchers trước mọi WRITE
    OR->>FS: Ghi variants (stock-1, sold+1), products (totalStockQuantity-1, totalSoldCount+1)
    OR->>FS: Ghi inventory_logs (type = SALE, quantity = -1)
    OR->>FS: Tăng vouchers.reservedCount + 1 (chưa tăng usedCount)
    OR->>FS: Tạo orders (AWAITING_PAYMENT), orders/items, payments (PENDING, expiresAt = +5m)
    OR->>NR: notifyOrderCreated(order, isQrPayment = true)
    NR->>FS: Ghi notifications/notif_{uid}_{orderId}_CREATED
    K->>VM: Hoàn tất chuyển khoản VietQR trong 5 phút
    VM->>OR: confirmQrPayment(orderId, paymentId)
    Note over OR,FS: hoặc Admin gọi adminConfirmQrPaymentAndOrder(orderId)
    OR->>FS: Cập nhật payments (SUCCESS), orders (paymentStatus=SUCCESS, orderStatus=CONFIRMED)
    OR->>FS: Chuyển vouchers.reservedCount - 1 sang usedCount + 1
    VM->>VR: recordVoucherUsage -> users/uid/voucherUsages/usage_{orderId}_{voucherId}
    VM->>CR: removeMultipleCartItems(itemIds) -> xóa khỏi carts/uid/items
    VM->>NR: notifyQrPaymentSuccess(order) + Admin gọi notifyOrderStatusChanged(CONFIRMED)
    NR->>FS: Ghi notif_{uid}_{orderId}_QR_PAID & notif_{uid}_{orderId}_STATUS_CONFIRMED
```

#### B. Dữ liệu biến đổi thực tế từng bước (Ví dụ: Mua 1 đôi `Nike Pegasus 41` Size 42 giá `3.200.000đ`, phí ship `30.000đ`, áp `SOLE200` giảm `200.000đ`)

| Bước | Collection / Subcollection | Doc ID tác động | Trạng thái / Dữ liệu biến đổi cụ thể |
|---:|---|---|---|
| **1** | `carts/{uid}/items` | `peg41_white_42` | Đọc mặt hàng đã chọn: `productId = "nike_pegasus_41_fd2722_102"`, `variantId = "peg41_white_42"`, `unitPrice = 3200000.0`, `quantity = 1`, `maxStock = 5`. |
| **2** | `vouchers`, `products`, `users/{uid}/voucherUsages` | `vc_sole200` (hoặc `vc_running15`) | `VoucherRepository.validateVoucher()` kiểm tra đủ **9 bước**: tồn tại -> `isEnabled == true` -> `startAt <= now <= endAt` -> `usedCount + reservedCount < usageLimit` (`15 + 0 < 100`) -> `getUserUsageCount() < perUserLimit` (`0 < 1`) -> kiểm tra `scope` (`ALL` hoặc tra `products/{pid}.categoryId == "running"` cho `RUNNING15`) -> `applicableSubtotal >= minOrderValue` (`3.200.000 >= 1.000.000`) -> `targetAudience` -> tính `discount = 200000.0`. |
| **3** | `products/{pid}/variants` & `products/{pid}` | `peg41_white_42` & `nike_pegasus_41_fd2722_102` | Trong `createOrderWithTransaction()` (READ-before-WRITE): `variants.stock`: `5 -> 4`, `soldCount`: `70 -> 71`; `products.totalStockQuantity`: `24 -> 23`, `totalSoldCount`: `310 -> 311`. |
| **4** | `inventory_logs` | Auto ID (`log_9001`) | Tạo log: `type = "SALE"`, `quantity = -1`, `previousStock = 5`, `newStock = 4`, `reason = "Giữ hàng 5 phút chờ thanh toán QR đơn #SOLE48291"`. |
| **5** | `vouchers` | `vc_sole200` | Vì `paymentMethod == "QR_CODE"`, chỉ tăng **`reservedCount`: `0 -> 1`** (chưa tăng `usedCount`). |
| **6** | `orders`, `orders/{oid}/items`, `payments` | `ord_48291`, `oi_01`, `pay_48291` | Tạo `orders/ord_48291` (`orderCode = "SOLE48291"`, `orderStatus = "AWAITING_PAYMENT"`, `paymentStatus = "PENDING"`, `totalAmount = 3030000.0`); snapshot `orders/ord_48291/items/oi_01`; tạo `payments/pay_48291` (`provider = "VIETQR"`, `status = "PENDING"`, `expiresAt = createdAt + 300s`). |
| **7** | `payments`, `orders`, `vouchers` | `pay_48291`, `ord_48291`, `vc_sole200` | Khi khách/Admin xác nhận thanh toán trong 5 phút (`confirmQrPayment` / `adminConfirmQrPaymentAndOrder`): `payments.status`: `PENDING -> SUCCESS` (`paidAt = now`); `orders.paymentStatus`: `PENDING -> SUCCESS`, `orders.orderStatus`: `AWAITING_PAYMENT -> CONFIRMED`; `vouchers.reservedCount`: `1 -> 0`, `vouchers.usedCount`: `15 -> 16`. |
| **8** | `users/{uid}/voucherUsages` & `carts/{uid}/items` | `usage_ord_48291_vc_sole200` & `peg41_white_42` | Ghi `voucherUsages/usage_ord_48291_vc_sole200` (`discountAmount = 200000.0`); gọi `CartRepository.removeMultipleCartItems()` xóa dòng `peg41_white_42` khỏi giỏ hàng. |
| **9** | `notifications` | `notif_{uid}_ord_48291_QR_PAID` & `notif_{uid}_ord_48291_STATUS_CONFIRMED` | Ghi thông báo thanh toán QR thành công (`type = "PAYMENT"`, `category = "PAYMENT_SUCCESS"`) và thông báo xác nhận đơn hàng (`type = "ORDER"`, `category = "ORDER_STATUS_CONFIRMED"`). |

---

### 4.2. Kịch bản 2 — Quá hạn 5 phút VietQR & Hủy đơn hoàn tồn kho, hoàn `reservedCount`

#### A. Sơ đồ luồng phân nhánh (`cancelOrExpireQrOrder` vs `cancelOrderWithTransaction`)

```mermaid
flowchart TD
    A["Đơn hàng đang giữ chỗ: AWAITING_PAYMENT / PENDING / CONFIRMED"] --> B{"Nguyên nhân kết thúc?"}
    B -->|"Quá hạn 5 phút VietQR (Wall-Clock Time)"| C["OrderRepository.cancelOrExpireQrOrder()"]
    B -->|"Khách chủ động hủy đơn / Admin hủy"| D["OrderRepository.cancelOrderWithTransaction()"]

    C --> C1["READ: orders, payments, vouchers, variants, products"]
    C1 --> C2{"Đơn đã SUCCESS hoặc CANCELLED?"}
    C2 -->|"Có"| C_STOP["Thoát Transaction (Idempotent - không hoàn kho lần 2)"]
    C2 -->|"Chưa"| C3["WRITE: variants.stock + qty, soldCount - qty"]
    C3 --> C4["WRITE: products.totalStockQuantity + qty, totalSoldCount - qty"]
    C4 --> C5["WRITE: inventory_logs.type = RETURN"]
    C5 --> C6["WRITE: payments.status = EXPIRED | orders.paymentStatus = FAILED, orderStatus = CANCELLED"]
    C6 --> C7["WRITE: vouchers.reservedCount - 1"]

    D --> D1["READ: orders, payments, vouchers, users/uid/voucherUsages/usage_oid_vid, variants, products"]
    D1 --> D2{"orderStatus cho phép hủy?"}
    D2 -->|"Không"| D_ERR["Ném IllegalStateException"]
    D2 -->|"Có"| D3["WRITE: variants.stock + qty, products.totalStockQuantity + qty"]
    D3 --> D4["WRITE: inventory_logs.type = ORDER_CANCEL_RETURN"]
    D4 --> D5{"Đơn QR chưa thanh toán vs Đã thanh toán / COD?"}
    D5 -->|"QR chưa trả (not wasPaid)"| D6["vouchers.reservedCount - 1 | payments.status = CANCELLED | orders.paymentStatus = CANCELLED"]
    D5 -->|"COD hoặc QR đã trả (wasPaid)"| D7["vouchers.usedCount - 1 & xóa voucherUsages/usage_oid_vid"]
    D7 --> D8{"QR đã trả SUCCESS/PAID?"}
    D8 -->|"Có"| D9["orders.paymentStatus = AWAITING_BANK_INFO hoặc READY_FOR_REFUND, refundAmount = totalAmount"]
    D8 -->|"COD chưa trả"| D10["orders.paymentStatus = CANCELLED, refundAmount = 0"]
```

#### B. Dữ liệu biến đổi thực tế từng bước

| Nhánh xử lý | Thực thể bị tác động | Biến đổi dữ liệu chính xác theo Code (`OrderRepository.kt`) |
|---|---|---|
| **Nhánh 2A: Quá hạn 5 phút VietQR (`cancelOrExpireQrOrder`, dòng 1112–1250)** | `payments/{paymentId}` | `status`: `"PENDING"` -> **`"EXPIRED"`** *(chống ghi đè nếu đã `SUCCESS`)*. |
| | `orders/{orderId}` | `paymentStatus`: `"PENDING"` -> **`"FAILED"`** *(lưu ý SSOT: `payments` ghi `EXPIRED`, `orders` ghi `FAILED`)*; `orderStatus`: `"AWAITING_PAYMENT"` -> **`"CANCELLED"`**; `cancelReason = "Quá hạn giữ đơn thanh toán QR (5 phút)"`; `completedAt = now`. |
| | `variants/{vid}` & `products/{pid}` | `variants.stock`: `4 -> 5`, `soldCount`: `71 -> 70`, `status`: `"ACTIVE"`; `products.totalStockQuantity`: `23 -> 24`, `totalSoldCount`: `311 -> 310`. |
| | `inventory_logs` | Tạo bản ghi mới: **`type = "RETURN"`**, `quantity = +1`, `previousStock = 4`, `newStock = 5`. |
| | `vouchers/{voucherId}` | `reservedCount`: `1 -> 0` (giải phóng lượt giữ chỗ QR). |
| **Nhánh 2B: Khách hủy đơn (`cancelOrderWithTransaction`, dòng 1305–1520)** | `variants/{vid}` & `products/{pid}` | Cộng lại `stock`, trừ lại `soldCount` trên biến thể và `totalStockQuantity`, `totalSoldCount` trên sản phẩm cha. |
| | `inventory_logs` | Tạo bản ghi mới: **`type = "ORDER_CANCEL_RETURN"`**, `quantity = +1`, `previousStock = 4`, `newStock = 5`. |
| | `vouchers/{vid}` & `users/{uid}/voucherUsages` | Trong **READ PHASE** đọc trước `usageSnap = transaction.get(usageDocRef)` (`usage_{orderId}_{voucherId}`). Trong **WRITE PHASE**: nếu là đơn QR chưa thanh toán -> `reservedCount - 1`; nếu là đơn COD hoặc QR đã thanh toán -> `usedCount - 1` **và xóa `voucherUsages/usage_{orderId}_{voucherId}`** (trả lại `perUserLimit` cho khách). |
| | `orders/{orderId}` & `payments/{paymentId}` | Nếu đơn chưa thanh toán: `orderStatus = "CANCELLED"`, `paymentStatus = "CANCELLED"`, `refundAmount = 0.0`. Nếu đơn QR **đã thanh toán (`SUCCESS`/`PAID`)**: `orderStatus = "CANCELLED"`, `refundAmount = totalAmount`, `bankInfoLocked = false`, `paymentStatus` & `payments.status` chuyển sang **`"AWAITING_BANK_INFO"`** (hoặc **`"READY_FOR_REFUND"`** nếu khách nhập STK ngay lúc hủy). |

---

### 4.3. Kịch bản 3 — Ghim sản phẩm hỏi SoleSense AI rồi chuyển giao Nhân viên hỗ trợ (Human Handoff)

#### A. Sơ đồ trình tự luồng dữ liệu

```mermaid
sequenceDiagram
    actor K as Khách hàng (ProductDetail / Chat)
    participant VM as ChatViewModel
    participant CR as ChatRepository
    participant AI as Gemini AI / CatalogQueryAnalyzer
    participant FS as Cloud Firestore
    actor S as Nhân viên CSKH (SupportDashboard)

    K->>VM: Mở Chat từ ProductDetailScreen (ghim Nike Pegasus 41, Trắng Bạc, Size 42)
    VM->>CR: sendMessage(chat_{uid}, Message với 6 trường productId..productSize)
    CR->>FS: Lưu messages/{msgUser} & cập nhật chats/chat_{uid}.lastMessage
    VM->>CR: processAiResponse() (lưu Job vào aiProcessingJob)
    CR->>FS: Đọc Sliding Window 12 tin nhắn + Grounding catalog (products, variants, vouchers)
    CR->>FS: Tạo tin AI tạm (sendStatus = PROCESSING)
    CR->>AI: Gọi gemini-3.5-flash-lite -> fallback gemini-3.5-flash -> gemini-3.8-flash -> CatalogQueryAnalyzer
    AI-->>CR: JSON cấu trúc (reply, recommendedProductIds, reasons, explanations, suggestedQuestions)
    CR->>CR: Post-Validation chống bịa ID sản phẩm ngoài catalog
    CR->>FS: Cập nhật tin AI (sendStatus = COMPLETED) & chats.contextSummary
    K->>VM: Bấm nút "Gặp nhân viên"
    VM->>VM: Hủy aiProcessingJob.cancel() ngay lập tức
    VM->>CR: requestHumanSupport(chat_{uid}, uid, name, email, preview)
    CR->>FS: cancelPendingAiMessages -> đổi tin PROCESSING thành sendStatus = CANCELLED
    CR->>FS: Tạo supportRequests/{reqId} (status = WAITING, priority = NORMAL)
    CR->>FS: Cập nhật chats/chat_{uid} (mode = HUMAN, status = WAITING, currentRequestId = reqId)
    CR->>FS: Ghi tin SYSTEM (eventCode = HANDOFF_REQUESTED) & Push FCM topic role_support
    S->>CR: Nhận phiếu -> staffAssignTicketTransaction(reqId, staffId, staffName)
    Note over CR,FS: READ-before-WRITE kiểm tra status == WAITING & assignedStaffId == null
    CR->>FS: Cập nhật supportRequests (ASSIGNED) & chats (mode = HUMAN, status = ASSIGNED)
    CR->>FS: Ghi tin SYSTEM (eventCode = HANDOFF_ACCEPTED) & Push khách hàng
    S->>CR: Hoàn tất tư vấn -> staffResolveTicket(reqId, chat_{uid})
    CR->>FS: supportRequests (status = RESOLVED) & chats (mode = AI, status = ACTIVE, currentRequestId = null)
    CR->>FS: Ghi tin SYSTEM (eventCode = RESOLVED)
```

#### B. Dữ liệu biến đổi thực tế từng bước

| Bước | Collection / Subcollection | Doc ID | Dữ liệu biến đổi cụ thể |
|---:|---|---|---|
| **1** | `chats/{chatId}/messages` | `msg_user_01` | Tin nhắn khách hàng ghim đủ 6 trường sản phẩm: `senderType = "USER"`, `messageType = "PRODUCT"`, `productId = "nike_pegasus_41_fd2722_102"`, `productName = "Nike Pegasus 41"`, `productPrice = 3200000.0`, `productColor = "Trắng Bạc"`, `productSize = "42"`, `sendStatus = "SENT"`. |
| **2** | `chats/{chatId}/messages` | `msg_ai_02` | `ChatRepository.processAiResponse()` tạo placeholder `sendStatus = "PROCESSING"`, lấy **12 tin gần nhất** + catalog thực tế gửi Gemini (`responseMimeType = "application/json"`, `thinkingLevel = ThinkingLevel.LOW`, timeout `25s`); sau Post-Validation cập nhật `recommendedProductIds`, `recommendationReasons`, `recommendationExplanations`, `suggestedQuestions`, `sendStatus = "COMPLETED"`. *(Nếu khách bấm "Gặp nhân viên" khi AI chưa trả lời xong, `cancelPendingAiMessages()` chuyển `sendStatus` -> **`"CANCELLED"`**).* |
| **3** | `supportRequests` & `chats` | `req_handoff_7701` & `chat_uid_minh_khach_01` | `requestHumanSupport()` tạo `supportRequests/req_handoff_7701` với `status = "WAITING"`, `handoffCount = 1`, `priority = "NORMAL"`; đồng thời cập nhật `chats/chat_uid_minh_khach_01`: `mode = "HUMAN"`, `status = "WAITING"`, `currentRequestId = "req_handoff_7701"`; thêm tin `SYSTEM` `eventCode = "HANDOFF_REQUESTED"` và gửi FCM topic `role_support`. |
| **4** | `supportRequests` & `chats` | `req_handoff_7701` & `chat_uid_minh_khach_01` | `staffAssignTicketTransaction()` kiểm tra nguyên tử `status == "WAITING"` và `assignedStaffId == null` -> cập nhật `supportRequests`: `status = "ASSIGNED"`, `assignedStaffId = "uid_support_linh_01"`, `assignedStaffName = "Trần Khánh Linh"`, `assignedAt = now`; cập nhật `chats`: `status = "ASSIGNED"`, `assignedStaffId = "uid_support_linh_01"`, `assignedStaffName = "Trần Khánh Linh"`; thêm tin `SYSTEM` `eventCode = "HANDOFF_ACCEPTED"`. |
| **5** | `supportRequests` & `chats` | `req_handoff_7701` & `chat_uid_minh_khach_01` | Khi xong phiên, `staffResolveTicket()` cập nhật `supportRequests`: `status = "RESOLVED"`, `resolvedAt = now`, `closedAt = now`; trả phòng chat `chats`: `mode = "AI"`, `status = "ACTIVE"`, `assignedStaffId = null`, `assignedStaffName = null`, `currentRequestId = null`; thêm tin `SYSTEM` `eventCode = "RESOLVED"`. |

---

### 4.4. Kịch bản 4 — Giao hàng thành công → Đánh giá kèm ảnh Cloudinary & Yêu cầu Đổi/Trả (`returnRequests`)

#### A. Sơ đồ luồng hậu mãi (`reviews` & `returnRequests`)

```mermaid
flowchart TD
    A["Đơn hàng orders/{oid}: orderStatus = DELIVERED hoặc COMPLETED"] --> B{"Khách chọn hành động hậu mãi"}
    B -->|"Nhánh A: Đánh giá sản phẩm"| R1["Chọn tối đa 4 ảnh -> CloudinaryHelper.uploadMultipleReviewImages()"]
    R1 --> R2["Cloudinary trả secure_url (cloud: hbxjrmsz)"]
    R2 --> R3["ReviewRepository.submitProductReview() -> reviews/rev_{orderId}_{productId}_{uid}"]
    R3 --> R4["recalculateProductRating() -> cập nhật products/{pid}.rating & reviewCount"]
    R4 --> R5{"rating <= 2 sao?"}
    R5 -->|"Có"| R6["NotificationRepository.notifyNegativeReviewToStaff() -> cảnh báo CSKH/Admin"]

    B -->|"Nhánh B: Yêu cầu Đổi / Trả hàng"| T1["submitReturnRequestWithTransaction() -> tạo returnRequests/{returnId} (PENDING) & gắn orders.activeReturnId"]
    T1 --> T2["Support duyệt: reviewReturnRequestWithTransaction() -> APPROVED (nếu EXCHANGE giữ chỗ variants & ghi EXCHANGE_RESERVE)"]
    T2 --> T3["Support QC kho: inspectReturnedItemWithTransaction()"]
    T3 -->|"FAILED (kèm >= 2 ảnh)"| T_FAIL["INSPECTION_FAILED (+ EXCHANGE_RESERVE_RELEASE nếu có) -> trả orders về DELIVERED"]
    T3 -->|"PASSED_RESTOCK"| T_OK1["Tăng variants.stock, ghi inventory_logs: RETURN_RESTOCK"]
    T3 -->|"PASSED_DEFECTIVE"| T_OK2["Không cộng bán mới, ghi inventory_logs: RETURN_DEFECTIVE (qty = 0)"]
    T_OK1 --> T4{"Loại phiếu?"}
    T_OK2 --> T4
    T4 -->|"EXCHANGE"| E1["shipExchangeReplacementWithTransaction() -> EXCHANGE_OUT, EXCHANGE_SHIPPING -> khách nhận -> COMPLETED / EXCHANGED"]
    T4 -->|"RETURN"| F1["AWAITING_BANK_INFO -> Khách nhập STK (submitCustomerRefundBankInfo) -> READY_FOR_REFUND"]
    F1 --> F2["ADMIN chuyển khoản hoàn tiền: sendReturnRefundWithTransaction()"]
    F2 --> F3["bankInfoLocked = true, gắn refundProofUrl & refundTransactionRef -> REFUND_SENT (đồng bộ 3 bảng)"]
    F3 --> F4["Khách xác nhận nhận tiền (hoặc Auto 72h): customerConfirmRefundReceived() -> REFUNDED / RETURNED / COMPLETED"]
```

#### B. Dữ liệu biến đổi thực tế từng bước

| Nhánh | Bước & Hàm thực thi | Collection / Doc ID | Dữ liệu biến đổi cụ thể |
|---|---|---|---|
| **Nhánh A: Đánh giá** | 1. `CloudinaryHelper.uploadMultipleReviewImages()` + `ReviewRepository.submitProductReview()` | `reviews/rev_ord_48291_nike_pegasus_41_fd2722_102_uid_minh_khach_01` | Upload tối đa 4 ảnh lên `https://api.cloudinary.com/v1_1/hbxjrmsz/image/upload` (`solesense_unsigned`), ghi `reviews` với Doc ID tất định chống trùng, `rating = 5`, `imageUrls = [2 URL]`, `status = "APPROVED"`. |
| | 2. `ReviewRepository.recalculateProductRating()` | `products/nike_pegasus_41_fd2722_102` | Tính trung bình cộng các đánh giá `status == "APPROVED"` (làm tròn 1 chữ số thập phân) -> cập nhật `rating = 4.8`, `reviewCount = 143`, `updatedAt = now`. |
| **Nhánh B: Đổi / Trả & Hoàn tiền** | 1. `OrderRepository.submitReturnRequestWithTransaction()` | `returnRequests/ret_48291_01` & `orders/ord_48291` | Tạo `returnRequests/ret_48291_01` (`type = "RETURN"`, `status = "PENDING"`, `bankInfoLocked = false`, `restockedToInventory = false`, `refundAmount = 3030000.0`, `imageUrls = [2..5 ảnh]`); cập nhật `orders/ord_48291`: `orderStatus = "RETURN_REQUESTED"`, `activeReturnId = "ret_48291_01"`, `returnStatus = "PENDING"`. |
| | 2. `reviewReturnRequestWithTransaction()` | `returnRequests/ret_48291_01` & `orders/ord_48291` | Support duyệt -> `status = "APPROVED"`. *(Nếu là `EXCHANGE`, trừ trước tồn kho biến thể mới `requestedVariantId`, đặt `exchangeReserved = true` và ghi `inventory_logs.type = "EXCHANGE_RESERVE"`).* |
| | 3. `inspectReturnedItemWithTransaction()` | `returnRequests/ret_48291_01`, `inventory_logs`, `variants` | Support kiểm định kho: với `PASSED_DEFECTIVE` giữ nguyên `variants.stock`, ghi `inventory_logs.type = "RETURN_DEFECTIVE"` (`quantity = 0`); với `PASSED_RESTOCK` cộng `variants.stock` & `products.totalStockQuantity`, ghi `inventory_logs.type = "RETURN_RESTOCK"`; với `FAILED` bắt buộc `warehouseQcImageUrls.size >= 2` và giải phóng `EXCHANGE_RESERVE_RELEASE` nếu có. |
| | 4. `submitCustomerRefundBankInfo()` | `returnRequests/ret_48291_01` & `orders/ord_48291` & `payments/pay_48291` | Khách nhập `refundBankName = "MB Bank"`, `refundAccountNumber = "0912345678"`, `refundAccountHolder = "NGUYEN NHAT MINH"` -> chuyển `status = "READY_FOR_REFUND"` trên `returnRequests`, `paymentStatus = "READY_FOR_REFUND"` trên `orders` và `payments`. |
| | 5. `sendReturnRefundWithTransaction()` *(Chỉ `ADMIN`)* | `returnRequests/ret_48291_01`, `orders/ord_48291`, `payments/pay_48291` | Admin tải biên lai `refundProofUrl` & nhập `refundTransactionRef = "FT26339881234"` -> Transaction khóa **`bankInfoLocked = true`**, tạo `refundedToBankSnapshot = "MB Bank - 0912345678 - NGUYEN NHAT MINH"`, đặt `refundAutoConfirmAt = +72h`, đồng bộ `status = "REFUND_SENT"` trên cả `returnRequests`, `orders` (`orderStatus`, `paymentStatus`, `returnStatus`) và `payments`. |
| | 6. `customerConfirmRefundReceived()` | `returnRequests/ret_48291_01`, `orders/ord_48291`, `payments/pay_48291`, `notifications` | Khách xác nhận (hoặc tự động sau 72h `AUTO_TIMEOUT`) -> `returnRequests.status = "COMPLETED"`, `orders.orderStatus = "RETURNED"`, `orders.paymentStatus = "REFUNDED"`, `payments.status = "REFUNDED"`, đồng thời ghi thông báo `notifications`. |

---

### 4.5. Kịch bản 5 — Chiến dịch thông báo chống trùng ID & Nhập/Điều chỉnh kho

#### A. Sơ đồ trình tự luồng dữ liệu

```mermaid
sequenceDiagram
    actor A as Admin
    participant NR as NotificationRepository
    participant PS as PushDispatchClient / push-server
    participant FS as Cloud Firestore
    actor K as Khách hàng
    participant PR as ProductRepository

    Note over A,K: Luồng 5A — Phát hành / Xóa Chiến dịch Thông báo & Chống trùng / Chặn hồi tố
    A->>NR: createAndSendCampaign(title, content, type=PROMOTION, targetType)
    NR->>FS: Tạo notification_campaigns/{campId} (status = SENT, sentAt = now)
    alt targetType == ALL
        NR->>PS: pushToTopic(topic = all_customers, notificationId = camp_{campId})
    else targetType == NEW_CUSTOMER
        NR->>PS: pushToUser chọn lọc cho khách chưa có đơn hợp lệ
    end
    PS-->>K: Hiển thị thông báo đẩy FCM trên thiết bị
    K->>NR: Mở hộp thư thông báo -> getUserNotifications(uid)
    NR->>FS: Đọc notifications (userId == uid) & notification_campaigns (status == SENT)
    NR->>NR: Lọc CampaignEligibilityRules (chặn chiến dịch gửi trước user.createdAt, lọc NEW_CUSTOMER, ẩn chiến dịch đã xóa)
    NR->>NR: Sinh ID tất định notifId = camp_{uid}_{campId}
    alt Hợp lệ & notifId chưa tồn tại trong danh sách
        NR->>FS: Ghi notifications/camp_{uid}_{campId} (set idempotent)
    else Đã tồn tại hoặc không hợp lệ
        NR->>NR: Bỏ qua -> Không bao giờ sinh thông báo trùng lặp hay gửi hồi tố
    end
    opt Admin xóa chiến dịch đã gửi (deleteCampaign)
        A->>NR: Xóa chiến dịch campId
        NR->>FS: Xóa notification_campaigns/{campId} & các bản ghi notifications có referenceId == campId
    end

    Note over A,PR: Luồng 5B — Nhập kho / Điều chỉnh tồn kho nguyên tử
    A->>PR: adjustVariantStockWithTransaction(pid, vid, deltaStock = +10, reason, adminId)
    PR->>FS: READ PHASE -> đọc products/{pid} & products/{pid}/variants/{vid}
    PR->>FS: WRITE PHASE -> variants.stock + 10 (status = ACTIVE)
    PR->>FS: WRITE PHASE -> products.totalStockQuantity + 10 (status = ACTIVE nếu != DISABLED)
    PR->>FS: WRITE PHASE -> tạo inventory_logs/{logId} (type = STOCK_IN hoặc MANUAL_ADJUSTMENT)
```

#### B. Dữ liệu biến đổi thực tế từng bước

| Luồng | Thực thể / Doc ID | Dữ liệu trước | Dữ liệu sau khi thực thi |
|---|---|---|---|
| **5A. Chiến dịch thông báo** | `notification_campaigns/camp_tet_2027` | *(Chưa có)* | Tạo mới: `title = "Flash Sale Chạy Bộ — Giảm thêm 200K"`, `type = "PROMOTION"`, `targetType = "ALL"`, `status = "SENT"`, `createdBy = "uid_admin_01"`, `sentAt = now`. |
| | `notifications/camp_uid_minh_khach_01_camp_tet_2027` | *(Chưa có)* | Khi `uid_minh_khach_01` gọi `getUserNotifications()`, tạo đúng 1 document có Doc ID **`camp_uid_minh_khach_01_camp_tet_2027`**, `category = "CAMPAIGN"`, `referenceId = "camp_tet_2027"`, `referenceType = "PROMOTION"`, `isRead = false`. Mở lại màn hình lần thứ 2..N vẫn giữ nguyên đúng 1 bản ghi nhờ trùng khớp `notificationId`. |
| **5B. Nhập / Điều chỉnh kho** | `products/nike_pegasus_41_fd2722_102/variants/peg41_white_42` | `stock = 4`, `status = "ACTIVE"` | Sau `adjustVariantStockWithTransaction(..., deltaStock = +10)`: `stock = 14`, `status = "ACTIVE"`, `updatedAt = now`. *(Nếu biến thể đang `stock = 0, status = "OUT_OF_STOCK"`, tự động chuyển lại `status = "ACTIVE"`).* |
| | `products/nike_pegasus_41_fd2722_102` | `totalStockQuantity = 23` | `totalStockQuantity = 33`, `status = "ACTIVE"` (giữ nguyên `"DISABLED"` nếu sản phẩm đang bị ẩn). |
| | `inventory_logs/{logId}` | *(Chưa có)* | Tạo log: `type = "STOCK_IN"` *(nếu `deltaStock > 0`)* hoặc `"MANUAL_ADJUSTMENT"` *(nếu `deltaStock < 0`)*, `quantity = 10`, `previousStock = 4`, `newStock = 14`, `createdBy = "uid_admin_01"`. |

---

### 4.6. Kịch bản 6 — Khóa tài khoản thời gian thực `users.status = BLOCKED` & Tìm kiếm cục bộ SQLite `search_history`

#### A. Sơ đồ trình tự luồng bảo mật tức thì & tìm kiếm 0ms

```mermaid
sequenceDiagram
    actor A as Admin (AdminCustomerOpsScreen)
    participant FS as Cloud Firestore
    participant Rules as firestore.rules
    participant USM as UserSessionManager
    participant FCM as FcmTokenManager
    participant Auth as FirebaseAuth
    actor K as Thiết bị người dùng
    participant PM as ProductMapper (RAM)
    participant DB as SearchHistoryDatabase (SQLite)

    Note over A,K: Luồng 6A — Thu hồi phiên tức thì khi Admin khóa tài khoản (BLOCKED)
    A->>FS: Cập nhật users/{uid}.status = "BLOCKED", updatedAt = now
    FS-->>USM: addSnapshotListener bắn snapshot mới về tức thì
    USM->>USM: updatedUser.status.uppercase() == "BLOCKED" -> gọi signOut()
    USM->>USM: Đưa _currentUser = null, _sessionState = Guest, xóa badge/cart/favorite local
    USM->>FCM: clearTokenAndTopicsOnSignOut(oldUid) (chạy TRƯỚC Auth.signOut)
    FCM->>FS: Xóa fcmToken="" & arrayRemove khỏi users/{uid}.fcmTokens
    FCM->>FCM: Unsubscribe 3 topics (all_customers, role_support, role_admin)
    USM->>Auth: FirebaseAuth.signOut()
    K->>Rules: Mọi request ghi/đọc nhạy cảm tiếp theo đều bị isNotBlocked() từ chối PERMISSION_DENIED

    Note over K,DB: Luồng 6B — Tìm kiếm tiếng Việt không dấu & Lưu lịch sử SQLite 0ms
    PM->>PM: toProductModel() -> removeVietnameseAccents() tạo searchKeywords trên RAM
    K->>DB: Nhập từ khóa "giay chay bo" -> addSearchKeyword("giay chay bo")
    DB->>DB: INSERT OR REPLACE INTO search_history(keyword, searched_at)
    DB->>DB: DELETE ... WHERE keyword NOT IN (... ORDER BY searched_at DESC LIMIT 15)
    DB-->>K: Phát StateFlow<List<String>> tức thì 0ms (0 Firestore reads)
```

#### B. Dữ liệu biến đổi thực tế từng bước

| Luồng | Nơi lưu trữ | Trạng thái / Dữ liệu trước | Trạng thái / Dữ liệu sau |
|---|---|---|---|
| **6A. Khóa tài khoản tức thì** | `users/uid_minh_khach_01` (Firestore) | `status = "ACTIVE"`, `fcmToken = "fcm_tok_..."`, `fcmTokens = ["fcm_tok_..."]` | Bước 1 (Admin): `status = "BLOCKED"`. Bước 2 (`FcmTokenManager.clearTokenAndTopicsOnSignOut` chạy **trước** `Auth.signOut()` để thỏa rule `uid == userId`): `fcmToken = ""`, `fcmTokens = []`, `fcmUpdatedAt = now`, hủy topic `all_customers` tránh rò rỉ push. |
| | `UserSessionManager` (RAM Android) | `sessionState = Authenticated(user)` | Chuyển ngay về **`AppAuthSessionState.Guest`**, `CartRepository.resetBadgeCounts()`, `FavoriteRepository.clearFavoritesState()`, `NotificationRepository.updateUnreadCount(0)`. Đồng thời tại tầng `firestore.rules`, hàm `isNotBlocked()`, `isAdmin()` và `isSupportOrAdmin()` đều kiểm tra `status != "BLOCKED"` nên mọi thao tác từ thiết bị cũ (kể cả token cache) đều bị chặn. |
| **6B. Tìm kiếm cục bộ SQLite** | `ProductModel.searchKeywords` (RAM) | Tên gốc `"Nike Pegasus 41"`, `"Giày Chạy Bộ"` | `ProductMapper.toProductModel()` gọi `removeVietnameseAccents()` tạo chuỗi: `"nike pegasus 41 nike air jordan pegasus running giày chạy bộ ... giay chay bo ..."`, giúp gõ `"giay chay bo"` hay `"giày chạy bộ"` đều khớp tức thì. |
| | `solesense_search_history.db -> search_history` (SQLite) | 8 từ khóa seed mặc định (`LIMIT 15`) | `addSearchKeyword("giay chay bo")` thực thi `CONFLICT_REPLACE` với `searched_at = System.currentTimeMillis()`, sau đó chạy câu lệnh `DELETE ... NOT IN (SELECT keyword FROM search_history ORDER BY searched_at DESC LIMIT 15)` đảm bảo bảng luôn tối đa 15 dòng và cập nhật ngay `recentSearches` `StateFlow`. |


---

### 3.25. Tập hợp gốc `inventoryAudits` — Biên bản kiểm kê kho bất biến (Phân hệ 6)

- **Đường dẫn:** `inventoryAudits/{auditId}` (`auditCode` định dạng `KK-yyyyMMdd-HHmmss-xx`).
- **Mục đích:** Lưu trữ bất biến biên bản kiểm kê kho thực tế theo Cách A (chụp tồn từ `Source.SERVER` trên 4 phạm vi `ALL`, `BRAND`, `CATEGORY`, `LOW_STOCK` `<= 3` đôi/SKU; chốt nguyên tử `READ-before-WRITE` chia lô `<= 400` lệnh ghi theo sản phẩm cha, phát hiện xung đột đồng thời `TOCTOU`, ghi sổ cái `inventory_logs` với `type = "AUDIT_ADJUSTMENT"`).
- **Các trường chính:** `auditId`, `auditCode`, `scopeType`, `scopeFilterId`, `scopeLabel`, `autoBalanced`, `createdBy`, `createdByName`, `totalCheckedVariants`, `matchedCount`, `discrepancyCount`, `surplusCount`, `shortageCount`, `surplusPairs`, `shortagePairs`, `totalVarianceQty`, `totalVarianceValue`, `note`, `items: List<AuditItemSnapshot>`, `createdAt`.
- **Bảo mật `firestore.rules` (dòng 668–678):** Chỉ `ADMIN` được `read` và `create` (`createdBy == request.auth.uid`); khóa cứng `allow update, delete: if false;`.
