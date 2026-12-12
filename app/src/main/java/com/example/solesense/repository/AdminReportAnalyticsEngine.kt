package com.example.solesense.repository

import com.example.solesense.model.catalog.AuditItemSnapshot
import com.example.solesense.model.catalog.Brand
import com.example.solesense.model.catalog.Category
import com.example.solesense.model.catalog.InventoryAudit
import com.example.solesense.model.catalog.InventoryLog
import com.example.solesense.model.catalog.Product
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.order.Order
import com.example.solesense.model.order.OrderItem
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.model.support.Review
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

enum class ReportTimeRange(val label: String) {
    TODAY("Hôm nay"),
    LAST_7_DAYS("7 ngày"),
    LAST_30_DAYS("30 ngày"),
    THIS_MONTH("Tháng này"),
    ALL("Tất cả"),
    CUSTOM("Tùy chọn")
}

data class DateRangeMillis(
    val startMillis: Long?,
    val endMillis: Long?
) {
    fun contains(epochMillis: Long): Boolean {
        if (startMillis != null && epochMillis < startMillis) return false
        if (endMillis != null && epochMillis > endMillis) return false
        return true
    }
}

data class AdminReportBundle(
    val products: List<Product> = emptyList(),
    val variantsByProductId: Map<String, List<Variant>> = emptyMap(),
    val brands: List<Brand> = emptyList(),
    val categories: List<Category> = emptyList(),
    val orders: List<Order> = emptyList(),
    val orderItemsByOrderId: Map<String, List<OrderItem>> = emptyMap(),
    val returnRequests: List<ReturnRequest> = emptyList(),
    val reviews: List<Review> = emptyList(),
    val inventoryLogs: List<InventoryLog> = emptyList(),
    val loadedAtMillis: Long = System.currentTimeMillis()
)

data class RealTopProductSummary(
    val productId: String,
    val productName: String,
    val brandId: String,
    val soldPairs: Int,
    val revenue: Double,
    val revenueSharePercent: Double,
    val currentStock: Int,
    val categoryId: String = "",
    val imageUrl: String? = null
)

data class RevenueBucket(
    val label: String,
    val fullDateLabel: String,
    val netRevenue: Double,
    val grossRevenue: Double,
    val orderCount: Int,
    val refundedAmount: Double = 0.0,
    val bucketStartMillis: Long = 0L
)

data class PaymentMethodBreakdown(
    val codOrders: Int,
    val codRevenue: Double,
    val qrOrders: Int,
    val qrRevenue: Double
) {
    val totalOrders: Int get() = codOrders + qrOrders
    val totalRevenue: Double get() = codRevenue + qrRevenue
    val codOrderPercent: Double
        get() = if (totalOrders > 0) (codOrders * 100.0) / totalOrders else 0.0
    val qrOrderPercent: Double
        get() = if (totalOrders > 0) (qrOrders * 100.0) / totalOrders else 0.0
    val codRevenuePercent: Double
        get() = if (totalRevenue > 0.0) (codRevenue * 100.0) / totalRevenue else 0.0
    val qrRevenuePercent: Double
        get() = if (totalRevenue > 0.0) (qrRevenue * 100.0) / totalRevenue else 0.0
}

data class OrderStatusBreakdown(
    val completedCount: Int,
    val processingCount: Int,
    val cancelledCount: Int,
    val returnExchangeCount: Int
) {
    val totalOrders: Int
        get() = completedCount + processingCount + cancelledCount + returnExchangeCount
}

data class ReviewRealSummary(
    val totalReviews: Int,
    val averageRating: Double,
    val ratingCounts: Map<Int, Int>,
    val negativeReviewCount: Int = 0,
    val hiddenOrRejectedCount: Int = 0
)

data class OrderAccountingRow(
    val orderId: String,
    val orderCode: String,
    val createdAtMillis: Long,
    val receiverName: String,
    val paymentMethod: String,
    val paymentStatus: String,
    val orderStatus: String,
    val subtotal: Double,
    val shippingFee: Double,
    val discount: Double,
    val totalAmount: Double,
    val grossCollected: Double,
    val refundedAmount: Double,
    val netRevenue: Double
)

data class BusinessReportSummary(
    val gmv: Double,
    val grossCollected: Double,
    val refundedAmount: Double,
    val netRevenue: Double,
    val inventoryValuation: Double,
    val reviewSummary: ReviewRealSummary,
    val totalOrdersCount: Int,
    val validGmvOrdersCount: Int,
    val collectedOrdersCount: Int,
    val refundedCasesCount: Int,
    val pendingRefundAmount: Double,
    val pendingRefundCasesCount: Int,
    val totalStockPairs: Int,
    val sellableInventoryValuation: Double,
    val totalVariantsCount: Int,
    val lowStockVariantsCount: Int,
    val outOfStockVariantsCount: Int,
    val voucherDiscountTotal: Double,
    val voucherOrderCount: Int,
    val returnRequestsCount: Int,
    val exchangeRequestsCount: Int,
    val defectiveIsolatedPairs: Int,
    val revenueBuckets: List<RevenueBucket>,
    val paymentBreakdown: PaymentMethodBreakdown,
    val orderStatusBreakdown: OrderStatusBreakdown,
    val topSellingProducts: List<RealTopProductSummary>,
    val orderRows: List<OrderAccountingRow>
)

data class StockMovementRow(
    val productId: String,
    val productName: String,
    val brandId: String,
    val categoryId: String,
    val variantId: String,
    val sku: String,
    val color: String,
    val size: String,
    val unitPrice: Double,
    val currentStock: Int,
    val importedQty: Int,
    val soldQty: Int,
    val cancelRestockQty: Int,
    val returnRestockQty: Int,
    val defectiveQty: Int,
    val adjustmentQty: Int,
    val variantStatus: String = "ACTIVE",
    val productStatus: String = "ACTIVE"
) {
    val stockValuation: Double
        get() = currentStock.coerceAtLeast(0) * unitPrice
    val totalRestockQty: Int
        get() = cancelRestockQty + returnRestockQty
    val netMovementQty: Int
        get() = importedQty - soldQty + cancelRestockQty + returnRestockQty + adjustmentQty
    val hasMovement: Boolean
        get() = importedQty != 0 ||
            soldQty != 0 ||
            cancelRestockQty != 0 ||
            returnRestockQty != 0 ||
            defectiveQty != 0 ||
            adjustmentQty != 0
}

data class StocktakeEntryInput(
    val productId: String,
    val productName: String,
    val brandId: String,
    val categoryId: String,
    val variantId: String,
    val sku: String,
    val color: String,
    val size: String,
    val unitPrice: Double,
    val systemStock: Int,
    val actualStock: Int,
    val reason: String = "",
    val variantStatus: String = "ACTIVE"
) {
    val safeActualStock: Int get() = actualStock.coerceAtLeast(0)
    val variance: Int get() = safeActualStock - systemStock
    val varianceValue: Double get() = variance * unitPrice
}

data class AuditSummaryPreview(
    val totalChecked: Int,
    val matchedCount: Int,
    val discrepancyCount: Int,
    val shortageCount: Int,
    val surplusCount: Int,
    val totalVarianceQty: Int,
    val totalVarianceValue: Double,
    val discrepantItems: List<AuditItemSnapshot>,
    val shortagePairs: Int = 0,
    val surplusPairs: Int = 0,
    val totalSystemPairs: Int = 0,
    val totalActualPairs: Int = 0,
    val totalActualValuation: Double = 0.0,
    val allItems: List<AuditItemSnapshot> = emptyList()
)

data class StockConflictItem(
    val productId: String,
    val productName: String,
    val variantId: String,
    val sku: String,
    val color: String,
    val size: String,
    val snapshotSystemStock: Int,
    val liveSystemStock: Int,
    val enteredActualStock: Int
)

class AuditConcurrencyConflictException(
    val conflicts: List<StockConflictItem>,
    message: String
) : IllegalStateException(message)

data class AuditTransactionChunkPlan(
    val productIds: List<String>,
    val estimatedWrites: Int,
    val includesAuditDocWrite: Boolean
)

/**
 * Động cơ tổng hợp Kế toán, Tồn kho, Kiểm kê & Xuất CSV thuần Kotlin (Zero Mock Contamination & Zero Android/Firebase Runtime Deps).
 *
 * Nguyên tắc cốt lõi:
 * - TUYỆT ĐỐI KHÔNG đọc `Product.totalSoldCount`, `Variant.soldCount`, `Product.rating`, `Product.reviewCount`.
 * - Chống nhân đôi hoàn tiền giữa `Order.refundAmount` và `ReturnRequest.refundAmount` bằng khóa định danh 1-1 theo `orderId`.
 * - Chống âm sai doanh thu thuần khi `Order.paymentStatus` chuyển sang `REFUND_SENT` / `REFUNDED` hoặc đơn gộp trả hàng 1 phần (`RETURNED`).
 * - Xử lý đúng `InventoryLog(type = "RETURN_DEFECTIVE", quantity = 0)` bằng cách đối chiếu thực tế từ `ReturnRequest(qcOutcome = "PASSED_DEFECTIVE")`.
 */
