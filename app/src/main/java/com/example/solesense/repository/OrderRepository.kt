package com.example.solesense.repository

import com.example.solesense.model.catalog.InventoryLog
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.order.Order
import com.example.solesense.model.order.OrderItem
import com.example.solesense.model.order.Payment
import com.example.solesense.model.support.ReturnRequest
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

data class CreatedOrderResult(
    val order: Order,
    val payment: Payment?
)

data class CancelOrderOutcome(
    val orderStatus: String,
    val orderPaymentStatus: String,
    val paymentDocStatus: String,
    val refundAmount: Double,
    val shouldSetCompletedAt: Boolean
)

/**
 * Tập hợp các quy tắc nghiệp vụ thuần Kotlin (Pure Business Rules) cho Đơn hàng, Hoàn tiền VietQR,
 * Vòng đời Đổi/Trả hàng và Phân quyền RBAC — không phụ thuộc Android/Firebase runtime để kiểm thử JUnit trực tiếp.
 */
object OrderFlowRules {
    val NORMAL_ACTIVE_ORDER_STATUSES = setOf(
        "AWAITING_PAYMENT",
        "PENDING",
        "CONFIRMED",
        "PACKING",
        "SHIPPING",
        "IN_DELIVERY"
    )

    val ACTIVE_RETURN_ORDER_STATUSES = setOf(
        "RETURN_REQUESTED",
        "RETURN_APPROVED",
        "RETURN_PROCESSING",
        "EXCHANGE_SHIPPING"
    )

    val ACTIVE_RETURN_REQUEST_STATUSES = setOf(
        "PENDING",
        "APPROVED",
        "ITEM_RECEIVED",
        "EXCHANGE_SHIPPING"
    )

    val TERMINAL_ORDER_STATUSES = setOf(
        "DELIVERED",
        "COMPLETED",
        "EXCHANGED",
        "RETURNED",
        "CANCELLED"
    )

    /**
     * Phân loại đơn hàng thuộc Tab "Đang xử lý" (ACTIVE):
     * 1. Đơn đang xử lý / vận chuyển thông thường
     * 2. Đơn đang có yêu cầu Đổi / Trả hàng chưa kết thúc (trên Order hoặc ReturnRequest đối chiếu)
     * 3. Đơn VietQR đã thanh toán bị hủy nhưng đang chờ Admin hoàn tiền (CANCELLED + REFUND_PENDING)
     */
    fun isOrderInActiveTab(order: Order, returnRequest: ReturnRequest? = null): Boolean {
        val statusUpper = order.orderStatus.trim().uppercase()
        val paymentUpper = order.paymentStatus.trim().uppercase()
        val orderReturnUpper = order.returnStatus?.trim()?.uppercase().orEmpty()
        val reqStatusUpper = returnRequest?.status?.trim()?.uppercase().orEmpty()

        if (statusUpper in NORMAL_ACTIVE_ORDER_STATUSES) return true
        if (statusUpper in ACTIVE_RETURN_ORDER_STATUSES) return true
        if (orderReturnUpper in ACTIVE_RETURN_REQUEST_STATUSES) return true
        if (reqStatusUpper in ACTIVE_RETURN_REQUEST_STATUSES) return true
        if (statusUpper == "CANCELLED" && paymentUpper == "REFUND_PENDING") return true

        return false
    }

    /**
     * Phân loại đơn hàng thuộc Tab "Hoàn thành" (COMPLETED):
     * Loại trừ hoàn toàn các đơn đang ở Tab ACTIVE để không bao giờ trùng lặp hoặc thất lạc đơn.
     */
    fun isOrderInCompletedTab(order: Order, returnRequest: ReturnRequest? = null): Boolean {
        if (isOrderInActiveTab(order, returnRequest)) return false
        return order.orderStatus.trim().uppercase() in TERMINAL_ORDER_STATUSES
    }

    /**
     * Điều kiện cho phép hiển thị nút "Yêu cầu Đổi size / Trả hàng":
     * Chỉ cho phép khi đơn ở trạng thái DELIVERED / COMPLETED VÀ chưa từng tồn tại bất kỳ yêu cầu Đổi/Trả nào
     * (kể cả PENDING, APPROVED, ITEM_RECEIVED, EXCHANGE_SHIPPING, COMPLETED hoặc REJECTED để chống spam).
     */
    fun canSubmitReturnRequest(order: Order, returnRequest: ReturnRequest? = null): Boolean {
        val statusUpper = order.orderStatus.trim().uppercase()
        if (statusUpper !in setOf("DELIVERED", "COMPLETED")) return false
        if (returnRequest != null) return false
        if (!order.activeReturnId.isNullOrBlank()) return false
        if (!order.returnStatus.isNullOrBlank()) return false
        return true
    }

    /**
     * Kiểm tra điều kiện hủy đơn:
     * - Khách hàng: PENDING, AWAITING_PAYMENT, CONFIRMED (trước khi đóng gói/giao hàng)
     * - Admin: tối đa tới PACKING (trước khi bàn giao vận chuyển SHIPPING)
     */
    fun canCancelOrder(orderStatus: String, isAdminOverride: Boolean): Boolean {
        val st = orderStatus.trim().uppercase()
        val allowed = if (isAdminOverride) {
            setOf("PENDING", "AWAITING_PAYMENT", "CONFIRMED", "PACKING")
        } else {
            setOf("PENDING", "AWAITING_PAYMENT", "CONFIRMED")
        }
        return st in allowed
    }

    /**
     * Xác định đơn hủy đã thu tiền thật hay chưa (cần chuyển sang REFUND_PENDING thay vì kết thúc ngay).
     */
    fun isPaidOrderRequiringRefundOnCancel(
        paymentMethod: String,
        paymentStatus: String,
        paymentDocStatus: String? = null
    ): Boolean {
        val paidSet = setOf("SUCCESS", "PAID")
        val pStat = paymentStatus.trim().uppercase()
        val docStat = paymentDocStatus?.trim()?.uppercase().orEmpty()
        return pStat in paidSet || (paymentMethod.trim().uppercase() == "QR_CODE" && docStat in paidSet)
    }

    /**
     * Kết quả chuyển trạng thái nguyên tử khi hủy đơn hàng (tách biệt rõ QR chưa thanh toán vs QR đã thanh toán).
     */
    fun resolveCancelOutcome(
        paymentMethod: String,
        paymentStatus: String,
        totalAmount: Double,
        paymentDocStatus: String? = null
    ): CancelOrderOutcome {
        return if (isPaidOrderRequiringRefundOnCancel(paymentMethod, paymentStatus, paymentDocStatus)) {
            CancelOrderOutcome(
                orderStatus = "CANCELLED",
                orderPaymentStatus = "REFUND_PENDING",
                paymentDocStatus = "REFUND_PENDING",
                refundAmount = totalAmount.coerceAtLeast(0.0),
                shouldSetCompletedAt = false
            )
        } else {
            CancelOrderOutcome(
                orderStatus = "CANCELLED",
                orderPaymentStatus = "CANCELLED",
                paymentDocStatus = "CANCELLED",
                refundAmount = 0.0,
                shouldSetCompletedAt = true
            )
        }
    }

    // --- RBAC Rules ---
    fun canManageUsers(role: String?): Boolean = role?.trim()?.uppercase() == "ADMIN"

    fun canConfirmFinancialRefund(role: String?): Boolean = role?.trim()?.uppercase() == "ADMIN"

    fun canHandleReturnOps(role: String?): Boolean =
        role?.trim()?.uppercase() in setOf("ADMIN", "SUPPORT")

    fun canChangeUserRole(
        actorRole: String?,
        actorUid: String,
        targetUid: String,
        targetNewRole: String
    ): Boolean {
        if (!canManageUsers(actorRole)) return false
        if (actorUid.isBlank() || targetUid.isBlank()) return false
        val normalizedTargetRole = targetNewRole.trim().uppercase()
        if (normalizedTargetRole !in setOf("CUSTOMER", "SUPPORT", "ADMIN")) return false
        // Admin tuyệt đối không được tự hạ quyền chính mình
        if (actorUid == targetUid && normalizedTargetRole != "ADMIN") return false
        return true
    }

    fun canToggleUserLock(
        actorRole: String?,
        actorUid: String,
        targetUid: String
    ): Boolean {
        if (!canManageUsers(actorRole)) return false
        if (actorUid.isBlank() || targetUid.isBlank()) return false
        // Admin tuyệt đối không được tự khóa tài khoản của chính mình
        return actorUid != targetUid
    }

    fun resolveSafeCustomerOpsTab(role: String?, requestedTab: String): String {
        val req = requestedTab.trim().uppercase()
        return if (canManageUsers(role)) {
            if (req in setOf("USERS", "REVIEWS", "RETURNS")) req else "USERS"
        } else {
            if (req in setOf("REVIEWS", "RETURNS")) req else "RETURNS"
        }
    }

    // --- Phân loại Đơn lẻ vs Đơn gộp & Ngày hoàn tất ---
    fun isGroupOrder(items: List<OrderItem>): Boolean = items.size > 1

    fun matchesCompletedBundleFilter(items: List<OrderItem>, filterCode: String): Boolean {
        return when (filterCode.trim().uppercase()) {
            "SINGLE" -> !isGroupOrder(items)
            "GROUP" -> isGroupOrder(items)
            else -> true
        }
    }

    fun getOrderBundleBadgeText(items: List<OrderItem>): String {
        return if (isGroupOrder(items)) {
            "Đơn gộp (${items.size} sản phẩm)"
        } else {
            "Đơn lẻ"
        }
    }

