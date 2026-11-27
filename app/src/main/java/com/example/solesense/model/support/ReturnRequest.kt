package com.example.solesense.model.support

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId

data class ReturnRequest(
    @DocumentId val returnId: String = "",
    val orderId: String = "",
    val orderCode: String = "",
    val orderItemId: String = "",
    val userId: String = "",
    val productId: String = "",
    val productName: String = "",
    val currentVariantId: String = "",
    val requestedVariantId: String? = null,
    val itemQuantity: Int = 1,
    val type: String = "RETURN", // RETURN hoặc EXCHANGE
    val reason: String = "",
    val description: String? = null,
    val imageUrls: List<String> = emptyList(),
    val currentSize: String? = null,
    val requestedSize: String? = null,
    val refundAmount: Double = 0.0,
    val refundBankName: String? = null,
    val refundAccountNumber: String? = null,
    val refundAccountHolder: String? = null,
    val refundTransactionRef: String? = null,
    val refundProofUrl: String? = null,
    val restockedToInventory: Boolean = false,
    val status: String = "PENDING", // PENDING, REJECTED, APPROVED, ITEM_RECEIVED, EXCHANGE_SHIPPING, COMPLETED
    val adminNote: String? = null,
    val completedAt: Timestamp? = null,
    val createdAt: Timestamp = Timestamp.now(),
    val updatedAt: Timestamp = Timestamp.now()
)
