package com.example.solesense.admin

import com.example.solesense.model.catalog.AuditItemSnapshot
import com.example.solesense.model.catalog.InventoryAudit
import com.example.solesense.model.catalog.InventoryLog
import com.example.solesense.model.catalog.Product
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.order.Order
import com.example.solesense.model.order.OrderItem
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.model.support.Review
import com.example.solesense.repository.AdminReportAnalyticsEngine
import com.example.solesense.repository.AdminReportBundle
import com.example.solesense.repository.DateRangeMillis
import com.example.solesense.repository.ReportTimeRange
import com.example.solesense.repository.StocktakeEntryInput
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

class AdminReportAnalyticsEngineTest {

    private val vnTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")

    private fun ts(
        year: Int,
        monthOneBased: Int,
        day: Int,
        hour: Int = 10,
        minute: Int = 0,
        second: Int = 0
    ): Timestamp {
        val cal = Calendar.getInstance(vnTimeZone).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthOneBased - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }
        return Timestamp(cal.time)
    }

    @Test
    fun zeroMockIsolation_ignoresProductSoldCount_variantSoldCount_andProductMockRatings() {
        val seededProduct = Product(
            productId = "nike_pegasus_41",
            name = "Nike Pegasus 41",
            brandId = "nike",
            categoryId = "running",
            rating = 4.9,           // Trường mẫu của DatabaseSeeder -> PHẢI BỎ QUA
            reviewCount = 480,      // Trường mẫu của DatabaseSeeder -> PHẢI BỎ QUA
            totalSoldCount = 3620,  // Trường mẫu của DatabaseSeeder -> PHẢI BỎ QUA
            totalStockQuantity = 999, // Chỉ tham chiếu, phải đọc thật từ variants.stock
            status = "ACTIVE"
        )
        val realVariant = Variant(
            variantId = "peg41_41",
            sku = "PEG41-WHT-41",
            color = "Trắng",
            size = "41",
            price = 3_200_000.0,
            stock = 10,
            soldCount = 1500,       // Trường mẫu trên Variant -> PHẢI BỎ QUA
            status = "ACTIVE"
        )

        val bundle = AdminReportBundle(
            products = listOf(seededProduct),
            variantsByProductId = mapOf(seededProduct.productId to listOf(realVariant)),
            orders = emptyList(),
            orderItemsByOrderId = emptyMap(),
            returnRequests = emptyList(),
            reviews = emptyList(),
            inventoryLogs = emptyList(),
            loadedAtMillis = ts(2026, 12, 8).toDate().time
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = bundle,
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        assertEquals(0.0, report.gmv, 0.01)
        assertEquals(0.0, report.grossCollected, 0.01)
        assertEquals(0.0, report.refundedAmount, 0.01)
        assertEquals(0.0, report.netRevenue, 0.01)
        assertTrue("Top selling must be empty when 0 real orders exist", report.topSellingProducts.isEmpty())
        assertEquals(0, report.reviewSummary.totalReviews)
        assertEquals(0.0, report.reviewSummary.averageRating, 0.01)
        // Tồn kho thật lấy từ Variant (10 đôi * 3.200.000đ = 32.000.000đ), không lấy totalStockQuantity = 999
        assertEquals(10, report.totalStockPairs)
        assertEquals(32_000_000.0, report.inventoryValuation, 0.01)
    }

    @Test
    fun gmvAndGrossCollected_distinguishUnpaidCod_unpaidQr_paidQr_andDeliveredCod() {
        val baseTime = ts(2026, 12, 8, 9, 30)
        val orders = listOf(
            // 1. COD đang giao (chưa thu tiền): tính vào GMV, CHƯA tính vào Gross Collected
            Order(
                orderId = "cod_shipping",
                paymentMethod = "COD",
                paymentStatus = "PENDING",
                orderStatus = "SHIPPING",
                totalAmount = 2_000_000.0,
                createdAt = baseTime
            ),
            // 2. COD đã giao thành công: tính vào cả GMV và Gross Collected
            Order(
                orderId = "cod_delivered",
                paymentMethod = "COD",
                paymentStatus = "SUCCESS",
                orderStatus = "DELIVERED",
                totalAmount = 2_500_000.0,
                createdAt = baseTime
            ),
            // 3. VietQR đã thanh toán và đang đóng gói: đã thu tiền thực qua ngân hàng -> tính cả GMV và Gross Collected
            Order(
                orderId = "qr_paid_packing",
                paymentMethod = "QR_CODE",
                paymentStatus = "SUCCESS",
                orderStatus = "PACKING",
                totalAmount = 3_000_000.0,
                createdAt = baseTime
            ),
            // 4. VietQR đang treo chờ quét 5 phút (chưa thu tiền): tính vào GMV, CHƯA tính vào Gross Collected
            Order(
                orderId = "qr_awaiting",
                paymentMethod = "QR_CODE",
                paymentStatus = "PENDING",
                orderStatus = "AWAITING_PAYMENT",
                totalAmount = 1_500_000.0,
                createdAt = baseTime
            ),
            // 5. VietQR hết hạn 5 phút bị hủy (chưa thu tiền): loại khỏi cả GMV và Gross Collected
            Order(
                orderId = "qr_expired_cancel",
                paymentMethod = "QR_CODE",
                paymentStatus = "FAILED",
                orderStatus = "CANCELLED",
                totalAmount = 4_000_000.0,
                createdAt = baseTime
            ),
            // 6. COD khách hủy trước khi giao (chưa thu tiền): loại khỏi cả GMV và Gross Collected
            Order(
                orderId = "cod_unpaid_cancel",
                paymentMethod = "COD",
                paymentStatus = "CANCELLED",
                orderStatus = "CANCELLED",
                totalAmount = 1_800_000.0,
                createdAt = baseTime
            )
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(orders = orders, loadedAtMillis = baseTime.toDate().time),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        // GMV = 2.0M (cod_shipping) + 2.5M (cod_delivered) + 3.0M (qr_paid_packing) + 1.5M (qr_awaiting) = 9.0M
        assertEquals(9_000_000.0, report.gmv, 0.01)
        assertEquals(4, report.validGmvOrdersCount)

        // Gross Collected = 2.5M (cod_delivered) + 3.0M (qr_paid_packing) = 5.5M
        assertEquals(5_500_000.0, report.grossCollected, 0.01)
        assertEquals(2, report.collectedOrdersCount)
        assertEquals(0.0, report.refundedAmount, 0.01)
        assertEquals(5_500_000.0, report.netRevenue, 0.01)
        assertTrue(report.grossCollected <= report.gmv)
    }

    @Test
    fun cancelledPaidQrOrder_whenRefunded_netsToZeroRevenue_withoutNegativeDoubleDeduction() {
        val tCreated = ts(2026, 12, 5, 10, 0)
        val tRefunded = ts(2026, 12, 6, 15, 0)

        val refundedCancelledQr = Order(
            orderId = "qr_cancel_refunded",
            orderCode = "SOLE88888",
            paymentMethod = "QR_CODE",
            paymentStatus = "REFUNDED",
            orderStatus = "CANCELLED",
            totalAmount = 3_200_000.0,
            refundAmount = 3_200_000.0,
            refundedAt = tRefunded,
            completedAt = tRefunded,
            createdAt = tCreated,
            updatedAt = tRefunded
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(
                orders = listOf(refundedCancelledQr),
                loadedAtMillis = tRefunded.toDate().time
            ),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        // Đã thu 3.200.000đ rồi hoàn lại 3.200.000đ -> Doanh thu thuần PHẢI BẰNG 0đ (tuyệt đối không âm -3.200.000đ!)
        assertEquals(3_200_000.0, report.grossCollected, 0.01)
        assertEquals(3_200_000.0, report.refundedAmount, 0.01)
        assertEquals(0.0, report.netRevenue, 0.01)
        assertEquals(1, report.refundedCasesCount)
        assertEquals(0.0, report.pendingRefundAmount, 0.01)
    }

    @Test
    fun cancelledPaidQrOrder_awaitingBankOrRefundSent_tracksInPendingRefunds_untilCompleted() {
        val now = ts(2026, 12, 8, 12, 0)
        val awaitingBankOrder = Order(
            orderId = "qr_awaiting_bank",
            paymentMethod = "QR_CODE",
            paymentStatus = "AWAITING_BANK_INFO",
            orderStatus = "CANCELLED",
            totalAmount = 2_100_000.0,
            refundAmount = 2_100_000.0,
            createdAt = now,
            updatedAt = now
        )
        val refundSentOrder = Order(
            orderId = "qr_refund_sent",
            paymentMethod = "QR_CODE",
            paymentStatus = "REFUND_SENT",
            orderStatus = "CANCELLED",
            totalAmount = 1_400_000.0,
            refundAmount = 1_400_000.0,
            refundSentAt = now,
            createdAt = now,
            updatedAt = now
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(
                orders = listOf(awaitingBankOrder, refundSentOrder),
                loadedAtMillis = now.toDate().time
            ),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        assertEquals(0.0, report.refundedAmount, 0.01)
        assertEquals(0, report.refundedCasesCount)
        assertEquals(3_500_000.0, report.pendingRefundAmount, 0.01)
        assertEquals(2, report.pendingRefundCasesCount)
    }

    @Test
    fun antiDoubleCountingRefund_whenBothOrderAndReturnRequestCarrySameRefundAmount() {
        val tOrder = ts(2026, 12, 1, 9, 0)
        val tDone = ts(2026, 12, 4, 16, 0)

        // Khi hoàn tất trả hàng, OrderRepository ghi cùng số tiền refundAmount lên CẢ Order lẫn ReturnRequest
        val returnedOrder = Order(
            orderId = "ord_ret_full",
            paymentMethod = "COD",
            paymentStatus = "REFUNDED",
            orderStatus = "RETURNED",
            returnStatus = "COMPLETED",
            activeReturnId = "ret_full_1",
            totalAmount = 2_500_000.0,
            refundAmount = 2_500_000.0,
            refundedAt = tDone,
            completedAt = tDone,
            createdAt = tOrder,
            updatedAt = tDone
        )
        val completedReturnReq = ReturnRequest(
            returnId = "ret_full_1",
            orderId = "ord_ret_full",
            type = "RETURN",
            isFullOrderReturn = true,
            status = "COMPLETED",
            qcOutcome = "PASSED_RESTOCK",
            refundAmount = 2_500_000.0,
            completedAt = tDone,
            createdAt = tOrder,
            updatedAt = tDone
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(
                orders = listOf(returnedOrder),
                returnRequests = listOf(completedReturnReq),
                loadedAtMillis = tDone.toDate().time
            ),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        // Chỉ được tính 2.500.000đ ĐÚNG 1 LẦN (không được cộng đúp thành 5.000.000đ!)
        assertEquals(2_500_000.0, report.grossCollected, 0.01)
        assertEquals(2_500_000.0, report.refundedAmount, 0.01)
        assertEquals(1, report.refundedCasesCount)
        assertEquals(0.0, report.netRevenue, 0.01)
    }

    @Test
    fun partialBundleReturn_retainsUnreturnedRevenue_andKeepsUnreturnedProductInTopSelling() {
        val tOrder = ts(2026, 12, 2, 10, 0)
        val tRefund = ts(2026, 12, 5, 11, 0)

        // Đơn gộp: Nike (2.000.000đ) + Adidas (1.000.000đ) - Voucher (300.000đ) + Ship (30.000đ) = 2.730.000đ
        // Khách chỉ trả đôi Adidas (hoàn prorated 900.000đ), giữ lại đôi Nike (doanh thu SP giữ lại 1.800.000đ + 30.000đ ship = 1.830.000đ)
        val nikeProd = Product(productId = "p_nike", name = "Nike Pegasus 41", brandId = "nike", totalStockQuantity = 12)
        val adidasProd = Product(productId = "p_adidas", name = "Adidas Ultraboost 5", brandId = "adidas", totalStockQuantity = 8)

        val nikeItem = OrderItem(
            itemId = "item_nike",
            productId = "p_nike",
            variantId = "v_nike_42",
            productName = "Nike Pegasus 41",
            unitPrice = 2_000_000.0,
            quantity = 1,
            subtotal = 2_000_000.0
        )
        val adidasItem = OrderItem(
            itemId = "item_adidas",
            productId = "p_adidas",
            variantId = "v_adidas_41",
            productName = "Adidas Ultraboost 5",
            unitPrice = 1_000_000.0,
            quantity = 1,
            subtotal = 1_000_000.0
        )

        // Lưu ý thực tế trong OrderRepository: khi hoàn tiền xong đơn trả 1 phần, Order vẫn mang orderStatus = "RETURNED" & paymentStatus = "REFUNDED"
        val bundleOrder = Order(
            orderId = "ord_bundle_1",
            orderCode = "SOLE12345",
            subtotal = 3_000_000.0,
            shippingFee = 30_000.0,
            voucherId = "v_300k",
            discount = 300_000.0,
            totalAmount = 2_730_000.0,
            paymentMethod = "QR_CODE",
            paymentStatus = "REFUNDED",
            orderStatus = "RETURNED",
            returnStatus = "COMPLETED",
            activeReturnId = "ret_partial_adidas",
            refundAmount = 900_000.0,
            refundedAt = tRefund,
            completedAt = tRefund,
            createdAt = tOrder,
            updatedAt = tRefund
        )

        val partialReturn = ReturnRequest(
            returnId = "ret_partial_adidas",
            orderId = "ord_bundle_1",
            orderItemId = "item_adidas",
            productId = "p_adidas",
            currentVariantId = "v_adidas_41",
            itemQuantity = 1,
            type = "RETURN",
            isFullOrderReturn = false,
            returnedItemIds = listOf("item_adidas"),
            qcOutcome = "PASSED_RESTOCK",
            refundAmount = 900_000.0,
            status = "COMPLETED",
            completedAt = tRefund,
            createdAt = tOrder,
            updatedAt = tRefund
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(
                products = listOf(nikeProd, adidasProd),
                orders = listOf(bundleOrder),
                orderItemsByOrderId = mapOf("ord_bundle_1" to listOf(nikeItem, adidasItem)),
                returnRequests = listOf(partialReturn),
                loadedAtMillis = tRefund.toDate().time
            ),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        assertEquals(2_730_000.0, report.grossCollected, 0.01)
        assertEquals(900_000.0, report.refundedAmount, 0.01)
        assertEquals(1_830_000.0, report.netRevenue, 0.01)

        // Top sản phẩm bán chạy thật PHẢI giữ lại Nike (1 đôi, 1.800.000đ) và loại bỏ Adidas đã trả!
        assertEquals(1, report.topSellingProducts.size)
        val top = report.topSellingProducts.first()
        assertEquals("p_nike", top.productId)
        assertEquals(1, top.soldPairs)
        assertEquals(1_800_000.0, top.revenue, 0.01)
        assertEquals(100.0, top.revenueSharePercent, 0.01)
    }

    @Test
    fun partialSameVariantQuantityReturn_deductsOnlyReturnedPairsFromMultiPairOrderItem() {
        val now = ts(2026, 12, 7)
        val prod = Product(productId = "p_af1", name = "Nike Air Force 1", brandId = "nike")
        val item3Pairs = OrderItem(
            itemId = "item_af1_3x",
            productId = "p_af1",
            variantId = "v_af1_40",
            productName = "Nike Air Force 1",
            unitPrice = 3_000_000.0,
            quantity = 3,
            subtotal = 9_000_000.0
        )
        val order = Order(
            orderId = "ord_3pairs",
            subtotal = 9_000_000.0,
            totalAmount = 9_000_000.0,
            paymentStatus = "REFUNDED",
            orderStatus = "RETURNED",
            refundAmount = 3_000_000.0,
            refundedAt = now,
            createdAt = now,
            updatedAt = now
        )
        val return1Pair = ReturnRequest(
            returnId = "ret_1_of_3",
            orderId = "ord_3pairs",
            orderItemId = "item_af1_3x",
            productId = "p_af1",
            currentVariantId = "v_af1_40",
            itemQuantity = 1,
            type = "RETURN",
            isFullOrderReturn = false,
            returnedItemIds = emptyList(), // Dữ liệu trả lẻ 1/3 số lượng của cùng 1 dòng item
            refundAmount = 3_000_000.0,
            status = "COMPLETED",
            completedAt = now,
            createdAt = now,
            updatedAt = now
        )

        val top = AdminReportAnalyticsEngine.computeRealTopSellingProducts(
            orders = listOf(order),
            orderItemsByOrderId = mapOf("ord_3pairs" to listOf(item3Pairs)),
            returnRequests = listOf(return1Pair),
            products = listOf(prod)
        )

        assertEquals(1, top.size)
        assertEquals(2, top.first().soldPairs)
        assertEquals(6_000_000.0, top.first().revenue, 0.01)
    }

    @Test
    fun staleOrderRefundAmount_afterRejectedOrInspectionFailedReturn_isIgnored() {
        val now = ts(2026, 12, 6)
        // Khi khách tạo yêu cầu trả hàng, OrderRepository ghi sẵn refundAmount = 2.500.000đ lên Order.
        // Nếu sau đó yêu cầu bị REJECTED hoặc INSPECTION_FAILED, Order quay về DELIVERED nhưng refundAmount cũ vẫn còn trên document!
        val orderAfterRejectedReturn = Order(
            orderId = "ord_rej",
            paymentMethod = "COD",
            paymentStatus = "SUCCESS",
            orderStatus = "DELIVERED",
            returnStatus = "REJECTED",
            activeReturnId = "ret_rej",
            totalAmount = 2_500_000.0,
            refundAmount = 2_500_000.0, // Stale field!
            createdAt = now,
            updatedAt = now
        )
        val rejectedReq = ReturnRequest(
            returnId = "ret_rej",
            orderId = "ord_rej",
            type = "RETURN",
            status = "REJECTED",
            refundAmount = 2_500_000.0,
            createdAt = now,
            updatedAt = now
        )

        val orderAfterQcFail = Order(
            orderId = "ord_qcfail",
            paymentMethod = "QR_CODE",
            paymentStatus = "SUCCESS",
            orderStatus = "DELIVERED",
            returnStatus = "INSPECTION_FAILED",
            activeReturnId = "ret_qcfail",
            totalAmount = 3_100_000.0,
            refundAmount = 3_100_000.0, // Stale field!
            createdAt = now,
            updatedAt = now
        )
        val qcFailReq = ReturnRequest(
            returnId = "ret_qcfail",
            orderId = "ord_qcfail",
            type = "RETURN",
            status = "INSPECTION_FAILED",
            qcOutcome = "FAILED",
            refundAmount = 3_100_000.0,
            createdAt = now,
            updatedAt = now
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(
                orders = listOf(orderAfterRejectedReturn, orderAfterQcFail),
                returnRequests = listOf(rejectedReq, qcFailReq),
                loadedAtMillis = now.toDate().time
            ),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        assertEquals(5_600_000.0, report.grossCollected, 0.01)
        assertEquals(0.0, report.refundedAmount, 0.01)
        assertEquals(0.0, report.pendingRefundAmount, 0.01)
        assertEquals(5_600_000.0, report.netRevenue, 0.01)
    }

    @Test
    fun realReviewsAggregation_countsOnlyApproved_ignoresHiddenAndRejected_andComputesDistribution() {
        val now = ts(2026, 12, 8)
        val reviews = listOf(
            Review(reviewId = "r1", rating = 5, status = "APPROVED", createdAt = now),
            Review(reviewId = "r2", rating = 5, status = "APPROVED", createdAt = now),
            Review(reviewId = "r3", rating = 4, status = "APPROVED", createdAt = now),
            Review(reviewId = "r4", rating = 2, status = "APPROVED", createdAt = now),
            Review(reviewId = "r5", rating = 1, status = "APPROVED", createdAt = now),
            Review(reviewId = "r6", rating = 1, status = "HIDDEN", createdAt = now),
            Review(reviewId = "r7", rating = 5, status = "REJECTED", createdAt = now)
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(reviews = reviews, loadedAtMillis = now.toDate().time),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        val rev = report.reviewSummary
        assertEquals(5, rev.totalReviews)
        // (5 + 5 + 4 + 2 + 1) / 5 = 17 / 5 = 3.4
        assertEquals(3.4, rev.averageRating, 0.01)
        assertEquals(2, rev.negativeReviewCount)
        assertEquals(2, rev.hiddenOrRejectedCount)
        assertEquals(2, rev.ratingCounts[5])
        assertEquals(1, rev.ratingCounts[4])
        assertEquals(0, rev.ratingCounts[3])
        assertEquals(1, rev.ratingCounts[2])
        assertEquals(1, rev.ratingCounts[1])
    }

    @Test
    fun inventoryValuation_distinguishesTotalPhysicalStock_andSellableNonDisabledStock() {
        val activeProd = Product(productId = "p_active", name = "Active Shoe", status = "ACTIVE")
        val disabledProd = Product(productId = "p_disabled", name = "Disabled Shoe", status = "DISABLED")

        val variantsByProduct = mapOf(
            "p_active" to listOf(
                Variant(variantId = "v_ok", stock = 15, price = 2_000_000.0, status = "ACTIVE"),          // 30M sellable
                Variant(variantId = "v_normal", stock = 4, price = 2_000_000.0, status = "ACTIVE"),       // 8M sellable, > 3 nên không cảnh báo
                Variant(variantId = "v_low", stock = 3, price = 2_000_000.0, status = "ACTIVE"),          // 6M sellable, low stock (<= 3)
                Variant(variantId = "v_zero", stock = 0, price = 2_000_000.0, status = "OUT_OF_STOCK"),   // 0M, out of stock
                Variant(variantId = "v_dis", stock = 5, price = 2_000_000.0, status = "DISABLED")         // 10M physical only
            ),
            "p_disabled" to listOf(
                Variant(variantId = "v_parent_dis", stock = 3, price = 1_000_000.0, status = "ACTIVE")    // 3M physical only
            )
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(
                products = listOf(activeProd, disabledProd),
                variantsByProductId = variantsByProduct
            ),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        assertEquals(30, report.totalStockPairs)
        assertEquals(6, report.totalVariantsCount)
        assertEquals(57_000_000.0, report.inventoryValuation, 0.01)
        assertEquals(44_000_000.0, report.sellableInventoryValuation, 0.01)
        assertEquals(1, report.lowStockVariantsCount)
        assertEquals(1, report.outOfStockVariantsCount)
    }

    @Test
    fun paymentAndOrderStatusBreakdowns_classifyCodVsVietQr_andAllFourOrderBuckets() {
        val now = ts(2026, 12, 8)
        val orders = listOf(
            Order(orderId = "o1", paymentMethod = "COD", paymentStatus = "SUCCESS", orderStatus = "COMPLETED", totalAmount = 2_000_000.0, createdAt = now),
            Order(orderId = "o2", paymentMethod = "QR_CODE", paymentStatus = "SUCCESS", orderStatus = "DELIVERED", totalAmount = 6_000_000.0, createdAt = now),
            Order(orderId = "o3", paymentMethod = "COD", paymentStatus = "PENDING", orderStatus = "PACKING", totalAmount = 1_500_000.0, createdAt = now),
            Order(orderId = "o4", paymentMethod = "COD", paymentStatus = "CANCELLED", orderStatus = "CANCELLED", totalAmount = 1_000_000.0, createdAt = now),
            Order(orderId = "o5", paymentMethod = "QR_CODE", paymentStatus = "SUCCESS", orderStatus = "EXCHANGE_SHIPPING", totalAmount = 2_000_000.0, createdAt = now)
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(orders = orders, loadedAtMillis = now.toDate().time),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        // Payment breakdown (collected orders: o1 COD 2M; o2 QR 6M + o5 QR 2M = 8M)
        assertEquals(1, report.paymentBreakdown.codOrders)
        assertEquals(2_000_000.0, report.paymentBreakdown.codRevenue, 0.01)
        assertEquals(2, report.paymentBreakdown.qrOrders)
        assertEquals(8_000_000.0, report.paymentBreakdown.qrRevenue, 0.01)
        assertEquals(20.0, report.paymentBreakdown.codRevenuePercent, 0.01)
        assertEquals(80.0, report.paymentBreakdown.qrRevenuePercent, 0.01)

        // Order status breakdown across all 5 orders in period
        assertEquals(2, report.orderStatusBreakdown.completedCount)
        assertEquals(1, report.orderStatusBreakdown.processingCount)
        assertEquals(1, report.orderStatusBreakdown.cancelledCount)
        assertEquals(1, report.orderStatusBreakdown.returnExchangeCount)
        assertEquals(5, report.orderStatusBreakdown.totalOrders)
    }

    @Test
    fun voucherAndDefectiveReconciliation_excludesUnpaidCancelledVouchers_andCountsPassedDefectivePairs() {
        val now = ts(2026, 12, 8)
        val orders = listOf(
            Order(orderId = "valid_v", voucherId = "V100", discount = 150_000.0, totalAmount = 1_850_000.0, orderStatus = "CONFIRMED", paymentStatus = "SUCCESS", createdAt = now),
            Order(orderId = "cancelled_v", voucherId = "V200", discount = 300_000.0, totalAmount = 2_700_000.0, orderStatus = "CANCELLED", paymentStatus = "CANCELLED", createdAt = now)
        )
        val returns = listOf(
            ReturnRequest(
                returnId = "ret_def",
                orderId = "valid_v",
                productId = "p1",
                currentVariantId = "v1",
                itemQuantity = 2,
                type = "RETURN",
                qcOutcome = "PASSED_DEFECTIVE",
                status = "READY_FOR_REFUND",
                inspectedAt = now,
                createdAt = now,
                updatedAt = now
            )
        )

        val report = AdminReportAnalyticsEngine.computeBusinessReport(
            bundle = AdminReportBundle(orders = orders, returnRequests = returns, loadedAtMillis = now.toDate().time),
            rangeMillis = DateRangeMillis(null, null),
            timeZone = vnTimeZone
        )

        assertEquals(150_000.0, report.voucherDiscountTotal, 0.01)
        assertEquals(1, report.voucherOrderCount)
        assertEquals(1, report.returnRequestsCount)
        assertEquals(0, report.exchangeRequestsCount)
        assertEquals(2, report.defectiveIsolatedPairs)
    }

    @Test
    fun stockMovementSummary_mapsAllTenRealInventoryLogTypes_withoutDoubleCountingReservedExchanges() {
        val now = ts(2026, 12, 8)
        val product = Product(productId = "p_samba", name = "Adidas Samba OG", brandId = "adidas", categoryId = "lifestyle")
        val variant = Variant(variantId = "v_samba_42", sku = "SAMBA-WHT-42", color = "Trắng", size = "42", price = 2_800_000.0, stock = 22)

        val logs = listOf(
            InventoryLog(logId = "1", productId = "p_samba", variantId = "v_samba_42", type = "STOCK_IN", quantity = 20, createdAt = now),
            InventoryLog(logId = "2", productId = "p_samba", variantId = "v_samba_42", type = "IMPORT", quantity = 5, createdAt = now),
            InventoryLog(logId = "3", productId = "p_samba", variantId = "v_samba_42", type = "SALE", quantity = -6, createdAt = now),
            InventoryLog(logId = "4", productId = "p_samba", variantId = "v_samba_42", type = "EXCHANGE_RESERVE", quantity = -2, createdAt = now),
            // EXCHANGE_OUT khi đã giữ chỗ có quantity = 0 -> KHÔNG được trừ đúp lần 2!
            InventoryLog(logId = "5", productId = "p_samba", variantId = "v_samba_42", type = "EXCHANGE_OUT", quantity = 0, createdAt = now),
            // EXCHANGE_OUT dữ liệu legacy chưa giữ chỗ có quantity = -1
            InventoryLog(logId = "6", productId = "p_samba", variantId = "v_samba_42", type = "EXCHANGE_OUT", quantity = -1, createdAt = now),
            // Hủy đơn & Hết hạn giữ chỗ VietQR 5 phút ("RETURN" tại OrderRepository:1182)
            InventoryLog(logId = "7", productId = "p_samba", variantId = "v_samba_42", type = "ORDER_CANCEL_RETURN", quantity = 2, createdAt = now),
            InventoryLog(logId = "8", productId = "p_samba", variantId = "v_samba_42", type = "RETURN", quantity = 1, createdAt = now),
            // Hoàn kho sau kiểm định đạt & Giải phóng giữ chỗ đổi hàng
            InventoryLog(logId = "9", productId = "p_samba", variantId = "v_samba_42", type = "RETURN_RESTOCK", quantity = 1, createdAt = now),
            InventoryLog(logId = "10", productId = "p_samba", variantId = "v_samba_42", type = "EXCHANGE_RESERVE_RELEASE", quantity = 1, createdAt = now),
            // Điều chỉnh thủ công & Kiểm kê kho
            InventoryLog(logId = "11", productId = "p_samba", variantId = "v_samba_42", type = "MANUAL_ADJUSTMENT", quantity = -2, createdAt = now),
            InventoryLog(logId = "12", productId = "p_samba", variantId = "v_samba_42", type = "AUDIT_ADJUSTMENT", quantity = 3, createdAt = now)
        )

        val rows = AdminReportAnalyticsEngine.computeStockMovementSummary(
            bundle = AdminReportBundle(
                products = listOf(product),
                variantsByProductId = mapOf("p_samba" to listOf(variant)),
                inventoryLogs = logs
            ),
            rangeMillis = DateRangeMillis(null, null)
        )

        assertEquals(1, rows.size)
        val row = rows.first()
        assertEquals(25, row.importedQty)       // 20 + 5
        assertEquals(9, row.soldQty)            // 6 + 2 + 0 + 1
        assertEquals(3, row.cancelRestockQty)   // 2 + 1
        assertEquals(2, row.returnRestockQty)   // 1 + 1
        assertEquals(1, row.adjustmentQty)      // -2 + 3
        assertEquals(0, row.defectiveQty)

        // Phương trình cân đối tồn kho khả dụng: netMovementQty == tổng đại số log.quantity
        assertEquals(logs.sumOf { it.quantity }, row.netMovementQty)
        assertTrue(row.hasMovement)
    }

    @Test
    fun stockMovementSummary_resolvesReturnDefectiveZeroQuantityLogTrap_viaReturnRequestsAndFallback() {
        val now = ts(2026, 12, 8)
        val product = Product(productId = "p_asics", name = "ASICS Gel-Nimbus 26", brandId = "asics", categoryId = "running")
        val v1 = Variant(variantId = "v_41", sku = "NIM26-41", color = "Xanh", size = "41", price = 4_200_000.0, stock = 5)
        val v2 = Variant(variantId = "v_42", sku = "NIM26-42", color = "Xanh", size = "42", price = 4_200_000.0, stock = 4)

        // OrderRepository ghi RETURN_DEFECTIVE với quantity = 0 để không cộng kho bán lại!
        val logs = listOf(
            InventoryLog(logId = "def_1", productId = "p_asics", variantId = "v_41", type = "RETURN_DEFECTIVE", quantity = 0, createdAt = now),
            InventoryLog(logId = "def_2", productId = "p_asics", variantId = "v_42", type = "RETURN_DEFECTIVE", quantity = 0, createdAt = now)
        )
        // v_41 có chứng từ ReturnRequest trả 2 đôi lỗi kỹ thuật; v_42 kiểm tra nhánh fallback từ log đơn lẻ (= 1 đôi)
        val defectiveReturn = ReturnRequest(
            returnId = "ret_def_2pairs",
            orderId = "ord_99",
            productId = "p_asics",
            currentVariantId = "v_41",
            itemQuantity = 2,
            type = "RETURN",
            qcOutcome = "PASSED_DEFECTIVE",
            status = "COMPLETED",
            inspectedAt = now,
            createdAt = now,
            updatedAt = now
        )

        val rows = AdminReportAnalyticsEngine.computeStockMovementSummary(
            bundle = AdminReportBundle(
                products = listOf(product),
                variantsByProductId = mapOf("p_asics" to listOf(v1, v2)),
                inventoryLogs = logs,
                returnRequests = listOf(defectiveReturn)
            ),
            rangeMillis = DateRangeMillis(null, null)
        )

        val row41 = rows.first { it.variantId == "v_41" }
        val row42 = rows.first { it.variantId == "v_42" }
        assertEquals(2, row41.defectiveQty)
        assertEquals(0, row41.netMovementQty) // Không làm sai lệch tồn kho khả dụng
        assertEquals(1, row42.defectiveQty)
        assertEquals(0, row42.netMovementQty)
    }

    @Test
    fun calculateAuditSummary_computesMatchedShortageSurplus_andSignedNetValuation() {
        val entries = listOf(
            // 1. Khớp (10 == 10)
            StocktakeEntryInput(
                productId = "p1", productName = "Shoe 1", brandId = "nike", categoryId = "running",
                variantId = "v1", sku = "SKU-1", color = "Trắng", size = "40",
                unitPrice = 2_500_000.0, systemStock = 10, actualStock = 10, reason = "   "
            ),
            // 2. Thiếu 3 đôi (10 -> 7 => -3 * 3.000.000 = -9.000.000đ)
            StocktakeEntryInput(
                productId = "p1", productName = "Shoe 1", brandId = "nike", categoryId = "running",
                variantId = "v2", sku = "SKU-2", color = "Đen", size = "41",
                unitPrice = 3_000_000.0, systemStock = 10, actualStock = 7, reason = "Thất thoát kệ B2"
            ),
            // 3. Thừa 2 đôi (5 -> 7 => +2 * 2.000.000 = +4.000.000đ)
            StocktakeEntryInput(
                productId = "p2", productName = "Shoe 2", brandId = "adidas", categoryId = "lifestyle",
                variantId = "v3", sku = "SKU-3", color = "Xám", size = "42",
                unitPrice = 2_000_000.0, systemStock = 5, actualStock = 7, reason = "Chưa nhập phiếu kho phụ"
            ),
            // 4. Đầu vào âm bất thường (-4) phải tự chặn về 0 (system = 2 -> actual = 0 => -2 * 1.000.000 = -2.000.000đ)
            StocktakeEntryInput(
                productId = "p2", productName = "Shoe 2", brandId = "adidas", categoryId = "lifestyle",
                variantId = "v4", sku = "SKU-4", color = "Xanh", size = "39",
                unitPrice = 1_000_000.0, systemStock = 2, actualStock = -4, reason = "Hỏng nặng"
            )
        )

        val preview = AdminReportAnalyticsEngine.calculateAuditSummary(entries)

        assertEquals(4, preview.totalChecked)
        assertEquals(1, preview.matchedCount)
        assertEquals(3, preview.discrepancyCount)
        assertEquals(2, preview.shortageCount)
        assertEquals(1, preview.surplusCount)
        assertEquals(5, preview.shortagePairs) // 3 + 2
        assertEquals(2, preview.surplusPairs)
        assertEquals(-3, preview.totalVarianceQty) // -3 + 2 - 2
        assertEquals(-7_000_000.0, preview.totalVarianceValue, 0.01) // -9M + 4M - 2M
        assertNull(preview.allItems.first().reason) // Chuỗi trắng được chuẩn hóa thành null
        assertEquals(0, preview.allItems.last().actualStock)
    }

    @Test
    fun planAuditTransactionChunks_keepsSingleChunkUnder400Writes_andSplits270DiscrepantVariantsByWholeProducts() {
        // Kịch bản A: 40 SKU lệch trên 10 sản phẩm -> 40*2 + 10 + 1 = 91 writes -> Gói gọn trong 1 Transaction nguyên tử duy nhất
        val moderateEntries = (1..10).flatMap { pIdx ->
            (1..4).map { vIdx ->
                StocktakeEntryInput(
                    productId = "prod_$pIdx",
                    productName = "Product $pIdx",
                    brandId = "nike",
                    categoryId = "running",
                    variantId = "var_${pIdx}_$vIdx",
                    sku = "SKU-$pIdx-$vIdx",
                    color = "Trắng",
                    size = "${39 + vIdx}",
                    unitPrice = 2_000_000.0,
                    systemStock = 5,
                    actualStock = 4
                )
            }
        }
        val singleChunkPlan = AdminReportAnalyticsEngine.planAuditTransactionChunks(moderateEntries)
        assertEquals(1, singleChunkPlan.size)
        assertEquals(91, singleChunkPlan.first().estimatedWrites)
        assertTrue(singleChunkPlan.first().includesAuditDocWrite)

        // Kịch bản B: Cực hạn toàn bộ 48 sản phẩm x 6 biến thể = 288 SKU cùng bị lệch (288*2 + 48 + 1 = 625 writes > 500!)
        // Phải tự chia thành 2 lô <= 400 writes, KHÔNG xé lẻ bất kỳ productId nào sang 2 lô, và chỉ ghi auditDoc ở lô cuối!
        val fullCatalogDiscrepant = (1..48).flatMap { pIdx ->
            (1..6).map { vIdx ->
                StocktakeEntryInput(
                    productId = "catalog_prod_$pIdx",
                    productName = "Catalog Shoe $pIdx",
                    brandId = "nike",
                    categoryId = "running",
                    variantId = "v_${pIdx}_$vIdx",
                    sku = "CAT-$pIdx-$vIdx",
                    color = "Đen",
                    size = "${38 + vIdx}",
                    unitPrice = 3_000_000.0,
                    systemStock = 10,
                    actualStock = 9
                )
            }
        }

        val multiChunks = AdminReportAnalyticsEngine.planAuditTransactionChunks(
            entries = fullCatalogDiscrepant,
            autoBalanceStock = true,
            maxWritesPerTransaction = 400
        )

        assertEquals(2, multiChunks.size)
        multiChunks.forEach { chunk ->
            assertTrue("Each chunk must stay <= 400 writes, was ${chunk.estimatedWrites}", chunk.estimatedWrites <= 400)
        }
        assertFalse(multiChunks[0].includesAuditDocWrite)
        assertTrue(multiChunks[1].includesAuditDocWrite)

        // Tập hợp productIds giữa các lô phải rời nhau hoàn toàn và phủ đủ 48 sản phẩm
        val chunk0Set = multiChunks[0].productIds.toSet()
        val chunk1Set = multiChunks[1].productIds.toSet()
        assertTrue("No parent product may ever be split across chunks", chunk0Set.intersect(chunk1Set).isEmpty())
        assertEquals(48, (chunk0Set + chunk1Set).size)

        // Kịch bản C: Chế độ chỉ lập biên bản đối chiếu (autoBalanceStock = false) -> đúng 1 write
        val recordOnlyPlan = AdminReportAnalyticsEngine.planAuditTransactionChunks(
            entries = fullCatalogDiscrepant,
            autoBalanceStock = false
        )
        assertEquals(1, recordOnlyPlan.size)
        assertTrue(recordOnlyPlan.first().productIds.isEmpty())
        assertEquals(1, recordOnlyPlan.first().estimatedWrites)
    }

    @Test
    fun resolveDateRange_handlesToday_7Days_30Days_thisMonth_customReversed_andAll() {
        val now = ts(2026, 12, 8, 14, 25).toDate().time
        val dayMs = 24L * 3600_000L

        val allRange = AdminReportAnalyticsEngine.resolveDateRange(ReportTimeRange.ALL, now, timeZone = vnTimeZone)
        assertNull(allRange.startMillis)
        assertNull(allRange.endMillis)
        assertTrue(allRange.contains(0L))

        val today = AdminReportAnalyticsEngine.resolveDateRange(ReportTimeRange.TODAY, now, timeZone = vnTimeZone)
        assertEquals(ts(2026, 12, 8, 0, 0, 0).toDate().time, today.startMillis)
        assertTrue(today.contains(now))
        assertFalse(today.contains(now - dayMs))

        val last7 = AdminReportAnalyticsEngine.resolveDateRange(ReportTimeRange.LAST_7_DAYS, now, timeZone = vnTimeZone)
        assertEquals(ts(2026, 12, 2, 0, 0, 0).toDate().time, last7.startMillis)

        val thisMonth = AdminReportAnalyticsEngine.resolveDateRange(ReportTimeRange.THIS_MONTH, now, timeZone = vnTimeZone)
        assertEquals(ts(2026, 12, 1, 0, 0, 0).toDate().time, thisMonth.startMillis)

        // Custom bị chọn ngược ngày (end < start) phải tự động hoán vị an toàn
        val d10 = ts(2026, 12, 10, 12, 0).toDate().time
        val d03 = ts(2026, 12, 3, 12, 0).toDate().time
        val custom = AdminReportAnalyticsEngine.resolveDateRange(
            range = ReportTimeRange.CUSTOM,
            nowMillis = now,
            customStartMillis = d10,
            customEndMillis = d03,
            timeZone = vnTimeZone
        )
        assertEquals(ts(2026, 12, 3, 0, 0, 0).toDate().time, custom.startMillis)
        assertTrue(custom.contains(d10))
    }

    @Test
    fun revenueBuckets_reconcileSumOfNetAndGrossRevenueWithReportTotals_acrossDayWeekAndMonthSpans() {
        val now = ts(2026, 12, 8, 18, 0).toDate().time
        val oToday = Order(orderId = "o_t1", paymentStatus = "SUCCESS", orderStatus = "CONFIRMED", totalAmount = 3_000_000.0, createdAt = ts(2026, 12, 8, 9, 15))
        val oEarlier = Order(orderId = "o_t2", paymentStatus = "REFUNDED", orderStatus = "CANCELLED", totalAmount = 2_000_000.0, refundAmount = 2_000_000.0, refundedAt = ts(2026, 12, 8, 15, 0), createdAt = ts(2026, 7, 15, 11, 0))

        val bundle = AdminReportBundle(orders = listOf(oToday, oEarlier), loadedAtMillis = now)

        // 1. TODAY (6 khung giờ x 4 tiếng): thu 3M lúc 09:15, hoàn 2M lúc 15:00 -> Net trong ngày = 1M
        val todayRange = AdminReportAnalyticsEngine.resolveDateRange(ReportTimeRange.TODAY, now, timeZone = vnTimeZone)
        val todayReport = AdminReportAnalyticsEngine.computeBusinessReport(bundle, todayRange, vnTimeZone)
        assertEquals(6, todayReport.revenueBuckets.size)
        assertEquals(todayReport.grossCollected, todayReport.revenueBuckets.sumOf { it.grossRevenue }, 0.01)
        assertEquals(todayReport.netRevenue, todayReport.revenueBuckets.sumOf { it.netRevenue }, 0.01)
        assertEquals(1_000_000.0, todayReport.netRevenue, 0.01)

        // 2. LAST_7_DAYS (7 cột theo ngày)
        val weekRange = AdminReportAnalyticsEngine.resolveDateRange(ReportTimeRange.LAST_7_DAYS, now, timeZone = vnTimeZone)
        val weekReport = AdminReportAnalyticsEngine.computeBusinessReport(bundle, weekRange, vnTimeZone)
        assertEquals(7, weekReport.revenueBuckets.size)
        assertEquals(weekReport.grossCollected, weekReport.revenueBuckets.sumOf { it.grossRevenue }, 0.01)
        assertEquals(weekReport.netRevenue, weekReport.revenueBuckets.sumOf { it.netRevenue }, 0.01)

        // 3. ALL (> 92 ngày từ tháng 7 đến tháng 12 -> nhóm theo Tháng): tổng Gross = 5M, Hoàn = 2M, Net = 3M
        val allReport = AdminReportAnalyticsEngine.computeBusinessReport(bundle, DateRangeMillis(null, null), vnTimeZone)
        assertTrue(allReport.revenueBuckets.size >= 6)
        assertEquals(5_000_000.0, allReport.revenueBuckets.sumOf { it.grossRevenue }, 0.01)
        assertEquals(3_000_000.0, allReport.revenueBuckets.sumOf { it.netRevenue }, 0.01)
    }

    @Test
    fun escapeCsvCell_implementsRfc4180Quoting_andExcelFormulaInjectionGuard_whilePreservingSignedNumbers() {
        // Số âm và số dương thuần túy PHẢI giữ nguyên để Excel cộng tổng SUM() được
        assertEquals("-5", AdminReportAnalyticsEngine.escapeCsvCell("-5"))
        assertEquals("-3200000", AdminReportAnalyticsEngine.escapeCsvCell("-3200000"))
        assertEquals("12.5%", AdminReportAnalyticsEngine.escapeCsvCell("12.5%"))

        // Ghi chú bắt đầu bằng -, +, =, @ phi số học phải được bảo vệ bằng dấu nháy đơn ' (chống #NAME? và CSV Injection)
        assertEquals("'- Rách hộp góc trái", AdminReportAnalyticsEngine.escapeCsvCell("- Rách hộp góc trái"))
        assertEquals("'+84901234567", AdminReportAnalyticsEngine.escapeCsvCell("+84901234567"))
        assertEquals("'=CMD|' /C calc'!A0", AdminReportAnalyticsEngine.escapeCsvCell("=CMD|' /C calc'!A0"))
        assertEquals("'@admin_note", AdminReportAnalyticsEngine.escapeCsvCell("@admin_note"))

        // Chuẩn RFC-4180: bọc ngoặc kép và nhân đôi "" khi có dấu phẩy, ngoặc kép hoặc xuống dòng
        val complex = "Giày Nike \"Air Zoom\", Size 42\nKiểm kho đợt 1"
        assertEquals("\"Giày Nike \"\"Air Zoom\"\", Size 42\nKiểm kho đợt 1\"", AdminReportAnalyticsEngine.escapeCsvCell(complex))
    }

    @Test
    fun csvGenerators_prependUtf8Bom_preserveVietnameseDiacritics_andUseCrlfAcrossAllThreeSheets() {
        val nowTs = ts(2026, 12, 8, 16, 30)
        val prod = Product(productId = "p1", name = "Giày Chạy Bộ Nike Pegasus 41", brandId = "nike", categoryId = "running")
        val variant = Variant(variantId = "v1", sku = "PEG41-42", color = "Trắng Bạc", size = "42", price = 3_200_000.0, stock = 8)
        val order = Order(
            orderId = "o1",
            orderCode = "SOLE99999",
            receiverName = "Nguyễn Văn Ánh",
            paymentMethod = "QR_CODE",
            paymentStatus = "SUCCESS",
            orderStatus = "COMPLETED",
            subtotal = 3_200_000.0,
            totalAmount = 3_200_000.0,
            createdAt = nowTs
        )
        val item = OrderItem(itemId = "i1", productId = "p1", variantId = "v1", productName = prod.name, unitPrice = 3_200_000.0, quantity = 1, subtotal = 3_200_000.0)

        val bundle = AdminReportBundle(
            products = listOf(prod),
            variantsByProductId = mapOf("p1" to listOf(variant)),
            orders = listOf(order),
            orderItemsByOrderId = mapOf("o1" to listOf(item)),
            loadedAtMillis = nowTs.toDate().time
        )
        val range = DateRangeMillis(null, null)
        val bizReport = AdminReportAnalyticsEngine.computeBusinessReport(bundle, range, vnTimeZone)
        val stockRows = AdminReportAnalyticsEngine.computeStockMovementSummary(bundle, range)
        val auditDoc = InventoryAudit(
            auditId = "aud_1",
            auditCode = "KK-20261208-01",
            scopeType = "ALL",
            scopeLabel = "Toàn kho",
            autoBalanced = true,
            createdBy = "uid_admin",
            createdByName = "Trần Quản Trị",
            totalCheckedVariants = 1,
            matchedCount = 0,
            discrepancyCount = 1,
            totalVarianceQty = -2,
            totalVarianceValue = -6_400_000.0,
            note = "- Kiểm kê định kỳ cuối năm, kho chính",
            items = listOf(
                AuditItemSnapshot(
                    productId = "p1",
                    productName = prod.name,
                    variantId = "v1",
                    sku = "PEG41-42",
                    color = "Trắng Bạc",
                    size = "42",
                    unitPrice = 3_200_000.0,
                    systemStock = 10,
                    actualStock = 8,
                    variance = -2,
                    varianceValue = -6_400_000.0,
                    reason = "Hộp móp, chuyển khu cách ly"
                )
            ),
            createdAt = nowTs
        )

        val revCsv = AdminReportAnalyticsEngine.generateRevenueCsv(bizReport, "Tất cả", nowTs.toDate().time)
        val invCsv = AdminReportAnalyticsEngine.generateInventoryCsv(stockRows, "Tất cả", nowTs.toDate().time)
        val audCsv = AdminReportAnalyticsEngine.generateAuditCsv(auditDoc)

        listOf(revCsv, invCsv, audCsv).forEach { csv ->
            assertTrue("CSV must start with UTF-8 BOM char", csv.startsWith("\uFEFF"))
            val bytes = csv.toByteArray(Charsets.UTF_8)
            assertEquals(0xEF.toByte(), bytes[0])
            assertEquals(0xBB.toByte(), bytes[1])
            assertEquals(0xBF.toByte(), bytes[2])
            assertTrue("CSV must use RFC-4180 CRLF line endings", csv.contains("\r\n"))
        }

        assertTrue(revCsv.contains("Nguyễn Văn Ánh"))
        assertTrue(revCsv.contains("SOLE99999"))
        assertTrue(invCsv.contains("Trắng Bạc"))
        assertTrue(invCsv.contains("PEG41-42"))
        assertTrue(audCsv.contains("KK-20261208-01"))
        assertTrue(audCsv.contains("\"'- Kiểm kê định kỳ cuối năm, kho chính\""))
        assertTrue(audCsv.contains("\"Hộp móp, chuyển khu cách ly\""))
        assertTrue(audCsv.contains(",-2,-6400000,Thiếu hàng,"))
    }
}