    fun formatDateDdMmYyyy(date: Date): String {
        val sdf = SimpleDateFormat("dd/MM/yyyy", Locale("vi", "VN"))
        return sdf.format(date)
    }

    fun formatCompletedOrderDateLabel(order: Order): String {
        val effectiveDate = (order.completedAt ?: order.refundedAt ?: order.updatedAt).toDate()
        val dateText = formatDateDdMmYyyy(effectiveDate)
        val st = order.orderStatus.trim().uppercase()
        val pay = order.paymentStatus.trim().uppercase()
        return when {
            st == "RETURNED" -> "Đã hoàn tiền: $dateText"
            st == "EXCHANGED" -> "Đã đổi hàng: $dateText"
            st == "CANCELLED" && pay == "REFUNDED" -> "Đã hoàn tiền: $dateText"
            st == "CANCELLED" -> "Đã hủy: $dateText"
            else -> "Hoàn thành: $dateText"
        }
    }
}

/**
 * Repository chịu trách nhiệm quản lý toàn bộ vòng đời Đơn hàng (Order), Thanh toán VietQR (Payment)
 * và Biến động tồn kho (InventoryLog) trên Cloud Firestore.
 *
 * Các quyết định kỹ thuật quan trọng:
 * 1. Mọi thao tác đặt hàng, duyệt thanh toán QR và hủy đơn đều thực thi bên trong Firestore Transaction
 *    (tuân thủ quy tắc tất cả lệnh READ thực hiện trước lệnh WRITE) nhằm chống Race Condition khi nhiều
 *    khách hàng đặt mua cùng một biến thể giày cuối cùng hoặc cùng sử dụng một mã giảm giá.
 * 2. Cơ chế giữ hàng tạm thời 5 phút (300 giây) cho đơn VietQR: tồn kho biến thể được trừ ngay khi tạo đơn
 *    và lượt dùng Voucher được đưa vào `reservedCount`. Nếu quá 5 phút chưa thanh toán, tồn kho và lượt giữ
 *    voucher được giải phóng nguyên tử.
 * 3. Đảm bảo tính lũy đẳng (Idempotency) khi xác nhận hoặc hủy đơn, ngăn chặn cộng/trừ tồn kho hoặc
 *    lượt dùng voucher hai lần khi có xung đột giữa sự kiện hết hạn phía Client và thao tác duyệt phía Admin.
 */
class OrderRepository {
    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    companion object {
        const val QR_HOLD_DURATION_SECONDS = 300L // Giữ đơn 5 phút (300 giây)
        private const val VIETQR_BANK_ID = "MB"
        private const val VIETQR_ACCOUNT_NO = "0336281812"
        private const val VIETQR_ACCOUNT_NAME = "SOLESENSE STORE"
    }

    private fun getCurrentUserId(): String {
        return auth.currentUser?.uid
            ?: com.example.solesense.utils.UserSessionManager.getActiveUserId()
            ?: ""
    }

