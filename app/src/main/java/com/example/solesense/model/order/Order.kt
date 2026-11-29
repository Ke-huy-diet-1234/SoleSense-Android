package com.example.solesense.model.order

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId

data class Order(
    @DocumentId val orderId: String = "",
    val orderCode: String = "",
    val userId: String = "",
    val subtotal: Double = 0.0,
    val shippingFee: Double = 0.0,
    val voucherId: String? = null,
    val discount: Double = 0.0,
    val totalAmount: Double = 0.0,
    val currency: String = "VND",
    val receiverName: String = "",
    val receiverPhone: String = "",
    val shippingAddress: String = "",
    val note: String? = null,
    val cancelReason: String? = null,
    val paymentMethod: String = "COD", // COD, QR_CODE
    val paymentStatus: String = "PENDING", // PENDING, SUCCESS, PAID, FAILED, CANCELLED, REFUND_PENDING, AWAITING_BANK_INFO, READY_FOR_REFUND, REFUND_SENT, REFUND_DISPUTED, REFUNDED
    val orderStatus: String = "PENDING", // PENDING, AWAITING_PAYMENT, CONFIRMED, PACKING, SHIPPING, IN_DELIVERY, DELIVERED, COMPLETED, CANCELLED, RETURN_REQUESTED, EXCHANGE_REQUESTED, RETURN_APPROVED, EXCHANGE_APPROVED, RETURN_PROCESSING, EXCHANGE_PROCESSING, EXCHANGE_SHIPPING, EXCHANGE_DISPUTED, REFUND_SENT, REFUND_DISPUTED, EXCHANGED, RETURNED
    val completedAt: Timestamp? = null,
    val refundAmount: Double = 0.0,
    val refundBankName: String? = null,
    val refundAccountNumber: String? = null,
    val refundAccountHolder: String? = null,
    val refundTransactionRef: String? = null,
    val refundProofUrl: String? = null,
    val refundedAt: Timestamp? = null,
    val bankInfoLocked: Boolean = false,
    val bankErrorNote: String? = null,
    val refundedToBankSnapshot: String? = null,
    val refundSentAt: Timestamp? = null,
    val refundAutoConfirmAt: Timestamp? = null,
    val refundConfirmSource: String? = null, // "CUSTOMER" | "AUTO_TIMEOUT"
    val refundDisputeReason: String? = null,
    val refundDisputeNote: String? = null,
    val refundDisputedAt: Timestamp? = null,
    val lastBankReminderAt: Timestamp? = null,
    val activeReturnId: String? = null,
    val returnStatus: String? = null,
    val createdAt: Timestamp = Timestamp.now(),
    val updatedAt: Timestamp = Timestamp.now()
)
