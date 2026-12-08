package com.example.solesense.model.catalog

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId

/**
 * Bản ghi bất biến chụp trạng thái kiểm kê thực tế của từng biến thể (SKU) trong phiên kiểm kê kho.
 */
data class AuditItemSnapshot(
    val productId: String = "",
    val productName: String = "",
    val brandId: String = "",
    val categoryId: String = "",
    val variantId: String = "",
    val sku: String = "",
    val color: String = "",
    val size: String = "",
    val unitPrice: Double = 0.0,
    val systemStock: Int = 0,
    val snapshotSystemStock: Int = 0,
    val actualStock: Int = 0,
    val variance: Int = 0,
    val varianceValue: Double = 0.0,
    val reason: String? = null
)

/**
 * Biên bản kiểm kê kho bất biến lưu trên Firestore collection `inventoryAudits/{auditId}`.
 * Chuẩn kế toán - kiểm toán nội bộ: chỉ ADMIN được phép tạo & đọc; khóa hoàn toàn update/delete.
 */
data class InventoryAudit(
    @DocumentId val auditId: String = "",
    val auditCode: String = "",
    val scopeType: String = "ALL", // "ALL" | "BRAND" | "CATEGORY" | "LOW_STOCK"
    val scopeFilterId: String? = null,
    val scopeLabel: String = "Toàn kho",
    val autoBalanced: Boolean = true,
    val createdBy: String = "",
    val createdByName: String = "",
    val totalCheckedVariants: Int = 0,
    val matchedCount: Int = 0,
    val discrepancyCount: Int = 0,
    val surplusCount: Int = 0,
    val shortageCount: Int = 0,
    val surplusPairs: Int = 0,
    val shortagePairs: Int = 0,
    val totalVarianceQty: Int = 0,
    val totalVarianceValue: Double = 0.0,
    val note: String? = null,
    val items: List<AuditItemSnapshot> = emptyList(),
    val createdAt: Timestamp = Timestamp.now()
)