    /**
     * Tạo đơn hàng bằng Firestore Transaction:
     * 1. Đọc & khóa kiểm tra tồn kho (`stock >= quantity`) và trạng thái kinh doanh (`status != DISABLED`)
     *    của từng biến thể cùng sản phẩm cha -> chống Race Condition khi 2 người tranh nhau 1 đôi giày cuối.
     * 2. Trừ ngay tồn kho (kể cả COD lẫn QR Code để khóa giữ hàng 5 phút cho người đặt).
     * 3. Kiểm tra lại hiệu lực Voucher trong Transaction và tăng `usedCount` (COD) hoặc `reservedCount` (QR).
     * 4. Lưu Order + OrderItem (Snapshot giá & tên) + Payment (với mã VietQR & `expiresAt = +5 phút`) + InventoryLog.
     */
    suspend fun createOrderWithTransaction(
        items: List<OrderItem>,
        subtotal: Double,
        shippingFee: Double,
        voucherId: String?,
        discount: Double,
        totalAmount: Double,
        receiverName: String,
        receiverPhone: String,
        shippingAddress: String,
        note: String?,
        paymentMethod: String
    ): Result<CreatedOrderResult> {
        val userId = getCurrentUserId()
        if (userId.isBlank()) {
            return Result.failure(IllegalStateException("Vui lòng đăng nhập để đặt hàng!"))
        }

        val lowStockAlerts = mutableListOf<Triple<String, String, Int>>() // productId, "productName (variant)", newStock
        var exhaustedVoucherAlert: Triple<String, String, Int>? = null // voucherId, code, usageLimit

        return try {
            val result = db.runTransaction { transaction ->
                lowStockAlerts.clear()
                exhaustedVoucherAlert = null
                val now = Timestamp.now()
                val orderCode = "SOLE${Random.nextInt(10000, 99999)}"

                // BƯỚC 1: Đọc toàn bộ biến thể VÀ sản phẩm cha trong đơn hàng trước (Firestore bắt buộc mọi lệnh READ phải chạy trước lệnh WRITE)
                val variantSnapshots = items.map { item ->
                    val variantRef = db.collection("products")
                        .document(item.productId)
                        .collection("variants")
                        .document(item.variantId)
                    val snap = transaction.get(variantRef)
                    Triple(item, variantRef, snap)
                }

                val distinctProductIds = items.map { it.productId }.filter { it.isNotBlank() }.distinct()
                val productSnapshots = distinctProductIds.associateWith { pid ->
                    val pRef = db.collection("products").document(pid)
                    Pair(pRef, transaction.get(pRef))
                }

                val voucherRef = if (!voucherId.isNullOrBlank()) {
                    db.collection("vouchers").document(voucherId)
                } else null
                val voucherSnap = voucherRef?.let { transaction.get(it) }

                // BƯỚC 2: Kiểm tra trạng thái kinh doanh & tồn kho từng biến thể (Chống tranh chấp Race Condition)
                variantSnapshots.forEach { (item, _, snap) ->
                    val parentSnap = productSnapshots[item.productId]?.second
                    if (parentSnap != null && parentSnap.exists() &&
                        parentSnap.getString("status")?.uppercase() == "DISABLED"
                    ) {
                        throw IllegalStateException("Sản phẩm ${item.productName} hiện đã ngừng kinh doanh!")
                    }
                    if (!snap.exists()) {
                        throw IllegalStateException("Biến thể ${item.productName} (Size ${item.size}) không tồn tại trên hệ thống!")
                    }
                    val variant = snap.toObject(Variant::class.java)
                        ?: throw IllegalStateException("Không đọc được dữ liệu biến thể ${item.productName}")

                    if (variant.status.uppercase() == "DISABLED") {
                        throw IllegalStateException("Phiên bản ${item.productName} (${item.color} - Size ${item.size}) hiện đã ngừng kinh doanh!")
                    }
                    if (variant.stock < item.quantity) {
                        if (variant.stock <= 0) {
                            throw IllegalStateException("Rất tiếc! ${item.productName} (Size ${item.size} - ${item.color}) vừa hết hàng!")
                        } else {
                            throw IllegalStateException("Sản phẩm ${item.productName} (Size ${item.size}) chỉ còn ${variant.stock} đôi trong kho!")
                        }
                    }
                }

                // BƯỚC 3: Trừ tồn kho biến thể, cộng soldCount biến thể, đồng bộ totalStockQuantity & totalSoldCount & status trên Product cha, và ghi InventoryLog
                variantSnapshots.forEach { (item, variantRef, snap) ->
                    val currentStock = snap.getLong("stock")?.toInt() ?: 0
                    val currentVariantSold = snap.getLong("soldCount")?.toInt() ?: 0
                    val newStock = currentStock - item.quantity
                    val newStatus = if (newStock <= 0) "OUT_OF_STOCK" else "ACTIVE"
                    if (newStock <= 0 || (currentStock > 5 && newStock <= 5)) {
                        lowStockAlerts.add(
                            Triple(
                                item.productId,
                                "${item.productName} (${item.color} - Size ${item.size})",
                                newStock
                            )
                        )
                    }

                    transaction.update(
                        variantRef,
                        mapOf(
                            "stock" to newStock,
                            "soldCount" to (currentVariantSold + item.quantity),
                            "status" to newStatus,
                            "updatedAt" to now
                        )
                    )

                    val logRef = db.collection("inventory_logs").document()
                    val log = InventoryLog(
                        logId = logRef.id,
                        variantId = item.variantId,
                        productId = item.productId,
                        type = "SALE",
                        quantity = -item.quantity,
                        previousStock = currentStock,
                        newStock = newStock,
                        reason = if (paymentMethod == "QR_CODE") {
                            "Giữ hàng 5 phút chờ thanh toán QR đơn #$orderCode"
                        } else {
                            "Khách đặt đơn COD #$orderCode"
                        },
                        createdBy = userId,
                        createdAt = now
                    )
                    transaction.set(logRef, log)
                }

                // Đồng bộ totalStockQuantity, totalSoldCount và status trên document products/{productId} cha
                val qtyByProduct = items.groupBy { it.productId }.mapValues { entry -> entry.value.sumOf { it.quantity } }
                qtyByProduct.forEach { (pid, totalPurchasedQty) ->
                    val pair = productSnapshots[pid]
                    if (pair != null && pair.second.exists()) {
                        val (pRef, pSnap) = pair
                        val currentTotalStock = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
                        val currentTotalSold = pSnap.getLong("totalSoldCount")?.toInt() ?: 0
                        val currentParentStatus = pSnap.getString("status") ?: "ACTIVE"
                        val newTotalStock = (currentTotalStock - totalPurchasedQty).coerceAtLeast(0)
                        val newTotalSold = currentTotalSold + totalPurchasedQty
                        val newParentStatus = when {
                            currentParentStatus == "DISABLED" -> "DISABLED"
                            newTotalStock <= 0 -> "OUT_OF_STOCK"
                            else -> "ACTIVE"
                        }
                        transaction.update(
                            pRef,
                            mapOf(
                                "totalStockQuantity" to newTotalStock,
                                "totalSoldCount" to newTotalSold,
                                "status" to newParentStatus,
                                "updatedAt" to now
                            )
                        )
                    }
                }

                // BƯỚC 4: Kiểm tra nguyên tử điều kiện Voucher trong Transaction & Tăng lượt dùng (COD) hoặc Tạm giữ chỗ (QR_CODE)
                val isQr = paymentMethod == "QR_CODE"
                if (voucherRef != null && voucherSnap != null && voucherSnap.exists()) {
                    val isEnabled = voucherSnap.getBoolean("isEnabled") ?: true
                    val startAt = voucherSnap.getTimestamp("startAt")
                    val endAt = voucherSnap.getTimestamp("endAt")
                    val usageLimit = voucherSnap.getLong("usageLimit")?.toInt() ?: 0
                    val usedCount = voucherSnap.getLong("usedCount")?.toInt() ?: 0
                    val reservedCount = voucherSnap.getLong("reservedCount")?.toInt() ?: 0

                    if (!isEnabled) {
                        throw IllegalStateException("Mã giảm giá vừa bị tạm ngưng hiệu lực!")
                    }
                    if (startAt != null && now.seconds < startAt.seconds) {
                        throw IllegalStateException("Mã giảm giá chưa đến thời gian bắt đầu!")
                    }
                    if (endAt != null && now.seconds > endAt.seconds) {
                        throw IllegalStateException("Mã giảm giá vừa hết hạn sử dụng!")
                    }
                    if (usageLimit > 0 && (usedCount + reservedCount) >= usageLimit) {
                        throw IllegalStateException("Rất tiếc! Mã giảm giá này vừa hết lượt sử dụng!")
                    }

                    if (isQr) {
                        transaction.update(voucherRef, "reservedCount", reservedCount + 1)
                    } else {
                        transaction.update(voucherRef, "usedCount", usedCount + 1)
                    }
                    if (usageLimit > 0 && (usedCount + reservedCount + 1) >= usageLimit) {
                        val vCode = voucherSnap.getString("code") ?: voucherId.orEmpty()
                        exhaustedVoucherAlert = Triple(voucherId.orEmpty(), vCode, usageLimit)
                    }
                }

                // BƯỚC 5: Tạo Order và Subcollection items (Snapshot)
                val orderRef = db.collection("orders").document()
                val order = Order(
                    orderId = orderRef.id,
                    orderCode = orderCode,
                    userId = userId,
                    subtotal = subtotal,
                    shippingFee = shippingFee,
                    voucherId = voucherId,
                    discount = discount,
                    totalAmount = totalAmount,
                    currency = "VND",
                    receiverName = receiverName,
                    receiverPhone = receiverPhone,
                    shippingAddress = shippingAddress,
                    note = note?.ifBlank { null },
                    paymentMethod = paymentMethod,
                    paymentStatus = "PENDING",
                    orderStatus = if (isQr) "AWAITING_PAYMENT" else "PENDING",
                    createdAt = now,
                    updatedAt = now
                )
                transaction.set(orderRef, order)

                items.forEach { item ->
                    val itemRef = orderRef.collection("items").document()
                    val snapshotItem = item.copy(
                        itemId = itemRef.id,
                        subtotal = item.unitPrice * item.quantity
                    )
                    transaction.set(itemRef, snapshotItem)
                }

                // BƯỚC 6: Nếu là QR_CODE, tạo bản ghi Payment với hạn 5 phút & link VietQR
                val payment = if (isQr) {
                    val paymentRef = db.collection("payments").document()
                    val expiresAt = Timestamp(Date(now.toDate().time + QR_HOLD_DURATION_SECONDS * 1000))
                    val encodedInfo = URLEncoder.encode("THANH TOAN $orderCode", "UTF-8")
                    val encodedName = URLEncoder.encode(VIETQR_ACCOUNT_NAME, "UTF-8")
                    val qrUrl = "https://img.vietqr.io/image/$VIETQR_BANK_ID-$VIETQR_ACCOUNT_NO-compact2.png?amount=${totalAmount.toLong()}&addInfo=$encodedInfo&accountName=$encodedName"

                    val newPayment = Payment(
                        paymentId = paymentRef.id,
                        orderId = orderRef.id,
                        userId = userId,
                        provider = "VIETQR",
                        amount = totalAmount,
                        status = "PENDING",
                        transactionRef = orderCode,
                        qrCodeUrl = qrUrl,
                        expiresAt = expiresAt,
                        createdAt = now,
                        updatedAt = now
                    )
                    transaction.set(paymentRef, newPayment)
                    newPayment
                } else null

                CreatedOrderResult(order = order, payment = payment)
            }.await()

            // Sau khi Transaction đặt hàng thành công, bắn cảnh báo kho / voucher cho Admin (không làm chậm/hỏng luồng chính)
            if (lowStockAlerts.isNotEmpty() || exhaustedVoucherAlert != null) {
                try {
                    val notifRepo = NotificationRepository()
                    lowStockAlerts.forEach { (pid, label, rem) ->
                        val parts = label.split(" (", limit = 2)
                        val pName = parts.firstOrNull().orEmpty()
                        val vLabel = parts.getOrNull(1)?.removeSuffix(")").orEmpty()
                        notifRepo.notifyLowStockAlertToAdmin(
                            productId = pid,
                            productName = pName,
                            variantLabel = vLabel,
                            remainingStock = rem
                        )
                    }
                    exhaustedVoucherAlert?.let { (vid, vCode, limit) ->
                        notifRepo.notifyVoucherExhaustedToAdmin(
                            voucherId = vid,
                            voucherCode = vCode,
                            usageLimit = limit
                        )
                    }
                } catch (_: Exception) {}
            }

            Result.success(result)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Xác nhận thanh toán QR thành công (Trong thời hạn 5 phút) — Idempotent (chống gọi lặp 2 lần)
     */
    suspend fun confirmQrPayment(orderId: String, paymentId: String): Result<Unit> {
        return try {
            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val paymentRef = db.collection("payments").document(paymentId)
                val orderRef = db.collection("orders").document(orderId)

                // READ PHASE (Tất cả lệnh get phải thực hiện trước update)
                val paymentSnap = transaction.get(paymentRef)
                val orderSnap = transaction.get(orderRef)
                val voucherId = orderSnap.getString("voucherId")
                val voucherRef = if (!voucherId.isNullOrBlank()) db.collection("vouchers").document(voucherId) else null
                val vSnap = voucherRef?.let { transaction.get(it) }

                val expiresAt = paymentSnap.getTimestamp("expiresAt")
                val currentStatus = (paymentSnap.getString("status") ?: "PENDING").uppercase()
                val currentPaymentStatus = (orderSnap.getString("paymentStatus") ?: "PENDING").uppercase()
                val currentOrderStatus = (orderSnap.getString("orderStatus") ?: "PENDING").uppercase()

                // Chống gọi lặp (Idempotency)
                if (currentStatus == "SUCCESS" || currentPaymentStatus == "SUCCESS" || currentPaymentStatus == "PAID") {
                    return@runTransaction
                }

                // Không cho phép xác nhận thanh toán nếu đơn hàng đã bị hủy và hoàn kho trước đó
                if (currentOrderStatus == "CANCELLED") {
                    throw IllegalStateException("Đơn hàng này đã bị hủy và hoàn kho, không thể xác nhận thanh toán!")
                }

                if (currentStatus == "EXPIRED" || (expiresAt != null && now.seconds > expiresAt.seconds)) {
                    throw IllegalStateException("Phiên thanh toán QR đã hết hạn 5 phút!")
                }

                // WRITE PHASE
                transaction.update(
                    paymentRef,
                    mapOf(
                        "status" to "SUCCESS",
                        "paidAt" to now,
                        "updatedAt" to now
                    )
                )
                transaction.update(
                    orderRef,
                    mapOf(
                        "paymentStatus" to "SUCCESS",
                        "orderStatus" to "CONFIRMED",
                        "updatedAt" to now
                    )
                )

                // Chuyển voucher từ giữ chỗ (reservedCount) sang đã dùng thành công (usedCount)
                if (voucherRef != null && vSnap != null && vSnap.exists()) {
                    val reservedCount = (vSnap.getLong("reservedCount")?.toInt() ?: 1) - 1
                    val usedCount = (vSnap.getLong("usedCount")?.toInt() ?: 0) + 1
                    transaction.update(
                        voucherRef,
                        mapOf(
                            "reservedCount" to reservedCount.coerceAtLeast(0),
                            "usedCount" to usedCount
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Admin xác nhận thanh toán VietQR & duyệt đơn:
     * Đồng bộ cả collection `payments` (status = SUCCESS) lẫn `orders` (paymentStatus = SUCCESS, orderStatus = CONFIRMED),
     * chuyển voucher từ reservedCount -> usedCount và ghi lịch sử voucherUsages của khách.
     */
    suspend fun adminConfirmQrPaymentAndOrder(orderId: String): Result<Unit> {
        return try {
            val paymentQuery = db.collection("payments")
                .whereEqualTo("orderId", orderId)
                .get()
                .await()
            val paymentDoc = paymentQuery.documents.firstOrNull()

            var orderUserId = ""
            var usedVoucherId = ""
            var usedVoucherCode = ""
            var orderDiscount = 0.0

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }
                orderUserId = orderSnap.getString("userId") ?: ""
                orderDiscount = orderSnap.getDouble("discount") ?: 0.0
                val currentPaymentStatus = (orderSnap.getString("paymentStatus") ?: "PENDING").uppercase()
                val currentOrderStatus = (orderSnap.getString("orderStatus") ?: "PENDING").uppercase()
                if (currentOrderStatus == "CANCELLED") {
                    throw IllegalStateException("Đơn hàng này đã bị hủy và hoàn kho, không thể xác nhận thanh toán!")
                }
                val voucherId = orderSnap.getString("voucherId")
                usedVoucherId = voucherId ?: ""

                val voucherRef = if (!voucherId.isNullOrBlank()) db.collection("vouchers").document(voucherId) else null
                val vSnap = voucherRef?.let { transaction.get(it) }
                if (vSnap != null && vSnap.exists()) {
                    usedVoucherCode = vSnap.getString("code") ?: ""
                }

                val paymentRef = paymentDoc?.reference
                val pSnap = paymentRef?.let { transaction.get(it) }

                if (paymentRef != null && pSnap != null && pSnap.exists()) {
                    transaction.update(
                        paymentRef,
                        mapOf(
                            "status" to "SUCCESS",
                            "paidAt" to now,
                            "updatedAt" to now
                        )
                    )
                }

                transaction.update(
                    orderRef,
                    mapOf(
                        "paymentStatus" to "SUCCESS",
                        "orderStatus" to "CONFIRMED",
                        "updatedAt" to now
                    )
                )

                // Nếu trước đó đơn chưa xác nhận thanh toán và có dùng voucher QR, chuyển từ reserved -> used
                if (currentPaymentStatus != "SUCCESS" && currentPaymentStatus != "PAID" &&
                    voucherRef != null && vSnap != null && vSnap.exists()
                ) {
                    val reservedCount = (vSnap.getLong("reservedCount")?.toInt() ?: 1) - 1
                    val usedCount = (vSnap.getLong("usedCount")?.toInt() ?: 0) + 1
                    transaction.update(
                        voucherRef,
                        mapOf(
                            "reservedCount" to reservedCount.coerceAtLeast(0),
                            "usedCount" to usedCount
                        )
                    )
                }
            }.await()

            if (orderUserId.isNotBlank() && usedVoucherId.isNotBlank()) {
                try {
                    VoucherRepository().recordVoucherUsage(
                        userId = orderUserId,
                        voucherId = usedVoucherId,
                        code = usedVoucherCode.ifBlank { usedVoucherId },
                        orderId = orderId,
                        discountAmount = orderDiscount
                    )
                } catch (_: Exception) {}
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Hủy hoặc Hết hạn giữ đơn 5 phút -> Tự động hoàn trả lại tồn kho (Release Stock) & đồng bộ Product cha
     */
    suspend fun cancelOrExpireQrOrder(
        orderId: String,
        paymentId: String,
        items: List<OrderItem>,
        reason: String = "Quá hạn giữ đơn thanh toán QR (5 phút)"
    ): Result<Unit> {
        val userId = getCurrentUserId()
        return try {
            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val paymentRef = db.collection("payments").document(paymentId)

                // READ PHASE
                val orderSnap = transaction.get(orderRef)
                val paymentSnap = transaction.get(paymentRef)
                val currentOrderStatus = (orderSnap.getString("orderStatus") ?: "").uppercase()
                val currentPaymentStatus = (orderSnap.getString("paymentStatus") ?: "").uppercase()
                val currentPaymentDocStatus = (paymentSnap.getString("status") ?: "").uppercase()

                // Nếu đơn hàng đã hủy, hoặc ĐÃ ĐƯỢC THANH TOÁN / XÁC NHẬN (ví dụ Admin vừa duyệt khi máy khách tắt màn hình),
                // tuyệt đối KHÔNG hủy đơn và KHÔNG hoàn kho!
                if (currentOrderStatus == "CANCELLED" ||
                    currentPaymentStatus == "SUCCESS" ||
                    currentPaymentStatus == "PAID" ||
                    currentPaymentDocStatus == "SUCCESS" ||
                    currentOrderStatus in setOf("CONFIRMED", "PACKING", "SHIPPING", "IN_DELIVERY", "DELIVERED", "COMPLETED")
                ) {
                    return@runTransaction
                }

                val voucherId = orderSnap.getString("voucherId")
                val voucherRef = if (!voucherId.isNullOrBlank()) db.collection("vouchers").document(voucherId) else null
                val vSnap = voucherRef?.let { transaction.get(it) }

                val variantSnaps = items.map { item ->
                    val ref = db.collection("products")
                        .document(item.productId)
                        .collection("variants")
                        .document(item.variantId)
                    Triple(item, ref, transaction.get(ref))
                }

                val distinctProductIds = items.map { it.productId }.filter { it.isNotBlank() }.distinct()
                val productSnapshots = distinctProductIds.associateWith { pid ->
                    val pRef = db.collection("products").document(pid)
                    Pair(pRef, transaction.get(pRef))
                }

                // WRITE PHASE: Cộng trả lại tồn kho và trừ lại soldCount cho từng biến thể
                variantSnaps.forEach { (item, ref, snap) ->
                    if (snap.exists()) {
                        val currentStock = snap.getLong("stock")?.toInt() ?: 0
                        val currentSold = snap.getLong("soldCount")?.toInt() ?: 0
                        val restoredStock = currentStock + item.quantity
                        transaction.update(
                            ref,
                            mapOf(
                                "stock" to restoredStock,
                                "soldCount" to (currentSold - item.quantity).coerceAtLeast(0),
                                "status" to if (restoredStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                                "updatedAt" to now
                            )
                        )

                        val logRef = db.collection("inventory_logs").document()
                        val log = InventoryLog(
                            logId = logRef.id,
                            variantId = item.variantId,
                            productId = item.productId,
                            type = "RETURN",
                            quantity = item.quantity,
                            previousStock = currentStock,
                            newStock = restoredStock,
                            reason = reason,
                            createdBy = userId,
                            createdAt = now
                        )
                        transaction.set(logRef, log)
                    }
                }

                // Hoàn lại totalStockQuantity, trừ lại totalSoldCount và mở lại status = ACTIVE trên Product cha
                val qtyByProduct = items.groupBy { it.productId }.mapValues { entry -> entry.value.sumOf { it.quantity } }
                qtyByProduct.forEach { (pid, totalReturnedQty) ->
                    val pair = productSnapshots[pid]
                    if (pair != null && pair.second.exists()) {
                        val (pRef, pSnap) = pair
                        val currentTotalStock = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
                        val currentTotalSold = pSnap.getLong("totalSoldCount")?.toInt() ?: 0
                        val currentParentStatus = pSnap.getString("status") ?: "ACTIVE"
                        val restoredTotalStock = currentTotalStock + totalReturnedQty
                        val newParentStatus = when {
                            currentParentStatus == "DISABLED" -> "DISABLED"
                            restoredTotalStock > 0 -> "ACTIVE"
                            else -> "OUT_OF_STOCK"
                        }
                        transaction.update(
                            pRef,
                            mapOf(
                                "totalStockQuantity" to restoredTotalStock,
                                "totalSoldCount" to (currentTotalSold - totalReturnedQty).coerceAtLeast(0),
                                "status" to newParentStatus,
                                "updatedAt" to now
                            )
                        )
                    }
                }

                transaction.update(
                    paymentRef,
                    mapOf(
                        "status" to "EXPIRED",
                        "updatedAt" to now
                    )
                )

                transaction.update(
                    orderRef,
                    mapOf(
                        "paymentStatus" to "FAILED",
                        "orderStatus" to "CANCELLED",
                        "cancelReason" to reason,
                        "completedAt" to now,
                        "updatedAt" to now
                    )
                )

                // Giải phóng lượt giữ chỗ voucher (nếu đơn có dùng voucher)
                if (voucherRef != null && vSnap != null && vSnap.exists()) {
                    val reservedCount = (vSnap.getLong("reservedCount")?.toInt() ?: 1) - 1
                    transaction.update(voucherRef, "reservedCount", reservedCount.coerceAtLeast(0))
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lấy danh sách toàn bộ đơn hàng kèm danh sách mặt hàng (OrderItem) của một người dùng
     */
    suspend fun getUserOrdersWithItems(userId: String = getCurrentUserId()): Result<List<Pair<Order, List<OrderItem>>>> {
        if (userId.isBlank()) return Result.success(emptyList())
        return try {
            val ordersSnap = db.collection("orders")
                .whereEqualTo("userId", userId)
                .get()
                .await()
            val orders = ordersSnap.documents.mapNotNull { doc ->
                doc.toObject(Order::class.java)?.copy(orderId = doc.id)
            }.sortedByDescending { it.createdAt.seconds }

            val resultList = mutableListOf<Pair<Order, List<OrderItem>>>()
            for (order in orders) {
                val itemsSnap = db.collection("orders")
                    .document(order.orderId)
                    .collection("items")
                    .get()
                    .await()
                val items = itemsSnap.toObjects(OrderItem::class.java)
                resultList.add(Pair(order, items))
            }
            Result.success(resultList)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lấy chi tiết 1 đơn hàng và danh sách items theo orderId
     */
    suspend fun getOrderDetailWithItems(orderId: String): Result<Pair<Order, List<OrderItem>>> {
        return try {
            val orderSnap = db.collection("orders").document(orderId).get().await()
            val order = orderSnap.toObject(Order::class.java)?.copy(orderId = orderSnap.id)
                ?: return Result.failure(IllegalStateException("Không tìm thấy đơn hàng"))
            val itemsSnap = db.collection("orders").document(orderId).collection("items").get().await()
            val items = itemsSnap.toObjects(OrderItem::class.java)
            Result.success(Pair(order, items))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Khách hàng hoặc Admin hủy đơn hàng -> Hoàn kho biến thể + Product cha + Hoàn lượt Voucher + Ghi InventoryLog.
     * Phân tách nguyên tử giữa:
     * - Đơn chưa thanh toán (COD / QR chưa chuyển khoản): CANCELLED + completedAt = now (kết thúc ngay).
     * - Đơn VietQR đã thanh toán (SUCCESS / PAID): CANCELLED + paymentStatus = REFUND_PENDING, payments.status = REFUND_PENDING,
     *   refundAmount = totalAmount, completedAt = null (giữ ở Đang xử lý chờ ADMIN hoàn tiền).
     */
    suspend fun cancelUserPendingOrder(
        orderId: String,
        items: List<OrderItem>,
        reason: String = "Khách hàng chủ động hủy đơn",
        isAdminOverride: Boolean = false
    ): Result<Unit> {
        val userId = getCurrentUserId()
        return try {
            val effectiveItems = if (items.isNotEmpty()) {
                items
            } else {
                db.collection("orders")
                    .document(orderId)
                    .collection("items")
                    .get()
                    .await()
                    .toObjects(OrderItem::class.java)
            }

            // Tìm trước document Payment (nếu là đơn QR_CODE) bên ngoài Transaction để đọc & cập nhật nguyên tử bên trong Transaction.
            // Lưu ý Firestore Security Rules: Khách hàng (!isAdminOverride) phải lọc theo userId == request.auth.uid để không bị PERMISSION_DENIED.
            val paymentDoc = try {
                if (!isAdminOverride && userId.isNotBlank()) {
                    db.collection("payments")
                        .whereEqualTo("userId", userId)
                        .get()
                        .await()
                        .documents
                        .firstOrNull { it.getString("orderId") == orderId }
                } else {
                    db.collection("payments")
                        .whereEqualTo("orderId", orderId)
                        .get()
                        .await()
                        .documents
                        .firstOrNull()
                }
            } catch (_: Exception) {
                null
            }

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng cần hủy!")
                }
                val currentStatus = (orderSnap.getString("orderStatus") ?: "").uppercase()
                if (currentStatus == "CANCELLED") {
                    return@runTransaction
                }
                if (!OrderFlowRules.canCancelOrder(currentStatus, isAdminOverride)) {
                    throw IllegalStateException("Đơn hàng đã chuyển sang trạng thái giao hàng, không thể hủy trực tiếp!")
                }

                val paymentRef = paymentDoc?.reference
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                val paymentMethod = orderSnap.getString("paymentMethod") ?: "COD"
                val paymentStatus = orderSnap.getString("paymentStatus") ?: "PENDING"
                val paymentDocStatus = paymentSnap?.getString("status")
                val totalAmount = orderSnap.getDouble("totalAmount") ?: 0.0
                val voucherId = orderSnap.getString("voucherId")
                val voucherRef = if (!voucherId.isNullOrBlank()) db.collection("vouchers").document(voucherId) else null
                val vSnap = voucherRef?.let { transaction.get(it) }

                val variantSnaps = effectiveItems.map { item ->
                    val ref = db.collection("products")
                        .document(item.productId)
                        .collection("variants")
                        .document(item.variantId)
                    Triple(item, ref, transaction.get(ref))
                }

                val distinctProductIds = effectiveItems.map { it.productId }.filter { it.isNotBlank() }.distinct()
                val productSnapshots = distinctProductIds.associateWith { pid ->
                    val pRef = db.collection("products").document(pid)
                    Pair(pRef, transaction.get(pRef))
                }

                val cancelOutcome = OrderFlowRules.resolveCancelOutcome(
                    paymentMethod = paymentMethod,
                    paymentStatus = paymentStatus,
                    totalAmount = totalAmount,
                    paymentDocStatus = paymentDocStatus
                )
                val wasPaid = cancelOutcome.orderPaymentStatus == "REFUND_PENDING"

                // WRITE PHASE: Hoàn tồn kho biến thể & ghi InventoryLog
                variantSnaps.forEach { (item, ref, snap) ->
                    if (snap.exists()) {
                        val currentStock = snap.getLong("stock")?.toInt() ?: 0
                        val currentSold = snap.getLong("soldCount")?.toInt() ?: 0
                        val restoredStock = currentStock + item.quantity
                        transaction.update(
                            ref,
                            mapOf(
                                "stock" to restoredStock,
                                "soldCount" to (currentSold - item.quantity).coerceAtLeast(0),
                                "status" to if (restoredStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                                "updatedAt" to now
                            )
                        )

                        val logRef = db.collection("inventory_logs").document()
                        val log = InventoryLog(
                            logId = logRef.id,
                            variantId = item.variantId,
                            productId = item.productId,
                            type = "ORDER_CANCEL_RETURN",
                            quantity = item.quantity,
                            previousStock = currentStock,
                            newStock = restoredStock,
                            reason = reason,
                            createdBy = userId,
                            createdAt = now
                        )
                        transaction.set(logRef, log)
                    }
                }

                val qtyByProduct = effectiveItems.groupBy { it.productId }.mapValues { entry -> entry.value.sumOf { it.quantity } }
                qtyByProduct.forEach { (pid, totalReturnedQty) ->
                    val pair = productSnapshots[pid]
                    if (pair != null && pair.second.exists()) {
                        val (pRef, pSnap) = pair
                        val currentTotalStock = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
                        val currentTotalSold = pSnap.getLong("totalSoldCount")?.toInt() ?: 0
                        val currentParentStatus = pSnap.getString("status") ?: "ACTIVE"
                        val restoredTotalStock = currentTotalStock + totalReturnedQty
                        val newParentStatus = when {
                            currentParentStatus == "DISABLED" -> "DISABLED"
                            restoredTotalStock > 0 -> "ACTIVE"
                            else -> "OUT_OF_STOCK"
                        }
                        transaction.update(
                            pRef,
                            mapOf(
                                "totalStockQuantity" to restoredTotalStock,
                                "totalSoldCount" to (currentTotalSold - totalReturnedQty).coerceAtLeast(0),
                                "status" to newParentStatus,
                                "updatedAt" to now
                            )
                        )
                    }
                }

                // Hoàn lại lượt giữ hoặc lượt dùng của voucher khi đơn bị hủy
                if (voucherRef != null && vSnap != null && vSnap.exists()) {
                    if (paymentMethod == "QR_CODE" && !wasPaid) {
                        val reserved = (vSnap.getLong("reservedCount")?.toInt() ?: 1) - 1
                        transaction.update(voucherRef, "reservedCount", reserved.coerceAtLeast(0))
                    } else {
                        val used = (vSnap.getLong("usedCount")?.toInt() ?: 1) - 1
                        transaction.update(voucherRef, "usedCount", used.coerceAtLeast(0))
                    }
                    val orderOwnerId = orderSnap.getString("userId") ?: userId
                    if (orderOwnerId.isNotBlank() && !voucherId.isNullOrBlank()) {
                        val usageDocRef = db.collection("users")
                            .document(orderOwnerId)
                            .collection("voucherUsages")
                            .document("usage_${orderId}_${voucherId}")
                        transaction.delete(usageDocRef)
                    }
                }

                if (paymentRef != null && paymentSnap != null && paymentSnap.exists()) {
                    transaction.update(
                        paymentRef,
                        mapOf(
                            "status" to cancelOutcome.paymentDocStatus,
                            "updatedAt" to now
                        )
                    )
                }

                transaction.update(
                    orderRef,
                    mapOf(
                        "orderStatus" to cancelOutcome.orderStatus,
                        "paymentStatus" to cancelOutcome.orderPaymentStatus,
                        "cancelReason" to reason,
                        "refundAmount" to cancelOutcome.refundAmount,
                        "completedAt" to if (cancelOutcome.shouldSetCompletedAt) now else null,
                        "updatedAt" to now
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Khách hàng cung cấp / cập nhật thông tin tài khoản ngân hàng nhận hoàn tiền cho đơn REFUND_PENDING
     */
    suspend fun submitCustomerRefundBankInfo(
        orderId: String,
        bankName: String,
        accountNumber: String,
        accountHolder: String
    ): Result<Unit> {
        val cleanBank = bankName.trim()
        val cleanAccNo = accountNumber.trim()
        val cleanHolder = accountHolder.trim().uppercase()
        if (orderId.isBlank() || cleanBank.isBlank() || cleanAccNo.isBlank() || cleanHolder.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập đầy đủ Tên ngân hàng, Số tài khoản và Chủ tài khoản!"))
        }
        return try {
            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }
                val activeRetId = orderSnap.getString("activeReturnId")
                val retRef = if (!activeRetId.isNullOrBlank()) {
                    db.collection("returnRequests").document(activeRetId)
                } else null
                val retSnap = retRef?.let { transaction.get(it) }

                transaction.update(
                    orderRef,
                    mapOf(
                        "refundBankName" to cleanBank,
                        "refundAccountNumber" to cleanAccNo,
                        "refundAccountHolder" to cleanHolder,
                        "updatedAt" to now
                    )
                )

                if (retRef != null && retSnap != null && retSnap.exists()) {
                    transaction.update(
                        retRef,
                        mapOf(
                            "refundBankName" to cleanBank,
                            "refundAccountNumber" to cleanAccNo,
                            "refundAccountHolder" to cleanHolder,
                            "updatedAt" to now
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * ADMIN xác nhận đã chuyển khoản hoàn tiền cho đơn hủy QR (REFUND_PENDING -> REFUNDED):
     * Cập nhật nguyên tử cả orders/{orderId} và payments/{paymentId}, đính kèm mã giao dịch và ảnh chứng từ Cloudinary (nếu có).
     */
    suspend fun adminConfirmOrderRefund(
        orderId: String,
        adminUid: String,
        transactionRef: String,
        proofImageUrl: String?
    ): Result<Unit> {
        val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
        if (currentRole != null && !OrderFlowRules.canConfirmFinancialRefund(currentRole)) {
            return Result.failure(SecurityException("Chỉ Quản trị viên (ADMIN) mới có quyền xác nhận hoàn tiền tài chính!"))
        }
        val cleanTxRef = transactionRef.trim()
        if (orderId.isBlank() || cleanTxRef.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập Mã giao dịch chuyển khoản hoàn tiền!"))
        }
        val cleanProof = proofImageUrl?.trim()?.ifBlank { null }

        return try {
            val paymentDoc = try {
                db.collection("payments")
                    .whereEqualTo("orderId", orderId)
                    .get()
                    .await()
                    .documents
                    .firstOrNull()
            } catch (_: Exception) {
                null
            }

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }
                val currentPayStatus = (orderSnap.getString("paymentStatus") ?: "").uppercase()
                if (currentPayStatus != "REFUND_PENDING") {
                    throw IllegalStateException("Đơn hàng không ở trạng thái Chờ hoàn tiền (hiện tại: $currentPayStatus)!")
                }

                val paymentRef = paymentDoc?.reference
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                val refundAmt = (orderSnap.getDouble("refundAmount")?.takeIf { it > 0.0 })
                    ?: (orderSnap.getDouble("totalAmount") ?: 0.0)

                transaction.update(
                    orderRef,
                    mapOf(
                        "paymentStatus" to "REFUNDED",
                        "refundAmount" to refundAmt,
                        "refundTransactionRef" to cleanTxRef,
                        "refundProofUrl" to cleanProof,
                        "refundedAt" to now,
                        "completedAt" to now,
                        "updatedAt" to now
                    )
                )

                if (paymentRef != null && paymentSnap != null && paymentSnap.exists()) {
                    transaction.update(
                        paymentRef,
                        mapOf(
                            "status" to "REFUNDED",
                            "refundTransactionRef" to cleanTxRef,
                            "refundProofUrl" to cleanProof,
                            "refundedAt" to now,
                            "updatedAt" to now
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Cập nhật trạng thái đơn hàng (ví dụ: CONFIRMED -> PACKING -> SHIPPING -> DELIVERED / COMPLETED)
     */
    suspend fun updateOrderStatus(orderId: String, newStatus: String): Result<Unit> {
        return try {
            val now = Timestamp.now()
            val updates = mutableMapOf<String, Any>(
                "orderStatus" to newStatus,
                "updatedAt" to now
            )
            if (newStatus.uppercase() in setOf("DELIVERED", "COMPLETED")) {
                updates["paymentStatus"] = "SUCCESS"
                updates["completedAt"] = now
            }
            db.collection("orders").document(orderId).update(updates).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lấy yêu cầu Đổi / Trả hàng gắn với một đơn hàng (nếu có).
     * Lọc theo userId khi người gọi là Khách hàng để tuân thủ tuyệt đối Firestore Security Rules (không cần composite index).
     */
    suspend fun getReturnRequestForOrder(
        orderId: String,
        userId: String = getCurrentUserId()
    ): Result<ReturnRequest?> {
        if (orderId.isBlank()) return Result.success(null)
        return try {
            val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
            val isStaffOrAdmin = OrderFlowRules.canHandleReturnOps(currentRole)
            val docs = if (!isStaffOrAdmin && userId.isNotBlank()) {
                db.collection("returnRequests")
                    .whereEqualTo("userId", userId)
                    .get()
                    .await()
                    .documents
                    .filter { it.getString("orderId") == orderId }
            } else {
                db.collection("returnRequests")
                    .whereEqualTo("orderId", orderId)
                    .get()
                    .await()
                    .documents
            }
            val latest = docs.mapNotNull { doc ->
                doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id)
            }.maxByOrNull { it.createdAt.seconds }
            Result.success(latest)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lấy toàn bộ danh sách yêu cầu Đổi / Trả của một người dùng để phân loại chính xác Tab Đang xử lý vs Hoàn thành
     */
    suspend fun getUserReturnRequests(userId: String = getCurrentUserId()): Result<List<ReturnRequest>> {
        if (userId.isBlank()) return Result.success(emptyList())
        return try {
            val snap = db.collection("returnRequests")
                .whereEqualTo("userId", userId)
                .get()
                .await()
            val list = snap.documents.mapNotNull { doc ->
                doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id)
            }.sortedByDescending { it.createdAt.seconds }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Khách hàng gửi yêu cầu Đổi size (EXCHANGE) hoặc Trả hàng hoàn tiền (RETURN) bằng Firestore Transaction:
     * - Chặn tuyệt đối gửi trùng yêu cầu trên cùng 1 đơn hàng.
     * - Tạo returnRequests/{id} đồng thời cập nhật orders/{orderId} sang RETURN_REQUESTED để chuyển ngay sang Tab Đang xử lý.
     */
    suspend fun submitReturnRequestWithTransaction(
        order: Order,
        item: OrderItem,
        type: String,
        reason: String,
        description: String?,
        imageUrls: List<String> = emptyList(),
        requestedVariantId: String? = null,
        requestedSize: String? = null,
        refundBankName: String? = null,
        refundAccountNumber: String? = null,
        refundAccountHolder: String? = null
    ): Result<ReturnRequest> {
        val normType = type.trim().uppercase()
        if (normType !in setOf("EXCHANGE", "RETURN")) {
            return Result.failure(IllegalArgumentException("Loại yêu cầu không hợp lệ!"))
        }
        if (normType == "EXCHANGE" && requestedSize.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng chọn kích cỡ (Size) còn hàng muốn đổi sang!"))
        }
        if (normType == "RETURN" && (
                refundBankName.isNullOrBlank() ||
                    refundAccountNumber.isNullOrBlank() ||
                    refundAccountHolder.isNullOrBlank()
                )
        ) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập đầy đủ Tên ngân hàng, Số tài khoản và Chủ tài khoản nhận hoàn tiền!"))
        }

        return try {
            val effectiveUid = order.userId.ifBlank { getCurrentUserId() }
            if (effectiveUid.isBlank()) {
                return Result.failure(IllegalStateException("Vui lòng đăng nhập để gửi yêu cầu Đổi/Trả!"))
            }
            val userReturnDocs = db.collection("returnRequests")
                .whereEqualTo("userId", effectiveUid)
                .get()
                .await()
                .documents
            val hasDuplicateForOrder = userReturnDocs.any { it.getString("orderId") == order.orderId }
            if (hasDuplicateForOrder) {
                return Result.failure(IllegalStateException("Đơn hàng này đã có yêu cầu Đổi/Trả trước đó, không thể gửi trùng lặp!"))
            }

            val createdReq = db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(order.orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }
                val liveOrder = orderSnap.toObject(Order::class.java)?.copy(orderId = orderSnap.id)
                    ?: throw IllegalStateException("Không đọc được dữ liệu đơn hàng!")
                if (!OrderFlowRules.canSubmitReturnRequest(liveOrder, null)) {
                    throw IllegalStateException("Đơn hàng hiện không đủ điều kiện gửi yêu cầu Đổi/Trả mới!")
                }

                if (normType == "EXCHANGE" && !requestedVariantId.isNullOrBlank() && item.productId.isNotBlank()) {
                    val reqVarRef = db.collection("products")
                        .document(item.productId)
                        .collection("variants")
                        .document(requestedVariantId)
                    val reqVarSnap = transaction.get(reqVarRef)
                    val availStock = reqVarSnap.getLong("stock")?.toInt() ?: 0
                    if (!reqVarSnap.exists() || availStock < item.quantity.coerceAtLeast(1)) {
                        throw IllegalStateException("Size ${requestedSize.orEmpty()} vừa hết hàng trong kho, vui lòng chọn size khác!")
                    }
                }

                val returnRef = db.collection("returnRequests").document()
                val isReturn = normType == "RETURN"
                val refundAmt = if (isReturn) liveOrder.totalAmount else 0.0
                val cleanBank = refundBankName?.trim()?.ifBlank { null }
                val cleanAccNo = refundAccountNumber?.trim()?.ifBlank { null }
                val cleanHolder = refundAccountHolder?.trim()?.uppercase()?.ifBlank { null }

                val reqObj = ReturnRequest(
                    returnId = returnRef.id,
                    orderId = order.orderId,
                    orderCode = liveOrder.orderCode.ifBlank { order.orderCode },
                    orderItemId = item.itemId,
                    userId = liveOrder.userId.ifBlank { order.userId.ifBlank { getCurrentUserId() } },
                    productId = item.productId,
                    productName = item.productName,
                    currentVariantId = item.variantId,
                    requestedVariantId = if (!isReturn) requestedVariantId else null,
                    itemQuantity = item.quantity.coerceAtLeast(1),
                    type = normType,
                    reason = reason.trim(),
                    description = description?.trim()?.ifBlank { reason.trim() } ?: reason.trim(),
                    imageUrls = imageUrls,
                    currentSize = item.size,
                    requestedSize = if (!isReturn) requestedSize?.trim() else null,
                    refundAmount = refundAmt,
                    refundBankName = if (isReturn) cleanBank else null,
                    refundAccountNumber = if (isReturn) cleanAccNo else null,
                    refundAccountHolder = if (isReturn) cleanHolder else null,
                    restockedToInventory = false,
                    status = "PENDING",
                    createdAt = now,
                    updatedAt = now
                )

                transaction.set(returnRef, reqObj)

                val orderUpdates = mutableMapOf<String, Any?>(
                    "orderStatus" to "RETURN_REQUESTED",
                    "activeReturnId" to returnRef.id,
                    "returnStatus" to "PENDING",
                    "updatedAt" to now
                )
                if (isReturn) {
                    orderUpdates["refundAmount"] = refundAmt
                    orderUpdates["refundBankName"] = cleanBank
                    orderUpdates["refundAccountNumber"] = cleanAccNo
                    orderUpdates["refundAccountHolder"] = cleanHolder
                }
                transaction.update(orderRef, orderUpdates)

                reqObj
            }.await()

            Result.success(createdReq)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Bước 1 (ADMIN / SUPPORT): Duyệt (APPROVED) hoặc Từ chối (REJECTED) yêu cầu Đổi/Trả hàng.
     * - Nếu Từ chối: đơn hàng quay trở về trạng thái DELIVERED (Tab Hoàn thành) kèm lưu returnStatus = REJECTED để khóa gửi lại.
     */
    suspend fun reviewReturnRequestWithTransaction(
        returnId: String,
        orderId: String,
        approve: Boolean,
        adminNote: String,
        staffId: String
    ): Result<Unit> {
        return try {
            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null

                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Đổi/Trả!")
                }
                val currentStatus = (retSnap.getString("status") ?: "PENDING").uppercase()
                if (currentStatus != "PENDING") {
                    throw IllegalStateException("Yêu cầu này đã được xử lý trước đó ($currentStatus)!")
                }
                val orderSnap = orderRef?.let { transaction.get(it) }

                val nextRetStatus = if (approve) "APPROVED" else "REJECTED"
                val cleanNote = adminNote.trim().ifBlank {
                    if (approve) {
                        "Đã duyệt yêu cầu đổi/trả hàng. Nhân viên vận chuyển sẽ liên hệ thu hồi sản phẩm."
                    } else {
                        "Yêu cầu chưa đủ điều kiện đổi/trả theo chính sách cửa hàng."
                    }
                }

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to nextRetStatus,
                        "adminNote" to cleanNote,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    if (approve) {
                        transaction.update(
                            orderRef,
                            mapOf(
                                "orderStatus" to "RETURN_APPROVED",
                                "returnStatus" to "APPROVED",
                                "activeReturnId" to returnId,
                                "updatedAt" to now
                            )
                        )
                    } else {
                        val existingCompletedAt = orderSnap.getTimestamp("completedAt") ?: now
                        transaction.update(
                            orderRef,
                            mapOf(
                                "orderStatus" to "DELIVERED",
                                "returnStatus" to "REJECTED",
                                "activeReturnId" to returnId,
                                "completedAt" to existingCompletedAt,
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Bước 2 (ADMIN / SUPPORT): Xác nhận kho đã nhận hàng hoàn từ khách (APPROVED -> ITEM_RECEIVED).
     * Nếu sản phẩm còn nguyên vẹn (`restockToInventory == true`), cộng lại tồn kho biến thể & Product cha + ghi InventoryLog (RETURN_RESTOCK).
     */
    suspend fun confirmReturnItemReceivedWithTransaction(
        returnId: String,
        orderId: String,
        restockToInventory: Boolean,
        staffId: String
    ): Result<Unit> {
        return try {
            val fallbackItem = if (orderId.isNotBlank()) {
                try {
                    db.collection("orders").document(orderId).collection("items").get().await()
                        .toObjects(OrderItem::class.java).firstOrNull()
                } catch (_: Exception) {
                    null
                }
            } else null

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null

                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Đổi/Trả!")
                }
                val currentStatus = (retSnap.getString("status") ?: "").uppercase()
                if (currentStatus != "APPROVED") {
                    throw IllegalStateException("Chỉ có thể xác nhận nhận hàng kho khi yêu cầu đang ở trạng thái APPROVED!")
                }
                val orderSnap = orderRef?.let { transaction.get(it) }

                val pid = retSnap.getString("productId")?.takeIf { it.isNotBlank() } ?: fallbackItem?.productId.orEmpty()
                val vid = retSnap.getString("currentVariantId")?.takeIf { it.isNotBlank() } ?: fallbackItem?.variantId.orEmpty()
                val qty = (retSnap.getLong("itemQuantity")?.toInt()?.takeIf { it > 0 })
                    ?: fallbackItem?.quantity?.coerceAtLeast(1)
                    ?: 1

                val pRef = if (restockToInventory && pid.isNotBlank()) db.collection("products").document(pid) else null
                val vRef = if (pRef != null && vid.isNotBlank()) pRef.collection("variants").document(vid) else null
                val pSnap = pRef?.let { transaction.get(it) }
                val vSnap = vRef?.let { transaction.get(it) }

                var didRestock = false
                if (restockToInventory && vRef != null && vSnap != null && vSnap.exists()) {
                    val currentStock = vSnap.getLong("stock")?.toInt() ?: 0
                    val currentSold = vSnap.getLong("soldCount")?.toInt() ?: 0
                    val newStock = currentStock + qty
                    transaction.update(
                        vRef,
                        mapOf(
                            "stock" to newStock,
                            "soldCount" to (currentSold - qty).coerceAtLeast(0),
                            "status" to if (newStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                            "updatedAt" to now
                        )
                    )

                    if (pRef != null && pSnap != null && pSnap.exists()) {
                        val curTotal = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
                        val curTotalSold = pSnap.getLong("totalSoldCount")?.toInt() ?: 0
                        val curParentStatus = pSnap.getString("status") ?: "ACTIVE"
                        val newTotal = curTotal + qty
                        val newParentStatus = when {
                            curParentStatus == "DISABLED" -> "DISABLED"
                            newTotal > 0 -> "ACTIVE"
                            else -> "OUT_OF_STOCK"
                        }
                        transaction.update(
                            pRef,
                            mapOf(
                                "totalStockQuantity" to newTotal,
                                "totalSoldCount" to (curTotalSold - qty).coerceAtLeast(0),
                                "status" to newParentStatus,
                                "updatedAt" to now
                            )
                        )
                    }

                    val logRef = db.collection("inventory_logs").document()
                    val orderCodeLabel = retSnap.getString("orderCode")?.takeIf { it.isNotBlank() } ?: orderId.take(8)
                    val log = InventoryLog(
                        logId = logRef.id,
                        variantId = vid,
                        productId = pid,
                        type = "RETURN_RESTOCK",
                        quantity = qty,
                        previousStock = currentStock,
                        newStock = newStock,
                        reason = "Nhập lại kho sản phẩm đổi/trả nguyên vẹn (Đơn #$orderCodeLabel)",
                        createdBy = staffId.ifBlank { getCurrentUserId() },
                        createdAt = now
                    )
                    transaction.set(logRef, log)
                    didRestock = true
                }

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "ITEM_RECEIVED",
                        "restockedToInventory" to didRestock,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "RETURN_PROCESSING",
                            "returnStatus" to "ITEM_RECEIVED",
                            "updatedAt" to now
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Bước 3A (ADMIN / SUPPORT - Dành cho EXCHANGE): Xuất kho & Gửi sản phẩm size mới cho khách (ITEM_RECEIVED -> EXCHANGE_SHIPPING).
     * Kiểm tra tồn kho biến thể đích >= số lượng đổi, trừ kho biến thể & Product cha, ghi InventoryLog (EXCHANGE_OUT).
     */
    suspend fun shipExchangeReplacementWithTransaction(
        returnId: String,
        orderId: String,
        requestedVariantId: String?,
        staffId: String
    ): Result<Unit> {
        return try {
            val fallbackItem = if (orderId.isNotBlank()) {
                try {
                    db.collection("orders").document(orderId).collection("items").get().await()
                        .toObjects(OrderItem::class.java).firstOrNull()
                } catch (_: Exception) {
                    null
                }
            } else null

            // Hỗ trợ tự động dò variantId theo requestedSize nếu dữ liệu cũ chưa lưu requestedVariantId
            var resolvedVarId = requestedVariantId?.trim().orEmpty()
            var preloadedPid = fallbackItem?.productId.orEmpty()
            if (resolvedVarId.isBlank() || preloadedPid.isBlank()) {
                val preRetSnap = db.collection("returnRequests").document(returnId).get().await()
                if (preloadedPid.isBlank()) {
                    preloadedPid = preRetSnap.getString("productId").orEmpty()
                }
                if (resolvedVarId.isBlank()) {
                    resolvedVarId = preRetSnap.getString("requestedVariantId").orEmpty()
                }
                val reqSize = preRetSnap.getString("requestedSize")?.trim().orEmpty()
                if (resolvedVarId.isBlank() && preloadedPid.isNotBlank() && reqSize.isNotBlank()) {
                    val variantsSnap = db.collection("products").document(preloadedPid).collection("variants").get().await()
                    val variants = variantsSnap.documents.mapNotNull { d ->
                        d.toObject(Variant::class.java)?.copy(variantId = d.id)
                    }
                    val preferredColor = fallbackItem?.color.orEmpty()
                    val matched = variants.firstOrNull {
                        it.size.equals(reqSize, ignoreCase = true) &&
                            (preferredColor.isBlank() || it.color.equals(preferredColor, ignoreCase = true)) &&
                            it.stock > 0 && it.status.uppercase() != "DISABLED"
                    } ?: variants.firstOrNull {
                        it.size.equals(reqSize, ignoreCase = true) && it.stock > 0 && it.status.uppercase() != "DISABLED"
                    }
                    if (matched != null) {
                        resolvedVarId = matched.variantId
                    }
                }
            }

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null

                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Đổi size!")
                }
                val reqType = (retSnap.getString("type") ?: "").uppercase()
                val currentStatus = (retSnap.getString("status") ?: "").uppercase()
                if (reqType != "EXCHANGE" || currentStatus != "ITEM_RECEIVED") {
                    throw IllegalStateException("Chỉ có thể xuất kho gửi bù khi yêu cầu Đổi size đang ở trạng thái Đã nhận hàng kho (ITEM_RECEIVED)!")
                }
                val orderSnap = orderRef?.let { transaction.get(it) }

                val pid = retSnap.getString("productId")?.takeIf { it.isNotBlank() } ?: preloadedPid
                val targetVarId = resolvedVarId.ifBlank { retSnap.getString("requestedVariantId").orEmpty() }
                val qty = (retSnap.getLong("itemQuantity")?.toInt()?.takeIf { it > 0 })
                    ?: fallbackItem?.quantity?.coerceAtLeast(1)
                    ?: 1

                if (pid.isBlank() || targetVarId.isBlank()) {
                    throw IllegalStateException("Không tìm thấy biến thể Size ${retSnap.getString("requestedSize").orEmpty()} khả dụng trong kho để xuất đổi!")
                }

                val pRef = db.collection("products").document(pid)
                val vRef = pRef.collection("variants").document(targetVarId)
                val pSnap = transaction.get(pRef)
                val vSnap = transaction.get(vRef)

                if (!vSnap.exists()) {
                    throw IllegalStateException("Biến thể sản phẩm đổi mới không tồn tại trong kho!")
                }
                val currentStock = vSnap.getLong("stock")?.toInt() ?: 0
                val currentSold = vSnap.getLong("soldCount")?.toInt() ?: 0
                if (currentStock < qty) {
                    throw IllegalStateException("Tồn kho Size ${vSnap.getString("size").orEmpty()} hiện chỉ còn $currentStock đôi (cần $qty đôi)!")
                }

                val newStock = currentStock - qty
                transaction.update(
                    vRef,
                    mapOf(
                        "stock" to newStock,
                        "soldCount" to (currentSold + qty),
                        "status" to if (newStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                        "updatedAt" to now
                    )
                )

                if (pSnap.exists()) {
                    val curTotal = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
                    val curTotalSold = pSnap.getLong("totalSoldCount")?.toInt() ?: 0
                    val curParentStatus = pSnap.getString("status") ?: "ACTIVE"
                    val newTotal = (curTotal - qty).coerceAtLeast(0)
                    val newParentStatus = when {
                        curParentStatus == "DISABLED" -> "DISABLED"
                        newTotal <= 0 -> "OUT_OF_STOCK"
                        else -> "ACTIVE"
                    }
                    transaction.update(
                        pRef,
                        mapOf(
                            "totalStockQuantity" to newTotal,
                            "totalSoldCount" to (curTotalSold + qty),
                            "status" to newParentStatus,
                            "updatedAt" to now
                        )
                    )
                }

                val logRef = db.collection("inventory_logs").document()
                val orderCodeLabel = retSnap.getString("orderCode")?.takeIf { it.isNotBlank() } ?: orderId.take(8)
                val log = InventoryLog(
                    logId = logRef.id,
                    variantId = targetVarId,
                    productId = pid,
                    type = "EXCHANGE_OUT",
                    quantity = -qty,
                    previousStock = currentStock,
                    newStock = newStock,
                    reason = "Xuất kho sản phẩm đổi mới Size ${vSnap.getString("size").orEmpty()} (Đơn #$orderCodeLabel)",
                    createdBy = staffId.ifBlank { getCurrentUserId() },
                    createdAt = now
                )
                transaction.set(logRef, log)

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "EXCHANGE_SHIPPING",
                        "requestedVariantId" to targetVarId,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "EXCHANGE_SHIPPING",
                            "returnStatus" to "EXCHANGE_SHIPPING",
                            "updatedAt" to now
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Bước 4A (Khách hàng hoặc ADMIN / SUPPORT): Xác nhận đã nhận sản phẩm đổi mới -> Kết thúc quy trình Đổi size (EXCHANGED / COMPLETED).
     */
    suspend fun completeExchangeWithTransaction(
        returnId: String,
        orderId: String
    ): Result<Unit> {
        return try {
            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null

                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Đổi size!")
                }
                val currentStatus = (retSnap.getString("status") ?: "").uppercase()
                if (currentStatus != "EXCHANGE_SHIPPING") {
                    throw IllegalStateException("Yêu cầu Đổi size chưa ở trạng thái đang giao sản phẩm mới!")
                }
                val orderSnap = orderRef?.let { transaction.get(it) }

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "COMPLETED",
                        "completedAt" to now,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "EXCHANGED",
                            "returnStatus" to "COMPLETED",
                            "completedAt" to now,
                            "updatedAt" to now
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Bước 3B (CHỈ ADMIN - Dành cho RETURN): Xác nhận chuyển khoản hoàn tiền & hoàn tất Trả hàng (ITEM_RECEIVED -> COMPLETED / RETURNED).
     */
    suspend fun completeReturnRefundWithTransaction(
        returnId: String,
        orderId: String,
        adminUid: String,
        transactionRef: String,
        proofImageUrl: String?
    ): Result<Unit> {
        val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
        if (currentRole != null && !OrderFlowRules.canConfirmFinancialRefund(currentRole)) {
            return Result.failure(SecurityException("Chỉ Quản trị viên (ADMIN) mới có quyền xác nhận hoàn tiền trả hàng!"))
        }
        val cleanTxRef = transactionRef.trim()
        if (returnId.isBlank() || cleanTxRef.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập Mã giao dịch chuyển khoản hoàn tiền!"))
        }
        val cleanProof = proofImageUrl?.trim()?.ifBlank { null }

        return try {
            val paymentDoc = if (orderId.isNotBlank()) {
                try {
                    db.collection("payments")
                        .whereEqualTo("orderId", orderId)
                        .get()
                        .await()
                        .documents
                        .firstOrNull()
                } catch (_: Exception) {
                    null
                }
            } else null

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null
                val paymentRef = paymentDoc?.reference

                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Trả hàng!")
                }
                val reqType = (retSnap.getString("type") ?: "").uppercase()
                val currentStatus = (retSnap.getString("status") ?: "").uppercase()
                if (reqType != "RETURN" || currentStatus != "ITEM_RECEIVED") {
                    throw IllegalStateException("Chỉ có thể xác nhận hoàn tiền khi yêu cầu Trả hàng đã nhận hàng tại kho (ITEM_RECEIVED)!")
                }

                val orderSnap = orderRef?.let { transaction.get(it) }
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                val refundAmt = (retSnap.getDouble("refundAmount")?.takeIf { it > 0.0 })
                    ?: (orderSnap?.getDouble("totalAmount") ?: 0.0)

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "COMPLETED",
                        "refundAmount" to refundAmt,
                        "refundTransactionRef" to cleanTxRef,
                        "refundProofUrl" to cleanProof,
                        "completedAt" to now,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "RETURNED",
                            "paymentStatus" to "REFUNDED",
                            "returnStatus" to "COMPLETED",
                            "refundAmount" to refundAmt,
                            "refundTransactionRef" to cleanTxRef,
                            "refundProofUrl" to cleanProof,
                            "refundedAt" to now,
                            "completedAt" to now,
                            "updatedAt" to now
                        )
                    )
                }

                if (paymentRef != null && paymentSnap != null && paymentSnap.exists()) {
                    transaction.update(
                        paymentRef,
                        mapOf(
                            "status" to "REFUNDED",
                            "refundTransactionRef" to cleanTxRef,
                            "refundProofUrl" to cleanProof,
                            "refundedAt" to now,
                            "updatedAt" to now
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lấy toàn bộ đơn hàng trên hệ thống cho Admin quản lý
     */
    suspend fun getAllOrdersForAdmin(): Result<List<Pair<Order, List<OrderItem>>>> {
        return try {
            val ordersSnap = db.collection("orders").get().await()
            val orders = ordersSnap.documents.mapNotNull { doc ->
                doc.toObject(Order::class.java)?.copy(orderId = doc.id)
            }.sortedByDescending { it.createdAt.seconds }

            val resultList = mutableListOf<Pair<Order, List<OrderItem>>>()
            for (order in orders) {
                val itemsSnap = db.collection("orders")
                    .document(order.orderId)
                    .collection("items")
                    .get()
                    .await()
                val items = itemsSnap.toObjects(OrderItem::class.java)
                resultList.add(Pair(order, items))
            }
            Result.success(resultList)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lắng nghe Realtime trạng thái Payment (Nếu Admin đổi status = SUCCESS trên Firebase hoặc máy khác, máy khách tự nhảy thành công!)
     */
    fun observePaymentStatus(paymentId: String): Flow<Payment?> = callbackFlow {
        val listener = db.collection("payments")
            .document(paymentId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    return@addSnapshotListener
                }
                val payment = snapshot?.toObject(Payment::class.java)
                trySend(payment)
            }
        awaitClose { listener.remove() }
    }
}

