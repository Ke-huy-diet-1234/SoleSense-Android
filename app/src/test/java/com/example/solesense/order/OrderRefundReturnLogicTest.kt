package com.example.solesense.order

import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.order.Order
import com.example.solesense.model.order.OrderItem
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.repository.OrderFlowRules
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class OrderRefundReturnLogicTest {

    private fun sampleTimestamp(year: Int, monthOneBased: Int, day: Int, hour: Int = 10, minute: Int = 30): Timestamp {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthOneBased - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return Timestamp(cal.time)
    }

    @Test
    fun normalActiveOrderStatuses_routeToActiveTabOnly() {
        val activeStatuses = listOf(
            "AWAITING_PAYMENT",
            "PENDING",
            "CONFIRMED",
            "PACKING",
            "SHIPPING",
            "IN_DELIVERY"
        )
        activeStatuses.forEach { st ->
            val order = Order(orderId = "ord_$st", orderStatus = st, paymentStatus = "PENDING")
            assertTrue("Status $st must be in ACTIVE tab", OrderFlowRules.isOrderInActiveTab(order, null))
            assertFalse("Status $st must NOT be in COMPLETED tab", OrderFlowRules.isOrderInCompletedTab(order, null))
        }
    }

    @Test
    fun activeReturnAndExchangeOrders_routeToActiveTabAcrossAllNewAndLegacyStates() {
        val returnOrderStatuses = listOf(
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
        returnOrderStatuses.forEach { st ->
            val order = Order(orderId = "ord_$st", orderStatus = st, paymentStatus = "SUCCESS")
            assertTrue("OrderStatus $st must route to ACTIVE tab", OrderFlowRules.isOrderInActiveTab(order, null))
            assertFalse("OrderStatus $st must NOT route to COMPLETED tab", OrderFlowRules.isOrderInCompletedTab(order, null))
        }

        // Dữ liệu đối chiếu qua ReturnRequest (kể cả khi Order còn giữ DELIVERED ở dữ liệu cũ)
        val activeReqStatuses = listOf(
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
        activeReqStatuses.forEach { reqSt ->
            val legacyDelivered = Order(orderId = "legacy_$reqSt", orderStatus = "DELIVERED", paymentStatus = "SUCCESS")
            val req = ReturnRequest(returnId = "ret_$reqSt", orderId = legacyDelivered.orderId, status = reqSt)
            assertTrue(
                "Legacy DELIVERED order with ReturnRequest($reqSt) must move to ACTIVE tab",
                OrderFlowRules.isOrderInActiveTab(legacyDelivered, req)
            )
            assertFalse(OrderFlowRules.isOrderInCompletedTab(legacyDelivered, req))
        }
    }

    @Test
    fun cancelledPaidQrOrder_routesThroughAwaitingBankReadySentDisputedToCompletedRefunded() {
        val activeRefundPaymentStatuses = listOf(
            "REFUND_PENDING", // Tương thích dữ liệu legacy Phase 1
            "AWAITING_BANK_INFO",
            "READY_FOR_REFUND",
            "REFUND_SENT",
            "REFUND_DISPUTED"
        )
        activeRefundPaymentStatuses.forEach { paySt ->
            val order = Order(
                orderId = "qr_cancel_$paySt",
                paymentMethod = "QR_CODE",
                paymentStatus = paySt,
                orderStatus = "CANCELLED",
                totalAmount = 3_200_000.0,
                refundAmount = 3_200_000.0
            )
            assertTrue("Payment status $paySt must be marked pending/active refund", OrderFlowRules.isRefundOrderPendingOrActive(paySt))
            assertTrue("Cancelled order with $paySt must stay in ACTIVE tab", OrderFlowRules.isOrderInActiveTab(order, null))
            assertFalse("Cancelled order with $paySt must NOT enter COMPLETED tab prematurely", OrderFlowRules.isOrderInCompletedTab(order, null))
        }

        val refundedOrder = Order(
            orderId = "qr_cancel_done",
            paymentMethod = "QR_CODE",
            paymentStatus = "REFUNDED",
            orderStatus = "CANCELLED",
            totalAmount = 3_200_000.0,
            refundAmount = 3_200_000.0,
            refundProofUrl = "https://res.cloudinary.com/demo/image/upload/receipt.jpg",
            refundConfirmSource = "CUSTOMER",
            completedAt = sampleTimestamp(2026, 11, 29)
        )
        assertFalse(OrderFlowRules.isRefundOrderPendingOrActive("REFUNDED"))
        assertFalse(OrderFlowRules.isOrderInActiveTab(refundedOrder, null))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(refundedOrder, null))
    }

    @Test
    fun terminalOrdersAndInspectionFailed_routeToCompletedTabWithoutDuplication() {
        val delivered = Order(orderId = "o1", orderStatus = "DELIVERED", paymentStatus = "SUCCESS")
        assertFalse(OrderFlowRules.isOrderInActiveTab(delivered, null))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(delivered, null))

        // Yêu cầu bị REJECTED -> quay về Tab Hoàn thành
        val rejectedReturn = ReturnRequest(returnId = "r_rej", orderId = "o1", status = "REJECTED")
        val deliveredWithRejectedReturn = delivered.copy(activeReturnId = "r_rej", returnStatus = "REJECTED")
        assertFalse(OrderFlowRules.isOrderInActiveTab(deliveredWithRejectedReturn, rejectedReturn))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(deliveredWithRejectedReturn, rejectedReturn))

        // Không đạt kiểm định vật lý tại kho (INSPECTION_FAILED): Order về DELIVERED + returnStatus = INSPECTION_FAILED -> Tab Hoàn thành
        val qcFailedReq = ReturnRequest(
            returnId = "r_qcfail",
            orderId = "o1",
            status = "INSPECTION_FAILED",
            qcOutcome = "FAILED",
            warehouseQcNote = "Đế giày đã mòn và dính nhựa đường",
            warehouseQcImageUrls = listOf("https://img1.jpg", "https://img2.jpg")
        )
        val orderAfterQcFail = delivered.copy(activeReturnId = "r_qcfail", returnStatus = "INSPECTION_FAILED")
        assertFalse(OrderFlowRules.isOrderInActiveTab(orderAfterQcFail, qcFailedReq))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(orderAfterQcFail, qcFailedReq))

        // Trường hợp phòng vệ nếu orderStatus được gán trực tiếp INSPECTION_FAILED
        val directInspectionFailedOrder = Order(orderId = "o_qc_direct", orderStatus = "INSPECTION_FAILED", paymentStatus = "SUCCESS")
        assertFalse(OrderFlowRules.isOrderInActiveTab(directInspectionFailedOrder, qcFailedReq))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(directInspectionFailedOrder, qcFailedReq))

        val exchanged = Order(orderId = "o2", orderStatus = "EXCHANGED", paymentStatus = "SUCCESS", returnStatus = "COMPLETED")
        val completedExchangeReq = ReturnRequest(returnId = "r_ex", orderId = "o2", type = "EXCHANGE", status = "COMPLETED")
        assertFalse(OrderFlowRules.isOrderInActiveTab(exchanged, completedExchangeReq))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(exchanged, completedExchangeReq))

        val returned = Order(orderId = "o3", orderStatus = "RETURNED", paymentStatus = "REFUNDED", returnStatus = "COMPLETED")
        val completedReturnReq = ReturnRequest(returnId = "r_ret", orderId = "o3", type = "RETURN", status = "COMPLETED")
        assertFalse(OrderFlowRules.isOrderInActiveTab(returned, completedReturnReq))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(returned, completedReturnReq))

        val unpaidCancelled = Order(orderId = "o4", paymentMethod = "QR_CODE", orderStatus = "CANCELLED", paymentStatus = "CANCELLED")
        assertFalse(OrderFlowRules.isOrderInActiveTab(unpaidCancelled, null))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(unpaidCancelled, null))
    }

    @Test
    fun canSubmitReturnRequest_enforcesSevenDayWindow_allowsMaxOneResubmitAfterRejected_andBlocksAllOthers() {
        val completedTs = sampleTimestamp(2026, 11, 20, 12, 0)
        val baseSec = completedTs.seconds
        val withinWindowNow = baseSec + (3L * 24 * 3600) // Sau 3 ngày
        val exactBoundaryNow = baseSec + OrderFlowRules.RETURN_WINDOW_SECONDS // Đúng mốc 7 ngày
        val expiredNow = baseSec + OrderFlowRules.RETURN_WINDOW_SECONDS + 1L // Quá 7 ngày 1 giây

        val freshDelivered = Order(
            orderId = "d1",
            orderStatus = "DELIVERED",
            paymentStatus = "SUCCESS",
            completedAt = completedTs,
            updatedAt = completedTs
        )
        val freshCompleted = freshDelivered.copy(orderId = "d2", orderStatus = "COMPLETED")

        // 1. Chưa có yêu cầu nào và còn trong hạn 7 ngày -> true
        assertTrue(OrderFlowRules.canSubmitReturnRequest(freshDelivered, emptyList(), withinWindowNow))
        assertTrue(OrderFlowRules.canSubmitReturnRequest(freshCompleted, emptyList(), exactBoundaryNow))
        assertNotNull(OrderFlowRules.getReturnDeadlineLabel(freshDelivered, withinWindowNow))
        assertTrue(OrderFlowRules.getReturnDeadlineLabel(freshDelivered, withinWindowNow)!!.startsWith("Hỗ trợ đổi/trả đến hết ngày "))

        // 2. Quá hạn 7 ngày -> false & deadline label null
        assertFalse(OrderFlowRules.canSubmitReturnRequest(freshDelivered, emptyList(), expiredNow))
        assertNull(OrderFlowRules.getReturnDeadlineLabel(freshDelivered, expiredNow))

        // 3. Q6=A: Có đúng 1 yêu cầu trước đó bị REJECTED (attemptCount = 1) và còn trong hạn 7 ngày -> cho phép gửi bổ sung 1 lần!
        val firstRejected = ReturnRequest(
            returnId = "ret_attempt_1",
            orderId = "d1",
            status = "REJECTED",
            attemptCount = 1
        )
        val orderAfterFirstReject = freshDelivered.copy(
            activeReturnId = "ret_attempt_1",
            returnStatus = "REJECTED"
        )
        assertTrue(
            "1st REJECTED within 7 days must allow 1 resubmission",
            OrderFlowRules.canSubmitReturnRequest(orderAfterFirstReject, listOf(firstRejected), withinWindowNow)
        )
        // Nhưng nếu lần REJECTED thứ 1 đã quá hạn 7 ngày của đơn -> false
        assertFalse(
            OrderFlowRules.canSubmitReturnRequest(orderAfterFirstReject, listOf(firstRejected), expiredNow)
        )

        // 4. Đã bị REJECTED đủ 2 lần (size == 2 hoặc attemptCount == 2) -> khóa vĩnh viễn (chống spam)!
        val secondRejected = ReturnRequest(
            returnId = "ret_attempt_2",
            orderId = "d1",
            status = "REJECTED",
            attemptCount = 2
        )
        assertFalse(
            "3rd attempt must be blocked when 2 REJECTED requests exist",
            OrderFlowRules.canSubmitReturnRequest(orderAfterFirstReject, listOf(firstRejected, secondRejected), withinWindowNow)
        )
        assertFalse(
            "Single latest ReturnRequest with attemptCount=2 must also block 3rd attempt",
            OrderFlowRules.canSubmitReturnRequest(orderAfterFirstReject, listOf(secondRejected), withinWindowNow)
        )

        // 5. Mọi trạng thái đang mở, COMPLETED hoặc INSPECTION_FAILED đều phải khóa nút gửi mới
        val nonResubmittableStatuses = listOf(
            "PENDING",
            "APPROVED",
            "ITEM_RECEIVED",
            "INSPECTED_PASSED",
            "AWAITING_BANK_INFO",
            "READY_FOR_REFUND",
            "REFUND_SENT",
            "REFUND_DISPUTED",
            "EXCHANGE_SHIPPING",
            "EXCHANGE_DISPUTED",
            "COMPLETED",
            "INSPECTION_FAILED"
        )
        nonResubmittableStatuses.forEach { retStatus ->
            val req = ReturnRequest(returnId = "ret_$retStatus", orderId = "d1", status = retStatus, attemptCount = 1)
            assertFalse(
                "Return status $retStatus must block new submission",
                OrderFlowRules.canSubmitReturnRequest(freshDelivered, listOf(req), withinWindowNow)
            )
        }

        // 6. Tương thích legacy khi danh sách returnRequests chưa tải (null / empty) nhưng Order đã có activeReturnId / returnStatus
        val recentDelivered = freshDelivered.copy(completedAt = Timestamp.now(), updatedAt = Timestamp.now())
        assertTrue(OrderFlowRules.canSubmitReturnRequest(recentDelivered, null))
        assertFalse(OrderFlowRules.canSubmitReturnRequest(recentDelivered.copy(returnStatus = "REJECTED"), null))
        assertFalse(OrderFlowRules.canSubmitReturnRequest(recentDelivered.copy(activeReturnId = "ret_123"), null))
        assertTrue(OrderFlowRules.canSubmitReturnRequest(recentDelivered.copy(returnStatus = "REJECTED"), firstRejected))
        assertFalse(OrderFlowRules.canSubmitReturnRequest(recentDelivered.copy(returnStatus = "REJECTED"), secondRejected))

        // 7. Các trạng thái đơn chưa giao hoặc đã hủy/đổi/trả không được mở form Đổi/Trả
        listOf(
            "PENDING",
            "CONFIRMED",
            "SHIPPING",
            "CANCELLED",
            "RETURN_REQUESTED",
            "EXCHANGE_REQUESTED",
            "EXCHANGED",
            "RETURNED"
        ).forEach { st ->
            assertFalse(OrderFlowRules.canSubmitReturnRequest(Order(orderStatus = st), emptyList(), withinWindowNow))
        }
    }

    @Test
    fun proratedRefundCalculation_handlesFullStoreFault_fullCustomerNeed_andPartialBundleWithVoucher() {
        // Kịch bản chuẩn theo đặc tả Mục 3.2:
        // Đơn gộp gồm Nike (2.000.000đ) + Adidas (1.000.000đ) -> subtotal = 3.000.000đ,
        // Voucher giảm 300.000đ, phí ship 30.000đ -> Khách thực trả totalAmount = 2.730.000đ.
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
        val allItems = listOf(nikeItem, adidasItem)
        val bundleOrder = Order(
            orderId = "ord_bundle",
            subtotal = 3_000_000.0,
            shippingFee = 30_000.0,
            discount = 300_000.0,
            totalAmount = 2_730_000.0
        )

        // 1. Trả toàn bộ đơn do lỗi Cửa hàng / NSX (STORE_FAULT) -> Hoàn đủ 2.730.000đ (kể cả ship 30k)
        val fullStoreFaultRefund = OrderFlowRules.calculateReturnRefundAmount(
            order = bundleOrder,
            allOrderItems = allItems,
            selectedItems = allItems,
            isFullOrderReturn = true,
            faultParty = "STORE_FAULT"
        )
        assertEquals(2_730_000.0, fullStoreFaultRefund, 0.01)

        // 2. Trả toàn bộ đơn do nhu cầu Khách (CUSTOMER_NEED - hết size đổi) -> Hoàn 2.700.000đ (khấu trừ phí ship 30k)
        val fullCustomerNeedRefund = OrderFlowRules.calculateReturnRefundAmount(
            order = bundleOrder,
            allOrderItems = allItems,
            selectedItems = allItems,
            isFullOrderReturn = true,
            faultParty = "CUSTOMER_NEED"
        )
        assertEquals(2_700_000.0, fullCustomerNeedRefund, 0.01)

        // 3. Chỉ trả 1 đôi Adidas (1.000.000đ) trong đơn gộp -> Tỷ trọng 1/3 -> Voucher phân bổ 100.000đ -> Hoàn 900.000đ
        val partialAdidasRefund = OrderFlowRules.calculateReturnRefundAmount(
            order = bundleOrder,
            allOrderItems = allItems,
            selectedItems = listOf(adidasItem),
            isFullOrderReturn = false,
            faultParty = "STORE_FAULT"
        )
        assertEquals(900_000.0, partialAdidasRefund, 0.01)

        // 4. Chỉ trả 1 đôi Nike (2.000.000đ) trong đơn gộp -> Tỷ trọng 2/3 -> Voucher phân bổ 200.000đ -> Hoàn 1.800.000đ
        val partialNikeRefund = OrderFlowRules.calculateReturnRefundAmount(
            order = bundleOrder,
            allOrderItems = allItems,
            selectedItems = listOf(nikeItem),
            isFullOrderReturn = false,
            faultParty = "CUSTOMER_NEED"
        )
        assertEquals(1_800_000.0, partialNikeRefund, 0.01)
        assertEquals(2_700_000.0, partialAdidasRefund + partialNikeRefund, 0.01)
    }

    @Test
    fun separateExchangeAndReturnReasons_haveNoCrossContamination_andResolveFaultPartyAccurately() {
        assertEquals(4, OrderFlowRules.EXCHANGE_REASONS.size)
        assertEquals(5, OrderFlowRules.RETURN_REASONS.size)

        // Đảm bảo danh sách lý do TRẢ HÀNG không chứa câu "muốn đổi sang kích cỡ" (khắc phục lỗi Ảnh 11)
        OrderFlowRules.RETURN_REASONS.forEach { (reasonText, _) ->
            assertFalse(
                "RETURN_REASONS must not contain exchange-size reason: $reasonText",
                reasonText.contains("muốn đổi sang", ignoreCase = true)
            )
        }

        // Kiểm tra phân loại trách nhiệm (faultParty) chính xác cho từng lý do EXCHANGE
        assertEquals("CUSTOMER_NEED", OrderFlowRules.resolveFaultParty("EXCHANGE", OrderFlowRules.EXCHANGE_REASONS[0].first))
        assertEquals("CUSTOMER_NEED", OrderFlowRules.resolveFaultParty("EXCHANGE", OrderFlowRules.EXCHANGE_REASONS[1].first))
        assertEquals("STORE_FAULT", OrderFlowRules.resolveFaultParty("EXCHANGE", OrderFlowRules.EXCHANGE_REASONS[2].first))
        assertEquals("STORE_FAULT", OrderFlowRules.resolveFaultParty("EXCHANGE", OrderFlowRules.EXCHANGE_REASONS[3].first))

        // Kiểm tra phân loại trách nhiệm (faultParty) chính xác cho từng lý do RETURN
        assertEquals("STORE_FAULT", OrderFlowRules.resolveFaultParty("RETURN", OrderFlowRules.RETURN_REASONS[0].first))
        assertEquals("STORE_FAULT", OrderFlowRules.resolveFaultParty("RETURN", OrderFlowRules.RETURN_REASONS[1].first))
        assertEquals("STORE_FAULT", OrderFlowRules.resolveFaultParty("RETURN", OrderFlowRules.RETURN_REASONS[2].first))
        assertEquals("STORE_FAULT", OrderFlowRules.resolveFaultParty("RETURN", OrderFlowRules.RETURN_REASONS[3].first))
        assertEquals("CUSTOMER_NEED", OrderFlowRules.resolveFaultParty("RETURN", OrderFlowRules.RETURN_REASONS[4].first))
    }

    @Test
    fun resolveCancelOutcome_routesPaidOrdersToReadyOrAwaitingBank_andClosesUnpaidImmediately() {
        // 1. QR chưa thanh toán -> CANCELLED ngay, completedAt = true, refundAmount = 0
        val unpaidQr = OrderFlowRules.resolveCancelOutcome(
            paymentMethod = "QR_CODE",
            paymentStatus = "PENDING",
            totalAmount = 2_500_000.0,
            paymentDocStatus = "PENDING",
            hasBankInfo = false
        )
        assertEquals("CANCELLED", unpaidQr.orderStatus)
        assertEquals("CANCELLED", unpaidQr.orderPaymentStatus)
        assertEquals("CANCELLED", unpaidQr.paymentDocStatus)
        assertEquals(0.0, unpaidQr.refundAmount, 0.001)
        assertTrue(unpaidQr.shouldSetCompletedAt)

        // 2. COD chưa thu tiền -> CANCELLED ngay, completedAt = true, refundAmount = 0
        val codCancel = OrderFlowRules.resolveCancelOutcome(
            paymentMethod = "COD",
            paymentStatus = "PENDING",
            totalAmount = 1_800_000.0,
            paymentDocStatus = null
        )
        assertEquals("CANCELLED", codCancel.orderPaymentStatus)
        assertEquals(0.0, codCancel.refundAmount, 0.001)
        assertTrue(codCancel.shouldSetCompletedAt)

        // 3. QR đã thanh toán nhưng CHƯA nhập STK -> AWAITING_BANK_INFO
        val paidQrNoBank = OrderFlowRules.resolveCancelOutcome(
            paymentMethod = "QR_CODE",
            paymentStatus = "SUCCESS",
            totalAmount = 4_150_000.0,
            paymentDocStatus = "SUCCESS",
            hasBankInfo = false
        )
        assertEquals("CANCELLED", paidQrNoBank.orderStatus)
        assertEquals("AWAITING_BANK_INFO", paidQrNoBank.orderPaymentStatus)
        assertEquals("AWAITING_BANK_INFO", paidQrNoBank.paymentDocStatus)
        assertEquals(4_150_000.0, paidQrNoBank.refundAmount, 0.001)
        assertFalse(paidQrNoBank.shouldSetCompletedAt)

        // 4. QR đã thanh toán VÀ truyền đủ STK hợp lệ ngay lúc hủy -> READY_FOR_REFUND
        val paidQrWithBank = OrderFlowRules.resolveCancelOutcome(
            paymentMethod = "QR_CODE",
            paymentStatus = "SUCCESS",
            totalAmount = 4_150_000.0,
            paymentDocStatus = "SUCCESS",
            hasBankInfo = true
        )
        assertEquals("CANCELLED", paidQrWithBank.orderStatus)
        assertEquals("READY_FOR_REFUND", paidQrWithBank.orderPaymentStatus)
        assertEquals("READY_FOR_REFUND", paidQrWithBank.paymentDocStatus)
        assertEquals(4_150_000.0, paidQrWithBank.refundAmount, 0.001)
        assertFalse(paidQrWithBank.shouldSetCompletedAt)
    }

    @Test
    fun bankValidation_accountHolderNormalization_reminderCooldown_andMissingBankSlaBadges_areAccurate() {
        // 1. Kiểm tra định dạng STK Việt Nam (6..20 chữ số)
        assertFalse(OrderFlowRules.isValidVietnamAccountNumber(""))
        assertFalse(OrderFlowRules.isValidVietnamAccountNumber("12345")) // < 6 chữ số
        assertTrue(OrderFlowRules.isValidVietnamAccountNumber("123456")) // Biên dưới 6 chữ số
        assertTrue(OrderFlowRules.isValidVietnamAccountNumber("0336281812"))
        assertTrue(OrderFlowRules.isValidVietnamAccountNumber("12345678901234567890")) // Biên trên 20 chữ số
        assertFalse(OrderFlowRules.isValidVietnamAccountNumber("123456789012345678901")) // 21 chữ số
        assertFalse(OrderFlowRules.isValidVietnamAccountNumber("03362818AB")) // Chứa chữ cái
        assertFalse(OrderFlowRules.isValidVietnamAccountNumber("0336 2818 12")) // Chứa khoảng trắng

        // 2. Chuẩn hóa Tên chủ tài khoản IN HOA KHÔNG DẤU & hasCompleteBankInfo
        assertEquals("NGUYEN DANG TU MINH", OrderFlowRules.normalizeAccountHolderName("  Nguyễn   Đăng Tú Minh "))
        assertTrue(OrderFlowRules.hasCompleteBankInfo("MB Bank", "0336281812", "Nguyễn Đăng Tú Minh"))
        assertFalse(OrderFlowRules.hasCompleteBankInfo("", "0336281812", "NGUYEN VAN A"))
        assertFalse(OrderFlowRules.hasCompleteBankInfo("VCB", "123", "NGUYEN VAN A"))
        assertFalse(OrderFlowRules.hasCompleteBankInfo("VCB", "0336281812", "   "))

        // 3. Cooldown nhắc khách bổ sung STK (6 giờ)
        val t0 = 1_700_000_000L
        val lastRem = Timestamp(t0, 0)
        assertTrue(OrderFlowRules.canSendBankReminder(null, t0))
        assertFalse(OrderFlowRules.canSendBankReminder(lastRem, t0 + 3600L)) // Mới 1 giờ -> chặn
        assertFalse(OrderFlowRules.canSendBankReminder(lastRem, t0 + 6L * 3600 - 1)) // 5h59m59s -> chặn
        assertTrue(OrderFlowRules.canSendBankReminder(lastRem, t0 + 6L * 3600)) // Đủ 6 giờ -> cho phép

        // 4. Nhãn cảnh báo SLA thiếu STK (24h & 72h)
        val updatedTs = Timestamp(t0, 0)
        assertNull(OrderFlowRules.getMissingBankSlaBadge(null, t0))
        assertNull(OrderFlowRules.getMissingBankSlaBadge(updatedTs, t0 + 23L * 3600))
        assertEquals("Quá 24h chưa có STK", OrderFlowRules.getMissingBankSlaBadge(updatedTs, t0 + 24L * 3600))
        assertEquals("Quá 24h chưa có STK", OrderFlowRules.getMissingBankSlaBadge(updatedTs, t0 + 71L * 3600))
        assertEquals("Quá 3 ngày chưa có STK", OrderFlowRules.getMissingBankSlaBadge(updatedTs, t0 + 72L * 3600))
        assertEquals("Quá 3 ngày chưa có STK", OrderFlowRules.getMissingBankSlaBadge(updatedTs, t0 + 120L * 3600))
    }

    @Test
    fun isExchangeVariantEligible_checksDifferentVariant_samePrice_stock_andActiveStatus() {
        val currentItem = OrderItem(
            itemId = "item_1",
            productId = "p_pegasus",
            variantId = "v_black_41",
            color = "Đen",
            size = "41",
            unitPrice = 3_500_000.0,
            quantity = 2
        )

        // Cùng mẫu, khác Size, cùng giá, đủ tồn kho (>= 2) -> Hợp lệ
        val sameColorDiffSize = Variant(
            variantId = "v_black_42",
            color = "Đen",
            size = "42",
            price = 3_500_000.0,
            stock = 2,
            status = "ACTIVE"
        )
        assertTrue(OrderFlowRules.isExchangeVariantEligible(currentItem, sameColorDiffSize))

        // Cùng mẫu, khác Màu, đồng giá, đủ tồn kho -> Hợp lệ (Q1=A)
        val diffColorSamePrice = Variant(
            variantId = "v_white_41",
            color = "Trắng",
            size = "41",
            price = 3_500_000.0,
            stock = 5,
            status = "ACTIVE"
        )
        assertTrue(OrderFlowRules.isExchangeVariantEligible(currentItem, diffColorSamePrice))

        // Trùng chính biến thể đang giữ -> Không hợp lệ
        val identicalVariant = sameColorDiffSize.copy(variantId = "v_black_41", size = "41")
        assertFalse(OrderFlowRules.isExchangeVariantEligible(currentItem, identicalVariant))

        // Tồn kho < số lượng cần đổi (1 < 2) -> Không hợp lệ
        val insufficientStock = sameColorDiffSize.copy(stock = 1)
        assertFalse(OrderFlowRules.isExchangeVariantEligible(currentItem, insufficientStock))

        // Biến thể bị khóa kinh doanh (DISABLED) -> Không hợp lệ
        val disabledVariant = sameColorDiffSize.copy(status = "DISABLED")
        assertFalse(OrderFlowRules.isExchangeVariantEligible(currentItem, disabledVariant))

        // Biến thể lệch giá (3.800.000đ vs 3.500.000đ) -> Không cho đổi ngang trực tiếp
        val diffPriceVariant = sameColorDiffSize.copy(price = 3_800_000.0)
        assertFalse(OrderFlowRules.isExchangeVariantEligible(currentItem, diffPriceVariant))
    }

    @Test
    fun canCancelOrder_respectsCustomerAndAdminStageBoundaries() {
        assertTrue(OrderFlowRules.canCancelOrder("PENDING", isAdminOverride = false))
        assertTrue(OrderFlowRules.canCancelOrder("AWAITING_PAYMENT", isAdminOverride = false))
        assertTrue(OrderFlowRules.canCancelOrder("CONFIRMED", isAdminOverride = false))
        assertFalse(OrderFlowRules.canCancelOrder("PACKING", isAdminOverride = false))
        assertFalse(OrderFlowRules.canCancelOrder("SHIPPING", isAdminOverride = false))

        assertTrue(OrderFlowRules.canCancelOrder("PACKING", isAdminOverride = true))
        assertFalse(OrderFlowRules.canCancelOrder("SHIPPING", isAdminOverride = true))
        assertFalse(OrderFlowRules.canCancelOrder("DELIVERED", isAdminOverride = true))
    }

    @Test
    fun rbacRules_blockSupportFromUsersAndFinancialRefunds_andBlockAdminSelfLockOrDemote() {
        // SUPPORT RBAC
        assertFalse(OrderFlowRules.canManageUsers("SUPPORT"))
        assertFalse(OrderFlowRules.canConfirmFinancialRefund("SUPPORT"))
        assertTrue(OrderFlowRules.canHandleReturnOps("SUPPORT"))
        assertFalse(OrderFlowRules.canChangeUserRole("SUPPORT", "sup_1", "cust_1", "SUPPORT"))
        assertFalse(OrderFlowRules.canToggleUserLock("SUPPORT", "sup_1", "cust_1"))
        assertEquals("RETURNS", OrderFlowRules.resolveSafeCustomerOpsTab("SUPPORT", "USERS"))
        assertEquals("REVIEWS", OrderFlowRules.resolveSafeCustomerOpsTab("SUPPORT", "REVIEWS"))

        // ADMIN RBAC & Self-protection
        assertTrue(OrderFlowRules.canManageUsers("ADMIN"))
        assertTrue(OrderFlowRules.canConfirmFinancialRefund("ADMIN"))
        assertTrue(OrderFlowRules.canHandleReturnOps("ADMIN"))
        assertTrue(OrderFlowRules.canChangeUserRole("ADMIN", "admin_1", "user_2", "SUPPORT"))
        assertTrue(OrderFlowRules.canToggleUserLock("ADMIN", "admin_1", "user_2"))

        // Chặn tự khóa hoặc tự hạ quyền của chính Admin đang đăng nhập
        assertFalse(OrderFlowRules.canToggleUserLock("ADMIN", "admin_1", "admin_1"))
        assertFalse(OrderFlowRules.canChangeUserRole("ADMIN", "admin_1", "admin_1", "CUSTOMER"))
        assertFalse(OrderFlowRules.canChangeUserRole("ADMIN", "admin_1", "admin_1", "SUPPORT"))

        // CUSTOMER RBAC
        assertFalse(OrderFlowRules.canManageUsers("CUSTOMER"))
        assertFalse(OrderFlowRules.canConfirmFinancialRefund("CUSTOMER"))
        assertFalse(OrderFlowRules.canHandleReturnOps("CUSTOMER"))
    }

    @Test
    fun singleVsGroupOrderClassification_andCompletionDateFormatting_areAccurate() {
        val singleItems = listOf(
            OrderItem(itemId = "i1", productId = "p1", productName = "Ultraboost 5", quantity = 1)
        )
        val groupItems = listOf(
            OrderItem(itemId = "i1", productId = "p1", productName = "Ultraboost 5", quantity = 1),
            OrderItem(itemId = "i2", productId = "p2", productName = "Pegasus 41", quantity = 2),
            OrderItem(itemId = "i3", productId = "p3", productName = "Vomero 17", quantity = 1)
        )

        assertFalse(OrderFlowRules.isGroupOrder(singleItems))
        assertEquals("Đơn lẻ", OrderFlowRules.getOrderBundleBadgeText(singleItems))
        assertTrue(OrderFlowRules.matchesCompletedBundleFilter(singleItems, "ALL"))
        assertTrue(OrderFlowRules.matchesCompletedBundleFilter(singleItems, "SINGLE"))
        assertFalse(OrderFlowRules.matchesCompletedBundleFilter(singleItems, "GROUP"))

        assertTrue(OrderFlowRules.isGroupOrder(groupItems))
        assertEquals("Đơn gộp (3 sản phẩm)", OrderFlowRules.getOrderBundleBadgeText(groupItems))
        assertTrue(OrderFlowRules.matchesCompletedBundleFilter(groupItems, "ALL"))
        assertFalse(OrderFlowRules.matchesCompletedBundleFilter(groupItems, "SINGLE"))
        assertTrue(OrderFlowRules.matchesCompletedBundleFilter(groupItems, "GROUP"))

        val ts = sampleTimestamp(2026, 11, 27)
        val deliveredOrder = Order(orderStatus = "DELIVERED", completedAt = ts, updatedAt = ts)
        val cancelledOrder = Order(orderStatus = "CANCELLED", paymentStatus = "CANCELLED", completedAt = ts, updatedAt = ts)
        val exchangedOrder = Order(orderStatus = "EXCHANGED", completedAt = ts, updatedAt = ts)
        val refundedCancelOrder = Order(orderStatus = "CANCELLED", paymentStatus = "REFUNDED", refundedAt = ts, completedAt = ts)
        val returnedOrder = Order(orderStatus = "RETURNED", paymentStatus = "REFUNDED", completedAt = ts)

        assertEquals("Hoàn thành: 27/11/2026", OrderFlowRules.formatCompletedOrderDateLabel(deliveredOrder))
        assertEquals("Đã hủy: 27/11/2026", OrderFlowRules.formatCompletedOrderDateLabel(cancelledOrder))
        assertEquals("Đã đổi hàng: 27/11/2026", OrderFlowRules.formatCompletedOrderDateLabel(exchangedOrder))
        assertEquals("Đã hoàn tiền: 27/11/2026", OrderFlowRules.formatCompletedOrderDateLabel(refundedCancelOrder))
        assertEquals("Đã hoàn tiền: 27/11/2026", OrderFlowRules.formatCompletedOrderDateLabel(returnedOrder))
        assertNull(Order().completedAt)
    }

    @Test
    fun adminOrderStatusTransitionGuard_allowsValidForwardSteps_andBlocksCancelledOrTerminalOverwrite() {
        // Hợp lệ tiến bước xuôi
        assertTrue(OrderFlowRules.canAdminUpdateOrderStatus("AWAITING_PAYMENT", "CONFIRMED"))
        assertTrue(OrderFlowRules.canAdminUpdateOrderStatus("PENDING", "CONFIRMED"))
        assertTrue(OrderFlowRules.canAdminUpdateOrderStatus("CONFIRMED", "PACKING"))
        assertTrue(OrderFlowRules.canAdminUpdateOrderStatus("PACKING", "SHIPPING"))
        assertTrue(OrderFlowRules.canAdminUpdateOrderStatus("SHIPPING", "DELIVERED"))
        assertTrue(OrderFlowRules.canAdminUpdateOrderStatus("IN_DELIVERY", "DELIVERED"))
        assertTrue(OrderFlowRules.canAdminUpdateOrderStatus("DELIVERED", "COMPLETED"))
        assertTrue(OrderFlowRules.canAdminUpdateOrderStatus("PACKING", "PACKING"))

        // Chặn tuyệt đối ghi đè đơn đã CANCELLED hoặc kết thúc (chống TOCTOU)
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("CANCELLED", "CONFIRMED"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("CANCELLED", "PACKING"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("CANCELLED", "DELIVERED"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("RETURNED", "DELIVERED"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("EXCHANGED", "DELIVERED"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("INSPECTION_FAILED", "DELIVERED"))

        // Chặn ghi đè đơn đang trong luồng đổi/trả & chặn đi lùi
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("RETURN_REQUESTED", "CONFIRMED"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("EXCHANGE_SHIPPING", "DELIVERED"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("REFUND_SENT", "CONFIRMED"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("SHIPPING", "PACKING"))
        assertFalse(OrderFlowRules.canAdminUpdateOrderStatus("DELIVERED", "CONFIRMED"))
    }

    @Test
    fun adminConfirmQrPaymentGuard_enforcesSourceStatus_idempotency_andQrExpiry() {
        val now = 1_700_000_000L

        // Hợp lệ khi AWAITING_PAYMENT & chưa hết hạn
        assertEquals(
            OrderFlowRules.QrConfirmGuardResult.Allow,
            OrderFlowRules.canAdminConfirmQrPayment(
                currentOrderStatus = "AWAITING_PAYMENT",
                currentPaymentStatus = "PENDING",
                paymentDocStatus = "PENDING",
                expiresAtSeconds = now + 120L,
                nowSeconds = now
            )
        )
        // Đúng biên expiresAt vẫn hợp lệ
        assertEquals(
            OrderFlowRules.QrConfirmGuardResult.Allow,
            OrderFlowRules.canAdminConfirmQrPayment(
                currentOrderStatus = "AWAITING_PAYMENT",
                currentPaymentStatus = "PENDING",
                paymentDocStatus = "PENDING",
                expiresAtSeconds = now,
                nowSeconds = now
            )
        )

        // Quá hạn 1 giây hoặc paymentDocStatus == EXPIRED -> Từ chối
        val expiredByTime = OrderFlowRules.canAdminConfirmQrPayment(
            currentOrderStatus = "AWAITING_PAYMENT",
            currentPaymentStatus = "PENDING",
            paymentDocStatus = "PENDING",
            expiresAtSeconds = now - 1L,
            nowSeconds = now
        )
        assertTrue(expiredByTime is OrderFlowRules.QrConfirmGuardResult.Rejected)

        val expiredByStatus = OrderFlowRules.canAdminConfirmQrPayment(
            currentOrderStatus = "AWAITING_PAYMENT",
            currentPaymentStatus = "PENDING",
            paymentDocStatus = "EXPIRED",
            expiresAtSeconds = now + 100L,
            nowSeconds = now
        )
        assertTrue(expiredByStatus is OrderFlowRules.QrConfirmGuardResult.Rejected)

        // Đã CANCELLED -> Từ chối
        val cancelled = OrderFlowRules.canAdminConfirmQrPayment(
            currentOrderStatus = "CANCELLED",
            currentPaymentStatus = "FAILED",
            paymentDocStatus = "EXPIRED",
            expiresAtSeconds = now + 100L,
            nowSeconds = now
        )
        assertTrue(cancelled is OrderFlowRules.QrConfirmGuardResult.Rejected)

        // Đã xác nhận / đã tiến sang PACKING, SHIPPING, DELIVERED -> AlreadyConfirmed (idempotent, không ghi đè ngược)
        listOf("CONFIRMED", "PACKING", "SHIPPING", "IN_DELIVERY", "DELIVERED", "COMPLETED").forEach { st ->
            assertEquals(
                "Status $st must return AlreadyConfirmed",
                OrderFlowRules.QrConfirmGuardResult.AlreadyConfirmed,
                OrderFlowRules.canAdminConfirmQrPayment(
                    currentOrderStatus = st,
                    currentPaymentStatus = "SUCCESS",
                    paymentDocStatus = "SUCCESS",
                    expiresAtSeconds = now - 999L,
                    nowSeconds = now
                )
            )
        }

        // Đang hậu mãi đổi/trả -> Từ chối
        assertTrue(
            OrderFlowRules.canAdminConfirmQrPayment(
                currentOrderStatus = "RETURN_REQUESTED",
                currentPaymentStatus = "SUCCESS",
                paymentDocStatus = "SUCCESS",
                expiresAtSeconds = null,
                nowSeconds = now
            ) is OrderFlowRules.QrConfirmGuardResult.Rejected
        )
    }
}
