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
    val paymentStatus: String = "PENDING", // PENDING, SUCCESS, PAID, FAILED, CANCELLED, REFUND_PENDING, REFUNDED
    val orderStatus: String = "PENDING", // PENDING, AWAITING_PAYMENT, CONFIRMED, PACKING, SHIPPING, IN_DELIVERY, DELIVERED, COMPLETED, CANCELLED, RETURN_REQUESTED, RETURN_APPROVED, RETURN_PROCESSING, EXCHANGE_SHIPPING, EXCHANGED, RETURNED
    val completedAt: Timestamp? = null,
    val refundAmount: Double = 0.0,
    val refundBankName: String? = null,
    val refundAccountNumber: String? = null,
    val refundAccountHolder: String? = null,
    val refundTransactionRef: String? = null,
    val refundProofUrl: String? = null,
    val refundedAt: Timestamp? = null,
    val activeReturnId: String? = null,
    val returnStatus: String? = null,
    val createdAt: Timestamp = Timestamp.now(),
    val updatedAt: Timestamp = Timestamp.now()
)
