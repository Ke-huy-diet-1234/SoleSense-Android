package com.example.solesense.model.support

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.PropertyName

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
    val currentColor: String? = null,
    val requestedColor: String? = null,
    @get:PropertyName("isFullOrderReturn")
    @set:PropertyName("isFullOrderReturn")
    var isFullOrderReturn: Boolean = false,
    val returnedItemIds: List<String> = emptyList(),
    val faultParty: String = "CUSTOMER_NEED", // "STORE_FAULT" | "CUSTOMER_NEED"
    val attemptCount: Int = 1,
    val exchangeReserved: Boolean = false,
    val exchangeReturnDeadlineAt: Timestamp? = null,
    val exchangeShippedAt: Timestamp? = null,
    val exchangeAutoConfirmAt: Timestamp? = null,
    val exchangeConfirmSource: String? = null, // "CUSTOMER" | "AUTO_TIMEOUT" | "STAFF_RESOLVED"
    val qcOutcome: String? = null, // "PASSED_RESTOCK" | "PASSED_DEFECTIVE" | "FAILED"
    val warehouseQcNote: String? = null,
    val warehouseQcImageUrls: List<String> = emptyList(),
    val inspectedAt: Timestamp? = null,
    val inspectedBy: String? = null,
    val refundAmount: Double = 0.0,
    val refundBankName: String? = null,
    val refundAccountNumber: String? = null,
    val refundAccountHolder: String? = null,
    val refundTransactionRef: String? = null,
    val refundProofUrl: String? = null,
    val bankInfoLocked: Boolean = false,
    val bankErrorNote: String? = null,
    val refundedToBankSnapshot: String? = null,
    val refundSentAt: Timestamp? = null,
    val refundAutoConfirmAt: Timestamp? = null,
    val refundConfirmSource: String? = null, // "CUSTOMER" | "AUTO_TIMEOUT"
    val lastBankReminderAt: Timestamp? = null,
    val disputeReason: String? = null,
    val disputeNote: String? = null,
    val disputedAt: Timestamp? = null,
    val restockedToInventory: Boolean = false,
    val status: String = "PENDING", // PENDING, REJECTED, APPROVED, ITEM_RECEIVED, INSPECTED_PASSED, INSPECTION_FAILED, AWAITING_BANK_INFO, READY_FOR_REFUND, REFUND_SENT, REFUND_DISPUTED, EXCHANGE_SHIPPING, EXCHANGE_DISPUTED, COMPLETED
    val adminNote: String? = null,
    val completedAt: Timestamp? = null,
    val createdAt: Timestamp = Timestamp.now(),
    val updatedAt: Timestamp = Timestamp.now()
)
