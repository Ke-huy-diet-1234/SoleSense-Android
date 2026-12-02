package com.example.solesense.repository

import com.example.solesense.model.catalog.InventoryLog
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.chat.Chat
import com.example.solesense.model.chat.Message
import com.example.solesense.model.order.Order
import com.example.solesense.model.order.OrderItem
import com.example.solesense.model.order.Payment
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.model.support.SupportRequest
import com.example.solesense.utils.removeVietnameseAccents
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.net.URLEncoder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.round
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
 * Vòng đời Đổi hàng vs Trả hàng hoàn tiền, Kiểm định kho, Prorated Voucher và Phân quyền RBAC —
 * không phụ thuộc Android/Firebase runtime để kiểm thử JUnit trực tiếp.
 */
object OrderFlowRules {
    const val RETURN_WINDOW_SECONDS = 7L * 24 * 3600 // 7 ngày kể từ completedAt
    const val EXCHANGE_RETURN_DEADLINE_SECONDS = 7L * 24 * 3600 // 7 ngày gửi đôi cũ về kho
    const val REFUND_AUTO_CONFIRM_SECONDS = 72L * 3600 // 3 ngày (72 giờ) tự xác nhận tiền hoàn
    const val EXCHANGE_AUTO_CONFIRM_SECONDS = 5L * 24 * 3600 // 5 ngày tự xác nhận nhận hàng đổi
    const val BANK_REMINDER_COOLDOWN_SECONDS = 6L * 3600 // 6 giờ cooldown nhắc bổ sung STK
    const val MIN_RETURN_PROOF_IMAGES = 2
    const val MAX_RETURN_PROOF_IMAGES = 5
    const val MIN_QC_FAIL_IMAGES = 2

    val POPULAR_VIETNAM_BANKS: List<String> = listOf(
        "MB Bank (Quân Đội)",
        "Vietcombank (VCB)",
        "Techcombank (TCB)",
        "BIDV",
        "VietinBank",
        "ACB",
        "VPBank",
        "TPBank",
        "Sacombank",
        "VIB",
        "HDBank",
        "SHB",
        "MSB",
        "SeABank",
        "OCB",
        "Agribank",
        "Khác"
    )

    /**
     * Danh sách lý do ĐỔI HÀNG (EXCHANGE) tách biệt hoàn toàn với Trả hàng:
     * Pair(reasonText, faultParty = "CUSTOMER_NEED" | "STORE_FAULT")
     */
    val EXCHANGE_REASONS: List<Pair<String, String>> = listOf(
        "Mang bị chật/rộng, muốn đổi sang kích cỡ (size) khác" to "CUSTOMER_NEED",
        "Muốn đổi sang màu sắc khác (cùng mẫu đồng giá)" to "CUSTOMER_NEED",
        "Cửa hàng giao nhầm size hoặc nhầm màu so với đơn đặt" to "STORE_FAULT",
        "Giày có lỗi sản xuất (bung keo, trầy xước, lệch form), muốn đổi đôi mới" to "STORE_FAULT"
    )

    /**
     * Danh sách lý do TRẢ HÀNG HOÀN TIỀN (RETURN) tách biệt hoàn toàn với Đổi hàng:
     * Pair(reasonText, faultParty = "STORE_FAULT" | "CUSTOMER_NEED")
     */
    val RETURN_REASONS: List<Pair<String, String>> = listOf(
        "Sản phẩm có lỗi kỹ thuật từ nhà sản xuất (bung keo, lỗi đế, rách bề mặt)" to "STORE_FAULT",
        "Cửa hàng giao sai mẫu giày hoặc sai sản phẩm so với đơn đặt" to "STORE_FAULT",
        "Hộp và giày bị hư hỏng nặng trong quá trình vận chuyển" to "STORE_FAULT",
        "Sản phẩm thực tế khác biệt lớn so với mô tả hoặc hình ảnh công bố" to "STORE_FAULT",
        "Mang không vừa chân nhưng cửa hàng đã hết size thay thế để đổi" to "CUSTOMER_NEED"
    )

