package com.example.solesense.repository

import com.example.solesense.model.catalog.Brand
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

class BrandRepository {
    private val db = FirebaseFirestore.getInstance()

    companion object {
        val OFFICIAL_BRAND_ORDER = listOf(
            "nike",
            "adidas",
            "asics",
            "newbalance",
            "converse",
            "puma",
            "reebok"
        )
    }

    /**
     * Lấy danh sách thương hiệu đang hoạt động từ Firestore (chỉ đọc & sắp xếp, không tự ý xóa document ngoài danh sách mặc định).
     */
    suspend fun getActiveBrands(): Result<List<Brand>> {
        return try {
            val snapshot = db.collection("brands")
                .get()
                .await()

            val validBrands = mutableListOf<Brand>()
            val seenNames = mutableSetOf<String>()

            for (doc in snapshot.documents) {
                val brand = doc.toObject(Brand::class.java)?.copy(brandId = doc.id) ?: continue
                val hasValidName = brand.name.isNotBlank() && brand.name.trim() != "."
                if (!hasValidName) continue

                if (brand.status.equals("ACTIVE", ignoreCase = true)) {
                    val normName = brand.name.trim().lowercase()
                    if (seenNames.add(normName)) {
                        validBrands.add(brand)
                    }
                }
            }

            val sorted = validBrands.sortedWith(
                compareBy<Brand> { b ->
                    val idx = OFFICIAL_BRAND_ORDER.indexOf(b.brandId.trim().lowercase())
                    if (idx >= 0) idx else 999
                }.thenBy { it.name.trim().lowercase() }
            )

            Result.success(sorted)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