object AdminReportAnalyticsEngine {

    const val UTF8_BOM = "\uFEFF"
    private const val CRLF = "\r\n"
    const val DEFAULT_MAX_TX_WRITES = 400
    const val MAX_AUDIT_SNAPSHOT_ITEMS = 600
    const val LOW_STOCK_SKU_THRESHOLD = 3

    val COLLECTED_PAYMENT_STATUSES = setOf(
        "SUCCESS",
        "PAID",
        "REFUND_PENDING",
        "AWAITING_BANK_INFO",
        "READY_FOR_REFUND",
        "REFUND_SENT",
        "REFUND_DISPUTED",
        "REFUNDED"
    )

    val POST_DELIVERY_ORDER_STATUSES = setOf(
        "DELIVERED",
        "COMPLETED",
        "EXCHANGED",
        "RETURNED",
        "INSPECTION_FAILED",
        "RETURN_REQUESTED",
        "EXCHANGE_REQUESTED",
        "RETURN_APPROVED",
        "EXCHANGE_APPROVED",
        "RETURN_PROCESSING",
        "EXCHANGE_PROCESSING",
        "EXCHANGE_SHIPPING",
        "EXCHANGE_DISPUTED",
        "REFUND_SENT",
        "REFUND_DISPUTED"
    )

    private val PENDING_OR_IN_FLIGHT_REFUND_STATUSES = setOf(
        "REFUND_PENDING",
        "AWAITING_BANK_INFO",
        "READY_FOR_REFUND",
        "REFUND_SENT",
        "REFUND_DISPUTED"
    )

    private val IMPORT_LOG_TYPES = setOf("STOCK_IN", "IMPORT")
    private val OUTBOUND_SALE_LOG_TYPES = setOf("SALE", "EXCHANGE_RESERVE", "EXCHANGE_OUT")
    private val CANCEL_RESTOCK_LOG_TYPES = setOf("ORDER_CANCEL_RETURN", "RETURN", "CANCEL_RESTOCK")
    private val RETURN_RESTOCK_LOG_TYPES = setOf("RETURN_RESTOCK", "EXCHANGE_RESERVE_RELEASE")
    private val DEFECTIVE_LOG_TYPES = setOf("RETURN_DEFECTIVE")
    private val ADJUSTMENT_LOG_TYPES = setOf("MANUAL_ADJUSTMENT", "ADJUSTMENT", "AUDIT_ADJUSTMENT")

    private val PURE_NUMERIC_REGEX = Regex("^-?\\d+(\\.\\d+)?%?$")

    private data class ResolvedRefundRecord(
        val orderId: String,
        val amount: Double,
        val refundedAtMillis: Long,
        val isCompleted: Boolean
    )

    /**
     * Xác định đơn hàng đã thực sự thu tiền về cửa hàng (VietQR đã thanh toán hoặc COD đã giao).
     * Lưu ý: Các đơn đã thu tiền sau đó phát sinh hoàn tiền (`AWAITING_BANK_INFO`..`REFUNDED`) VẪN từng thu tiền thật,
     * phải được ghi nhận ở `Gross Collected` để khi trừ `Refunds` cho ra `Net Revenue` chuẩn xác (0đ khi hoàn 100%, hoặc phần còn giữ khi hoàn 1 phần).
     */
    fun hasCollectedMoney(order: Order): Boolean {
        val paySt = order.paymentStatus.trim().uppercase(Locale.ROOT)
        val ordSt = order.orderStatus.trim().uppercase(Locale.ROOT)
        return paySt in COLLECTED_PAYMENT_STATUSES || ordSt in POST_DELIVERY_ORDER_STATUSES
    }

    /**
     * Đơn hủy khi CHƯA từng thu tiền (COD hủy trước giao hoặc VietQR hết hạn 5 phút / hủy trước khi chuyển khoản).
     */
    fun isUnpaidCancelledOrder(order: Order): Boolean {
        val ordSt = order.orderStatus.trim().uppercase(Locale.ROOT)
        return ordSt == "CANCELLED" && !hasCollectedMoney(order)
    }