    fun resolveFaultParty(type: String, reason: String): String {
        val cleanReason = reason.trim()
        val normType = type.trim().uppercase()
        val primaryList = if (normType == "EXCHANGE") EXCHANGE_REASONS else RETURN_REASONS
        primaryList.firstOrNull { it.first.equals(cleanReason, ignoreCase = true) }?.let {
            return it.second
        }
        (EXCHANGE_REASONS + RETURN_REASONS).firstOrNull {
            it.first.equals(cleanReason, ignoreCase = true)
        }?.let {
            return it.second
        }
        val lower = cleanReason.lowercase(Locale.ROOT)
        val storeFaultKeywords = listOf(
            "lỗi kỹ thuật",
            "lỗi sản xuất",
            "bung keo",
            "lỗi đế",
            "rách bề mặt",
            "giao nhầm",
            "giao sai",
            "sai mẫu",
            "sai sản phẩm",
            "hư hỏng",
            "khác biệt lớn"
        )
        return if (storeFaultKeywords.any { lower.contains(it) }) {
            "STORE_FAULT"
        } else {
            "CUSTOMER_NEED"
        }
    }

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
        "EXCHANGE_REQUESTED",
        "RETURN_APPROVED",
        "EXCHANGE_APPROVED",
        "RETURN_PROCESSING",
        "EXCHANGE_PROCESSING",
        "EXCHANGE_SHIPPING",
        "REFUND_SENT",
        "REFUND_DISPUTED",
        "EXCHANGE_DISPUTED"
    )

    val ACTIVE_RETURN_REQUEST_STATUSES = setOf(
        "PENDING",
        "APPROVED",
        "ITEM_RECEIVED",
        "INSPECTED_PASSED",
        "AWAITING_BANK_INFO",
        "READY_FOR_REFUND",
        "REFUND_SENT",
        "REFUND_DISPUTED",
        "EXCHANGE_SHIPPING",
        "EXCHANGE_DISPUTED"
    )

    val ACTIVE_CANCELLED_REFUND_PAYMENT_STATUSES = setOf(
        "REFUND_PENDING",
        "AWAITING_BANK_INFO",
        "READY_FOR_REFUND",
        "REFUND_SENT",
        "REFUND_DISPUTED"
    )

    val TERMINAL_ORDER_STATUSES = setOf(
        "DELIVERED",
        "COMPLETED",
        "EXCHANGED",
        "RETURNED",
        "CANCELLED",
        "INSPECTION_FAILED"
    )

    private val TERMINAL_RETURN_REQUEST_STATUSES = setOf(
        "COMPLETED",
        "REJECTED",
        "INSPECTION_FAILED"
    )

    /**
     * Phân loại đơn hàng thuộc Tab "Đang xử lý" (ACTIVE):
     * 1. Đơn đang xử lý / vận chuyển thông thường
     * 2. Đơn đang có yêu cầu Đổi / Trả hàng chưa kết thúc (bao gồm AWAITING_BANK_INFO, READY_FOR_REFUND, REFUND_SENT, DISPUTED...)
     * 3. Đơn VietQR đã thanh toán bị hủy nhưng đang trong tiến trình hoàn tiền / đối soát
     */
    fun isOrderInActiveTab(order: Order, returnRequest: ReturnRequest? = null): Boolean {
        val statusUpper = order.orderStatus.trim().uppercase()
        val paymentUpper = order.paymentStatus.trim().uppercase()
        val orderReturnUpper = order.returnStatus?.trim()?.uppercase().orEmpty()
        val reqStatusUpper = returnRequest?.status?.trim()?.uppercase().orEmpty()

        if (statusUpper in NORMAL_ACTIVE_ORDER_STATUSES) return true
        if (statusUpper in ACTIVE_RETURN_ORDER_STATUSES) return true
        if (reqStatusUpper in ACTIVE_RETURN_REQUEST_STATUSES) return true
        if (orderReturnUpper in ACTIVE_RETURN_REQUEST_STATUSES && reqStatusUpper !in TERMINAL_RETURN_REQUEST_STATUSES) {
            return true
        }
        if (statusUpper == "CANCELLED" && paymentUpper in ACTIVE_CANCELLED_REFUND_PAYMENT_STATUSES) {
            return true
        }

        return false
    }

    /**
     * Phân loại đơn hàng thuộc Tab "Hoàn thành" (COMPLETED):
     * Loại trừ hoàn toàn các đơn đang ở Tab ACTIVE để không bao giờ trùng lặp hoặc thất lạc đơn.
     * Lưu ý: Khi rớt kiểm định vật lý (INSPECTION_FAILED), Order về DELIVERED kèm returnStatus = INSPECTION_FAILED -> thuộc Tab Hoàn thành.
     */
    fun isOrderInCompletedTab(order: Order, returnRequest: ReturnRequest? = null): Boolean {
        if (isOrderInActiveTab(order, returnRequest)) return false
        return order.orderStatus.trim().uppercase() in TERMINAL_ORDER_STATUSES
    }

    /**
     * Điều kiện cho phép gửi yêu cầu Đổi / Trả hàng (Q6=A + Cửa sổ 7 ngày):
     * - Chỉ cho phép khi đơn ở DELIVERED / COMPLETED.
     * - Còn trong thời hạn 7 ngày kể từ completedAt (hoặc updatedAt nếu chưa có completedAt).
     * - Chưa có yêu cầu nào -> true.
     * - Có đúng 1 yêu cầu trước đó và trạng thái là REJECTED (attemptCount < 2) -> cho phép gửi bổ sung tối đa 1 lần.
     * - Đã gửi >= 2 lần hoặc có yêu cầu đang mở / COMPLETED / INSPECTION_FAILED -> false.
     */
    fun canSubmitReturnRequest(
        order: Order,
        returnRequestsForOrder: List<ReturnRequest>,
        nowEpochSeconds: Long = Timestamp.now().seconds
    ): Boolean {
        val statusUpper = order.orderStatus.trim().uppercase()
        if (statusUpper !in setOf("DELIVERED", "COMPLETED")) return false

        val baseSeconds = (order.completedAt ?: order.updatedAt).seconds
        if (baseSeconds > 0L && (nowEpochSeconds - baseSeconds) > RETURN_WINDOW_SECONDS) {
            return false
        }

        val orderReturnUpper = order.returnStatus?.trim()?.uppercase().orEmpty()
        if (orderReturnUpper in ACTIVE_RETURN_REQUEST_STATUSES ||
            orderReturnUpper in setOf("COMPLETED", "INSPECTION_FAILED")
        ) {
            return false
        }

        if (returnRequestsForOrder.isEmpty()) {
            // Tương thích dữ liệu legacy hoặc khi danh sách returnRequests chưa tải xong nhưng Order đã ghi nhận lịch sử đổi/trả
            if (orderReturnUpper.isNotEmpty() || !order.activeReturnId.isNullOrBlank()) {
                return false
            }
            return true
        }

        if (returnRequestsForOrder.size == 1) {
            val onlyReq = returnRequestsForOrder.first()
            val reqSt = onlyReq.status.trim().uppercase()
            return reqSt == "REJECTED" && onlyReq.attemptCount < 2
        }

        return false
    }

    /**
     * Overload tương thích ngược cho các điểm gọi Phase 1 truyền 1 đối tượng ReturnRequest? duy nhất.
     */
    fun canSubmitReturnRequest(order: Order, returnRequest: ReturnRequest? = null): Boolean {
        return canSubmitReturnRequest(
            order = order,
            returnRequestsForOrder = listOfNotNull(returnRequest),
            nowEpochSeconds = Timestamp.now().seconds
        )
    }

    /**
     * Nhãn hiển thị thời hạn hỗ trợ đổi/trả trong vòng 7 ngày kể từ ngày hoàn tất đơn.
     */
    fun getReturnDeadlineLabel(
        order: Order,
        nowEpochSeconds: Long = Timestamp.now().seconds
    ): String? {
        val st = order.orderStatus.trim().uppercase()
        if (st !in setOf("DELIVERED", "COMPLETED")) return null
        val baseSeconds = (order.completedAt ?: order.updatedAt).seconds
        if (baseSeconds <= 0L) return null
        val deadlineSeconds = baseSeconds + RETURN_WINDOW_SECONDS
        if (nowEpochSeconds > deadlineSeconds) return null
        val deadlineDateText = formatDateDdMmYyyy(Date(deadlineSeconds * 1000L))
        return "Hỗ trợ đổi/trả đến hết ngày $deadlineDateText"
    }

    /**
     * Công thức tính tiền hoàn chuẩn kế toán cho Đơn lẻ & Đơn gộp có Voucher (Q5=A - Prorated Discount):
     * - Trả toàn bộ đơn do lỗi cửa hàng/NSX (STORE_FAULT): hoàn 100% totalAmount (bao gồm phí vận chuyển).
     * - Trả toàn bộ đơn do nhu cầu khách (CUSTOMER_NEED): hoàn totalAmount - shippingFee.
     * - Trả 1 phần trong đơn gộp: phân bổ giảm giá Voucher theo tỷ trọng giá trị sản phẩm trả lại, không hoàn phí ship.
     */
    fun calculateReturnRefundAmount(
        order: Order,
        allOrderItems: List<OrderItem>,
        selectedItems: List<OrderItem>,
        isFullOrderReturn: Boolean,
        faultParty: String
    ): Double {
        val normFault = faultParty.trim().uppercase()
        if (isFullOrderReturn) {
            val rawFull = if (normFault == "STORE_FAULT") {
                order.totalAmount
            } else {
                order.totalAmount - order.shippingFee
            }
            return rawFull.coerceAtLeast(0.0)
        }
        if (selectedItems.isEmpty()) return 0.0

        val allItemsSum = allOrderItems.sumOf { item ->
            item.subtotal.takeIf { it > 0.0 } ?: (item.unitPrice * item.quantity)
        }
        val orderItemsSubtotal = order.subtotal.takeIf { it > 0.0 } ?: allItemsSum
        val selectedSubtotal = selectedItems.sumOf { item ->
            item.subtotal.takeIf { it > 0.0 } ?: (item.unitPrice * item.quantity)
        }
        val proratedDiscount = if (orderItemsSubtotal > 0.0 && order.discount > 0.0) {
            round(order.discount * (selectedSubtotal / orderItemsSubtotal))
        } else {
            0.0
        }
        return (selectedSubtotal - proratedDiscount).coerceIn(0.0, order.totalAmount.coerceAtLeast(0.0))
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
     * Xác định đơn hủy đã thu tiền thật hay chưa (cần đi vào quy trình hoàn tiền thay vì đóng đơn ngay).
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
     * Kết quả chuyển trạng thái nguyên tử khi hủy đơn hàng (Q5=A):
     * - Đơn đã thanh toán và đã có đủ STK hợp lệ -> READY_FOR_REFUND.
     * - Đơn đã thanh toán nhưng chưa có STK -> AWAITING_BANK_INFO.
     * - Đơn chưa thanh toán -> CANCELLED ngay.
     */
    fun resolveCancelOutcome(
        paymentMethod: String,
        paymentStatus: String,
        totalAmount: Double,
        paymentDocStatus: String? = null,
        hasBankInfo: Boolean = false
    ): CancelOrderOutcome {
        return if (isPaidOrderRequiringRefundOnCancel(paymentMethod, paymentStatus, paymentDocStatus)) {
            val nextPaymentStatus = if (hasBankInfo) "READY_FOR_REFUND" else "AWAITING_BANK_INFO"
            CancelOrderOutcome(
                orderStatus = "CANCELLED",
                orderPaymentStatus = nextPaymentStatus,
                paymentDocStatus = nextPaymentStatus,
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

    // --- Xác thực STK ngân hàng, Cooldown nhắc STK & SLA Badge ---
    fun isValidVietnamAccountNumber(raw: String): Boolean {
        val clean = raw.trim()
        return clean.length in 6..20 && clean.all { it.isDigit() }
    }

    fun normalizeAccountHolderName(raw: String): String {
        return raw
            .trim()
            .removeVietnameseAccents()
            .uppercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
    }

    fun hasCompleteBankInfo(
        bankName: String?,
        accountNumber: String?,
        accountHolder: String?
    ): Boolean {
        if (bankName.isNullOrBlank() || accountNumber.isNullOrBlank() || accountHolder.isNullOrBlank()) {
            return false
        }
        return isValidVietnamAccountNumber(accountNumber) && normalizeAccountHolderName(accountHolder).isNotBlank()
    }

    fun canSendBankReminder(
        lastReminderAt: Timestamp?,
        nowSeconds: Long = Timestamp.now().seconds
    ): Boolean {
        if (lastReminderAt == null) return true
        return (nowSeconds - lastReminderAt.seconds) >= BANK_REMINDER_COOLDOWN_SECONDS
    }

    fun getMissingBankSlaBadge(
        updatedAt: Timestamp?,
        nowSeconds: Long = Timestamp.now().seconds
    ): String? {
        if (updatedAt == null) return null
        val elapsedSeconds = nowSeconds - updatedAt.seconds
        return when {
            elapsedSeconds >= 72L * 3600 -> "Quá 3 ngày chưa có STK"
            elapsedSeconds >= 24L * 3600 -> "Quá 24h chưa có STK"
            else -> null
        }
    }

    fun isRefundOrderPendingOrActive(paymentStatus: String): Boolean {
        return paymentStatus.trim().uppercase() in ACTIVE_CANCELLED_REFUND_PAYMENT_STATUSES
    }

    /**
     * Điều kiện chọn biến thể đổi hàng trực tiếp (Q1=A — Cùng mẫu sản phẩm, đồng giá, khác biến thể hiện tại, còn hàng).
     */
    fun isExchangeVariantEligible(currentItem: OrderItem, candidate: Variant): Boolean {
        return candidate.variantId.isNotBlank() &&
            candidate.variantId != currentItem.variantId &&
            candidate.stock >= currentItem.quantity.coerceAtLeast(1) &&
            candidate.status.trim().uppercase() != "DISABLED" &&
            abs(candidate.price - currentItem.unitPrice) < 1.0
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

    sealed interface QrConfirmGuardResult {
        data object Allow : QrConfirmGuardResult
        data object AlreadyConfirmed : QrConfirmGuardResult
        data class Rejected(val reason: String) : QrConfirmGuardResult
    }

    /**
     * Pure JVM guard cho `adminConfirmQrPaymentAndOrder`:
     * - Trả `AlreadyConfirmed` (idempotent) nếu đơn đã CONFIRMED/PACKING/SHIPPING/IN_DELIVERY/DELIVERED/COMPLETED và đã thanh toán.
     * - Từ chối nếu đơn đã CANCELLED, hoặc đang ở trạng thái hậu mãi/khác AWAITING_PAYMENT/PENDING.
     * - Từ chối nếu Payment đã EXPIRED hoặc quá thời gian `expiresAtSeconds`.
     */
    fun canAdminConfirmQrPayment(
        currentOrderStatus: String,
        currentPaymentStatus: String,
        paymentDocStatus: String?,
        expiresAtSeconds: Long?,
        nowSeconds: Long
    ): QrConfirmGuardResult {
        val ordSt = currentOrderStatus.trim().uppercase()
        val paySt = currentPaymentStatus.trim().uppercase()
        val pDocSt = paymentDocStatus?.trim()?.uppercase().orEmpty()

        if (ordSt == "CANCELLED") {
            return QrConfirmGuardResult.Rejected("Đơn hàng này đã bị hủy và hoàn kho, không thể xác nhận thanh toán!")
        }
        val alreadyConfirmedStatuses = setOf(
            "CONFIRMED", "PACKING", "SHIPPING", "IN_DELIVERY", "DELIVERED", "COMPLETED"
        )
        if (ordSt in alreadyConfirmedStatuses && (paySt in setOf("SUCCESS", "PAID") || pDocSt == "SUCCESS")) {
            return QrConfirmGuardResult.AlreadyConfirmed
        }
        if (ordSt !in setOf("AWAITING_PAYMENT", "PENDING")) {
            return QrConfirmGuardResult.Rejected("Đơn hàng hiện đang ở trạng thái $ordSt, không thể xác nhận thanh toán QR!")
        }
        if (pDocSt == "EXPIRED" || (expiresAtSeconds != null && nowSeconds > expiresAtSeconds)) {
            return QrConfirmGuardResult.Rejected("Phiên thanh toán QR đã hết hạn 5 phút, không thể xác nhận!")
        }
        return QrConfirmGuardResult.Allow
    }

    /**
     * Pure JVM guard cho `updateOrderStatus`:
     * Ngăn ghi đè ngược đơn đã CANCELLED / RETURNED / EXCHANGED / INSPECTION_FAILED hoặc đang xử lý đổi trả,
     * đồng thời chỉ cho phép tiến bước hợp lệ.
     */
    fun canAdminUpdateOrderStatus(currentStatus: String, newStatus: String): Boolean {
        val cur = currentStatus.trim().uppercase()
        val next = newStatus.trim().uppercase()
        if (cur.isBlank() || next.isBlank()) return false
        if (cur in setOf("CANCELLED", "RETURNED", "EXCHANGED", "INSPECTION_FAILED")) return false
        if (cur in ACTIVE_RETURN_ORDER_STATUSES) return false
        if (cur == next) return true

        val allowedTransitions = mapOf(
            "AWAITING_PAYMENT" to setOf("CONFIRMED"),
            "PENDING" to setOf("CONFIRMED"),
            "CONFIRMED" to setOf("PACKING"),
            "PACKING" to setOf("SHIPPING", "IN_DELIVERY"),
            "SHIPPING" to setOf("IN_DELIVERY", "DELIVERED", "COMPLETED"),
            "IN_DELIVERY" to setOf("DELIVERED", "COMPLETED"),
            "DELIVERED" to setOf("COMPLETED")
        )
        return next in (allowedTransitions[cur] ?: emptySet())
    }

    fun formatDateDdMmYyyy(date: Date): String {
        val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN"))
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
                val voucherId = orderSnap.getString("voucherId")
                usedVoucherId = voucherId ?: ""

                val voucherRef = if (!voucherId.isNullOrBlank()) db.collection("vouchers").document(voucherId) else null
                val vSnap = voucherRef?.let { transaction.get(it) }
                if (vSnap != null && vSnap.exists()) {
                    usedVoucherCode = vSnap.getString("code") ?: ""
                }

                val paymentRef = paymentDoc?.reference
                val pSnap = paymentRef?.let { transaction.get(it) }

                when (val guard = OrderFlowRules.canAdminConfirmQrPayment(
                    currentOrderStatus = currentOrderStatus,
                    currentPaymentStatus = currentPaymentStatus,
                    paymentDocStatus = pSnap?.getString("status"),
                    expiresAtSeconds = pSnap?.getTimestamp("expiresAt")?.seconds,
                    nowSeconds = now.seconds
                )) {
                    is OrderFlowRules.QrConfirmGuardResult.AlreadyConfirmed -> {
                        usedVoucherId = ""
                        return@runTransaction
                    }
                    is OrderFlowRules.QrConfirmGuardResult.Rejected -> {
                        throw IllegalStateException(guard.reason)
                    }
                    OrderFlowRules.QrConfirmGuardResult.Allow -> Unit
                }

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
     * Khách hàng hoặc Admin hủy đơn hàng bằng Firestore Transaction:
     * - Đơn chưa thanh toán (COD / QR chưa chuyển khoản): CANCELLED + completedAt = now (kết thúc ngay).
     * - Đơn VietQR đã thanh toán (SUCCESS / PAID):
     *   + Nếu đã truyền hoặc lưu đủ STK hợp lệ -> CANCELLED + paymentStatus = READY_FOR_REFUND.
     *   + Nếu chưa có STK -> CANCELLED + paymentStatus = AWAITING_BANK_INFO (khóa nút hoàn tiền Admin, chờ khách bổ sung STK).
     */
    suspend fun cancelOrderWithTransaction(
        orderId: String,
        items: List<OrderItem>,
        reason: String = "Khách hàng chủ động hủy đơn",
        isAdminOverride: Boolean = false,
        refundBankName: String? = null,
        refundAccountNumber: String? = null,
        refundAccountHolder: String? = null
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
                val orderOwnerId = orderSnap.getString("userId") ?: userId
                val usageDocRef = if (vSnap != null && vSnap.exists() && orderOwnerId.isNotBlank() && !voucherId.isNullOrBlank()) {
                    db.collection("users")
                        .document(orderOwnerId)
                        .collection("voucherUsages")
                        .document("usage_${orderId}_${voucherId}")
                } else {
                    null
                }
                val usageSnap = usageDocRef?.let { transaction.get(it) }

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

                val cleanBank = refundBankName?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap.getString("refundBankName")?.trim()?.takeIf { it.isNotBlank() }
                val cleanAccNo = refundAccountNumber?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap.getString("refundAccountNumber")?.trim()?.takeIf { it.isNotBlank() }
                val cleanHolder = refundAccountHolder?.let { OrderFlowRules.normalizeAccountHolderName(it) }?.takeIf { it.isNotBlank() }
                    ?: orderSnap.getString("refundAccountHolder")?.let { OrderFlowRules.normalizeAccountHolderName(it) }?.takeIf { it.isNotBlank() }
                val hasValidBank = OrderFlowRules.hasCompleteBankInfo(cleanBank, cleanAccNo, cleanHolder)

                val cancelOutcome = OrderFlowRules.resolveCancelOutcome(
                    paymentMethod = paymentMethod,
                    paymentStatus = paymentStatus,
                    totalAmount = totalAmount,
                    paymentDocStatus = paymentDocStatus,
                    hasBankInfo = hasValidBank
                )
                val wasPaid = OrderFlowRules.isRefundOrderPendingOrActive(cancelOutcome.orderPaymentStatus)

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
                    if (usageDocRef != null && usageSnap != null && usageSnap.exists()) {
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

                val orderUpdates = mutableMapOf<String, Any?>(
                    "orderStatus" to cancelOutcome.orderStatus,
                    "paymentStatus" to cancelOutcome.orderPaymentStatus,
                    "cancelReason" to reason,
                    "refundAmount" to cancelOutcome.refundAmount,
                    "completedAt" to if (cancelOutcome.shouldSetCompletedAt) now else null,
                    "updatedAt" to now
                )
                if (wasPaid) {
                    orderUpdates["refundBankName"] = if (hasValidBank) cleanBank else null
                    orderUpdates["refundAccountNumber"] = if (hasValidBank) cleanAccNo else null
                    orderUpdates["refundAccountHolder"] = if (hasValidBank) cleanHolder else null
                    orderUpdates["bankInfoLocked"] = false
                    orderUpdates["bankErrorNote"] = null
                }
                transaction.update(orderRef, orderUpdates)
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Tương thích ngược với các màn hình UI hiện tại gọi `cancelUserPendingOrder(...)`
     */
    suspend fun cancelUserPendingOrder(
        orderId: String,
        items: List<OrderItem>,
        reason: String = "Khách hàng chủ động hủy đơn",
        isAdminOverride: Boolean = false,
        refundBankName: String? = null,
        refundAccountNumber: String? = null,
        refundAccountHolder: String? = null
    ): Result<Unit> {
        return cancelOrderWithTransaction(
            orderId = orderId,
            items = items,
            reason = reason,
            isAdminOverride = isAdminOverride,
            refundBankName = refundBankName,
            refundAccountNumber = refundAccountNumber,
            refundAccountHolder = refundAccountHolder
        )
    }

    /**
     * Khách hàng cung cấp / cập nhật thông tin tài khoản ngân hàng nhận hoàn tiền:
     * - Kiểm tra STK hợp lệ (6..20 chữ số) và chuẩn hóa Tên chủ TK IN HOA KHÔNG DẤU.
     * - Chặn sửa nếu `bankInfoLocked == true` (Admin đã/đang chuyển tiền).
     * - Tự động nâng trạng thái AWAITING_BANK_INFO / REFUND_PENDING -> READY_FOR_REFUND (xóa bankErrorNote).
     * - Nếu ReturnRequest đang ở APPROVED (đang thu hồi hàng về kho), lưu sẵn STK để khi kho kiểm định đạt sẽ nhảy thẳng READY_FOR_REFUND.
     */
    suspend fun submitCustomerRefundBankInfo(
        orderId: String,
        bankName: String,
        accountNumber: String,
        accountHolder: String,
        returnId: String? = null
    ): Result<Unit> {
        val cleanBank = bankName.trim()
        val cleanAccNo = accountNumber.trim()
        val cleanHolder = OrderFlowRules.normalizeAccountHolderName(accountHolder)
        if (orderId.isBlank() || cleanBank.isBlank() || cleanAccNo.isBlank() || cleanHolder.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập đầy đủ Tên ngân hàng, Số tài khoản và Chủ tài khoản!"))
        }
        if (!OrderFlowRules.isValidVietnamAccountNumber(cleanAccNo)) {
            return Result.failure(IllegalArgumentException("Số tài khoản ngân hàng không hợp lệ (chỉ gồm chữ số từ 6 đến 20 ký tự)!"))
        }

        val currentUid = getCurrentUserId()
        val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
        val isStaffOrAdmin = OrderFlowRules.canHandleReturnOps(currentRole)

        return try {
            val paymentDoc = try {
                if (!isStaffOrAdmin && currentUid.isNotBlank()) {
                    db.collection("payments")
                        .whereEqualTo("userId", currentUid)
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
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }

                val effectiveRetId = returnId?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap.getString("activeReturnId")?.trim()?.takeIf { it.isNotBlank() }
                val retRef = effectiveRetId?.let { db.collection("returnRequests").document(it) }
                val retSnap = retRef?.let { transaction.get(it) }

                val paymentRef = paymentDoc?.reference
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                val orderLocked = orderSnap.getBoolean("bankInfoLocked") ?: false
                val retLocked = retSnap?.getBoolean("bankInfoLocked") ?: false
                val orderPayStatus = (orderSnap.getString("paymentStatus") ?: "").uppercase()
                val orderStatus = (orderSnap.getString("orderStatus") ?: "").uppercase()
                val retStatus = (retSnap?.getString("status") ?: "").uppercase()

                if (orderLocked || retLocked ||
                    orderPayStatus in setOf("REFUND_SENT", "REFUNDED") ||
                    (retSnap != null && retSnap.exists() && retStatus == "REFUND_SENT")
                ) {
                    throw IllegalStateException("Cửa hàng đang hoặc đã chuyển tiền vào STK trước đó, không thể tự sửa lúc này!")
                }

                val orderUpdates = mutableMapOf<String, Any?>(
                    "refundBankName" to cleanBank,
                    "refundAccountNumber" to cleanAccNo,
                    "refundAccountHolder" to cleanHolder,
                    "bankErrorNote" to null,
                    "updatedAt" to now
                )

                // Nếu là đơn Hủy VietQR đang chờ STK -> mở khóa ngay sang READY_FOR_REFUND
                if (orderStatus == "CANCELLED" && orderPayStatus in setOf("AWAITING_BANK_INFO", "REFUND_PENDING")) {
                    orderUpdates["paymentStatus"] = "READY_FOR_REFUND"
                    if (paymentRef != null && paymentSnap != null && paymentSnap.exists()) {
                        transaction.update(
                            paymentRef,
                            mapOf(
                                "status" to "READY_FOR_REFUND",
                                "updatedAt" to now
                            )
                        )
                    }
                }

                if (retRef != null && retSnap != null && retSnap.exists()) {
                    val retType = (retSnap.getString("type") ?: "").uppercase()
                    val retUpdates = mutableMapOf<String, Any?>(
                        "refundBankName" to cleanBank,
                        "refundAccountNumber" to cleanAccNo,
                        "refundAccountHolder" to cleanHolder,
                        "bankErrorNote" to null,
                        "updatedAt" to now
                    )
                    if (retType == "RETURN" && retStatus == "AWAITING_BANK_INFO") {
                        retUpdates["status"] = "READY_FOR_REFUND"
                        orderUpdates["returnStatus"] = "READY_FOR_REFUND"
                    }
                    transaction.update(retRef, retUpdates)
                }

                transaction.update(orderRef, orderUpdates)
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Admin / Support bấm nhắc khách hàng bổ sung số tài khoản nhận hoàn tiền (Cooldown 6 giờ):
     * - Cập nhật `lastBankReminderAt = now` trên `orders` và `returnRequests` (nếu có).
     * - Bắn thông báo In-App + FCM Push qua NotificationRepository.
     * - Chèn tin nhắn thân thiện vào phòng chat CSKH `chats/chat_{targetUserId}`.
     */
    suspend fun remindCustomerBankInfo(
        orderId: String,
        orderCode: String,
        targetUserId: String,
        returnId: String? = null,
        staffName: String = "Chuyên viên SoleSense"
    ): Result<Unit> {
        if (orderId.isBlank()) {
            return Result.failure(IllegalArgumentException("Không tìm thấy mã định danh đơn hàng!"))
        }
        return try {
            var resolvedTargetUid = targetUserId.trim()
            var resolvedOrderCode = orderCode.trim()
            var resolvedRefundAmount = 0.0
            var isReturnFlow = false

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }

                val effectiveRetId = returnId?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap.getString("activeReturnId")?.trim()?.takeIf { it.isNotBlank() }
                val retRef = effectiveRetId?.let { db.collection("returnRequests").document(it) }
                val retSnap = retRef?.let { transaction.get(it) }

                val orderLastReminder = orderSnap.getTimestamp("lastBankReminderAt")
                val retLastReminder = retSnap?.getTimestamp("lastBankReminderAt")
                val latestReminder = listOfNotNull(orderLastReminder, retLastReminder)
                    .maxByOrNull { it.seconds }

                if (!OrderFlowRules.canSendBankReminder(latestReminder, now.seconds)) {
                    throw IllegalStateException("Đơn này vừa được gửi nhắc bổ sung STK trong vòng 6 giờ qua. Vui lòng đợi thêm trước khi nhắc lại!")
                }

                if (resolvedTargetUid.isBlank()) {
                    resolvedTargetUid = orderSnap.getString("userId").orEmpty()
                }
                if (resolvedOrderCode.isBlank()) {
                    resolvedOrderCode = orderSnap.getString("orderCode").orEmpty().ifBlank { orderId.take(8) }
                }
                resolvedRefundAmount = (retSnap?.getDouble("refundAmount")?.takeIf { it > 0.0 })
                    ?: (orderSnap.getDouble("refundAmount")?.takeIf { it > 0.0 })
                    ?: (orderSnap.getDouble("totalAmount") ?: 0.0)
                isReturnFlow = retSnap != null && retSnap.exists() &&
                    (retSnap.getString("type") ?: "").uppercase() == "RETURN"

                if (retRef != null && retSnap != null && retSnap.exists()) {
                    transaction.update(
                        retRef,
                        mapOf(
                            "lastBankReminderAt" to now,
                            "updatedAt" to now
                        )
                    )
                }

                transaction.update(
                    orderRef,
                    mapOf(
                        "lastBankReminderAt" to now,
                        "updatedAt" to now
                    )
                )
            }.await()

            if (resolvedTargetUid.isNotBlank()) {
                try {
                    NotificationRepository().notifyCustomerNeedBankInfo(
                        targetUserId = resolvedTargetUid,
                        orderId = orderId,
                        orderCode = resolvedOrderCode,
                        refundAmount = resolvedRefundAmount,
                        isReturnFlow = isReturnFlow
                    )
                } catch (_: Exception) {}

                try {
                    val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
                    val amtStr = if (resolvedRefundAmount > 0.0) "${numFmt.format(resolvedRefundAmount.toLong())}đ" else ""
                    val msgText = buildString {
                        append("Xin chào bạn! SoleSense đang chờ số tài khoản ngân hàng để hoàn trả ")
                        if (amtStr.isNotEmpty()) append("$amtStr ")
                        append("cho đơn hàng #$resolvedOrderCode. ")
                        append("Bạn vui lòng vào mục Đơn mua → Chi tiết đơn #$resolvedOrderCode để nhập Ngân hàng, Số tài khoản và Tên chủ tài khoản giúp cửa hàng hoàn tất chuyển khoản sớm nhất nhé!")
                    }
                    ensureChatRoomAndAppendMessage(
                        targetUserId = resolvedTargetUid,
                        senderType = "STAFF",
                        senderName = staffName.trim().ifBlank { "Chuyên viên SoleSense" },
                        content = msgText
                    )
                } catch (_: Exception) {}
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Admin (hoặc nhân viên vận hành với đơn trả hàng) báo STK không hợp lệ / ngân hàng từ chối lệnh chuyển khoản:
     * Mở khóa `bankInfoLocked = false`, ghi `bankErrorNote = reason`, chuyển về `AWAITING_BANK_INFO` và thông báo khách sửa lại STK.
     */
    suspend fun reportInvalidRefundBankInfo(
        orderId: String,
        returnId: String? = null,
        reason: String,
        staffId: String = ""
    ): Result<Unit> {
        val cleanReason = reason.trim()
        if (orderId.isBlank() || cleanReason.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập lý do tài khoản ngân hàng không hợp lệ để khách hàng kiểm tra và sửa lại!"))
        }

        return try {
            val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
            val isAdminRole = OrderFlowRules.canConfirmFinancialRefund(currentRole ?: "ADMIN")

            val paymentDoc = if (isAdminRole) {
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

            var targetUid = ""
            var orderCode = ""
            var isReturnFlow = false

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }

                val effectiveRetId = returnId?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap.getString("activeReturnId")?.trim()?.takeIf { it.isNotBlank() }
                val retRef = effectiveRetId?.let { db.collection("returnRequests").document(it) }
                val retSnap = retRef?.let { transaction.get(it) }
                val paymentRef = paymentDoc?.reference
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                targetUid = orderSnap.getString("userId").orEmpty()
                orderCode = orderSnap.getString("orderCode").orEmpty().ifBlank { orderId.take(8) }

                if (retRef != null && retSnap != null && retSnap.exists() &&
                    (retSnap.getString("type") ?: "").uppercase() == "RETURN"
                ) {
                    isReturnFlow = true
                    val retStatus = (retSnap.getString("status") ?: "").uppercase()
                    if (retStatus !in setOf("READY_FOR_REFUND", "ITEM_RECEIVED", "REFUND_DISPUTED", "AWAITING_BANK_INFO")) {
                        throw IllegalStateException("Trạng thái yêu cầu trả hàng hiện tại ($retStatus) không cho phép báo lỗi STK!")
                    }
                    transaction.update(
                        retRef,
                        mapOf(
                            "status" to "AWAITING_BANK_INFO",
                            "bankInfoLocked" to false,
                            "bankErrorNote" to cleanReason,
                            "refundAutoConfirmAt" to null,
                            "updatedAt" to now
                        )
                    )

                    val orderUpdates = mutableMapOf<String, Any?>(
                        "orderStatus" to "RETURN_PROCESSING",
                        "returnStatus" to "AWAITING_BANK_INFO",
                        "bankInfoLocked" to false,
                        "bankErrorNote" to cleanReason,
                        "updatedAt" to now
                    )
                    if (isAdminRole) {
                        orderUpdates["refundAutoConfirmAt"] = null
                        val curPaySt = (orderSnap.getString("paymentStatus") ?: "").uppercase()
                        if (curPaySt in setOf("REFUND_SENT", "REFUND_DISPUTED", "READY_FOR_REFUND", "REFUND_PENDING")) {
                            orderUpdates["paymentStatus"] = "AWAITING_BANK_INFO"
                        }
                    }
                    transaction.update(orderRef, orderUpdates)
                } else {
                    if (!isAdminRole) {
                        throw SecurityException("Chỉ Quản trị viên (ADMIN) mới có quyền mở khóa sửa STK trên đơn hủy tài chính!")
                    }
                    val orderPaySt = (orderSnap.getString("paymentStatus") ?: "").uppercase()
                    if (orderPaySt !in setOf("READY_FOR_REFUND", "REFUND_PENDING", "REFUND_DISPUTED", "AWAITING_BANK_INFO")) {
                        throw IllegalStateException("Trạng thái thanh toán hiện tại ($orderPaySt) không nằm trong diện chờ hoàn tiền!")
                    }
                    transaction.update(
                        orderRef,
                        mapOf(
                            "paymentStatus" to "AWAITING_BANK_INFO",
                            "bankInfoLocked" to false,
                            "bankErrorNote" to cleanReason,
                            "refundAutoConfirmAt" to null,
                            "updatedAt" to now
                        )
                    )
                }

                if (isAdminRole && paymentRef != null && paymentSnap != null && paymentSnap.exists()) {
                    val pSt = (paymentSnap.getString("status") ?: "").uppercase()
                    if (pSt in setOf("READY_FOR_REFUND", "REFUND_PENDING", "REFUND_SENT", "REFUND_DISPUTED")) {
                        transaction.update(
                            paymentRef,
                            mapOf(
                                "status" to "AWAITING_BANK_INFO",
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }.await()

            if (targetUid.isNotBlank()) {
                try {
                    NotificationRepository().notifyCustomerInvalidBankInfo(
                        targetUserId = targetUid,
                        orderId = orderId,
                        orderCode = orderCode,
                        errorReason = cleanReason,
                        isReturnFlow = isReturnFlow
                    )
                } catch (_: Exception) {}
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * ADMIN chuyển khoản hoàn tiền cho đơn Hủy VietQR (READY_FOR_REFUND / REFUND_PENDING / REFUND_DISPUTED -> REFUND_SENT):
     * - BẮT BUỘC có ảnh biên lai chuyển khoản (`proofImageUrl`), Mã giao dịch (`transactionRef`) tùy chọn.
     * - Hard Gate: Bắt buộc đơn đã có đầy đủ STK hợp lệ.
     * - Optimistic Concurrency Check: Đối chiếu `expectedBankName` & `expectedAccountNumber` để chống lỗi TOCTOU khi khách đổi STK đúng lúc Admin đang chuyển khoản.
     * - Khóa `bankInfoLocked = true`, chụp `refundedToBankSnapshot`, đặt hạn tự động hoàn tất 72 giờ (`refundAutoConfirmAt`).
     */
    suspend fun adminSendOrderRefundWithTransaction(
        orderId: String,
        adminUid: String,
        proofImageUrl: String,
        transactionRef: String = "",
        expectedBankName: String = "",
        expectedAccountNumber: String = ""
    ): Result<Unit> {
        val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
        if (currentRole != null && !OrderFlowRules.canConfirmFinancialRefund(currentRole)) {
            return Result.failure(SecurityException("Chỉ Quản trị viên (ADMIN) mới có quyền xác nhận chuyển khoản hoàn tiền!"))
        }
        val cleanProof = proofImageUrl.trim()
        if (orderId.isBlank() || cleanProof.isBlank()) {
            return Result.failure(IllegalArgumentException("Bắt buộc đính kèm Ảnh biên lai chuyển khoản hoàn tiền!"))
        }
        val cleanTxRef = transactionRef.trim().ifBlank { null }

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

                val orderStatus = (orderSnap.getString("orderStatus") ?: "").uppercase()
                val currentPayStatus = (orderSnap.getString("paymentStatus") ?: "").uppercase()
                if (orderStatus != "CANCELLED" || currentPayStatus !in setOf("READY_FOR_REFUND", "REFUND_PENDING", "REFUND_DISPUTED")) {
                    throw IllegalStateException("Đơn hàng hiện không ở trạng thái sẵn sàng hoàn tiền hủy đơn (trạng thái: $currentPayStatus)!")
                }

                val liveBank = orderSnap.getString("refundBankName")?.trim()
                val liveAccNo = orderSnap.getString("refundAccountNumber")?.trim()
                val liveHolder = orderSnap.getString("refundAccountHolder")?.trim()
                if (!OrderFlowRules.hasCompleteBankInfo(liveBank, liveAccNo, liveHolder)) {
                    throw IllegalStateException("Khách hàng chưa cung cấp đầy đủ số tài khoản ngân hàng hợp lệ, không thể xác nhận hoàn tiền!")
                }

                if (expectedAccountNumber.isNotBlank() && liveAccNo != expectedAccountNumber.trim()) {
                    throw IllegalStateException("Khách hàng vừa cập nhật lại số tài khoản nhận tiền, vui lòng đóng hộp thoại và đối chiếu lại trước khi xác nhận!")
                }
                if (expectedBankName.isNotBlank() && !liveBank.equals(expectedBankName.trim(), ignoreCase = true)) {
                    throw IllegalStateException("Khách hàng vừa cập nhật lại ngân hàng nhận tiền, vui lòng đóng hộp thoại và đối chiếu lại trước khi xác nhận!")
                }

                val paymentRef = paymentDoc?.reference
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                val refundAmt = (orderSnap.getDouble("refundAmount")?.takeIf { it > 0.0 })
                    ?: (orderSnap.getDouble("totalAmount") ?: 0.0)
                val normalizedHolder = OrderFlowRules.normalizeAccountHolderName(liveHolder.orEmpty())
                val bankSnapshot = "${liveBank.orEmpty()} - ${liveAccNo.orEmpty()} - $normalizedHolder"
                val autoConfirmAt = Timestamp(now.seconds + OrderFlowRules.REFUND_AUTO_CONFIRM_SECONDS, 0)

                transaction.update(
                    orderRef,
                    mapOf(
                        "paymentStatus" to "REFUND_SENT",
                        "refundAmount" to refundAmt,
                        "bankInfoLocked" to true,
                        "bankErrorNote" to null,
                        "refundedToBankSnapshot" to bankSnapshot,
                        "refundTransactionRef" to cleanTxRef,
                        "refundProofUrl" to cleanProof,
                        "refundSentAt" to now,
                        "refundAutoConfirmAt" to autoConfirmAt,
                        "updatedAt" to now
                    )
                )

                if (paymentRef != null && paymentSnap != null && paymentSnap.exists()) {
                    transaction.update(
                        paymentRef,
                        mapOf(
                            "status" to "REFUND_SENT",
                            "refundedToBankSnapshot" to bankSnapshot,
                            "refundTransactionRef" to cleanTxRef,
                            "refundProofUrl" to cleanProof,
                            "refundSentAt" to now,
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
     * Tương thích ngược với điểm gọi Phase 1 trên `AdminOrderManagementScreen`:
     * Chuyển qua quy trình chuẩn `adminSendOrderRefundWithTransaction` (bắt buộc ảnh biên lai + kiểm tra đủ STK).
     */
    suspend fun adminConfirmOrderRefund(
        orderId: String,
        adminUid: String,
        transactionRef: String,
        proofImageUrl: String?
    ): Result<Unit> {
        return adminSendOrderRefundWithTransaction(
            orderId = orderId,
            adminUid = adminUid,
            proofImageUrl = proofImageUrl.orEmpty(),
            transactionRef = transactionRef
        )
    }

    /**
     * Cập nhật trạng thái đơn hàng bên trong Firestore Transaction (chống TOCTOU khi khách hủy đồng thời với Admin duyệt)
     */
    suspend fun updateOrderStatus(orderId: String, newStatus: String): Result<Unit> {
        return try {
            val targetStatus = newStatus.trim().uppercase()
            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }
                val currentStatus = (orderSnap.getString("orderStatus") ?: "").trim().uppercase()
                if (currentStatus == targetStatus) {
                    return@runTransaction
                }
                if (!OrderFlowRules.canAdminUpdateOrderStatus(currentStatus, targetStatus)) {
                    throw IllegalStateException("Không thể chuyển trạng thái đơn từ $currentStatus sang $targetStatus!")
                }

                val updates = mutableMapOf<String, Any>(
                    "orderStatus" to targetStatus,
                    "updatedAt" to now
                )
                if (targetStatus in setOf("DELIVERED", "COMPLETED")) {
                    updates["paymentStatus"] = "SUCCESS"
                    updates["completedAt"] = now
                }
                transaction.update(orderRef, updates)
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lấy yêu cầu Đổi / Trả hàng mới nhất gắn với một đơn hàng (nếu có).
     * Lọc theo userId khi người gọi là Khách hàng để tuân thủ tuyệt đối Firestore Security Rules (không cần composite index).
     */
    suspend fun getReturnRequestForOrder(
        orderId: String,
        userId: String = getCurrentUserId()
    ): Result<ReturnRequest?> {
        return getAllReturnRequestsForOrder(orderId, userId).map { list ->
            list.maxByOrNull { it.createdAt.seconds }
        }
    }

    /**
     * Lấy toàn bộ lịch sử yêu cầu Đổi / Trả hàng gắn với một đơn hàng (phục vụ kiểm tra giới hạn gửi bổ sung tối đa 1 lần khi REJECTED).
     */
    suspend fun getAllReturnRequestsForOrder(
        orderId: String,
        userId: String = getCurrentUserId()
    ): Result<List<ReturnRequest>> {
        if (orderId.isBlank()) return Result.success(emptyList())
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
            val list = docs.mapNotNull { doc ->
                doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id)
            }.sortedByDescending { it.createdAt.seconds }
            Result.success(list)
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
     * Khách hàng gửi yêu cầu Đổi hàng (EXCHANGE) hoặc Trả hàng hoàn tiền (RETURN) bằng Firestore Transaction:
     * - Bắt buộc 2..5 ảnh chụp thực tế sản phẩm (Q4=A).
     * - Trả hàng (RETURN): KHÔNG bắt nhập STK lúc nộp đơn (Q1=A); tính tiền hoàn Prorated chính xác theo đơn lẻ / đơn gộp có Voucher (Q5=A).
     * - Đổi hàng (EXCHANGE): bắt buộc chọn Size & Màu đồng giá còn hàng (Q1=A) — CHƯA trừ kho lúc PENDING (sẽ giữ chỗ ngay khi Duyệt).
     * - Cho phép gửi bổ sung tối đa 1 lần trong hạn 7 ngày nếu lần đầu bị REJECTED (Q6=A).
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
        requestedColor: String? = null,
        isFullOrderReturn: Boolean = false,
        selectedItems: List<OrderItem> = emptyList(),
        allOrderItems: List<OrderItem> = emptyList(),
        refundBankName: String? = null,
        refundAccountNumber: String? = null,
        refundAccountHolder: String? = null
    ): Result<ReturnRequest> {
        val normType = type.trim().uppercase()
        if (normType !in setOf("EXCHANGE", "RETURN")) {
            return Result.failure(IllegalArgumentException("Loại yêu cầu không hợp lệ!"))
        }
        val cleanReason = reason.trim()
        if (cleanReason.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng chọn lý do gửi yêu cầu!"))
        }
        if (imageUrls.size !in OrderFlowRules.MIN_RETURN_PROOF_IMAGES..OrderFlowRules.MAX_RETURN_PROOF_IMAGES) {
            return Result.failure(
                IllegalArgumentException(
                    "Bắt buộc đính kèm từ ${OrderFlowRules.MIN_RETURN_PROOF_IMAGES} đến ${OrderFlowRules.MAX_RETURN_PROOF_IMAGES} ảnh chụp thực tế (bao gồm thân giày và mặt đế giày)!"
                )
            )
        }
        if (normType == "EXCHANGE" && (requestedVariantId.isNullOrBlank() || requestedSize.isNullOrBlank())) {
            return Result.failure(IllegalArgumentException("Vui lòng chọn màu sắc và kích cỡ (size) còn hàng muốn đổi sang!"))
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
            val existingRequestsForOrder = userReturnDocs
                .filter { it.getString("orderId") == order.orderId }
                .mapNotNull { doc -> doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id) }

            val nowPreCheck = Timestamp.now().seconds
            val baseCompletedSeconds = (order.completedAt ?: order.updatedAt).seconds
            if (baseCompletedSeconds > 0L && (nowPreCheck - baseCompletedSeconds) > OrderFlowRules.RETURN_WINDOW_SECONDS) {
                return Result.failure(IllegalStateException("Đơn hàng đã quá thời hạn 7 ngày hỗ trợ đổi/trả kể từ ngày hoàn tất!"))
            }
            if (existingRequestsForOrder.size >= 2) {
                return Result.failure(IllegalStateException("Đơn hàng này đã sử dụng hết lượt gửi bổ sung yêu cầu đổi/trả (tối đa 2 lần)!"))
            }
            if (existingRequestsForOrder.size == 1 &&
                existingRequestsForOrder.first().status.trim().uppercase() != "REJECTED"
            ) {
                return Result.failure(IllegalStateException("Đơn hàng này đang có hoặc đã hoàn tất yêu cầu đổi/trả, không thể gửi trùng lặp!"))
            }

            val effectiveAllOrderItems = if (allOrderItems.isNotEmpty()) {
                allOrderItems
            } else {
                try {
                    db.collection("orders")
                        .document(order.orderId)
                        .collection("items")
                        .get()
                        .await()
                        .toObjects(OrderItem::class.java)
                } catch (_: Exception) {
                    emptyList()
                }
            }.ifEmpty { listOf(item) }

            val createdReq = db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(order.orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }
                val liveOrder = orderSnap.toObject(Order::class.java)?.copy(orderId = orderSnap.id)
                    ?: throw IllegalStateException("Không đọc được dữ liệu đơn hàng!")

                if (!OrderFlowRules.canSubmitReturnRequest(liveOrder, existingRequestsForOrder, now.seconds)) {
                    throw IllegalStateException("Đơn hàng hiện không đủ điều kiện gửi yêu cầu Đổi/Trả mới!")
                }

                val isReturn = normType == "RETURN"
                var finalRequestedColor: String? = null

                if (!isReturn) {
                    val reqVarId = requestedVariantId?.trim().orEmpty()
                    if (item.productId.isBlank() || reqVarId.isBlank()) {
                        throw IllegalArgumentException("Vui lòng chọn biến thể màu/size muốn đổi sang!")
                    }
                    val reqVarRef = db.collection("products")
                        .document(item.productId)
                        .collection("variants")
                        .document(reqVarId)
                    val reqVarSnap = transaction.get(reqVarRef)
                    if (!reqVarSnap.exists()) {
                        throw IllegalStateException("Biến thể sản phẩm muốn đổi không tồn tại trên hệ thống!")
                    }
                    val candidateVariant = reqVarSnap.toObject(Variant::class.java)?.copy(variantId = reqVarSnap.id)
                        ?: throw IllegalStateException("Không đọc được thông tin biến thể muốn đổi!")

                    val resolvedReqColor = requestedColor?.trim()?.takeIf { it.isNotBlank() }
                        ?: candidateVariant.color.trim()
                    if (resolvedReqColor.isBlank()) {
                        throw IllegalArgumentException("Vui lòng chọn màu sắc và kích cỡ muốn đổi sang!")
                    }
                    if (candidateVariant.variantId == item.variantId) {
                        throw IllegalArgumentException("Biến thể muốn đổi trùng với sản phẩm hiện tại của đơn hàng!")
                    }
                    if (candidateVariant.status.trim().uppercase() == "DISABLED") {
                        throw IllegalStateException("Phiên bản màu $resolvedReqColor - Size ${requestedSize?.trim().orEmpty()} hiện đã ngừng kinh doanh!")
                    }
                    if (candidateVariant.stock < item.quantity.coerceAtLeast(1)) {
                        throw IllegalStateException("Phiên bản màu $resolvedReqColor - Size ${requestedSize?.trim().orEmpty()} vừa hết hàng trong kho, vui lòng chọn biến thể khác hoặc chuyển sang Trả hàng hoàn tiền!")
                    }
                    if (abs(candidateVariant.price - item.unitPrice) >= 1.0) {
                        throw IllegalArgumentException("Chỉ hỗ trợ đổi trực tiếp sang màu/size đồng giá trong cùng mẫu giày. Để đổi sang phiên bản chênh lệch giá, vui lòng chọn Trả hàng hoàn tiền và đặt đơn mới!")
                    }
                    finalRequestedColor = resolvedReqColor
                }

                val returnRef = db.collection("returnRequests").document()
                val resolvedFaultParty = OrderFlowRules.resolveFaultParty(normType, cleanReason)

                val effectiveSelectedItems = if (isReturn) {
                    if (isFullOrderReturn) {
                        effectiveAllOrderItems
                    } else {
                        selectedItems.ifEmpty { listOf(item) }
                    }
                } else {
                    listOf(item)
                }

                val coversEntireOrder = isReturn && (
                    isFullOrderReturn || (
                        effectiveAllOrderItems.isNotEmpty() &&
                            effectiveSelectedItems.size == effectiveAllOrderItems.size &&
                            effectiveAllOrderItems.all { a ->
                                effectiveSelectedItems.any { s ->
                                    ((s.itemId.isNotBlank() && s.itemId == a.itemId) || s.variantId == a.variantId) &&
                                        s.quantity >= a.quantity
                                }
                            }
                        )
                    )

                val refundAmt = if (isReturn) {
                    OrderFlowRules.calculateReturnRefundAmount(
                        order = liveOrder,
                        allOrderItems = effectiveAllOrderItems,
                        selectedItems = effectiveSelectedItems,
                        isFullOrderReturn = coversEntireOrder,
                        faultParty = resolvedFaultParty
                    )
                } else {
                    0.0
                }

                val cleanBank = refundBankName?.trim()?.takeIf { it.isNotBlank() }
                val cleanAccNo = refundAccountNumber?.trim()?.takeIf { it.isNotBlank() }
                val cleanHolder = refundAccountHolder?.let { OrderFlowRules.normalizeAccountHolderName(it) }?.takeIf { it.isNotBlank() }
                val hasValidInitialBank = isReturn && OrderFlowRules.hasCompleteBankInfo(cleanBank, cleanAccNo, cleanHolder)

                val returnedIds = effectiveSelectedItems
                    .map { it.itemId.ifBlank { it.variantId } }
                    .filter { it.isNotBlank() }
                val totalQty = effectiveSelectedItems.sumOf { it.quantity.coerceAtLeast(1) }.coerceAtLeast(1)
                val attemptNumber = (existingRequestsForOrder.size + 1).coerceAtLeast(1)
                val primaryDisplayName = if (coversEntireOrder && effectiveAllOrderItems.size > 1) {
                    "${item.productName} (+${effectiveAllOrderItems.size - 1} sản phẩm)"
                } else {
                    item.productName
                }

                val reqObj = ReturnRequest(
                    returnId = returnRef.id,
                    orderId = order.orderId,
                    orderCode = liveOrder.orderCode.ifBlank { order.orderCode },
                    orderItemId = item.itemId,
                    userId = liveOrder.userId.ifBlank { effectiveUid },
                    productId = item.productId,
                    productName = primaryDisplayName,
                    currentVariantId = item.variantId,
                    requestedVariantId = if (!isReturn) requestedVariantId?.trim() else null,
                    itemQuantity = totalQty,
                    type = normType,
                    reason = cleanReason,
                    description = description?.trim()?.ifBlank { cleanReason } ?: cleanReason,
                    imageUrls = imageUrls,
                    currentSize = item.size.ifBlank { null },
                    requestedSize = if (!isReturn) requestedSize?.trim() else null,
                    currentColor = item.color.ifBlank { null },
                    requestedColor = if (!isReturn) finalRequestedColor else null,
                    isFullOrderReturn = coversEntireOrder,
                    returnedItemIds = returnedIds,
                    faultParty = resolvedFaultParty,
                    attemptCount = attemptNumber,
                    exchangeReserved = false,
                    refundAmount = refundAmt,
                    refundBankName = if (hasValidInitialBank) cleanBank else null,
                    refundAccountNumber = if (hasValidInitialBank) cleanAccNo else null,
                    refundAccountHolder = if (hasValidInitialBank) cleanHolder else null,
                    bankInfoLocked = false,
                    restockedToInventory = false,
                    status = "PENDING",
                    createdAt = now,
                    updatedAt = now
                )

                transaction.set(returnRef, reqObj)

                val nextOrderStatus = if (isReturn) "RETURN_REQUESTED" else "EXCHANGE_REQUESTED"
                val orderUpdates = mutableMapOf<String, Any?>(
                    "orderStatus" to nextOrderStatus,
                    "activeReturnId" to returnRef.id,
                    "returnStatus" to "PENDING",
                    "updatedAt" to now
                )
                if (isReturn) {
                    orderUpdates["refundAmount"] = refundAmt
                    orderUpdates["bankInfoLocked"] = false
                    orderUpdates["bankErrorNote"] = null
                    if (hasValidInitialBank) {
                        orderUpdates["refundBankName"] = cleanBank
                        orderUpdates["refundAccountNumber"] = cleanAccNo
                        orderUpdates["refundAccountHolder"] = cleanHolder
                    }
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
     * Bước 1 (ADMIN / SUPPORT): Duyệt (APPROVED) hoặc Từ chối (REJECTED) yêu cầu Đổi / Trả hàng:
     * - Nếu Duyệt ĐỔI HÀNG (EXCHANGE): tạm giữ ngay `-qty` tồn kho biến thể mới (`EXCHANGE_RESERVE`, KHÔNG đổi `soldCount`),
     *   đặt hạn 7 ngày gửi đôi cũ về kho (`exchangeReturnDeadlineAt`), chuyển Order sang `EXCHANGE_APPROVED`.
     *   Nếu kho vừa hết hàng -> ném `OUT_OF_STOCK:...` để nhân viên chuyển yêu cầu sang Trả hàng hoàn tiền!
     * - Nếu Duyệt TRẢ HÀNG (RETURN): chuyển Order sang `RETURN_APPROVED`, nhắc khách bổ sung STK nhận hoàn tiền.
     * - Nếu Từ chối: trả Order về `DELIVERED` kèm `returnStatus = REJECTED`.
     */
    suspend fun reviewReturnRequestWithTransaction(
        returnId: String,
        orderId: String,
        approve: Boolean,
        adminNote: String,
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

                // READ PHASE
                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Đổi/Trả!")
                }
                val currentStatus = (retSnap.getString("status") ?: "PENDING").uppercase()
                if (currentStatus != "PENDING") {
                    throw IllegalStateException("Yêu cầu này đã được xử lý trước đó ($currentStatus)!")
                }
                val orderSnap = orderRef?.let { transaction.get(it) }

                val reqType = (retSnap.getString("type") ?: "RETURN").uppercase()
                val isExchange = reqType == "EXCHANGE"
                val pid = retSnap.getString("productId")?.takeIf { it.isNotBlank() } ?: fallbackItem?.productId.orEmpty()
                val reqVarId = retSnap.getString("requestedVariantId")?.trim().orEmpty()
                val qty = (retSnap.getLong("itemQuantity")?.toInt()?.takeIf { it > 0 })
                    ?: fallbackItem?.quantity?.coerceAtLeast(1)
                    ?: 1

                val pRef = if (approve && isExchange && pid.isNotBlank()) db.collection("products").document(pid) else null
                val vRef = if (pRef != null && reqVarId.isNotBlank()) pRef.collection("variants").document(reqVarId) else null
                val pSnap = pRef?.let { transaction.get(it) }
                val vSnap = vRef?.let { transaction.get(it) }

                if (approve && isExchange) {
                    if (vRef == null || vSnap == null || !vSnap.exists()) {
                        throw IllegalStateException("OUT_OF_STOCK:Biến thể đổi đã hết hàng trong kho, bạn có thể chuyển yêu cầu sang Trả hàng hoàn tiền!")
                    }
                    val varStatus = (vSnap.getString("status") ?: "ACTIVE").uppercase()
                    val availStock = vSnap.getLong("stock")?.toInt() ?: 0
                    if (varStatus == "DISABLED" || availStock < qty) {
                        throw IllegalStateException("OUT_OF_STOCK:Biến thể đổi đã hết hàng trong kho, bạn có thể chuyển yêu cầu sang Trả hàng hoàn tiền!")
                    }
                }

                // WRITE PHASE
                val reqColor = retSnap.getString("requestedColor")?.takeIf { it.isNotBlank() }
                    ?: vSnap?.getString("color")?.takeIf { it.isNotBlank() }
                val reqSize = retSnap.getString("requestedSize")?.takeIf { it.isNotBlank() }
                    ?: vSnap?.getString("size")?.takeIf { it.isNotBlank() }

                val cleanNote = adminNote.trim().ifBlank {
                    when {
                        approve && isExchange -> {
                            val targetDesc = listOfNotNull(reqColor, reqSize).joinToString("/")
                                .ifBlank { reqSize ?: "kích cỡ mới" }
                            "Cửa hàng đã duyệt yêu cầu đổi sang $targetDesc và đã giữ sẵn sản phẩm cho bạn. Vui lòng đóng gói đôi cũ gửi về kho trong vòng 7 ngày."
                        }
                        approve && !isExchange -> {
                            "Cửa hàng đã duyệt yêu cầu trả hàng hoàn tiền. Vui lòng cập nhật số tài khoản ngân hàng nhận hoàn tiền ngay trên đơn hàng và đóng gói sản phẩm chờ thu hồi."
                        }
                        else -> {
                            "Yêu cầu chưa đủ điều kiện ${if (isExchange) "đổi hàng" else "trả hàng hoàn tiền"} theo chính sách cửa hàng."
                        }
                    }
                }

                if (approve && isExchange && vRef != null && vSnap != null) {
                    val currentStock = vSnap.getLong("stock")?.toInt() ?: 0
                    val newStock = (currentStock - qty).coerceAtLeast(0)
                    transaction.update(
                        vRef,
                        mapOf(
                            "stock" to newStock,
                            "status" to if (newStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                            "updatedAt" to now
                        )
                    )

                    if (pRef != null && pSnap != null && pSnap.exists()) {
                        val curTotal = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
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
                                "status" to newParentStatus,
                                "updatedAt" to now
                            )
                        )
                    }

                    val logRef = db.collection("inventory_logs").document()
                    val orderCodeLabel = retSnap.getString("orderCode")?.takeIf { it.isNotBlank() } ?: orderId.take(8)
                    val targetDesc = listOfNotNull(reqColor, reqSize).joinToString("/")
                    val reserveLog = InventoryLog(
                        logId = logRef.id,
                        variantId = reqVarId,
                        productId = pid,
                        type = "EXCHANGE_RESERVE",
                        quantity = -qty,
                        previousStock = currentStock,
                        newStock = newStock,
                        reason = "Giữ chỗ sản phẩm đổi $targetDesc cho đơn #$orderCodeLabel (hạn 7 ngày thu hồi đôi cũ)",
                        createdBy = staffId.ifBlank { getCurrentUserId() },
                        createdAt = now
                    )
                    transaction.set(logRef, reserveLog)

                    val deadlineAt = Timestamp(now.seconds + OrderFlowRules.EXCHANGE_RETURN_DEADLINE_SECONDS, 0)
                    transaction.update(
                        retRef,
                        mapOf(
                            "status" to "APPROVED",
                            "exchangeReserved" to true,
                            "exchangeReturnDeadlineAt" to deadlineAt,
                            "requestedColor" to reqColor,
                            "adminNote" to cleanNote,
                            "updatedAt" to now
                        )
                    )

                    if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                        transaction.update(
                            orderRef,
                            mapOf(
                                "orderStatus" to "EXCHANGE_APPROVED",
                                "returnStatus" to "APPROVED",
                                "activeReturnId" to returnId,
                                "updatedAt" to now
                            )
                        )
                    }
                } else if (approve) {
                    // Duyệt RETURN
                    transaction.update(
                        retRef,
                        mapOf(
                            "status" to "APPROVED",
                            "adminNote" to cleanNote,
                            "updatedAt" to now
                        )
                    )
                    if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                        transaction.update(
                            orderRef,
                            mapOf(
                                "orderStatus" to "RETURN_APPROVED",
                                "returnStatus" to "APPROVED",
                                "activeReturnId" to returnId,
                                "updatedAt" to now
                            )
                        )
                    }
                } else {
                    // Từ chối (REJECTED)
                    transaction.update(
                        retRef,
                        mapOf(
                            "status" to "REJECTED",
                            "adminNote" to cleanNote,
                            "updatedAt" to now
                        )
                    )
                    if (orderRef != null && orderSnap != null && orderSnap.exists()) {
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
     * Dự phòng khi biến thể khách muốn Đổi vừa hết hàng trước lúc duyệt (`type == EXCHANGE` & `status == PENDING`):
     * Chuyển trực tiếp yêu cầu sang Trả hàng hoàn tiền (`type = RETURN`, `status = APPROVED`), tính tiền hoàn Prorated,
     * cập nhật Order sang `RETURN_APPROVED` và gửi thông báo mời khách nhập STK nhận hoàn tiền!
     */
    suspend fun convertExchangeToReturnWithTransaction(
        returnId: String,
        orderId: String,
        staffNote: String = "",
        staffId: String = ""
    ): Result<Unit> {
        return try {
            val allItems = if (orderId.isNotBlank()) {
                try {
                    db.collection("orders").document(orderId).collection("items").get().await()
                        .toObjects(OrderItem::class.java)
                } catch (_: Exception) {
                    emptyList()
                }
            } else emptyList()

            var targetUid = ""
            var resolvedOrderId = orderId
            var resolvedOrderCode = ""
            var computedRefundAmt = 0.0
            var finalStaffNote = ""

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu đổi hàng!")
                }
                val reqType = (retSnap.getString("type") ?: "").uppercase()
                val curStatus = (retSnap.getString("status") ?: "").uppercase()
                if (reqType != "EXCHANGE" || curStatus != "PENDING") {
                    throw IllegalStateException("Chỉ có thể chuyển sang Trả hàng hoàn tiền khi yêu cầu Đổi hàng đang ở trạng thái chờ duyệt (PENDING)!")
                }

                if (resolvedOrderId.isBlank()) {
                    resolvedOrderId = retSnap.getString("orderId").orEmpty()
                }
                val orderRef = if (resolvedOrderId.isNotBlank()) db.collection("orders").document(resolvedOrderId) else null
                val orderSnap = orderRef?.let { transaction.get(it) }
                val liveOrder = orderSnap?.toObject(Order::class.java)?.copy(orderId = orderSnap.id)

                targetUid = retSnap.getString("userId").orEmpty().ifBlank { liveOrder?.userId.orEmpty() }
                resolvedOrderCode = retSnap.getString("orderCode").orEmpty().ifBlank { liveOrder?.orderCode.orEmpty() }

                val retItemId = retSnap.getString("orderItemId").orEmpty()
                val retVarId = retSnap.getString("currentVariantId").orEmpty()
                val matchedItems = allItems.filter {
                    (retItemId.isNotBlank() && it.itemId == retItemId) ||
                        (retVarId.isNotBlank() && it.variantId == retVarId)
                }.ifEmpty { allItems.take(1) }

                val isFullOrder = allItems.size <= 1 || matchedItems.size >= allItems.size
                val faultParty = retSnap.getString("faultParty")?.takeIf { it.isNotBlank() }
                    ?: OrderFlowRules.resolveFaultParty("EXCHANGE", retSnap.getString("reason").orEmpty())

                computedRefundAmt = if (liveOrder != null) {
                    OrderFlowRules.calculateReturnRefundAmount(
                        order = liveOrder,
                        allOrderItems = allItems,
                        selectedItems = matchedItems,
                        isFullOrderReturn = isFullOrder,
                        faultParty = faultParty
                    )
                } else {
                    0.0
                }

                finalStaffNote = staffNote.trim().ifBlank {
                    "Biến thể màu/size bạn chọn hiện đã hết hàng trong kho. Cửa hàng đã chuyển yêu cầu sang Trả hàng hoàn tiền và duyệt ngay — vui lòng mở chi tiết đơn để cung cấp số tài khoản nhận hoàn tiền."
                }

                transaction.update(
                    retRef,
                    mapOf(
                        "type" to "RETURN",
                        "status" to "APPROVED",
                        "isFullOrderReturn" to isFullOrder,
                        "returnedItemIds" to matchedItems.map { it.itemId.ifBlank { it.variantId } }.filter { it.isNotBlank() },
                        "refundAmount" to computedRefundAmt,
                        "requestedVariantId" to null,
                        "requestedSize" to null,
                        "requestedColor" to null,
                        "exchangeReserved" to false,
                        "exchangeReturnDeadlineAt" to null,
                        "adminNote" to finalStaffNote,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "RETURN_APPROVED",
                            "returnStatus" to "APPROVED",
                            "activeReturnId" to returnId,
                            "refundAmount" to computedRefundAmt,
                            "bankInfoLocked" to false,
                            "bankErrorNote" to null,
                            "updatedAt" to now
                        )
                    )
                }
            }.await()

            if (targetUid.isNotBlank() && resolvedOrderId.isNotBlank()) {
                try {
                    val notifRepo = NotificationRepository()
                    notifRepo.notifyReturnStepUpdated(
                        returnId = returnId,
                        targetUserId = targetUid,
                        orderId = resolvedOrderId,
                        orderCode = resolvedOrderCode,
                        type = "RETURN",
                        stepStatus = "EXCHANGE_CONVERTED_TO_RETURN",
                        note = finalStaffNote,
                        refundAmount = computedRefundAmt
                    )
                    notifRepo.notifyCustomerNeedBankInfo(
                        targetUserId = targetUid,
                        orderId = resolvedOrderId,
                        orderCode = resolvedOrderCode,
                        refundAmount = computedRefundAmt,
                        isReturnFlow = true
                    )
                } catch (_: Exception) {}
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Hủy yêu cầu Đổi hàng quá hạn 7 ngày khách không gửi sản phẩm cũ về kho (`type == EXCHANGE` & `status == APPROVED`):
     * Giải phóng nguyên tử `+qty` tồn kho biến thể mới đã giữ chỗ (`EXCHANGE_RESERVE_RELEASE`) và trả Order về `DELIVERED`.
     */
    suspend fun cancelExpiredExchangeWithTransaction(
        returnId: String,
        orderId: String,
        reason: String = "Quá thời hạn 7 ngày khách hàng chưa gửi sản phẩm cũ về kho để đổi hàng.",
        staffId: String = ""
    ): Result<Unit> {
        val cleanReason = reason.trim().ifBlank {
            "Quá thời hạn 7 ngày khách hàng chưa gửi sản phẩm cũ về kho để đổi hàng."
        }
        return try {
            var targetUid = ""
            var resolvedOrderId = orderId
            var resolvedOrderCode = ""

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu đổi hàng!")
                }

                val reqType = (retSnap.getString("type") ?: "").uppercase()
                val curStatus = (retSnap.getString("status") ?: "").uppercase()
                if (reqType != "EXCHANGE" || curStatus != "APPROVED") {
                    throw IllegalStateException("Chỉ có thể hủy quá hạn khi yêu cầu Đổi hàng đang ở trạng thái Đã duyệt chờ thu hồi (APPROVED)!")
                }

                if (resolvedOrderId.isBlank()) {
                    resolvedOrderId = retSnap.getString("orderId").orEmpty()
                }
                val orderRef = if (resolvedOrderId.isNotBlank()) db.collection("orders").document(resolvedOrderId) else null
                val orderSnap = orderRef?.let { transaction.get(it) }

                targetUid = retSnap.getString("userId").orEmpty().ifBlank { orderSnap?.getString("userId").orEmpty() }
                resolvedOrderCode = retSnap.getString("orderCode").orEmpty().ifBlank { orderSnap?.getString("orderCode").orEmpty() }

                val wasReserved = retSnap.getBoolean("exchangeReserved") ?: false
                val pid = retSnap.getString("productId").orEmpty()
                val reqVarId = retSnap.getString("requestedVariantId").orEmpty()
                val qty = (retSnap.getLong("itemQuantity")?.toInt()?.takeIf { it > 0 }) ?: 1

                val pRef = if (wasReserved && pid.isNotBlank()) db.collection("products").document(pid) else null
                val vRef = if (pRef != null && reqVarId.isNotBlank()) pRef.collection("variants").document(reqVarId) else null
                val pSnap = pRef?.let { transaction.get(it) }
                val vSnap = vRef?.let { transaction.get(it) }

                // WRITE PHASE: Giải phóng kho đã giữ chỗ
                if (wasReserved && vRef != null && vSnap != null && vSnap.exists()) {
                    val curStock = vSnap.getLong("stock")?.toInt() ?: 0
                    val restoredStock = curStock + qty
                    transaction.update(
                        vRef,
                        mapOf(
                            "stock" to restoredStock,
                            "status" to if (restoredStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                            "updatedAt" to now
                        )
                    )

                    if (pRef != null && pSnap != null && pSnap.exists()) {
                        val curTotal = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
                        val curParentStatus = pSnap.getString("status") ?: "ACTIVE"
                        val restoredTotal = curTotal + qty
                        val nextParentStatus = when {
                            curParentStatus == "DISABLED" -> "DISABLED"
                            restoredTotal > 0 -> "ACTIVE"
                            else -> "OUT_OF_STOCK"
                        }
                        transaction.update(
                            pRef,
                            mapOf(
                                "totalStockQuantity" to restoredTotal,
                                "status" to nextParentStatus,
                                "updatedAt" to now
                            )
                        )
                    }

                    val logRef = db.collection("inventory_logs").document()
                    val codeLabel = resolvedOrderCode.ifBlank { resolvedOrderId.take(8) }
                    val releaseLog = InventoryLog(
                        logId = logRef.id,
                        variantId = reqVarId,
                        productId = pid,
                        type = "EXCHANGE_RESERVE_RELEASE",
                        quantity = qty,
                        previousStock = curStock,
                        newStock = restoredStock,
                        reason = "Giải phóng tồn kho giữ chỗ do hủy yêu cầu đổi quá hạn (Đơn #$codeLabel)",
                        createdBy = staffId.ifBlank { getCurrentUserId() },
                        createdAt = now
                    )
                    transaction.set(logRef, releaseLog)
                }

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "REJECTED",
                        "exchangeReserved" to false,
                        "exchangeReturnDeadlineAt" to null,
                        "adminNote" to cleanReason,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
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
            }.await()

            if (targetUid.isNotBlank() && resolvedOrderId.isNotBlank()) {
                try {
                    NotificationRepository().notifyReturnStepUpdated(
                        returnId = returnId,
                        targetUserId = targetUid,
                        orderId = resolvedOrderId,
                        orderCode = resolvedOrderCode,
                        type = "EXCHANGE",
                        stepStatus = "EXCHANGE_EXPIRED",
                        note = cleanReason
                    )
                } catch (_: Exception) {}
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Bước 2 (ADMIN / SUPPORT): Kiểm định vật lý sản phẩm thu hồi tại kho (`qcOutcome` = `PASSED_RESTOCK` | `PASSED_DEFECTIVE` | `FAILED`):
     * - `PASSED_RESTOCK`: Sản phẩm nguyên vẹn -> cộng lại `variants.stock` & `totalStockQuantity`, giảm `soldCount`/`totalSoldCount`, ghi `RETURN_RESTOCK`.
     * - `PASSED_DEFECTIVE`: Lỗi kỹ thuật NSX -> KHÔNG cộng vào `stock`/`totalStockQuantity` (chống bán lại giày lỗi!), chỉ giảm `soldCount`/`totalSoldCount`, ghi `RETURN_DEFECTIVE`.
     * - `FAILED`: Bắt buộc >= 2 ảnh tại kho + ghi chú -> nếu `EXCHANGE` có giữ chỗ thì giải phóng `+qty` (`EXCHANGE_RESERVE_RELEASE`), chuyển Order về `DELIVERED` kèm `returnStatus = INSPECTION_FAILED`.
     * - Với `RETURN` đạt kiểm định: tự động phân nhánh sang `READY_FOR_REFUND` (nếu đã đủ STK hợp lệ) hoặc `AWAITING_BANK_INFO` (nếu thiếu STK).
     */
    suspend fun inspectReturnedItemWithTransaction(
        returnId: String,
        orderId: String,
        qcOutcome: String,
        qcNote: String = "",
        qcImageUrls: List<String> = emptyList(),
        staffId: String = ""
    ): Result<String> {
        val normOutcome = qcOutcome.trim().uppercase()
        if (normOutcome !in setOf("PASSED_RESTOCK", "PASSED_DEFECTIVE", "FAILED")) {
            return Result.failure(IllegalArgumentException("Kết quả kiểm định kho không hợp lệ ($qcOutcome)!"))
        }
        val cleanQcNote = qcNote.trim()
        if (normOutcome == "FAILED") {
            if (cleanQcNote.isBlank()) {
                return Result.failure(IllegalArgumentException("Vui lòng ghi rõ lý do sản phẩm không đạt kiểm định vật lý tại kho!"))
            }
            if (qcImageUrls.size < OrderFlowRules.MIN_QC_FAIL_IMAGES) {
                return Result.failure(
                    IllegalArgumentException(
                        "Bắt buộc chụp/tải tối thiểu ${OrderFlowRules.MIN_QC_FAIL_IMAGES} ảnh thực tế tại kho khi từ chối kiểm định!"
                    )
                )
            }
        }

        return try {
            val orderItems = if (orderId.isNotBlank()) {
                try {
                    db.collection("orders").document(orderId).collection("items").get().await()
                        .toObjects(OrderItem::class.java)
                } catch (_: Exception) {
                    emptyList()
                }
            } else emptyList()

            val nextRetStatusResult = db.runTransaction { transaction ->
                val now = Timestamp.now()
                val effectiveStaffId = staffId.ifBlank { getCurrentUserId() }
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null

                // READ PHASE
                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Đổi/Trả!")
                }
                val currentStatus = (retSnap.getString("status") ?: "").uppercase()
                if (currentStatus != "APPROVED") {
                    throw IllegalStateException("Chỉ có thể kiểm định kho khi yêu cầu đang ở trạng thái Đã duyệt chờ thu hồi (APPROVED)!")
                }
                val orderSnap = orderRef?.let { transaction.get(it) }

                val reqType = (retSnap.getString("type") ?: "RETURN").uppercase()
                val isExchange = reqType == "EXCHANGE"
                val wasExchangeReserved = retSnap.getBoolean("exchangeReserved") ?: false
                val isFullReturn = retSnap.getBoolean("isFullOrderReturn")
                    ?: retSnap.getBoolean("fullOrderReturn")
                    ?: false
                val returnedIds = (retSnap.get("returnedItemIds") as? List<*>)
                    ?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
                    .orEmpty()

                val fallbackItem = orderItems.firstOrNull()
                val singlePid = retSnap.getString("productId")?.takeIf { it.isNotBlank() } ?: fallbackItem?.productId.orEmpty()
                val singleVid = retSnap.getString("currentVariantId")?.takeIf { it.isNotBlank() } ?: fallbackItem?.variantId.orEmpty()
                val singleQty = (retSnap.getLong("itemQuantity")?.toInt()?.takeIf { it > 0 })
                    ?: fallbackItem?.quantity?.coerceAtLeast(1)
                    ?: 1

                val itemsToProcess: List<Triple<String, String, Int>> = when {
                    isFullReturn && orderItems.isNotEmpty() -> {
                        orderItems.map { Triple(it.productId, it.variantId, it.quantity.coerceAtLeast(1)) }
                    }
                    returnedIds.size > 1 && orderItems.isNotEmpty() -> {
                        orderItems.filter { it.itemId in returnedIds || it.variantId in returnedIds }
                            .map { Triple(it.productId, it.variantId, it.quantity.coerceAtLeast(1)) }
                            .ifEmpty { listOf(Triple(singlePid, singleVid, singleQty)) }
                    }
                    else -> listOf(Triple(singlePid, singleVid, singleQty))
                }.filter { it.first.isNotBlank() && it.second.isNotBlank() }

                val reqVarId = retSnap.getString("requestedVariantId").orEmpty()
                val needReleaseReserve = normOutcome == "FAILED" && isExchange && wasExchangeReserved &&
                    singlePid.isNotBlank() && reqVarId.isNotBlank()

                val allProductIdsToRead = buildSet {
                    if (normOutcome != "FAILED") {
                        itemsToProcess.forEach { add(it.first) }
                    }
                    if (needReleaseReserve) {
                        add(singlePid)
                    }
                }
                val allVariantPairsToRead = buildSet {
                    if (normOutcome != "FAILED") {
                        itemsToProcess.forEach { add(it.first to it.second) }
                    }
                    if (needReleaseReserve) {
                        add(singlePid to reqVarId)
                    }
                }

                val productSnaps = allProductIdsToRead.associateWith { pid ->
                    val pRef = db.collection("products").document(pid)
                    pRef to transaction.get(pRef)
                }
                val variantSnaps = allVariantPairsToRead.associateWith { (pid, vid) ->
                    val vRef = db.collection("products").document(pid).collection("variants").document(vid)
                    vRef to transaction.get(vRef)
                }

                val orderCodeLabel = retSnap.getString("orderCode")?.takeIf { it.isNotBlank() }
                    ?: orderSnap?.getString("orderCode")?.takeIf { it.isNotBlank() }
                    ?: orderId.take(8)

                // WRITE PHASE
                if (normOutcome == "FAILED") {
                    if (needReleaseReserve) {
                        val reservePair = variantSnaps[singlePid to reqVarId]
                        if (reservePair != null && reservePair.second.exists()) {
                            val (rvRef, rvSnap) = reservePair
                            val curStock = rvSnap.getLong("stock")?.toInt() ?: 0
                            val restoredStock = curStock + singleQty
                            transaction.update(
                                rvRef,
                                mapOf(
                                    "stock" to restoredStock,
                                    "status" to if (restoredStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                                    "updatedAt" to now
                                )
                            )

                            val pPair = productSnaps[singlePid]
                            if (pPair != null && pPair.second.exists()) {
                                val (pRef, pSnap) = pPair
                                val curTotal = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
                                val curParentStatus = pSnap.getString("status") ?: "ACTIVE"
                                val restoredTotal = curTotal + singleQty
                                val nextParentStatus = when {
                                    curParentStatus == "DISABLED" -> "DISABLED"
                                    restoredTotal > 0 -> "ACTIVE"
                                    else -> "OUT_OF_STOCK"
                                }
                                transaction.update(
                                    pRef,
                                    mapOf(
                                        "totalStockQuantity" to restoredTotal,
                                        "status" to nextParentStatus,
                                        "updatedAt" to now
                                    )
                                )
                            }

                            val logRef = db.collection("inventory_logs").document()
                            val releaseLog = InventoryLog(
                                logId = logRef.id,
                                variantId = reqVarId,
                                productId = singlePid,
                                type = "EXCHANGE_RESERVE_RELEASE",
                                quantity = singleQty,
                                previousStock = curStock,
                                newStock = restoredStock,
                                reason = "Giải phóng tồn kho giữ chỗ do sản phẩm cũ không đạt kiểm định kho (Đơn #$orderCodeLabel)",
                                createdBy = effectiveStaffId,
                                createdAt = now
                            )
                            transaction.set(logRef, releaseLog)
                        }
                    }

                    transaction.update(
                        retRef,
                        mapOf(
                            "status" to "INSPECTION_FAILED",
                            "qcOutcome" to "FAILED",
                            "warehouseQcNote" to cleanQcNote,
                            "warehouseQcImageUrls" to qcImageUrls,
                            "inspectedAt" to now,
                            "inspectedBy" to effectiveStaffId,
                            "exchangeReserved" to false,
                            "exchangeReturnDeadlineAt" to null,
                            "restockedToInventory" to false,
                            "updatedAt" to now
                        )
                    )

                    if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                        val existingCompletedAt = orderSnap.getTimestamp("completedAt") ?: now
                        transaction.update(
                            orderRef,
                            mapOf(
                                "orderStatus" to "DELIVERED",
                                "returnStatus" to "INSPECTION_FAILED",
                                "completedAt" to existingCompletedAt,
                                "updatedAt" to now
                            )
                        )
                    }
                    return@runTransaction "INSPECTION_FAILED"
                }

                // Nhánh ĐẠT KIỂM ĐỊNH: PASSED_RESTOCK hoặc PASSED_DEFECTIVE
                val isRestock = normOutcome == "PASSED_RESTOCK"
                var didRestockAny = false
                val productStockDelta = mutableMapOf<String, Int>()
                val productSoldReduction = mutableMapOf<String, Int>()

                // Nhóm theo (pid, vid) để tránh ghi đè nếu có 2 dòng trùng biến thể
                val aggregatedVariants = itemsToProcess
                    .groupBy { it.first to it.second }
                    .mapValues { entry -> entry.value.sumOf { it.third } }

                aggregatedVariants.forEach { (key, qty) ->
                    val (pid, vid) = key
                    val vPair = variantSnaps[pid to vid]
                    if (vPair != null && vPair.second.exists()) {
                        val (vRef, vSnap) = vPair
                        val currentStock = vSnap.getLong("stock")?.toInt() ?: 0
                        val currentSold = vSnap.getLong("soldCount")?.toInt() ?: 0
                        val newSold = (currentSold - qty).coerceAtLeast(0)

                        if (isRestock) {
                            val newStock = currentStock + qty
                            transaction.update(
                                vRef,
                                mapOf(
                                    "stock" to newStock,
                                    "soldCount" to newSold,
                                    "status" to if (newStock > 0) "ACTIVE" else "OUT_OF_STOCK",
                                    "updatedAt" to now
                                )
                            )
                            productStockDelta[pid] = (productStockDelta[pid] ?: 0) + qty
                            productSoldReduction[pid] = (productSoldReduction[pid] ?: 0) + qty

                            val logRef = db.collection("inventory_logs").document()
                            val log = InventoryLog(
                                logId = logRef.id,
                                variantId = vid,
                                productId = pid,
                                type = "RETURN_RESTOCK",
                                quantity = qty,
                                previousStock = currentStock,
                                newStock = newStock,
                                reason = cleanQcNote.ifBlank {
                                    "Nhập lại kho sản phẩm đổi/trả nguyên vẹn đạt kiểm định (Đơn #$orderCodeLabel)"
                                },
                                createdBy = effectiveStaffId,
                                createdAt = now
                            )
                            transaction.set(logRef, log)
                            didRestockAny = true
                        } else {
                            // PASSED_DEFECTIVE: KHÔNG cộng stock khả dụng, chỉ giảm soldCount và ghi log hàng lỗi NSX
                            transaction.update(
                                vRef,
                                mapOf(
                                    "soldCount" to newSold,
                                    "updatedAt" to now
                                )
                            )
                            productSoldReduction[pid] = (productSoldReduction[pid] ?: 0) + qty

                            val logRef = db.collection("inventory_logs").document()
                            val log = InventoryLog(
                                logId = logRef.id,
                                variantId = vid,
                                productId = pid,
                                type = "RETURN_DEFECTIVE",
                                quantity = 0,
                                previousStock = currentStock,
                                newStock = currentStock,
                                reason = cleanQcNote.ifBlank {
                                    "Nhập kho hàng lỗi NSX, không bán lại (Đơn #$orderCodeLabel)"
                                },
                                createdBy = effectiveStaffId,
                                createdAt = now
                            )
                            transaction.set(logRef, log)
                        }
                    }
                }

                // Cập nhật tổng hợp trên từng Product cha
                val affectedProducts = (productStockDelta.keys + productSoldReduction.keys).toSet()
                affectedProducts.forEach { pid ->
                    val pPair = productSnaps[pid]
                    if (pPair != null && pPair.second.exists()) {
                        val (pRef, pSnap) = pPair
                        val curTotalStock = pSnap.getLong("totalStockQuantity")?.toInt() ?: 0
                        val curTotalSold = pSnap.getLong("totalSoldCount")?.toInt() ?: 0
                        val curParentStatus = pSnap.getString("status") ?: "ACTIVE"

                        val stockAdd = productStockDelta[pid] ?: 0
                        val soldSub = productSoldReduction[pid] ?: 0
                        val newTotalStock = curTotalStock + stockAdd
                        val newTotalSold = (curTotalSold - soldSub).coerceAtLeast(0)
                        val newParentStatus = when {
                            curParentStatus == "DISABLED" -> "DISABLED"
                            newTotalStock > 0 -> "ACTIVE"
                            else -> "OUT_OF_STOCK"
                        }

                        val pUpdates = mutableMapOf<String, Any>(
                            "totalSoldCount" to newTotalSold,
                            "updatedAt" to now
                        )
                        if (stockAdd > 0) {
                            pUpdates["totalStockQuantity"] = newTotalStock
                            pUpdates["status"] = newParentStatus
                        }
                        transaction.update(pRef, pUpdates)
                    }
                }

                val liveBank = retSnap.getString("refundBankName")?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap?.getString("refundBankName")?.trim()?.takeIf { it.isNotBlank() }
                val liveAccNo = retSnap.getString("refundAccountNumber")?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap?.getString("refundAccountNumber")?.trim()?.takeIf { it.isNotBlank() }
                val liveHolder = retSnap.getString("refundAccountHolder")?.let { OrderFlowRules.normalizeAccountHolderName(it) }?.takeIf { it.isNotBlank() }
                    ?: orderSnap?.getString("refundAccountHolder")?.let { OrderFlowRules.normalizeAccountHolderName(it) }?.takeIf { it.isNotBlank() }
                val hasValidBank = OrderFlowRules.hasCompleteBankInfo(liveBank, liveAccNo, liveHolder)

                val nextRetStatus = if (isExchange) {
                    "INSPECTED_PASSED"
                } else if (hasValidBank) {
                    "READY_FOR_REFUND"
                } else {
                    "AWAITING_BANK_INFO"
                }
                val nextOrderStatus = if (isExchange) "EXCHANGE_PROCESSING" else "RETURN_PROCESSING"

                val retUpdates = mutableMapOf<String, Any?>(
                    "status" to nextRetStatus,
                    "qcOutcome" to normOutcome,
                    "warehouseQcNote" to cleanQcNote.ifBlank { null },
                    "warehouseQcImageUrls" to qcImageUrls,
                    "inspectedAt" to now,
                    "inspectedBy" to effectiveStaffId,
                    "restockedToInventory" to (isRestock && didRestockAny),
                    "updatedAt" to now
                )
                if (!isExchange && hasValidBank) {
                    retUpdates["refundBankName"] = liveBank
                    retUpdates["refundAccountNumber"] = liveAccNo
                    retUpdates["refundAccountHolder"] = liveHolder
                }
                transaction.update(retRef, retUpdates)

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    val orderUpdates = mutableMapOf<String, Any?>(
                        "orderStatus" to nextOrderStatus,
                        "returnStatus" to nextRetStatus,
                        "updatedAt" to now
                    )
                    if (!isExchange && hasValidBank) {
                        orderUpdates["refundBankName"] = liveBank
                        orderUpdates["refundAccountNumber"] = liveAccNo
                        orderUpdates["refundAccountHolder"] = liveHolder
                    }
                    transaction.update(orderRef, orderUpdates)
                }

                nextRetStatus
            }.await()

            Result.success(nextRetStatusResult)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Tương thích ngược với các điểm gọi Phase 1 trên `AdminCustomerOpsScreen`:
     * Chuyển sang `inspectReturnedItemWithTransaction` (`PASSED_RESTOCK` hoặc `PASSED_DEFECTIVE`).
     */
    suspend fun confirmReturnItemReceivedWithTransaction(
        returnId: String,
        orderId: String,
        restockToInventory: Boolean,
        staffId: String
    ): Result<Unit> {
        val outcome = if (restockToInventory) "PASSED_RESTOCK" else "PASSED_DEFECTIVE"
        return inspectReturnedItemWithTransaction(
            returnId = returnId,
            orderId = orderId,
            qcOutcome = outcome,
            qcNote = "",
            qcImageUrls = emptyList(),
            staffId = staffId
        ).map { }
    }

    /**
     * Bước 3A (ADMIN / SUPPORT - Dành cho EXCHANGE): Xuất kho & Gửi sản phẩm đổi mới cho khách (`INSPECTED_PASSED` / `ITEM_RECEIVED` -> `EXCHANGE_SHIPPING`):
     * - Nếu `exchangeReserved == true`: KHÔNG trừ `stock` / `totalStockQuantity` lần 2! Chỉ tăng `soldCount` / `totalSoldCount` và ghi `InventoryLog(type = EXCHANGE_OUT, quantity = 0)`.
     * - Nếu `exchangeReserved == false` (dữ liệu legacy): kiểm tra & trừ `stock` như bình thường.
     * - Thiết lập `exchangeShippedAt = now` và `exchangeAutoConfirmAt = now + 5 ngày`.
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

            // Hỗ trợ tự động dò variantId theo requestedSize / requestedColor nếu dữ liệu cũ chưa lưu requestedVariantId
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
                val reqColor = preRetSnap.getString("requestedColor")?.trim().orEmpty()
                if (resolvedVarId.isBlank() && preloadedPid.isNotBlank() && reqSize.isNotBlank()) {
                    val variantsSnap = db.collection("products").document(preloadedPid).collection("variants").get().await()
                    val variants = variantsSnap.documents.mapNotNull { d ->
                        d.toObject(Variant::class.java)?.copy(variantId = d.id)
                    }
                    val preferredColor = reqColor.ifBlank { fallbackItem?.color.orEmpty() }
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
                val effectiveStaffId = staffId.ifBlank { getCurrentUserId() }
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null

                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Đổi hàng!")
                }
                val reqType = (retSnap.getString("type") ?: "").uppercase()
                val currentStatus = (retSnap.getString("status") ?: "").uppercase()
                if (reqType != "EXCHANGE" || currentStatus !in setOf("INSPECTED_PASSED", "ITEM_RECEIVED")) {
                    throw IllegalStateException("Chỉ có thể xuất kho gửi sản phẩm đổi khi đôi cũ đã đạt kiểm định tại kho!")
                }
                val orderSnap = orderRef?.let { transaction.get(it) }

                val pid = retSnap.getString("productId")?.takeIf { it.isNotBlank() } ?: preloadedPid
                val targetVarId = resolvedVarId.ifBlank { retSnap.getString("requestedVariantId").orEmpty() }
                val qty = (retSnap.getLong("itemQuantity")?.toInt()?.takeIf { it > 0 })
                    ?: fallbackItem?.quantity?.coerceAtLeast(1)
                    ?: 1
                val wasReserved = retSnap.getBoolean("exchangeReserved") ?: false

                if (pid.isBlank() || targetVarId.isBlank()) {
                    throw IllegalStateException("Không tìm thấy biến thể sản phẩm khả dụng trong kho để xuất đổi!")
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
                val vColor = vSnap.getString("color").orEmpty()
                val vSize = vSnap.getString("size").orEmpty()
                val orderCodeLabel = retSnap.getString("orderCode")?.takeIf { it.isNotBlank() } ?: orderId.take(8)

                if (wasReserved) {
                    // Đã trừ tồn kho giữ chỗ từ bước APPROVED -> chỉ ghi nhận tăng soldCount / totalSoldCount
                    transaction.update(
                        vRef,
                        mapOf(
                            "soldCount" to (currentSold + qty),
                            "updatedAt" to now
                        )
                    )
                    if (pSnap.exists()) {
                        val curTotalSold = pSnap.getLong("totalSoldCount")?.toInt() ?: 0
                        transaction.update(
                            pRef,
                            mapOf(
                                "totalSoldCount" to (curTotalSold + qty),
                                "updatedAt" to now
                            )
                        )
                    }
                    val logRef = db.collection("inventory_logs").document()
                    val log = InventoryLog(
                        logId = logRef.id,
                        variantId = targetVarId,
                        productId = pid,
                        type = "EXCHANGE_OUT",
                        quantity = 0,
                        previousStock = currentStock,
                        newStock = currentStock,
                        reason = "Xuất kho giao sản phẩm đổi đã giữ chỗ ($vColor/$vSize, Đơn #$orderCodeLabel)",
                        createdBy = effectiveStaffId,
                        createdAt = now
                    )
                    transaction.set(logRef, log)
                } else {
                    // Dữ liệu legacy chưa giữ chỗ lúc duyệt -> kiểm tra & trừ kho ngay lúc xuất
                    if (currentStock < qty) {
                        throw IllegalStateException("Tồn kho $vColor Size $vSize hiện chỉ còn $currentStock đôi (cần $qty đôi)!")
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
                    val log = InventoryLog(
                        logId = logRef.id,
                        variantId = targetVarId,
                        productId = pid,
                        type = "EXCHANGE_OUT",
                        quantity = -qty,
                        previousStock = currentStock,
                        newStock = newStock,
                        reason = "Xuất kho sản phẩm đổi mới $vColor/$vSize (Đơn #$orderCodeLabel)",
                        createdBy = effectiveStaffId,
                        createdAt = now
                    )
                    transaction.set(logRef, log)
                }

                val autoConfirmAt = Timestamp(now.seconds + OrderFlowRules.EXCHANGE_AUTO_CONFIRM_SECONDS, 0)
                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "EXCHANGE_SHIPPING",
                        "requestedVariantId" to targetVarId,
                        "requestedColor" to vColor.ifBlank { retSnap.getString("requestedColor") },
                        "exchangeShippedAt" to now,
                        "exchangeAutoConfirmAt" to autoConfirmAt,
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
     * Bước 4A (Khách hàng hoặc Auto-Timeout 5 ngày): Xác nhận đã nhận đúng sản phẩm đổi mới -> Chốt `EXCHANGED` / `COMPLETED`
     * (đồng thời cập nhật biến thể mới trên `orders/{orderId}/items/{itemId}` để mở đánh giá đúng Size/Màu mới nhận).
     */
    suspend fun customerConfirmExchangeReceived(
        returnId: String,
        orderId: String,
        confirmSource: String = "CUSTOMER"
    ): Result<Unit> {
        val normSource = confirmSource.trim().uppercase().ifBlank { "CUSTOMER" }
        return try {
            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null

                // READ PHASE
                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Đổi hàng!")
                }
                val currentStatus = (retSnap.getString("status") ?: "").uppercase()
                val orderSnap = orderRef?.let { transaction.get(it) }

                // Idempotent
                if (currentStatus == "COMPLETED" &&
                    (orderSnap?.getString("orderStatus") ?: "").uppercase() == "EXCHANGED"
                ) {
                    return@runTransaction
                }

                if (normSource == "AUTO_TIMEOUT") {
                    val autoAt = retSnap.getTimestamp("exchangeAutoConfirmAt")
                    if (currentStatus != "EXCHANGE_SHIPPING" || autoAt == null || now.seconds < autoAt.seconds) {
                        return@runTransaction
                    }
                } else if (currentStatus !in setOf("EXCHANGE_SHIPPING", "EXCHANGE_DISPUTED")) {
                    throw IllegalStateException("Yêu cầu Đổi hàng chưa ở trạng thái đang giao sản phẩm mới!")
                }

                val itemDocId = retSnap.getString("orderItemId").orEmpty()
                val orderItemRef = if (orderRef != null && itemDocId.isNotBlank()) {
                    orderRef.collection("items").document(itemDocId)
                } else null
                val orderItemSnap = orderItemRef?.let { transaction.get(it) }

                // WRITE PHASE
                if (orderItemRef != null && orderItemSnap != null && orderItemSnap.exists()) {
                    val itemUpdates = mutableMapOf<String, Any>()
                    retSnap.getString("requestedVariantId")?.takeIf { it.isNotBlank() }?.let {
                        itemUpdates["variantId"] = it
                    }
                    retSnap.getString("requestedSize")?.takeIf { it.isNotBlank() }?.let {
                        itemUpdates["size"] = it
                    }
                    retSnap.getString("requestedColor")?.takeIf { it.isNotBlank() }?.let {
                        itemUpdates["color"] = it
                    }
                    if (itemUpdates.isNotEmpty()) {
                        transaction.update(orderItemRef, itemUpdates)
                    }
                }

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "COMPLETED",
                        "exchangeConfirmSource" to normSource,
                        "exchangeAutoConfirmAt" to null,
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
     * Tương thích ngược với các điểm gọi `completeExchangeWithTransaction` ở Phase 1.
     */
    suspend fun completeExchangeWithTransaction(
        returnId: String,
        orderId: String
    ): Result<Unit> {
        return customerConfirmExchangeReceived(
            returnId = returnId,
            orderId = orderId,
            confirmSource = "CUSTOMER"
        )
    }

    /**
     * Khách hàng báo có khúc mắc / giao sai sản phẩm đổi mới (`EXCHANGE_SHIPPING` -> `EXCHANGE_DISPUTED`):
     * Tạm dừng ngay Auto-Confirm, tạo phiếu `supportRequests` ưu tiên `HIGH`, chuyển phòng Chat sang nhân viên và báo cho Support & Admin.
     */
    suspend fun customerDisputeExchange(
        orderId: String,
        orderCode: String,
        returnId: String,
        reason: String,
        note: String = "",
        customerName: String = "",
        customerEmail: String = ""
    ): Result<Unit> {
        val cleanReason = reason.trim()
        val cleanNote = note.trim()
        if (returnId.isBlank() || cleanReason.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng chọn lý do phản hồi về sản phẩm đổi mới!"))
        }

        return try {
            var targetUid = ""
            var resolvedOrderId = orderId
            var resolvedOrderCode = orderCode.trim()
            var resolvedCustomerName = customerName.trim()
            var productSummary = ""

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu đổi hàng!")
                }
                val reqType = (retSnap.getString("type") ?: "").uppercase()
                val curStatus = (retSnap.getString("status") ?: "").uppercase()
                if (reqType != "EXCHANGE" || curStatus !in setOf("EXCHANGE_SHIPPING", "EXCHANGE_DISPUTED")) {
                    throw IllegalStateException("Chỉ có thể gửi phản hồi khi sản phẩm đổi đang trong giai đoạn giao nhận!")
                }

                if (resolvedOrderId.isBlank()) {
                    resolvedOrderId = retSnap.getString("orderId").orEmpty()
                }
                val orderRef = if (resolvedOrderId.isNotBlank()) db.collection("orders").document(resolvedOrderId) else null
                val orderSnap = orderRef?.let { transaction.get(it) }

                targetUid = retSnap.getString("userId").orEmpty().ifBlank { orderSnap?.getString("userId").orEmpty() }
                if (resolvedOrderCode.isBlank()) {
                    resolvedOrderCode = retSnap.getString("orderCode").orEmpty()
                        .ifBlank { orderSnap?.getString("orderCode").orEmpty() }
                        .ifBlank { resolvedOrderId.take(8) }
                }
                if (resolvedCustomerName.isBlank()) {
                    resolvedCustomerName = orderSnap?.getString("receiverName").orEmpty().ifBlank { "Khách hàng" }
                }
                val pName = retSnap.getString("productName").orEmpty()
                val reqColor = retSnap.getString("requestedColor").orEmpty()
                val reqSize = retSnap.getString("requestedSize").orEmpty()
                productSummary = listOfNotNull(
                    pName.takeIf { it.isNotBlank() },
                    reqColor.takeIf { it.isNotBlank() },
                    reqSize.takeIf { it.isNotBlank() }?.let { "Size $it" }
                ).joinToString(" • ")

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "EXCHANGE_DISPUTED",
                        "exchangeAutoConfirmAt" to null,
                        "disputeReason" to cleanReason,
                        "disputeNote" to cleanNote.ifBlank { null },
                        "disputedAt" to now,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "EXCHANGE_DISPUTED",
                            "returnStatus" to "EXCHANGE_DISPUTED",
                            "updatedAt" to now
                        )
                    )
                }
            }.await()

            if (targetUid.isNotBlank()) {
                val chatContextMsg = buildString {
                    append("[Phản hồi sản phẩm đổi — Đơn #$resolvedOrderCode]\n")
                    if (productSummary.isNotBlank()) append("• Sản phẩm đổi: $productSummary\n")
                    append("• Lý do: $cleanReason")
                    if (cleanNote.isNotBlank()) append("\n• Mô tả thêm: $cleanNote")
                }
                val ticketId = try {
                    openOrEscalateSupportTicketAndChat(
                        targetUserId = targetUid,
                        customerName = resolvedCustomerName,
                        customerEmail = customerEmail,
                        topic = "Khiếu nại đổi hàng (#$resolvedOrderCode)",
                        previewMessage = "[$cleanReason] ${cleanNote.ifBlank { productSummary }}",
                        messageSenderType = "USER",
                        messageSenderName = resolvedCustomerName,
                        messageContent = chatContextMsg,
                        attachedImageUrl = null
                    )
                } catch (_: Exception) {
                    null
                }

                try {
                    val notifRepo = NotificationRepository()
                    notifRepo.notifyReturnStepUpdated(
                        returnId = returnId,
                        targetUserId = targetUid,
                        orderId = resolvedOrderId,
                        orderCode = resolvedOrderCode,
                        type = "EXCHANGE",
                        stepStatus = "EXCHANGE_DISPUTED"
                    )
                    notifRepo.notifyStaffDisputeOpened(
                        orderId = resolvedOrderId,
                        orderCode = resolvedOrderCode,
                        customerName = resolvedCustomerName,
                        disputeType = "EXCHANGE",
                        reason = cleanReason,
                        note = cleanNote,
                        chatId = "chat_$targetUid",
                        requestId = ticketId
                    )
                } catch (_: Exception) {}
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Support / Admin xác nhận đã giải quyết xong khiếu nại đổi hàng cùng khách (`EXCHANGE_DISPUTED` -> `COMPLETED` / `EXCHANGED`).
     */
    suspend fun resolveExchangeDisputeWithTransaction(
        returnId: String,
        orderId: String,
        staffNote: String = ""
    ): Result<Unit> {
        return try {
            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val retRef = db.collection("returnRequests").document(returnId)
                val orderRef = if (orderId.isNotBlank()) db.collection("orders").document(orderId) else null

                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu đổi hàng!")
                }
                val reqType = (retSnap.getString("type") ?: "").uppercase()
                val curStatus = (retSnap.getString("status") ?: "").uppercase()
                if (reqType != "EXCHANGE" || curStatus !in setOf("EXCHANGE_DISPUTED", "EXCHANGE_SHIPPING")) {
                    throw IllegalStateException("Yêu cầu đổi hàng không ở trạng thái đang khiếu nại để đóng phiếu!")
                }
                val orderSnap = orderRef?.let { transaction.get(it) }

                val itemDocId = retSnap.getString("orderItemId").orEmpty()
                val orderItemRef = if (orderRef != null && itemDocId.isNotBlank()) {
                    orderRef.collection("items").document(itemDocId)
                } else null
                val orderItemSnap = orderItemRef?.let { transaction.get(it) }

                if (orderItemRef != null && orderItemSnap != null && orderItemSnap.exists()) {
                    val itemUpdates = mutableMapOf<String, Any>()
                    retSnap.getString("requestedVariantId")?.takeIf { it.isNotBlank() }?.let {
                        itemUpdates["variantId"] = it
                    }
                    retSnap.getString("requestedSize")?.takeIf { it.isNotBlank() }?.let {
                        itemUpdates["size"] = it
                    }
                    retSnap.getString("requestedColor")?.takeIf { it.isNotBlank() }?.let {
                        itemUpdates["color"] = it
                    }
                    if (itemUpdates.isNotEmpty()) {
                        transaction.update(orderItemRef, itemUpdates)
                    }
                }

                val cleanNote = staffNote.trim().ifBlank {
                    retSnap.getString("adminNote").orEmpty().ifBlank {
                        "Đã giải quyết phản hồi và hoàn tất đổi sản phẩm cùng khách hàng."
                    }
                }

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "COMPLETED",
                        "exchangeConfirmSource" to "STAFF_RESOLVED",
                        "exchangeAutoConfirmAt" to null,
                        "adminNote" to cleanNote,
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
     * Bước 3B (CHỈ ADMIN - Dành cho RETURN): Chuyển khoản hoàn tiền trả hàng (`READY_FOR_REFUND` / `ITEM_RECEIVED` / `REFUND_DISPUTED` -> `REFUND_SENT`):
     * - BẮT BUỘC `proofImageUrl` không rỗng, `transactionRef` tùy chọn.
     * - Hard Gate: Bắt buộc có đủ STK hợp lệ trên bản ghi thực tế.
     * - Optimistic Concurrency Check (Leader Sec 6.1): Chặn ngay nếu `expectedAccountNumber` / `expectedBankName` lệch với dữ liệu mới nhất khách vừa sửa.
     * - Ghi nguyên tử `status = REFUND_SENT`, khóa `bankInfoLocked = true`, lưu `refundedToBankSnapshot` và đặt mốc `refundAutoConfirmAt = +72h`.
     */
    suspend fun sendReturnRefundWithTransaction(
        returnId: String,
        orderId: String,
        adminUid: String,
        proofImageUrl: String,
        transactionRef: String = "",
        expectedBankName: String = "",
        expectedAccountNumber: String = ""
    ): Result<Unit> {
        val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
        if (currentRole != null && !OrderFlowRules.canConfirmFinancialRefund(currentRole)) {
            return Result.failure(SecurityException("Chỉ Quản trị viên (ADMIN) mới có quyền xác nhận chuyển khoản hoàn tiền trả hàng!"))
        }
        val cleanProof = proofImageUrl.trim()
        if (returnId.isBlank() || cleanProof.isBlank()) {
            return Result.failure(IllegalArgumentException("Bắt buộc đính kèm Ảnh biên lai chuyển khoản hoàn tiền!"))
        }
        val cleanTxRef = transactionRef.trim().ifBlank { null }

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

                // READ PHASE
                val retSnap = transaction.get(retRef)
                if (!retSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy yêu cầu Trả hàng!")
                }
                val reqType = (retSnap.getString("type") ?: "").uppercase()
                val currentStatus = (retSnap.getString("status") ?: "").uppercase()
                if (reqType != "RETURN" || currentStatus !in setOf("READY_FOR_REFUND", "ITEM_RECEIVED", "REFUND_DISPUTED")) {
                    throw IllegalStateException("Yêu cầu Trả hàng hiện không ở trạng thái sẵn sàng hoàn tiền (trạng thái: $currentStatus)!")
                }

                val orderSnap = orderRef?.let { transaction.get(it) }
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                val liveBank = retSnap.getString("refundBankName")?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap?.getString("refundBankName")?.trim()?.takeIf { it.isNotBlank() }
                val liveAccNo = retSnap.getString("refundAccountNumber")?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap?.getString("refundAccountNumber")?.trim()?.takeIf { it.isNotBlank() }
                val liveHolder = retSnap.getString("refundAccountHolder")?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap?.getString("refundAccountHolder")?.trim()?.takeIf { it.isNotBlank() }

                if (!OrderFlowRules.hasCompleteBankInfo(liveBank, liveAccNo, liveHolder)) {
                    throw IllegalStateException("Khách hàng chưa cung cấp đầy đủ thông tin tài khoản ngân hàng hợp lệ, không thể xác nhận hoàn tiền!")
                }

                if (expectedAccountNumber.isNotBlank() && liveAccNo != expectedAccountNumber.trim()) {
                    throw IllegalStateException("Khách hàng vừa cập nhật lại số tài khoản nhận tiền, vui lòng đóng hộp thoại và đối chiếu lại trước khi xác nhận!")
                }
                if (expectedBankName.isNotBlank() && !liveBank.equals(expectedBankName.trim(), ignoreCase = true)) {
                    throw IllegalStateException("Khách hàng vừa cập nhật lại ngân hàng nhận tiền, vui lòng đóng hộp thoại và đối chiếu lại trước khi xác nhận!")
                }

                // WRITE PHASE
                val refundAmt = (retSnap.getDouble("refundAmount")?.takeIf { it > 0.0 })
                    ?: (orderSnap?.getDouble("refundAmount")?.takeIf { it > 0.0 })
                    ?: (orderSnap?.getDouble("totalAmount") ?: 0.0)
                val normalizedHolder = OrderFlowRules.normalizeAccountHolderName(liveHolder.orEmpty())
                val bankSnapshot = "${liveBank.orEmpty()} - ${liveAccNo.orEmpty()} - $normalizedHolder"
                val autoConfirmAt = Timestamp(now.seconds + OrderFlowRules.REFUND_AUTO_CONFIRM_SECONDS, 0)

                transaction.update(
                    retRef,
                    mapOf(
                        "status" to "REFUND_SENT",
                        "refundAmount" to refundAmt,
                        "refundBankName" to liveBank,
                        "refundAccountNumber" to liveAccNo,
                        "refundAccountHolder" to normalizedHolder,
                        "bankInfoLocked" to true,
                        "bankErrorNote" to null,
                        "refundedToBankSnapshot" to bankSnapshot,
                        "refundTransactionRef" to cleanTxRef,
                        "refundProofUrl" to cleanProof,
                        "refundSentAt" to now,
                        "refundAutoConfirmAt" to autoConfirmAt,
                        "updatedAt" to now
                    )
                )

                if (orderRef != null && orderSnap != null && orderSnap.exists()) {
                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "REFUND_SENT",
                            "paymentStatus" to "REFUND_SENT",
                            "returnStatus" to "REFUND_SENT",
                            "refundAmount" to refundAmt,
                            "refundBankName" to liveBank,
                            "refundAccountNumber" to liveAccNo,
                            "refundAccountHolder" to normalizedHolder,
                            "bankInfoLocked" to true,
                            "bankErrorNote" to null,
                            "refundedToBankSnapshot" to bankSnapshot,
                            "refundTransactionRef" to cleanTxRef,
                            "refundProofUrl" to cleanProof,
                            "refundSentAt" to now,
                            "refundAutoConfirmAt" to autoConfirmAt,
                            "updatedAt" to now
                        )
                    )
                }

                if (paymentRef != null && paymentSnap != null && paymentSnap.exists()) {
                    transaction.update(
                        paymentRef,
                        mapOf(
                            "status" to "REFUND_SENT",
                            "refundedToBankSnapshot" to bankSnapshot,
                            "refundTransactionRef" to cleanTxRef,
                            "refundProofUrl" to cleanProof,
                            "refundSentAt" to now,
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
     * Tương thích ngược với điểm gọi Phase 1 trên `AdminCustomerOpsScreen`:
     * Chuyển qua quy trình chuẩn `sendReturnRefundWithTransaction`.
     */
    suspend fun completeReturnRefundWithTransaction(
        returnId: String,
        orderId: String,
        adminUid: String,
        transactionRef: String,
        proofImageUrl: String?
    ): Result<Unit> {
        return sendReturnRefundWithTransaction(
            returnId = returnId,
            orderId = orderId,
            adminUid = adminUid,
            proofImageUrl = proofImageUrl.orEmpty(),
            transactionRef = transactionRef
        )
    }

    /**
     * Bước 4B (Khách hàng hoặc Auto-Timeout 72h): Xác nhận đã nhận đủ tiền hoàn (`REFUND_SENT` / `REFUND_DISPUTED` -> `REFUNDED` / `RETURNED`):
     * Hỗ trợ đồng nhất cho cả luồng Trả hàng (`RETURN`) và luồng Hủy đơn VietQR đã thanh toán (`CANCELLED`).
     */
    suspend fun customerConfirmRefundReceived(
        orderId: String,
        returnId: String? = null,
        confirmSource: String = "CUSTOMER"
    ): Result<Unit> {
        if (orderId.isBlank()) {
            return Result.failure(IllegalArgumentException("Không tìm thấy mã đơn hàng để xác nhận hoàn tiền!"))
        }
        val normSource = confirmSource.trim().uppercase().ifBlank { "CUSTOMER" }
        val currentUid = getCurrentUserId()
        val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
        val isAdminRole = OrderFlowRules.canConfirmFinancialRefund(currentRole)

        return try {
            val paymentDoc = try {
                if (!isAdminRole && currentUid.isNotBlank()) {
                    db.collection("payments")
                        .whereEqualTo("userId", currentUid)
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
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }

                val effectiveRetId = returnId?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap.getString("activeReturnId")?.trim()?.takeIf { it.isNotBlank() }
                val retRef = effectiveRetId?.let { db.collection("returnRequests").document(it) }
                val retSnap = retRef?.let { transaction.get(it) }
                val paymentRef = paymentDoc?.reference
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                val orderPayStatus = (orderSnap.getString("paymentStatus") ?: "").uppercase()

                if (retRef != null && retSnap != null && retSnap.exists() &&
                    (retSnap.getString("type") ?: "").uppercase() == "RETURN"
                ) {
                    val retStatus = (retSnap.getString("status") ?: "").uppercase()
                    // Idempotent
                    if (retStatus == "COMPLETED" && orderPayStatus == "REFUNDED") {
                        return@runTransaction
                    }
                    if (normSource == "AUTO_TIMEOUT") {
                        val autoAt = retSnap.getTimestamp("refundAutoConfirmAt")
                            ?: orderSnap.getTimestamp("refundAutoConfirmAt")
                        if (retStatus != "REFUND_SENT" || autoAt == null || now.seconds < autoAt.seconds) {
                            return@runTransaction
                        }
                    } else if (retStatus !in setOf("REFUND_SENT", "REFUND_DISPUTED")) {
                        throw IllegalStateException("Yêu cầu trả hàng chưa ở trạng thái đã chuyển khoản hoàn tiền!")
                    }

                    transaction.update(
                        retRef,
                        mapOf(
                            "status" to "COMPLETED",
                            "refundConfirmSource" to normSource,
                            "refundAutoConfirmAt" to null,
                            "completedAt" to now,
                            "updatedAt" to now
                        )
                    )

                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "RETURNED",
                            "paymentStatus" to "REFUNDED",
                            "returnStatus" to "COMPLETED",
                            "refundConfirmSource" to normSource,
                            "refundAutoConfirmAt" to null,
                            "refundedAt" to now,
                            "completedAt" to now,
                            "updatedAt" to now
                        )
                    )
                } else {
                    // Luồng Hủy đơn VietQR đã thanh toán
                    if (orderPayStatus == "REFUNDED") {
                        return@runTransaction
                    }
                    if (normSource == "AUTO_TIMEOUT") {
                        val autoAt = orderSnap.getTimestamp("refundAutoConfirmAt")
                        if (orderPayStatus != "REFUND_SENT" || autoAt == null || now.seconds < autoAt.seconds) {
                            return@runTransaction
                        }
                    } else if (orderPayStatus !in setOf("REFUND_SENT", "REFUND_DISPUTED")) {
                        throw IllegalStateException("Đơn hàng chưa ở trạng thái đã chuyển khoản hoàn tiền!")
                    }

                    transaction.update(
                        orderRef,
                        mapOf(
                            "paymentStatus" to "REFUNDED",
                            "refundConfirmSource" to normSource,
                            "refundAutoConfirmAt" to null,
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
     * Khách hàng báo chưa nhận được tiền / có khúc mắc chứng từ hoàn tiền (`REFUND_SENT` -> `REFUND_DISPUTED`):
     * - Dừng ngay đồng hồ Auto-Confirm (`refundAutoConfirmAt = null`).
     * - Tạo phiếu `supportRequests` ưu tiên `HIGH`, đẩy tóm tắt ngữ cảnh kèm ảnh biên lai vào `chats/chat_{userId}` và đẩy Push cho Support & Admin.
     */
    suspend fun customerDisputeRefund(
        orderId: String,
        orderCode: String,
        returnId: String? = null,
        reason: String,
        note: String = "",
        customerName: String = "",
        customerEmail: String = ""
    ): Result<Unit> {
        val cleanReason = reason.trim()
        val cleanNote = note.trim()
        if (orderId.isBlank() || cleanReason.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng chọn lý do phản hồi về khoản hoàn tiền!"))
        }

        val currentUid = getCurrentUserId()
        val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role
        val isAdminRole = OrderFlowRules.canConfirmFinancialRefund(currentRole)

        return try {
            val paymentDoc = try {
                if (!isAdminRole && currentUid.isNotBlank()) {
                    db.collection("payments")
                        .whereEqualTo("userId", currentUid)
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

            var targetUid = ""
            var resolvedOrderCode = orderCode.trim()
            var resolvedCustomerName = customerName.trim()
            var resolvedReturnId: String? = null
            var isReturnFlow = false
            var refundAmt = 0.0
            var proofUrl: String? = null
            var bankSnap: String? = null

            db.runTransaction { transaction ->
                val now = Timestamp.now()
                val orderRef = db.collection("orders").document(orderId)
                val orderSnap = transaction.get(orderRef)
                if (!orderSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy đơn hàng!")
                }

                val effectiveRetId = returnId?.trim()?.takeIf { it.isNotBlank() }
                    ?: orderSnap.getString("activeReturnId")?.trim()?.takeIf { it.isNotBlank() }
                val retRef = effectiveRetId?.let { db.collection("returnRequests").document(it) }
                val retSnap = retRef?.let { transaction.get(it) }
                val paymentRef = paymentDoc?.reference
                val paymentSnap = paymentRef?.let { transaction.get(it) }

                targetUid = orderSnap.getString("userId").orEmpty()
                if (resolvedOrderCode.isBlank()) {
                    resolvedOrderCode = orderSnap.getString("orderCode").orEmpty().ifBlank { orderId.take(8) }
                }
                if (resolvedCustomerName.isBlank()) {
                    resolvedCustomerName = orderSnap.getString("receiverName").orEmpty().ifBlank { "Khách hàng" }
                }

                if (retRef != null && retSnap != null && retSnap.exists() &&
                    (retSnap.getString("type") ?: "").uppercase() == "RETURN"
                ) {
                    isReturnFlow = true
                    resolvedReturnId = retSnap.id
                    val retStatus = (retSnap.getString("status") ?: "").uppercase()
                    if (retStatus !in setOf("REFUND_SENT", "REFUND_DISPUTED")) {
                        throw IllegalStateException("Yêu cầu trả hàng chưa ở trạng thái đã gửi hoàn tiền để khiếu nại!")
                    }
                    refundAmt = (retSnap.getDouble("refundAmount")?.takeIf { it > 0.0 })
                        ?: (orderSnap.getDouble("refundAmount")?.takeIf { it > 0.0 })
                        ?: (orderSnap.getDouble("totalAmount") ?: 0.0)
                    proofUrl = retSnap.getString("refundProofUrl") ?: orderSnap.getString("refundProofUrl")
                    bankSnap = retSnap.getString("refundedToBankSnapshot") ?: orderSnap.getString("refundedToBankSnapshot")

                    transaction.update(
                        retRef,
                        mapOf(
                            "status" to "REFUND_DISPUTED",
                            "refundAutoConfirmAt" to null,
                            "disputeReason" to cleanReason,
                            "disputeNote" to cleanNote.ifBlank { null },
                            "disputedAt" to now,
                            "updatedAt" to now
                        )
                    )

                    transaction.update(
                        orderRef,
                        mapOf(
                            "orderStatus" to "REFUND_DISPUTED",
                            "paymentStatus" to "REFUND_DISPUTED",
                            "returnStatus" to "REFUND_DISPUTED",
                            "refundAutoConfirmAt" to null,
                            "refundDisputeReason" to cleanReason,
                            "refundDisputeNote" to cleanNote.ifBlank { null },
                            "refundDisputedAt" to now,
                            "updatedAt" to now
                        )
                    )
                } else {
                    val orderPayStatus = (orderSnap.getString("paymentStatus") ?: "").uppercase()
                    if (orderPayStatus !in setOf("REFUND_SENT", "REFUND_DISPUTED")) {
                        throw IllegalStateException("Đơn hàng chưa ở trạng thái đã chuyển khoản hoàn tiền để khiếu nại!")
                    }
                    refundAmt = (orderSnap.getDouble("refundAmount")?.takeIf { it > 0.0 })
                        ?: (orderSnap.getDouble("totalAmount") ?: 0.0)
                    proofUrl = orderSnap.getString("refundProofUrl")
                    bankSnap = orderSnap.getString("refundedToBankSnapshot")

                    transaction.update(
                        orderRef,
                        mapOf(
                            "paymentStatus" to "REFUND_DISPUTED",
                            "refundAutoConfirmAt" to null,
                            "refundDisputeReason" to cleanReason,
                            "refundDisputeNote" to cleanNote.ifBlank { null },
                            "refundDisputedAt" to now,
                            "updatedAt" to now
                        )
                    )
                }

                if (paymentRef != null && paymentSnap != null && paymentSnap.exists()) {
                    val pSt = (paymentSnap.getString("status") ?: "").uppercase()
                    if (pSt in setOf("REFUND_SENT", "REFUND_DISPUTED")) {
                        transaction.update(
                            paymentRef,
                            mapOf(
                                "status" to "REFUND_DISPUTED",
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }.await()

            if (targetUid.isNotBlank()) {
                val numFmt = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
                val amtStr = if (refundAmt > 0.0) "${numFmt.format(refundAmt.toLong())}đ" else "theo đơn"
                val chatContextMsg = buildString {
                    append("[Đối soát khoản hoàn tiền — Đơn #$resolvedOrderCode]\n")
                    append("• Số tiền hoàn: $amtStr\n")
                    if (!bankSnap.isNullOrBlank()) append("• Tài khoản nhận: $bankSnap\n")
                    append("• Vấn đề gặp phải: $cleanReason")
                    if (cleanNote.isNotBlank()) append("\n• Ghi chú: $cleanNote")
                    if (!proofUrl.isNullOrBlank()) append("\n• Biên lai đính kèm: $proofUrl")
                }

                val ticketId = try {
                    openOrEscalateSupportTicketAndChat(
                        targetUserId = targetUid,
                        customerName = resolvedCustomerName,
                        customerEmail = customerEmail,
                        topic = "Đối soát hoàn tiền (#$resolvedOrderCode)",
                        previewMessage = "[$cleanReason] Đơn #$resolvedOrderCode ($amtStr)",
                        messageSenderType = "USER",
                        messageSenderName = resolvedCustomerName,
                        messageContent = chatContextMsg,
                        attachedImageUrl = proofUrl
                    )
                } catch (_: Exception) {
                    null
                }

                try {
                    val notifRepo = NotificationRepository()
                    val safeRetId = resolvedReturnId
                    if (isReturnFlow && !safeRetId.isNullOrBlank()) {
                        notifRepo.notifyReturnStepUpdated(
                            returnId = safeRetId,
                            targetUserId = targetUid,
                            orderId = orderId,
                            orderCode = resolvedOrderCode,
                            type = "RETURN",
                            stepStatus = "REFUND_DISPUTED"
                        )
                    }
                    notifRepo.notifyStaffDisputeOpened(
                        orderId = orderId,
                        orderCode = resolvedOrderCode,
                        customerName = resolvedCustomerName,
                        disputeType = "REFUND",
                        reason = cleanReason,
                        note = cleanNote,
                        chatId = "chat_$targetUid",
                        requestId = ticketId
                    )
                } catch (_: Exception) {}
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Lazy Auto-Confirm (Leader Sec 6.3):
     * Tự động hoàn tất an toàn các yêu cầu `REFUND_SENT` quá 72 giờ hoặc `EXCHANGE_SHIPPING` quá 5 ngày mà không có khiếu nại.
     * Lưu ý phân quyền RBAC: Tài khoản `SUPPORT` chỉ tự động hoàn tất `EXCHANGE_SHIPPING` (không chạm `REFUND_SENT` tài chính).
     */
    suspend fun autoConfirmExpiredRefundsAndExchanges(
        orders: List<Order>,
        returnRequests: List<ReturnRequest> = emptyList()
    ): Int {
        val nowSeconds = Timestamp.now().seconds
        val currentRole = com.example.solesense.utils.UserSessionManager.currentUser.value?.role?.trim()?.uppercase()
        val canAutoConfirmRefunds = currentRole != "SUPPORT"
        var confirmedCount = 0
        val handledOrderIds = mutableSetOf<String>()

        for (req in returnRequests) {
            val st = req.status.trim().uppercase()
            if (canAutoConfirmRefunds && st == "REFUND_SENT") {
                val deadline = req.refundAutoConfirmAt?.seconds
                if (deadline != null && nowSeconds >= deadline && req.orderId.isNotBlank()) {
                    try {
                        val res = customerConfirmRefundReceived(
                            orderId = req.orderId,
                            returnId = req.returnId,
                            confirmSource = "AUTO_TIMEOUT"
                        )
                        if (res.isSuccess) {
                            confirmedCount++
                            handledOrderIds.add(req.orderId)
                        }
                    } catch (_: Exception) {}
                }
            } else if (st == "EXCHANGE_SHIPPING") {
                val deadline = req.exchangeAutoConfirmAt?.seconds
                if (deadline != null && nowSeconds >= deadline && req.returnId.isNotBlank()) {
                    try {
                        val res = customerConfirmExchangeReceived(
                            returnId = req.returnId,
                            orderId = req.orderId,
                            confirmSource = "AUTO_TIMEOUT"
                        )
                        if (res.isSuccess) {
                            confirmedCount++
                            if (req.orderId.isNotBlank()) handledOrderIds.add(req.orderId)
                        }
                    } catch (_: Exception) {}
                }
            }
        }

        if (canAutoConfirmRefunds) {
            for (order in orders) {
                if (order.orderId.isBlank() || order.orderId in handledOrderIds) continue
                val paySt = order.paymentStatus.trim().uppercase()
                val ordSt = order.orderStatus.trim().uppercase()
                val deadline = order.refundAutoConfirmAt?.seconds
                if ((paySt == "REFUND_SENT" || ordSt == "REFUND_SENT") &&
                    deadline != null &&
                    nowSeconds >= deadline
                ) {
                    try {
                        val res = customerConfirmRefundReceived(
                            orderId = order.orderId,
                            returnId = order.activeReturnId,
                            confirmSource = "AUTO_TIMEOUT"
                        )
                        if (res.isSuccess) {
                            confirmedCount++
                            handledOrderIds.add(order.orderId)
                        }
                    } catch (_: Exception) {}
                }
            }
        }

        return confirmedCount
    }

    suspend fun autoConfirmExpiredRefunds(
        orders: List<Order>,
        returnRequests: List<ReturnRequest> = emptyList()
    ): Int {
        return autoConfirmExpiredRefundsAndExchanges(orders, returnRequests)
    }

    /**
     * Tạo phiếu CSKH ưu tiên cao (`priority = HIGH`) khi đơn chờ hoàn tiền quá hạn 3 ngày vẫn chưa có STK ngân hàng:
     * Chống trùng lặp nếu đã tồn tại phiếu `WAITING` hoặc `ASSIGNED` cho cùng đơn hàng.
     */
    suspend fun createBankEscalationSupportTicket(
        orderId: String,
        orderCode: String,
        targetUserId: String,
        customerName: String,
        receiverPhone: String
    ): Result<String> {
        if (orderId.isBlank() || targetUserId.isBlank()) {
            return Result.failure(IllegalArgumentException("Thiếu thông tin đơn hàng hoặc khách hàng để tạo phiếu hỗ trợ!"))
        }
        return try {
            val effectiveCode = orderCode.trim().ifBlank { orderId.take(8) }
            val effectiveName = customerName.trim().ifBlank { "Khách hàng" }
            val phoneDisplay = receiverPhone.trim().ifBlank { "Chưa cập nhật" }

            // Kiểm tra chống tạo trùng ticket mở cho cùng khách hàng & đơn hàng
            val existingTicketsSnap = db.collection("supportRequests")
                .whereEqualTo("userId", targetUserId)
                .get()
                .await()
            val duplicateOpen = existingTicketsSnap.documents.firstOrNull { doc ->
                val st = (doc.getString("status") ?: "").uppercase()
                val topic = doc.getString("topic").orEmpty()
                val preview = doc.getString("previewMessage").orEmpty()
                st in setOf("WAITING", "ASSIGNED") &&
                    (topic.contains(effectiveCode, ignoreCase = true) || preview.contains(effectiveCode, ignoreCase = true))
            }
            if (duplicateOpen != null) {
                return Result.success(duplicateOpen.id)
            }

            val staffMessage = buildString {
                append("Xin chào $effectiveName! Đơn hàng #$effectiveCode hiện đã sẵn sàng hoàn tiền nhưng hệ thống chưa ghi nhận số tài khoản nhận tiền của bạn. ")
                append("Bạn vui lòng mở Chi tiết đơn #$effectiveCode để cập nhật STK, hoặc phản hồi ngay tại khung chat này để chuyên viên CSKH hỗ trợ nhé!")
            }

            val createdTicketId = openOrEscalateSupportTicketAndChat(
                targetUserId = targetUserId,
                customerName = effectiveName,
                customerEmail = "",
                topic = "Quá hạn bổ sung STK hoàn tiền (#$effectiveCode)",
                previewMessage = "Đơn #$effectiveCode quá hạn chờ bổ sung STK nhận hoàn tiền • SĐT khách: $phoneDisplay",
                messageSenderType = "STAFF",
                messageSenderName = "Chuyên viên SoleSense",
                messageContent = staffMessage,
                attachedImageUrl = null
            )

            try {
                NotificationRepository().notifyStaffDisputeOpened(
                    orderId = orderId,
                    orderCode = effectiveCode,
                    customerName = effectiveName,
                    disputeType = "BANK_ESCALATION",
                    reason = "Quá hạn chờ bổ sung STK nhận hoàn tiền (SĐT: $phoneDisplay)",
                    chatId = "chat_$targetUserId",
                    requestId = createdTicketId
                )
            } catch (_: Exception) {}

            Result.success(createdTicketId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Khởi tạo an toàn phòng chat `chats/chat_{targetUserId}` (giữ đúng `CURRENT_CHAT_SCHEMA_VERSION` để không bị xóa nhầm tin nhắn)
     * và ghi thêm tin nhắn vào subcollection `messages`.
     */
    private suspend fun ensureChatRoomAndAppendMessage(
        targetUserId: String,
        senderType: String,
        senderName: String,
        content: String,
        attachedImageUrl: String? = null
    ) {
        if (targetUserId.isBlank() || content.isBlank()) return
        val now = Timestamp.now()
        val chatId = "chat_$targetUserId"
        val chatRef = db.collection("chats").document(chatId)
        val chatSnap = chatRef.get().await()

        if (!chatSnap.exists() || (chatSnap.getLong("schemaVersion")?.toInt() ?: 0) < ChatRepository.CURRENT_CHAT_SCHEMA_VERSION) {
            val initChat = Chat(
                chatId = chatId,
                userId = targetUserId,
                mode = "AI",
                status = "ACTIVE",
                lastMessage = content,
                lastMessageAt = now,
                createdAt = now,
                updatedAt = now,
                schemaVersion = ChatRepository.CURRENT_CHAT_SCHEMA_VERSION
            )
            chatRef.set(initChat).await()
        } else {
            chatRef.update(
                mapOf(
                    "lastMessage" to content,
                    "lastMessageAt" to now,
                    "updatedAt" to now
                )
            ).await()
        }

        val msgId = UUID.randomUUID().toString()
        val msg = Message(
            messageId = msgId,
            senderType = senderType,
            senderName = senderName,
            content = content,
            messageType = "TEXT",
            productImage = attachedImageUrl?.trim()?.ifBlank { null },
            sendStatus = "COMPLETED",
            createdAt = now
        )
        chatRef.collection("messages").document(msgId).set(msg).await()
    }

    /**
     * Mở mới hoặc nâng cấp độ ưu tiên phiếu `supportRequests` lên `HIGH` và đồng bộ phòng chat sang chế độ gặp nhân viên (`HUMAN`).
     */
    private suspend fun openOrEscalateSupportTicketAndChat(
        targetUserId: String,
        customerName: String,
        customerEmail: String,
        topic: String,
        previewMessage: String,
        messageSenderType: String,
        messageSenderName: String,
        messageContent: String,
        attachedImageUrl: String?
    ): String {
        val now = Timestamp.now()
        val chatId = "chat_$targetUserId"
        val chatRef = db.collection("chats").document(chatId)
        val chatSnap = chatRef.get().await()

        val existingReqId = chatSnap.getString("currentRequestId")?.takeIf { it.isNotBlank() }
        val existingChatMode = chatSnap.getString("mode") ?: "AI"
        val existingChatStatus = chatSnap.getString("status") ?: "ACTIVE"

        val activeRequestId = if (existingChatMode == "HUMAN" &&
            existingChatStatus in setOf("WAITING", "ASSIGNED") &&
            existingReqId != null
        ) {
            try {
                db.collection("supportRequests").document(existingReqId).update(
                    mapOf(
                        "priority" to "HIGH",
                        "topic" to topic,
                        "previewMessage" to previewMessage
                    )
                ).await()
            } catch (_: Exception) {}
            existingReqId
        } else {
            val newReqId = UUID.randomUUID().toString()
            val supportReq = SupportRequest(
                requestId = newReqId,
                chatId = chatId,
                userId = targetUserId,
                customerName = customerName.ifBlank { "Khách hàng" },
                customerEmail = customerEmail,
                status = "WAITING",
                topic = topic,
                previewMessage = previewMessage,
                priority = "HIGH",
                createdAt = now
            )
            db.collection("supportRequests").document(newReqId).set(supportReq).await()
            newReqId
        }

        if (!chatSnap.exists() || (chatSnap.getLong("schemaVersion")?.toInt() ?: 0) < ChatRepository.CURRENT_CHAT_SCHEMA_VERSION) {
            val newChat = Chat(
                chatId = chatId,
                userId = targetUserId,
                mode = "HUMAN",
                status = "WAITING",
                currentRequestId = activeRequestId,
                lastMessage = messageContent,
                lastMessageAt = now,
                createdAt = now,
                updatedAt = now,
                schemaVersion = ChatRepository.CURRENT_CHAT_SCHEMA_VERSION
            )
            chatRef.set(newChat).await()
        } else {
            val nextStatus = if (existingChatMode == "HUMAN" && existingChatStatus == "ASSIGNED") {
                "ASSIGNED"
            } else {
                "WAITING"
            }
            chatRef.update(
                mapOf(
                    "mode" to "HUMAN",
                    "status" to nextStatus,
                    "currentRequestId" to activeRequestId,
                    "lastMessage" to messageContent,
                    "lastMessageAt" to now,
                    "updatedAt" to now
                )
            ).await()
        }

        val contextMsgId = UUID.randomUUID().toString()
        val contextMsg = Message(
            messageId = contextMsgId,
            senderType = messageSenderType,
            senderName = messageSenderName,
            content = messageContent,
            messageType = "TEXT",
            productImage = attachedImageUrl?.trim()?.ifBlank { null },
            sendStatus = "COMPLETED",
            createdAt = now
        )
        chatRef.collection("messages").document(contextMsgId).set(contextMsg).await()

        val sysMsgId = UUID.randomUUID().toString()
        val sysMsg = Message(
            messageId = sysMsgId,
            senderType = "SYSTEM",
            content = "Đã tạo phiếu hỗ trợ ưu tiên cao ($topic). Chuyên viên CSKH sẽ tiếp nhận và đối soát ngay cùng bạn.",
            messageType = "SYSTEM",
            eventCode = "HANDOFF_REQUESTED",
            sendStatus = "COMPLETED",
            createdAt = Timestamp(now.seconds + 1, 0)
        )
        chatRef.collection("messages").document(sysMsgId).set(sysMsg).await()

        return activeRequestId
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

