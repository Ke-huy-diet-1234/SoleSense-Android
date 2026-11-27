package com.example.solesense.order

import com.example.solesense.model.order.Order
import com.example.solesense.model.order.OrderItem
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.repository.OrderFlowRules
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class OrderRefundReturnLogicTest {

    private fun sampleTimestamp(year: Int, monthOneBased: Int, day: Int): Timestamp {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthOneBased - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 30)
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
    fun activeReturnAndExchangeOrders_routeToActiveTabEvenWithLegacyOrderStatus() {
        val returnOrderStatuses = listOf(
            "RETURN_REQUESTED",
            "RETURN_APPROVED",
            "RETURN_PROCESSING",
            "EXCHANGE_SHIPPING"
        )
        returnOrderStatuses.forEach { st ->
            val order = Order(orderId = "ord_$st", orderStatus = st, paymentStatus = "SUCCESS")
            assertTrue(OrderFlowRules.isOrderInActiveTab(order, null))
            assertFalse(OrderFlowRules.isOrderInCompletedTab(order, null))
        }

        // Dữ liệu legacy: Order vẫn đang ghi DELIVERED nhưng có ReturnRequest đang mở
        val activeReqStatuses = listOf("PENDING", "APPROVED", "ITEM_RECEIVED", "EXCHANGE_SHIPPING")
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
    fun cancelledPaidQrOrder_staysInActiveTabUntilAdminConfirmsRefund() {
        val refundPendingOrder = Order(
            orderId = "qr_cancel_pending",
            paymentMethod = "QR_CODE",
            paymentStatus = "REFUND_PENDING",
            orderStatus = "CANCELLED",
            totalAmount = 3200000.0,
            refundAmount = 3200000.0
        )
        assertTrue(OrderFlowRules.isOrderInActiveTab(refundPendingOrder, null))
        assertFalse(OrderFlowRules.isOrderInCompletedTab(refundPendingOrder, null))

        val refundedOrder = refundPendingOrder.copy(
            paymentStatus = "REFUNDED",
            refundTransactionRef = "FT263319988",
            completedAt = sampleTimestamp(2026, 11, 27)
        )
        assertFalse(OrderFlowRules.isOrderInActiveTab(refundedOrder, null))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(refundedOrder, null))
    }

    @Test
    fun terminalCompletedExchangedReturnedAndUnpaidCancelledOrders_routeToCompletedTab() {
        val delivered = Order(orderId = "o1", orderStatus = "DELIVERED", paymentStatus = "SUCCESS")
        assertFalse(OrderFlowRules.isOrderInActiveTab(delivered, null))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(delivered, null))

        val rejectedReturn = ReturnRequest(returnId = "r_rej", orderId = "o1", status = "REJECTED")
        val deliveredWithRejectedReturn = delivered.copy(activeReturnId = "r_rej", returnStatus = "REJECTED")
        assertFalse(OrderFlowRules.isOrderInActiveTab(deliveredWithRejectedReturn, rejectedReturn))
        assertTrue(OrderFlowRules.isOrderInCompletedTab(deliveredWithRejectedReturn, rejectedReturn))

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
    fun canSubmitReturnRequest_trueOnlyForDeliveredWithZeroPriorReturnHistory() {
        val freshDelivered = Order(orderId = "d1", orderStatus = "DELIVERED", paymentStatus = "SUCCESS")
        val freshCompleted = Order(orderId = "d2", orderStatus = "COMPLETED", paymentStatus = "SUCCESS")
        assertTrue(OrderFlowRules.canSubmitReturnRequest(freshDelivered, null))
        assertTrue(OrderFlowRules.canSubmitReturnRequest(freshCompleted, null))

        // Bất kỳ ReturnRequest nào đã tồn tại (kể cả REJECTED hoặc COMPLETED) đều phải khóa nút gửi mới
        val allReturnStatuses = listOf(
            "PENDING",
            "APPROVED",
            "ITEM_RECEIVED",
            "EXCHANGE_SHIPPING",
            "COMPLETED",
            "REJECTED"
        )
        allReturnStatuses.forEach { retStatus ->
            val req = ReturnRequest(returnId = "ret_$retStatus", orderId = "d1", status = retStatus)
            assertFalse(
                "Return status $retStatus must block duplicate return submission",
                OrderFlowRules.canSubmitReturnRequest(freshDelivered, req)
            )
        }

        // Trường hợp Order đã ghi activeReturnId / returnStatus nhưng ReturnRequest chưa kịp tải
        assertFalse(OrderFlowRules.canSubmitReturnRequest(freshDelivered.copy(returnStatus = "REJECTED"), null))
        assertFalse(OrderFlowRules.canSubmitReturnRequest(freshDelivered.copy(activeReturnId = "ret_123"), null))

        // Các trạng thái đơn chưa giao hoặc đã hủy/đổi/trả không được mở form Đổi/Trả
        listOf("PENDING", "CONFIRMED", "SHIPPING", "CANCELLED", "RETURN_REQUESTED", "EXCHANGED", "RETURNED").forEach { st ->
            assertFalse(OrderFlowRules.canSubmitReturnRequest(Order(orderStatus = st), null))
        }
    }

    @Test
    fun resolveCancelOutcome_separatesUnpaidQrAndCodFromPaidQr() {
        // 1. QR chưa thanh toán -> CANCELLED ngay, completedAt = true, refundAmount = 0
        val unpaidQr = OrderFlowRules.resolveCancelOutcome(
            paymentMethod = "QR_CODE",
            paymentStatus = "PENDING",
            totalAmount = 2500000.0,
            paymentDocStatus = "PENDING"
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
            totalAmount = 1800000.0,
            paymentDocStatus = null
        )
        assertEquals("CANCELLED", codCancel.orderPaymentStatus)
        assertEquals(0.0, codCancel.refundAmount, 0.001)
        assertTrue(codCancel.shouldSetCompletedAt)

        // 3. QR đã thanh toán (SUCCESS / PAID) -> REFUND_PENDING, chưa completedAt, ghi nhận refundAmount = totalAmount
        val paidQr = OrderFlowRules.resolveCancelOutcome(
            paymentMethod = "QR_CODE",
            paymentStatus = "SUCCESS",
            totalAmount = 4150000.0,
            paymentDocStatus = "SUCCESS"
        )
        assertEquals("CANCELLED", paidQr.orderStatus)
        assertEquals("REFUND_PENDING", paidQr.orderPaymentStatus)
        assertEquals("REFUND_PENDING", paidQr.paymentDocStatus)
        assertEquals(4150000.0, paidQr.refundAmount, 0.001)
        assertFalse(paidQr.shouldSetCompletedAt)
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
}