    /**
     * Tính khoảng thời gian `[startMillis, endMillis]` chuẩn xác theo múi giờ địa phương.
     */
    fun resolveDateRange(
        range: ReportTimeRange,
        nowMillis: Long = System.currentTimeMillis(),
        customStartMillis: Long? = null,
        customEndMillis: Long? = null,
        timeZone: TimeZone = TimeZone.getDefault()
    ): DateRangeMillis {
        return when (range) {
            ReportTimeRange.ALL -> DateRangeMillis(null, null)
            ReportTimeRange.TODAY -> {
                DateRangeMillis(
                    startMillis = startOfDayMillis(nowMillis, timeZone),
                    endMillis = endOfDayMillis(nowMillis, timeZone)
                )
            }
            ReportTimeRange.LAST_7_DAYS -> {
                val cal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = startOfDayMillis(nowMillis, timeZone)
                    add(Calendar.DAY_OF_YEAR, -6)
                }
                DateRangeMillis(
                    startMillis = cal.timeInMillis,
                    endMillis = endOfDayMillis(nowMillis, timeZone)
                )
            }
            ReportTimeRange.LAST_30_DAYS -> {
                val cal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = startOfDayMillis(nowMillis, timeZone)
                    add(Calendar.DAY_OF_YEAR, -29)
                }
                DateRangeMillis(
                    startMillis = cal.timeInMillis,
                    endMillis = endOfDayMillis(nowMillis, timeZone)
                )
            }
            ReportTimeRange.THIS_MONTH -> {
                val cal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = startOfDayMillis(nowMillis, timeZone)
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                DateRangeMillis(
                    startMillis = cal.timeInMillis,
                    endMillis = endOfDayMillis(nowMillis, timeZone)
                )
            }
            ReportTimeRange.CUSTOM -> {
                if (customStartMillis == null && customEndMillis == null) {
                    DateRangeMillis(null, null)
                } else {
                    val rawStart = customStartMillis ?: customEndMillis!!
                    val rawEnd = customEndMillis ?: customStartMillis!!
                    val minRaw = min(rawStart, rawEnd)
                    val maxRaw = max(rawStart, rawEnd)
                    DateRangeMillis(
                        startMillis = startOfDayMillis(minRaw, timeZone),
                        endMillis = endOfDayMillis(maxRaw, timeZone)
                    )
                }
            }
        }
    }

    /**
     * Khử trùng lặp hoàn tiền tuyệt đối theo `orderId` (chống cộng đúp `Order.refundAmount` + `ReturnRequest.refundAmount`
     * và chống cộng nhầm `Order.refundAmount` còn sót trên đơn bị `REJECTED` / `INSPECTION_FAILED`).
     */
    private fun resolveDeduplicatedRefundsByOrderId(
        orders: List<Order>,
        returnRequests: List<ReturnRequest>
    ): Map<String, ResolvedRefundRecord> {
        val orderById = orders.filter { it.orderId.isNotBlank() }.associateBy { it.orderId }
        val result = linkedMapOf<String, ResolvedRefundRecord>()

        // 1. Ưu tiên chứng từ gốc ReturnRequest (type == RETURN) đã hoàn tất hoặc đang chờ giải ngân
        val returnTypeRequests = returnRequests
            .filter { it.orderId.isNotBlank() && it.type.trim().uppercase(Locale.ROOT) == "RETURN" }
            .sortedByDescending { it.updatedAt.toDate().time }

        for (req in returnTypeRequests) {
            if (req.orderId in result) continue
            val reqStatus = req.status.trim().uppercase(Locale.ROOT)
            // Loại trừ hoàn toàn các yêu cầu bị từ chối hoặc rớt kiểm định kho (tiền không bao giờ hoàn)
            if (reqStatus in setOf("REJECTED", "INSPECTION_FAILED")) continue

            val parentOrder = orderById[req.orderId]
            val parentPaySt = parentOrder?.paymentStatus?.trim()?.uppercase(Locale.ROOT).orEmpty()

            val isCompletedRefund = reqStatus == "COMPLETED" ||
                (parentOrder?.orderStatus?.trim()?.uppercase(Locale.ROOT) == "RETURNED" && parentPaySt == "REFUNDED")

            val isPendingOrSentRefund = !isCompletedRefund && (
                reqStatus in PENDING_OR_IN_FLIGHT_REFUND_STATUSES ||
                    reqStatus == "INSPECTED_PASSED" ||
                    reqStatus == "ITEM_RECEIVED"
                )

            if (!isCompletedRefund && !isPendingOrSentRefund) continue

            val amount = (req.refundAmount.takeIf { it > 0.0 }
                ?: parentOrder?.refundAmount?.takeIf { it > 0.0 }
                ?: 0.0).coerceAtLeast(0.0)
            if (amount <= 0.0) continue

            val effectiveMillis = if (isCompletedRefund) {
                (req.completedAt ?: parentOrder?.refundedAt ?: req.updatedAt).toDate().time
            } else {
                (req.refundSentAt ?: req.updatedAt).toDate().time
            }

            result[req.orderId] = ResolvedRefundRecord(
                orderId = req.orderId,
                amount = amount,
                refundedAtMillis = effectiveMillis,
                isCompleted = isCompletedRefund
            )
        }

        // 2. Đơn hủy VietQR đã thanh toán (hoặc dữ liệu legacy RETURNED thiếu bản ghi ReturnRequest)
        for (order in orders) {
            if (order.orderId.isBlank() || order.orderId in result) continue
            val ordSt = order.orderStatus.trim().uppercase(Locale.ROOT)
            val paySt = order.paymentStatus.trim().uppercase(Locale.ROOT)

            // Nếu đơn đang ở DELIVERED/COMPLETED (ví dụ từng gửi yêu cầu trả nhưng đã bị REJECTED / INSPECTION_FAILED),
            // tuyệt đối bỏ qua Order.refundAmount còn lưu cũ!
            if (ordSt !in setOf("CANCELLED", "RETURNED", "REFUND_SENT", "REFUND_DISPUTED", "RETURN_PROCESSING")) {
                continue
            }

            val isCompleted = paySt == "REFUNDED"
            val isPendingOrSent = paySt in PENDING_OR_IN_FLIGHT_REFUND_STATUSES
            if (!isCompleted && !isPendingOrSent) continue

            val amount = (order.refundAmount.takeIf { it > 0.0 }
                ?: if (ordSt == "CANCELLED") order.totalAmount else 0.0)
                .coerceAtLeast(0.0)
            if (amount <= 0.0) continue

            val effectiveMillis = if (isCompleted) {
                (order.refundedAt ?: order.completedAt ?: order.updatedAt).toDate().time
            } else {
                (order.refundSentAt ?: order.updatedAt).toDate().time
            }

            result[order.orderId] = ResolvedRefundRecord(
                orderId = order.orderId,
                amount = amount,
                refundedAtMillis = effectiveMillis,
                isCompleted = isCompleted
            )
        }

        return result
    }

    /**
     * Tính toán toàn bộ Báo cáo Kinh doanh, Hậu mãi, Giá trị tồn kho và Đánh giá 100% từ chứng từ thực.
     */
    fun computeBusinessReport(
        bundle: AdminReportBundle,
        rangeMillis: DateRangeMillis,
        timeZone: TimeZone = TimeZone.getDefault()
    ): BusinessReportSummary {
        val ordersInRange = bundle.orders.filter { order ->
            rangeMillis.contains(order.createdAt.toDate().time)
        }

        val validGmvOrders = ordersInRange.filter { !isUnpaidCancelledOrder(it) }
        val collectedOrders = ordersInRange.filter { hasCollectedMoney(it) }

        val gmv = validGmvOrders.sumOf { it.totalAmount.coerceAtLeast(0.0) }
        val grossCollected = collectedOrders.sumOf { it.totalAmount.coerceAtLeast(0.0) }

        val deduplicatedRefunds = resolveDeduplicatedRefundsByOrderId(
            orders = bundle.orders,
            returnRequests = bundle.returnRequests
        )

        val completedRefundsInRange = deduplicatedRefunds.values.filter { rec ->
            rec.isCompleted && rangeMillis.contains(rec.refundedAtMillis)
        }
        val pendingRefundsInRange = deduplicatedRefunds.values.filter { rec ->
            !rec.isCompleted && rangeMillis.contains(rec.refundedAtMillis)
        }

        val refundedAmount = completedRefundsInRange.sumOf { it.amount }
        val pendingRefundAmount = pendingRefundsInRange.sumOf { it.amount }
        val netRevenue = grossCollected - refundedAmount

        // Giá trị tồn kho hiện tại: đọc trực tiếp từ từng biến thể `products/{pid}/variants.stock * variant.price`
        val productStatusById = bundle.products.associate { it.productId to it.status.trim().uppercase(Locale.ROOT) }
        var totalStockPairs = 0
        var totalVariantsCount = 0
        var lowStockVariantsCount = 0
        var outOfStockVariantsCount = 0
        var inventoryValuation = 0.0
        var sellableInventoryValuation = 0.0

        bundle.variantsByProductId.forEach { (pid, variants) ->
            val parentDisabled = productStatusById[pid] == "DISABLED"
            variants.forEach { variant ->
                totalVariantsCount++
                val safeStock = variant.stock.coerceAtLeast(0)
                val safePrice = variant.price.coerceAtLeast(0.0)
                val valVnd = safeStock * safePrice
                totalStockPairs += safeStock
                inventoryValuation += valVnd

                val varDisabled = variant.status.trim().uppercase(Locale.ROOT) == "DISABLED"
                if (!parentDisabled && !varDisabled) {
                    sellableInventoryValuation += valVnd
                    if (safeStock == 0) {
                        outOfStockVariantsCount++
                    } else if (safeStock in 1..LOW_STOCK_SKU_THRESHOLD) {
                        lowStockVariantsCount++
                    }
                }
            }
        }

        // Đánh giá thực từ collection `reviews` (bỏ qua hoàn toàn Product.rating & Product.reviewCount mẫu)
        val reviewsInRange = bundle.reviews.filter { rev ->
            rangeMillis.contains(rev.createdAt.toDate().time)
        }
        val approvedReviews = reviewsInRange.filter {
            it.status.trim().uppercase(Locale.ROOT) == "APPROVED"
        }
        val hiddenOrRejectedCount = reviewsInRange.size - approvedReviews.size
        val starMap = linkedMapOf(5 to 0, 4 to 0, 3 to 0, 2 to 0, 1 to 0)
        approvedReviews.forEach { rev ->
            val r = rev.rating.coerceIn(1, 5)
            starMap[r] = (starMap[r] ?: 0) + 1
        }
        val avgRating = if (approvedReviews.isNotEmpty()) {
            (approvedReviews.map { it.rating.coerceIn(1, 5) }.average() * 10.0).roundToInt() / 10.0
        } else {
            0.0
        }
        val negativeCount = (starMap[1] ?: 0) + (starMap[2] ?: 0)
        val reviewSummary = ReviewRealSummary(
            totalReviews = approvedReviews.size,
            averageRating = avgRating,
            ratingCounts = starMap,
            negativeReviewCount = negativeCount,
            hiddenOrRejectedCount = hiddenOrRejectedCount.coerceAtLeast(0)
        )

        // Phương thức thanh toán (tính trên các đơn đã thực thu tiền trong kỳ để phản ánh dòng tiền thật)
        val codCollectedOrders = collectedOrders.filter {
            it.paymentMethod.trim().uppercase(Locale.ROOT) != "QR_CODE"
        }
        val qrCollectedOrders = collectedOrders.filter {
            it.paymentMethod.trim().uppercase(Locale.ROOT) == "QR_CODE"
        }
        val paymentBreakdown = PaymentMethodBreakdown(
            codOrders = codCollectedOrders.size,
            codRevenue = codCollectedOrders.sumOf { it.totalAmount.coerceAtLeast(0.0) },
            qrOrders = qrCollectedOrders.size,
            qrRevenue = qrCollectedOrders.sumOf { it.totalAmount.coerceAtLeast(0.0) }
        )

        // Phân bổ trạng thái đơn hàng trong kỳ
        val latestReturnByOrder = bundle.returnRequests
            .filter { it.orderId.isNotBlank() }
            .groupBy { it.orderId }
            .mapValues { (_, list) -> list.maxByOrNull { it.createdAt.seconds } }

        var completedCount = 0
        var processingCount = 0
        var cancelledCount = 0
        var returnExchangeCount = 0

        ordersInRange.forEach { order ->
            val ordSt = order.orderStatus.trim().uppercase(Locale.ROOT)
            val linkedRet = latestReturnByOrder[order.orderId]
            val retSt = linkedRet?.status?.trim()?.uppercase(Locale.ROOT).orEmpty()
            when {
                ordSt == "CANCELLED" -> cancelledCount++
                ordSt in setOf("RETURNED", "EXCHANGED") ||
                    ordSt in OrderFlowRules.ACTIVE_RETURN_ORDER_STATUSES ||
                    retSt in OrderFlowRules.ACTIVE_RETURN_REQUEST_STATUSES -> returnExchangeCount++
                ordSt in setOf("DELIVERED", "COMPLETED", "INSPECTION_FAILED") -> completedCount++
                else -> processingCount++
            }
        }
        val orderStatusBreakdown = OrderStatusBreakdown(
            completedCount = completedCount,
            processingCount = processingCount,
            cancelledCount = cancelledCount,
            returnExchangeCount = returnExchangeCount
        )

        // Đối soát Voucher & Hậu mãi / Hàng lỗi cách ly trong kỳ
        val voucherOrders = validGmvOrders.filter { it.discount > 0.0 || !it.voucherId.isNullOrBlank() }
        val voucherDiscountTotal = validGmvOrders.sumOf { it.discount.coerceAtLeast(0.0) }

        val returnRequestsInRange = bundle.returnRequests.filter {
            rangeMillis.contains(it.createdAt.toDate().time)
        }
        val returnReqCount = returnRequestsInRange.count {
            it.type.trim().uppercase(Locale.ROOT) == "RETURN"
        }
        val exchangeReqCount = returnRequestsInRange.count {
            it.type.trim().uppercase(Locale.ROOT) == "EXCHANGE"
        }

        val defectivePairsInRange = computeDefectivePairsByVariant(
            returnRequests = bundle.returnRequests,
            orderItemsByOrderId = bundle.orderItemsByOrderId,
            rangeMillis = rangeMillis
        ).values.sum()

        // Top sản phẩm bán chạy THẬT (từ orders/{oid}/items đã trừ hàng trả)
        val topSellingProducts = computeRealTopSellingProducts(
            orders = bundle.orders,
            orderItemsByOrderId = bundle.orderItemsByOrderId,
            returnRequests = bundle.returnRequests,
            products = bundle.products,
            variantsByProductId = bundle.variantsByProductId,
            rangeMillis = rangeMillis,
            limit = 10
        )

        // Biểu đồ cột doanh thu thuần theo ngày / tuần / tháng
        val revenueBuckets = buildRevenueBuckets(
            collectedOrders = collectedOrders,
            completedRefunds = completedRefundsInRange,
            rangeMillis = rangeMillis,
            nowMillis = bundle.loadedAtMillis,
            timeZone = timeZone
        )

        // Danh sách dòng đối soát đơn hàng phục vụ xuất CSV chi tiết
        val completedRefundByOrderMap = deduplicatedRefunds
            .filterValues { it.isCompleted }
            .mapValues { it.value.amount }

        val orderRows = ordersInRange
            .sortedByDescending { it.createdAt.toDate().time }
            .map { order ->
                val collected = if (hasCollectedMoney(order)) order.totalAmount.coerceAtLeast(0.0) else 0.0
                val refunded = completedRefundByOrderMap[order.orderId] ?: 0.0
                OrderAccountingRow(
                    orderId = order.orderId,
                    orderCode = order.orderCode.ifBlank { order.orderId.take(8).uppercase(Locale.ROOT) },
                    createdAtMillis = order.createdAt.toDate().time,
                    receiverName = order.receiverName.ifBlank { "Khách hàng" },
                    paymentMethod = order.paymentMethod,
                    paymentStatus = order.paymentStatus,
                    orderStatus = order.orderStatus,
                    subtotal = order.subtotal,
                    shippingFee = order.shippingFee,
                    discount = order.discount,
                    totalAmount = order.totalAmount,
                    grossCollected = collected,
                    refundedAmount = refunded,
                    netRevenue = collected - refunded
                )
            }

        return BusinessReportSummary(
            gmv = gmv,
            grossCollected = grossCollected,
            refundedAmount = refundedAmount,
            netRevenue = netRevenue,
            inventoryValuation = inventoryValuation,
            reviewSummary = reviewSummary,
            totalOrdersCount = ordersInRange.size,
            validGmvOrdersCount = validGmvOrders.size,
            collectedOrdersCount = collectedOrders.size,
            refundedCasesCount = completedRefundsInRange.size,
            pendingRefundAmount = pendingRefundAmount,
            pendingRefundCasesCount = pendingRefundsInRange.size,
            totalStockPairs = totalStockPairs,
            sellableInventoryValuation = sellableInventoryValuation,
            totalVariantsCount = totalVariantsCount,
            lowStockVariantsCount = lowStockVariantsCount,
            outOfStockVariantsCount = outOfStockVariantsCount,
            voucherDiscountTotal = voucherDiscountTotal,
            voucherOrderCount = voucherOrders.size,
            returnRequestsCount = returnReqCount,
            exchangeRequestsCount = exchangeReqCount,
            defectiveIsolatedPairs = defectivePairsInRange,
            revenueBuckets = revenueBuckets,
            paymentBreakdown = paymentBreakdown,
            orderStatusBreakdown = orderStatusBreakdown,
            topSellingProducts = topSellingProducts,
            orderRows = orderRows
        )
    }

    /**
     * Tổng hợp Top sản phẩm bán chạy 100% từ đơn hàng thực tế (`orders/{oid}/items`),
     * tự động khấu trừ chính xác sản phẩm đã trả hoàn tiền (kể cả trả 1 phần trong đơn gộp có Voucher).
     */
    fun computeRealTopSellingProducts(
        orders: List<Order>,
        orderItemsByOrderId: Map<String, List<OrderItem>>,
        returnRequests: List<ReturnRequest> = emptyList(),
        products: List<Product> = emptyList(),
        variantsByProductId: Map<String, List<Variant>> = emptyMap(),
        rangeMillis: DateRangeMillis = DateRangeMillis(null, null),
        limit: Int = 10
    ): List<RealTopProductSummary> {
        if (limit <= 0) return emptyList()

        val productById = products.associateBy { it.productId }
        val completedReturnsByOrder = returnRequests
            .filter {
                it.orderId.isNotBlank() &&
                    it.type.trim().uppercase(Locale.ROOT) == "RETURN" &&
                    it.status.trim().uppercase(Locale.ROOT) == "COMPLETED"
            }
            .groupBy { it.orderId }

        val soldPairsByProduct = linkedMapOf<String, Int>()
        val revenueByProduct = linkedMapOf<String, Double>()
        val fallbackNameByProduct = linkedMapOf<String, String>()
        val fallbackImageByProduct = linkedMapOf<String, String>()

        val eligibleOrders = orders.filter { order ->
            order.orderId.isNotBlank() &&
                rangeMillis.contains(order.createdAt.toDate().time) &&
                hasCollectedMoney(order) &&
                order.orderStatus.trim().uppercase(Locale.ROOT) != "CANCELLED"
        }

        for (order in eligibleOrders) {
            val items = orderItemsByOrderId[order.orderId].orEmpty()
            if (items.isEmpty()) continue

            val completedReturns = completedReturnsByOrder[order.orderId].orEmpty()
            val ordSt = order.orderStatus.trim().uppercase(Locale.ROOT)

            // Nếu đơn đã hoàn tiền toàn bộ (isFullOrderReturn == true, hoặc đơn RETURNED nhưng không có chi tiết trả lẻ) -> 0 đôi bán thực
            if (completedReturns.any { it.isFullOrderReturn } ||
                (ordSt == "RETURNED" && completedReturns.isEmpty())
            ) {
                continue
            }

            // Tính tỷ lệ giảm giá Voucher phân bổ trên từng dòng sản phẩm của đơn
            val rawItemsSubtotal = items.sumOf { item ->
                val lineSub = item.subtotal.takeIf { it > 0.0 } ?: (item.unitPrice * item.quantity)
                lineSub.coerceAtLeast(0.0)
            }
            val effectiveOrderSubtotal = order.subtotal.takeIf { it > 0.0 } ?: rawItemsSubtotal
            val orderDiscount = order.discount.coerceAtLeast(0.0)

            // Theo dõi số lượng trả lẻ theo itemId hoặc variantId
            val returnedItemIdSet = completedReturns
                .flatMap { it.returnedItemIds }
                .filter { it.isNotBlank() }
                .toSet()

            val remainingVariantReturnQty = mutableMapOf<String, Int>()
            completedReturns.forEach { req ->
                if (req.returnedItemIds.isEmpty()) {
                    val key = req.orderItemId.takeIf { it.isNotBlank() }
                        ?: "var:${req.currentVariantId}"
                    remainingVariantReturnQty[key] =
                        (remainingVariantReturnQty[key] ?: 0) + req.itemQuantity.coerceAtLeast(1)
                }
            }

            for (item in items) {
                val pid = item.productId.trim()
                if (pid.isBlank()) continue
                val origQty = item.quantity.coerceAtLeast(1)

                if (returnedItemIdSet.isNotEmpty()) {
                    if ((item.itemId.isNotBlank() && item.itemId in returnedItemIdSet) ||
                        (item.variantId.isNotBlank() && item.variantId in returnedItemIdSet)
                    ) {
                        continue
                    }
                }

                var deductedQty = 0
                if (item.itemId.isNotBlank() && (remainingVariantReturnQty[item.itemId] ?: 0) > 0) {
                    val avail = remainingVariantReturnQty[item.itemId] ?: 0
                    deductedQty = min(origQty, avail)
                    remainingVariantReturnQty[item.itemId] = avail - deductedQty
                } else if (item.variantId.isNotBlank() && (remainingVariantReturnQty["var:${item.variantId}"] ?: 0) > 0) {
                    val vKey = "var:${item.variantId}"
                    val avail = remainingVariantReturnQty[vKey] ?: 0
                    deductedQty = min(origQty, avail)
                    remainingVariantReturnQty[vKey] = avail - deductedQty
                }

                val keptQty = origQty - deductedQty
                if (keptQty <= 0) continue

                val fullLineSubtotal = (item.subtotal.takeIf { it > 0.0 } ?: (item.unitPrice * origQty))
                    .coerceAtLeast(0.0)
                val keptLineGross = fullLineSubtotal * (keptQty.toDouble() / origQty.toDouble())
                val proratedLineDiscount = if (effectiveOrderSubtotal > 0.0 && orderDiscount > 0.0) {
                    round(orderDiscount * (keptLineGross / effectiveOrderSubtotal))
                } else {
                    0.0
                }
                val keptLineNetRevenue = (keptLineGross - proratedLineDiscount).coerceAtLeast(0.0)

                soldPairsByProduct[pid] = (soldPairsByProduct[pid] ?: 0) + keptQty
                revenueByProduct[pid] = (revenueByProduct[pid] ?: 0.0) + keptLineNetRevenue
                if (pid !in fallbackNameByProduct && item.productName.isNotBlank()) {
                    fallbackNameByProduct[pid] = item.productName
                }
                if (pid !in fallbackImageByProduct && !item.imageSnapshot.isNullOrBlank()) {
                    fallbackImageByProduct[pid] = item.imageSnapshot
                }
            }
        }

        val totalSoldRevenue = revenueByProduct.values.sum()

        return soldPairsByProduct.entries
            .filter { it.value > 0 }
            .map { (pid, pairs) ->
                val prod = productById[pid]
                val rev = revenueByProduct[pid] ?: 0.0
                val sharePct = if (totalSoldRevenue > 0.0) {
                    round((rev * 1000.0) / totalSoldRevenue) / 10.0
                } else {
                    0.0
                }
                val variants = variantsByProductId[pid]
                val liveStock = if (!variants.isNullOrEmpty()) {
                    variants.sumOf { it.stock.coerceAtLeast(0) }
                } else {
                    prod?.totalStockQuantity?.coerceAtLeast(0) ?: 0
                }

                RealTopProductSummary(
                    productId = pid,
                    productName = prod?.name?.takeIf { it.isNotBlank() }
                        ?: fallbackNameByProduct[pid]
                        ?: pid,
                    brandId = prod?.brandId.orEmpty(),
                    soldPairs = pairs,
                    revenue = rev,
                    revenueSharePercent = sharePct,
                    currentStock = liveStock,
                    categoryId = prod?.categoryId.orEmpty(),
                    imageUrl = prod?.imageUrls?.firstOrNull()?.takeIf { it.isNotBlank() }
                        ?: fallbackImageByProduct[pid]
                )
            }
            .sortedWith(
                compareByDescending<RealTopProductSummary> { it.soldPairs }
                    .thenByDescending { it.revenue }
                    .thenBy { it.productName }
            )
            .take(limit)
    }

    /**
     * Bảng cân đối Nhập – Xuất – Tồn theo từng biến thể (SKU) dựa trên 100% sổ cái `inventory_logs`
     * và đối chiếu số lượng hàng lỗi cách ly từ `returnRequests` (`qcOutcome == "PASSED_DEFECTIVE"`).
     */
    fun computeStockMovementSummary(
        bundle: AdminReportBundle,
        rangeMillis: DateRangeMillis
    ): List<StockMovementRow> {
        val logsInRange = bundle.inventoryLogs.filter { log ->
            rangeMillis.contains(log.createdAt.toDate().time)
        }

        val logsByKey = logsInRange.groupBy { "${it.productId}::${it.variantId}" }
        val logsByVariantOnly = logsInRange
            .filter { it.productId.isBlank() && it.variantId.isNotBlank() }
            .groupBy { it.variantId }

        val defectiveFromReturnsByKey = computeDefectivePairsByVariant(
            returnRequests = bundle.returnRequests,
            orderItemsByOrderId = bundle.orderItemsByOrderId,
            rangeMillis = rangeMillis
        )

        val rows = mutableListOf<StockMovementRow>()
        val sortedProducts = bundle.products.sortedBy { it.name.lowercase(Locale.ROOT) }

        for (product in sortedProducts) {
            val variants = bundle.variantsByProductId[product.productId]
                .orEmpty()
                .sortedWith(compareBy<Variant> { it.color }.thenBy { it.size })

            for (variant in variants) {
                val key = "${product.productId}::${variant.variantId}"
                val matchedLogs = logsByKey[key].orEmpty() + logsByVariantOnly[variant.variantId].orEmpty()

                var importedQty = 0
                var soldQty = 0
                var cancelRestockQty = 0
                var returnRestockQty = 0
                var defectiveLogFallbackQty = 0
                var adjustmentQty = 0

                for (log in matchedLogs) {
                    val normType = log.type.trim().uppercase(Locale.ROOT)
                    when {
                        normType in IMPORT_LOG_TYPES -> {
                            importedQty += max(0, log.quantity)
                        }
                        normType in OUTBOUND_SALE_LOG_TYPES -> {
                            // SALE / EXCHANGE_RESERVE lưu số âm (-qty); EXCHANGE_OUT đã giữ chỗ lưu 0
                            soldQty += abs(min(0, log.quantity))
                        }
                        normType in CANCEL_RESTOCK_LOG_TYPES -> {
                            cancelRestockQty += max(0, log.quantity)
                        }
                        normType in RETURN_RESTOCK_LOG_TYPES -> {
                            returnRestockQty += max(0, log.quantity)
                        }
                        normType in DEFECTIVE_LOG_TYPES -> {
                            // OrderRepository ghi RETURN_DEFECTIVE với quantity = 0 để không cộng kho bán lại
                            defectiveLogFallbackQty += if (log.quantity != 0) abs(log.quantity) else 1
                        }
                        normType in ADJUSTMENT_LOG_TYPES -> {
                            adjustmentQty += log.quantity
                        }
                    }
                }

                val defectiveQty = defectiveFromReturnsByKey[key]
                    ?.takeIf { it > 0 }
                    ?: defectiveLogFallbackQty

                rows.add(
                    StockMovementRow(
                        productId = product.productId,
                        productName = product.name,
                        brandId = product.brandId,
                        categoryId = product.categoryId,
                        variantId = variant.variantId,
                        sku = variant.sku,
                        color = variant.color,
                        size = variant.size,
                        unitPrice = variant.price,
                        currentStock = variant.stock,
                        importedQty = importedQty,
                        soldQty = soldQty,
                        cancelRestockQty = cancelRestockQty,
                        returnRestockQty = returnRestockQty,
                        defectiveQty = defectiveQty,
                        adjustmentQty = adjustmentQty,
                        variantStatus = variant.status,
                        productStatus = product.status
                    )
                )
            }
        }

        return rows
    }

    /**
     * Tính toán tức thì kết quả phiên kiểm kê kho (Khớp / Thừa / Thiếu / Giá trị lệch VNĐ) cho màn hình kiểm kê & hộp thoại xác nhận.
     */
    fun calculateAuditSummary(entries: List<StocktakeEntryInput>): AuditSummaryPreview {
        var matchedCount = 0
        var shortageCount = 0
        var surplusCount = 0
        var shortagePairs = 0
        var surplusPairs = 0
        var totalVarianceQty = 0
        var totalVarianceValue = 0.0
        var totalSystemPairs = 0
        var totalActualPairs = 0
        var totalActualValuation = 0.0

        val discrepantSnapshots = mutableListOf<AuditItemSnapshot>()
        val allSnapshots = ArrayList<AuditItemSnapshot>(entries.size)

        for (entry in entries) {
            val safeActual = entry.safeActualStock
            val sys = entry.systemStock
            val diff = safeActual - sys
            val diffVal = diff * entry.unitPrice

            totalSystemPairs += sys.coerceAtLeast(0)
            totalActualPairs += safeActual
            totalActualValuation += safeActual * entry.unitPrice.coerceAtLeast(0.0)
            totalVarianceQty += diff
            totalVarianceValue += diffVal

            val snap = AuditItemSnapshot(
                productId = entry.productId,
                productName = entry.productName,
                brandId = entry.brandId,
                categoryId = entry.categoryId,
                variantId = entry.variantId,
                sku = entry.sku,
                color = entry.color,
                size = entry.size,
                unitPrice = entry.unitPrice,
                systemStock = sys,
                snapshotSystemStock = sys,
                actualStock = safeActual,
                variance = diff,
                varianceValue = diffVal,
                reason = entry.reason.trim().ifBlank { null }
            )
            allSnapshots.add(snap)

            when {
                diff == 0 -> matchedCount++
                diff < 0 -> {
                    shortageCount++
                    shortagePairs += abs(diff)
                    discrepantSnapshots.add(snap)
                }
                else -> {
                    surplusCount++
                    surplusPairs += diff
                    discrepantSnapshots.add(snap)
                }
            }
        }

        return AuditSummaryPreview(
            totalChecked = entries.size,
            matchedCount = matchedCount,
            discrepancyCount = discrepantSnapshots.size,
            shortageCount = shortageCount,
            surplusCount = surplusCount,
            totalVarianceQty = totalVarianceQty,
            totalVarianceValue = totalVarianceValue,
            discrepantItems = discrepantSnapshots,
            shortagePairs = shortagePairs,
            surplusPairs = surplusPairs,
            totalSystemPairs = totalSystemPairs,
            totalActualPairs = totalActualPairs,
            totalActualValuation = totalActualValuation,
            allItems = allSnapshots
        )
    }

    /**
     * Bộ lập kế hoạch chia lô Firestore Transaction theo biên giới trọn vẹn từng `Product` cha
     * để đảm bảo mỗi Transaction luôn `<= maxWritesPerTransaction` (mặc định 400, an toàn tuyệt đối dưới trần 500 writes của Firestore),
     * đồng thời KHÔNG BAO GIỜ xé lẻ biến thể của cùng 1 sản phẩm cha sang 2 Transaction khác nhau.
     */
    fun planAuditTransactionChunks(
        entries: List<StocktakeEntryInput>,
        autoBalanceStock: Boolean = true,
        maxWritesPerTransaction: Int = DEFAULT_MAX_TX_WRITES
    ): List<AuditTransactionChunkPlan> {
        val safeMaxWrites = maxWritesPerTransaction.coerceIn(10, 490)
        if (!autoBalanceStock) {
            return listOf(
                AuditTransactionChunkPlan(
                    productIds = emptyList(),
                    estimatedWrites = 1,
                    includesAuditDocWrite = true
                )
            )
        }

        val discrepantByProduct = entries
            .filter { it.productId.isNotBlank() && it.variance != 0 }
            .groupBy { it.productId }

        if (discrepantByProduct.isEmpty()) {
            return listOf(
                AuditTransactionChunkPlan(
                    productIds = emptyList(),
                    estimatedWrites = 1,
                    includesAuditDocWrite = true
                )
            )
        }

        val rawChunks = mutableListOf<Pair<MutableList<String>, Int>>()
        var currentPids = mutableListOf<String>()
        var currentWrites = 0

        for ((pid, changedEntries) in discrepantByProduct) {
            // Mỗi biến thể lệch tốn 2 writes (1 variant update + 1 inventory_logs set) + 1 product cha update
            val productWrites = changedEntries.size * 2 + 1
            // Dự phòng 1 write ở lô cuối cho bản ghi inventoryAudits/{auditId}
            if (currentPids.isNotEmpty() && (currentWrites + productWrites + 1) > safeMaxWrites) {
                rawChunks.add(currentPids to currentWrites)
                currentPids = mutableListOf()
                currentWrites = 0
            }
            currentPids.add(pid)
            currentWrites += productWrites
        }

        if (currentPids.isNotEmpty()) {
            rawChunks.add(currentPids to currentWrites)
        }

        return rawChunks.mapIndexed { index, (pids, writes) ->
            val isLast = index == rawChunks.lastIndex
            AuditTransactionChunkPlan(
                productIds = pids.toList(),
                estimatedWrites = writes + if (isLast) 1 else 0,
                includesAuditDocWrite = isLast
            )
        }
    }

    /**
     * Chuẩn hóa ô CSV theo RFC-4180 kết hợp chống lỗi công thức Excel (`#NAME?` / CSV Formula Injection):
     * - Số nguyên / số thực âm hoặc dương (`-5`, `-3200000`, `12.5`) được giữ nguyên làm ô số học để Excel tính `SUM` trực tiếp.
     * - Chuỗi văn bản bắt đầu bằng `=`, `+`, `@`, `\t`, hoặc dấu `-` phi số học (VD: `"- Rách hộp"`) được thêm dấu nháy đơn `'`
     *   để Excel hiển thị nguyên văn, không biến thành công thức lỗi.
     * - Tự động nhân đôi dấu ngoặc kép `"` -> `""` và bọc `"..."` khi chứa dấu phẩy, ngoặc kép hoặc xuống dòng.
     */
    fun escapeCsvCell(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val trimmed = raw.trimStart()
        val guarded = if (trimmed.isNotEmpty() && !PURE_NUMERIC_REGEX.matches(raw.trim())) {
            val first = trimmed.first()
            if (first == '=' || first == '+' || first == '@' || first == '-' || raw.startsWith("\t")) {
                "'$raw"
            } else {
                raw
            }
        } else {
            raw
        }

        val needsQuoting = guarded.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuoting) {
            "\"${guarded.replace("\"", "\"\"")}\""
        } else {
            guarded
        }
    }

    private fun csvRow(vararg cells: Any?): String {
        return cells.joinToString(",") { cell ->
            when (cell) {
                null -> ""
                is Double -> {
                    val asLong = cell.toLong()
                    if (abs(cell - asLong.toDouble()) < 0.005) {
                        asLong.toString()
                    } else {
                        String.format(Locale.US, "%.2f", cell)
                    }
                }
                is Float -> String.format(Locale.US, "%.2f", cell)
                is Number -> cell.toString()
                else -> escapeCsvCell(cell.toString())
            }
        }
    }

    /**
     * 1. Xuất CSV Báo cáo Doanh thu & Vận hành thực tế (`SoleSense_DoanhThu_YYYYMMDD.csv`) — UTF-8 BOM + RFC-4180.
     */
    fun generateRevenueCsv(
        report: BusinessReportSummary,
        rangeLabel: String,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String {
        val dateTimeFmt = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.forLanguageTag("vi-VN"))
        val sb = StringBuilder(4096)
        sb.append(UTF8_BOM)

        sb.append(csvRow("BÁO CÁO DOANH THU & VẬN HÀNH THỰC TẾ — SOLESENSE")).append(CRLF)
        sb.append(csvRow("Kỳ báo cáo", rangeLabel)).append(CRLF)
        sb.append(csvRow("Thời gian xuất", dateTimeFmt.format(Date(exportedAtMillis)))).append(CRLF)
        sb.append(csvRow("Nguồn dữ liệu", "100% Chứng từ giao dịch thực (Orders, ReturnRequests, Reviews, Variants)")).append(CRLF)
        sb.append(CRLF)

        sb.append(csvRow("CHỈ SỐ TÀI CHÍNH & VẬN HÀNH (KPI)", "GIÁ TRỊ", "ĐƠN VỊ / GHI CHÚ")).append(CRLF)
        sb.append(csvRow("Tổng đặt hàng (GMV)", report.gmv, "VNĐ (${report.validGmvOrdersCount} đơn hợp lệ, gồm đơn đang giao)")).append(CRLF)
        sb.append(csvRow("Tiền đã thu (Gross Collected)", report.grossCollected, "VNĐ (${report.collectedOrdersCount} đơn tiền đã vào shop)")).append(CRLF)
        sb.append(csvRow("Tiền đã hoàn (Refunds)", report.refundedAmount, "VNĐ (${report.refundedCasesCount} hồ sơ đã hoàn tất)")).append(CRLF)
        sb.append(csvRow("Doanh thu thuần (Net Revenue)", report.netRevenue, "VNĐ (Tiền đã thu - Tiền đã hoàn)")).append(CRLF)
        sb.append(csvRow(" Khoản chờ hoàn / đang đối soát", report.pendingRefundAmount, "VNĐ (${report.pendingRefundCasesCount} hồ sơ)")).append(CRLF)
        sb.append(csvRow("Tổng trợ giá Voucher thực tế", report.voucherDiscountTotal, "VNĐ (${report.voucherOrderCount} đơn áp mã)")).append(CRLF)
        sb.append(csvRow("Giá trị tồn kho hiện tại", report.inventoryValuation, "VNĐ (${report.totalStockPairs} đôi)")).append(CRLF)
        sb.append(csvRow("Đánh giá khách hàng thực", report.reviewSummary.averageRating, "Sao TB (${report.reviewSummary.totalReviews} lượt đánh giá thật)")).append(CRLF)
        sb.append(csvRow("Yêu cầu Trả hàng / Đổi hàng trong kỳ", "${report.returnRequestsCount} trả / ${report.exchangeRequestsCount} đổi", "Hàng lỗi cách ly: ${report.defectiveIsolatedPairs} đôi")).append(CRLF)
        sb.append(CRLF)

        sb.append(csvRow("TOP SẢN PHẨM BÁN CHẠY THỰC TẾ (ĐÃ TRỪ HÀNG TRẢ)")).append(CRLF)
        sb.append(csvRow("Hạng", "Mã SP", "Tên sản phẩm", "Thương hiệu", "Số đôi bán thực", "Doanh thu thực (VNĐ)", "Tỷ trọng (%)", "Tồn kho hiện tại")).append(CRLF)
        if (report.topSellingProducts.isEmpty()) {
            sb.append(csvRow("-", "-", "Chưa phát sinh doanh số bán thực trong kỳ", "-", 0, 0, 0, 0)).append(CRLF)
        } else {
            report.topSellingProducts.forEachIndexed { idx, item ->
                sb.append(
                    csvRow(
                        idx + 1,
                        item.productId,
                        item.productName,
                        item.brandId,
                        item.soldPairs,
                        item.revenue,
                        item.revenueSharePercent,
                        item.currentStock
                    )
                ).append(CRLF)
            }
        }
        sb.append(CRLF)

        sb.append(csvRow("CHI TIẾT ĐƠN HÀNG ĐỐI SOÁT TRONG KỲ")).append(CRLF)
        sb.append(
            csvRow(
                "Mã đơn",
                "Ngày tạo",
                "Khách nhận",
                "Thanh toán",
                "TT Thanh toán",
                "TT Đơn hàng",
                "Tạm tính (VNĐ)",
                "Phí ship (VNĐ)",
                "Giảm giá Voucher (VNĐ)",
                "Tổng đơn (VNĐ)",
                "Thực thu (VNĐ)",
                "Đã hoàn (VNĐ)",
                "Doanh thu thuần (VNĐ)"
            )
        ).append(CRLF)

        for (row in report.orderRows) {
            sb.append(
                csvRow(
                    row.orderCode,
                    dateTimeFmt.format(Date(row.createdAtMillis)),
                    row.receiverName,
                    row.paymentMethod,
                    row.paymentStatus,
                    row.orderStatus,
                    row.subtotal,
                    row.shippingFee,
                    row.discount,
                    row.totalAmount,
                    row.grossCollected,
                    row.refundedAmount,
                    row.netRevenue
                )
            ).append(CRLF)
        }

        return sb.toString()
    }

    /**
     * 2. Xuất CSV Bảng Cân đối Nhập – Xuất – Tồn (`SoleSense_NhapXuatTon_YYYYMMDD.csv`) — UTF-8 BOM + RFC-4180.
     */
    fun generateInventoryCsv(
        rows: List<StockMovementRow>,
        rangeLabel: String,
        exportedAtMillis: Long = System.currentTimeMillis()
    ): String {
        val dateTimeFmt = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.forLanguageTag("vi-VN"))
        val totalStock = rows.sumOf { it.currentStock.coerceAtLeast(0) }
        val totalValuation = rows.sumOf { it.stockValuation }

        val sb = StringBuilder(max(2048, rows.size * 140))
        sb.append(UTF8_BOM)

        sb.append(csvRow("BÁO CÁO NHẬP - XUẤT - TỒN KHO THỰC TẾ — SOLESENSE")).append(CRLF)
        sb.append(csvRow("Kỳ đối soát biến động", rangeLabel)).append(CRLF)
        sb.append(csvRow("Thời gian xuất", dateTimeFmt.format(Date(exportedAtMillis)))).append(CRLF)
        sb.append(csvRow("Tổng số biến thể (SKU)", rows.size)).append(CRLF)
        sb.append(csvRow("Tổng tồn kho hiện tại (đôi)", totalStock)).append(CRLF)
        sb.append(csvRow("Tổng giá trị tồn kho (VNĐ)", totalValuation)).append(CRLF)
        sb.append(CRLF)

        sb.append(
            csvRow(
                "Mã SP",
                "Tên sản phẩm",
                "Thương hiệu",
                "Danh mục",
                "Mã SKU",
                "Màu sắc",
                "Size",
                "Đơn giá (VNĐ)",
                "Tồn hiện tại",
                "Giá trị tồn (VNĐ)",
                "Nhập kho (+)",
                "Xuất bán/đổi (-)",
                "Hoàn hủy đơn (+)",
                "Hoàn trả hàng (+)",
                "Hàng lỗi cách ly",
                "Điều chỉnh/Kiểm kê (+/-)",
                "Trạng thái SKU"
            )
        ).append(CRLF)

        for (r in rows) {
            sb.append(
                csvRow(
                    r.productId,
                    r.productName,
                    r.brandId,
                    r.categoryId,
                    r.sku,
                    r.color,
                    r.size,
                    r.unitPrice,
                    r.currentStock,
                    r.stockValuation,
                    r.importedQty,
                    r.soldQty,
                    r.cancelRestockQty,
                    r.returnRestockQty,
                    r.defectiveQty,
                    r.adjustmentQty,
                    r.variantStatus
                )
            ).append(CRLF)
        }

        return sb.toString()
    }

    /**
     * 3. Xuất CSV Biên bản Kiểm kê kho bất biến (`SoleSense_BienBanKiemKe_<MaPhieu>.csv`) — UTF-8 BOM + RFC-4180.
     */
    fun generateAuditCsv(audit: InventoryAudit): String {
        val dateTimeFmt = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.forLanguageTag("vi-VN"))
        val sb = StringBuilder(max(2048, audit.items.size * 140))
        sb.append(UTF8_BOM)

        sb.append(csvRow("BIÊN BẢN KIỂM KÊ KHO HÀNG — SOLESENSE")).append(CRLF)
        sb.append(csvRow("Mã phiếu kiểm kê", audit.auditCode)).append(CRLF)
        sb.append(csvRow("Ngày chốt phiếu", dateTimeFmt.format(audit.createdAt.toDate()))).append(CRLF)
        sb.append(csvRow("Người thực hiện", "${audit.createdByName} (${audit.createdBy})")).append(CRLF)
        sb.append(csvRow("Phạm vi kiểm kê", audit.scopeLabel)).append(CRLF)
        sb.append(
            csvRow(
                "Chế độ cân bằng kho",
                if (audit.autoBalanced) "Đã tự động cân bằng tồn kho thực tế" else "Chỉ lập biên bản đối chiếu"
            )
        ).append(CRLF)
        sb.append(csvRow("Tổng số SKU kiểm đếm", audit.totalCheckedVariants)).append(CRLF)
        sb.append(csvRow("Số SKU khớp tồn", audit.matchedCount)).append(CRLF)
        sb.append(csvRow("Số SKU chênh lệch", audit.discrepancyCount)).append(CRLF)
        sb.append(csvRow("Tổng chênh lệch số lượng (đôi)", audit.totalVarianceQty)).append(CRLF)
        sb.append(csvRow("Tổng giá trị chênh lệch (VNĐ)", audit.totalVarianceValue)).append(CRLF)
        sb.append(csvRow("Ghi chú phiên kiểm kê", audit.note ?: "")).append(CRLF)
        sb.append(CRLF)

        sb.append(
            csvRow(
                "Mã SKU",
                "Mã SP",
                "Tên sản phẩm",
                "Màu sắc",
                "Size",
                "Đơn giá (VNĐ)",
                "Tồn hệ thống",
                "Tồn thực tế",
                "Chênh lệch (đôi)",
                "Giá trị chênh lệch (VNĐ)",
                "Kết luận",
                "Lý do / Ghi chú"
            )
        ).append(CRLF)

        for (item in audit.items) {
            val verdict = when {
                item.variance == 0 -> "Khớp"
                item.variance < 0 -> "Thiếu hàng"
                else -> "Thừa hàng"
            }
            sb.append(
                csvRow(
                    item.sku,
                    item.productId,
                    item.productName,
                    item.color,
                    item.size,
                    item.unitPrice,
                    item.systemStock,
                    item.actualStock,
                    item.variance,
                    item.varianceValue,
                    verdict,
                    item.reason ?: ""
                )
            ).append(CRLF)
        }

        return sb.toString()
    }

    // =========================================================================
    // INTERNAL HELPERS
    // =========================================================================

    private fun computeDefectivePairsByVariant(
        returnRequests: List<ReturnRequest>,
        orderItemsByOrderId: Map<String, List<OrderItem>>,
        rangeMillis: DateRangeMillis
    ): Map<String, Int> {
        val map = mutableMapOf<String, Int>()
        val defectiveReturns = returnRequests.filter { req ->
            req.qcOutcome?.trim()?.uppercase(Locale.ROOT) == "PASSED_DEFECTIVE" &&
                rangeMillis.contains((req.inspectedAt ?: req.updatedAt).toDate().time)
        }

        for (req in defectiveReturns) {
            val orderItems = orderItemsByOrderId[req.orderId].orEmpty()
            val resolvedTriples: List<Triple<String, String, Int>> = when {
                req.isFullOrderReturn && orderItems.isNotEmpty() -> {
                    orderItems.map { Triple(it.productId, it.variantId, it.quantity.coerceAtLeast(1)) }
                }
                req.returnedItemIds.size > 1 && orderItems.isNotEmpty() -> {
                    orderItems
                        .filter { it.itemId in req.returnedItemIds || it.variantId in req.returnedItemIds }
                        .map { Triple(it.productId, it.variantId, it.quantity.coerceAtLeast(1)) }
                        .ifEmpty {
                            listOf(Triple(req.productId, req.currentVariantId, req.itemQuantity.coerceAtLeast(1)))
                        }
                }
                else -> {
                    listOf(Triple(req.productId, req.currentVariantId, req.itemQuantity.coerceAtLeast(1)))
                }
            }

            for ((pid, vid, qty) in resolvedTriples) {
                if (pid.isNotBlank() && vid.isNotBlank()) {
                    val key = "$pid::$vid"
                    map[key] = (map[key] ?: 0) + qty
                }
            }
        }
        return map
    }

    private fun buildRevenueBuckets(
        collectedOrders: List<Order>,
        completedRefunds: List<ResolvedRefundRecord>,
        rangeMillis: DateRangeMillis,
        nowMillis: Long,
        timeZone: TimeZone
    ): List<RevenueBucket> {
        val dayShortFmt = SimpleDateFormat("dd/MM", Locale.forLanguageTag("vi-VN")).apply {
            this.timeZone = timeZone
        }
        val dayFullFmt = SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN")).apply {
            this.timeZone = timeZone
        }
        val monthShortFmt = SimpleDateFormat("MM/yy", Locale.forLanguageTag("vi-VN")).apply {
            this.timeZone = timeZone
        }
        val monthFullFmt = SimpleDateFormat("MM/yyyy", Locale.forLanguageTag("vi-VN")).apply {
            this.timeZone = timeZone
        }

        val allEventTimestamps = buildList {
            collectedOrders.forEach { add(it.createdAt.toDate().time) }
            completedRefunds.forEach { add(it.refundedAtMillis) }
        }

        val effectiveStart = rangeMillis.startMillis
            ?: allEventTimestamps.minOrNull()?.let { startOfDayMillis(it, timeZone) }
            ?: run {
                val cal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = startOfDayMillis(nowMillis, timeZone)
                    add(Calendar.DAY_OF_YEAR, -6)
                }
                cal.timeInMillis
            }

        val effectiveEnd = rangeMillis.endMillis
            ?: allEventTimestamps.maxOrNull()?.let { endOfDayMillis(max(it, nowMillis), timeZone) }
            ?: endOfDayMillis(nowMillis, timeZone)

        val spanDays = (((effectiveEnd - effectiveStart).coerceAtLeast(0L)) / (24L * 3600_000L)).toInt() + 1

        // 1. Khi xem riêng 1 ngày (TODAY): chia 6 khung 4 giờ (00-04h .. 20-24h)
        if (spanDays <= 1) {
            val dayStart = startOfDayMillis(effectiveStart, timeZone)
            val datePrefix = dayFullFmt.format(Date(dayStart))
            val fourHoursMs = 4L * 3600_000L
            return (0 until 6).map { slot ->
                val slotStart = dayStart + slot * fourHoursMs
                val slotEnd = if (slot == 5) endOfDayMillis(dayStart, timeZone) else (slotStart + fourHoursMs - 1L)
                val startHour = slot * 4
                val endHour = (slot + 1) * 4

                val slotOrders = collectedOrders.filter {
                    val t = it.createdAt.toDate().time
                    t in slotStart..slotEnd
                }
                val slotRefunds = completedRefunds.filter {
                    it.refundedAtMillis in slotStart..slotEnd
                }
                val gross = slotOrders.sumOf { it.totalAmount.coerceAtLeast(0.0) }
                val ref = slotRefunds.sumOf { it.amount }
                RevenueBucket(
                    label = String.format(Locale.ROOT, "%02dh", startHour),
                    fullDateLabel = String.format(Locale.ROOT, "%s (%02d:00 - %02d:00)", datePrefix, startHour, endHour),
                    netRevenue = gross - ref,
                    grossRevenue = gross,
                    orderCount = slotOrders.size,
                    refundedAmount = ref,
                    bucketStartMillis = slotStart
                )
            }
        }

        // 2. Từ 2 đến 31 ngày: nhóm theo từng Ngày
        if (spanDays <= 31) {
            val buckets = mutableListOf<RevenueBucket>()
            val cursor = Calendar.getInstance(timeZone).apply {
                timeInMillis = startOfDayMillis(effectiveStart, timeZone)
            }
            val finalEnd = endOfDayMillis(effectiveEnd, timeZone)
            while (cursor.timeInMillis <= finalEnd) {
                val dStart = startOfDayMillis(cursor.timeInMillis, timeZone)
                val dEnd = endOfDayMillis(cursor.timeInMillis, timeZone)
                val dOrders = collectedOrders.filter { it.createdAt.toDate().time in dStart..dEnd }
                val dRefunds = completedRefunds.filter { it.refundedAtMillis in dStart..dEnd }
                val gross = dOrders.sumOf { it.totalAmount.coerceAtLeast(0.0) }
                val ref = dRefunds.sumOf { it.amount }
                buckets.add(
                    RevenueBucket(
                        label = dayShortFmt.format(Date(dStart)),
                        fullDateLabel = dayFullFmt.format(Date(dStart)),
                        netRevenue = gross - ref,
                        grossRevenue = gross,
                        orderCount = dOrders.size,
                        refundedAmount = ref,
                        bucketStartMillis = dStart
                    )
                )
                cursor.add(Calendar.DAY_OF_YEAR, 1)
            }
            return buckets
        }

        // 3. Từ 32 đến 92 ngày: nhóm theo từng cụm 7 ngày (Tuần)
        if (spanDays <= 92) {
            val buckets = mutableListOf<RevenueBucket>()
            var wStart = startOfDayMillis(effectiveStart, timeZone)
            val finalEnd = endOfDayMillis(effectiveEnd, timeZone)
            while (wStart <= finalEnd) {
                val wEndCal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = wStart
                    add(Calendar.DAY_OF_YEAR, 6)
                }
                val wEnd = min(finalEnd, endOfDayMillis(wEndCal.timeInMillis, timeZone))
                val wOrders = collectedOrders.filter { it.createdAt.toDate().time in wStart..wEnd }
                val wRefunds = completedRefunds.filter { it.refundedAtMillis in wStart..wEnd }
                val gross = wOrders.sumOf { it.totalAmount.coerceAtLeast(0.0) }
                val ref = wRefunds.sumOf { it.amount }
                buckets.add(
                    RevenueBucket(
                        label = dayShortFmt.format(Date(wStart)),
                        fullDateLabel = "${dayFullFmt.format(Date(wStart))} - ${dayFullFmt.format(Date(wEnd))}",
                        netRevenue = gross - ref,
                        grossRevenue = gross,
                        orderCount = wOrders.size,
                        refundedAmount = ref,
                        bucketStartMillis = wStart
                    )
                )
                val nextCal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = wStart
                    add(Calendar.DAY_OF_YEAR, 7)
                }
                wStart = startOfDayMillis(nextCal.timeInMillis, timeZone)
            }
            return buckets
        }

        // 4. Khoảng dài > 92 ngày (ALL): nhóm theo Tháng dương lịch
        val buckets = mutableListOf<RevenueBucket>()
        val monthCursor = Calendar.getInstance(timeZone).apply {
            timeInMillis = startOfDayMillis(effectiveStart, timeZone)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val finalEnd = endOfDayMillis(effectiveEnd, timeZone)
        while (monthCursor.timeInMillis <= finalEnd) {
            val mStart = max(startOfDayMillis(effectiveStart, timeZone), startOfDayMillis(monthCursor.timeInMillis, timeZone))
            val mEndCal = (monthCursor.clone() as Calendar).apply {
                set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
            }
            val mEnd = min(finalEnd, endOfDayMillis(mEndCal.timeInMillis, timeZone))
            val mOrders = collectedOrders.filter { it.createdAt.toDate().time in mStart..mEnd }
            val mRefunds = completedRefunds.filter { it.refundedAtMillis in mStart..mEnd }
            val gross = mOrders.sumOf { it.totalAmount.coerceAtLeast(0.0) }
            val ref = mRefunds.sumOf { it.amount }
            buckets.add(
                RevenueBucket(
                    label = monthShortFmt.format(Date(monthCursor.timeInMillis)),
                    fullDateLabel = "Tháng ${monthFullFmt.format(Date(monthCursor.timeInMillis))}",
                    netRevenue = gross - ref,
                    grossRevenue = gross,
                    orderCount = mOrders.size,
                    refundedAmount = ref,
                    bucketStartMillis = mStart
                )
            )
            monthCursor.add(Calendar.MONTH, 1)
        }
        return buckets
    }

    internal fun startOfDayMillis(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long {
        return Calendar.getInstance(timeZone).apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    internal fun endOfDayMillis(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long {
        return Calendar.getInstance(timeZone).apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }
}
