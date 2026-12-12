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
import com.example.solesense.utils.UserSessionManager
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Repository quản trị Kiểm kê kho & Báo cáo vận hành 100% Dữ liệu thực (Chỉ dành cho ADMIN).
 *
 * Đặc điểm kiến trúc:
 * 1. Tối ưu hạn ngạch Firebase Spark:
 *    - Cache phiên cho `orders/{oid}/items` theo khóa `(orderId, updatedAt.seconds)` giúp chia sẻ dữ liệu
 *      giữa `AdminDashboardScreen` và `AdminInventoryReportScreen` mà không tốn lượt đọc lặp lại.
 *    - Bỏ qua không tải subcollection `items` cho các đơn `CANCELLED` hoặc `AWAITING_PAYMENT` chưa thu tiền.
 *    - Dùng `Semaphore` giới hạn độ song song an toàn, tuyệt đối KHÔNG gọi `collectionGroup("items")`
 *      (tránh xung đột quyền với `carts/{uid}/items`).
 * 2. Giao dịch Kiểm kê nguyên tử (`commitStocktakeAudit`):
 *    - Bắt buộc `READ-before-WRITE` 100% trên mọi `DocumentReference`.
 *    - Chống xung đột đồng thời (TOCTOU) bằng `AuditConcurrencyConflictException` nếu tồn kho biến thể lệch vừa bị thay đổi bởi đơn hàng mới.
 *    - Tự động tính lại `products.totalStockQuantity` bằng tổng thực tế toàn bộ biến thể anh em (tự chữa lành sai lệch cha-con) và bảo toàn trạng thái `DISABLED`.
 *    - Hỗ trợ chia lô theo ranh giới trọn vẹn `Product` cha (`<= 400 writes/tx`) để không bao giờ vượt trần 500 writes của Firestore.
 */
class AdminReportRepository {

    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    private data class CachedOrderItems(
        val updatedAtSeconds: Long,
        val items: List<OrderItem>
    )

    companion object {
        private const val ORDER_ITEMS_CONCURRENCY = 10
        private const val VARIANTS_CONCURRENCY = 12
        private const val MAX_INVENTORY_LOGS_FETCH = 2500L

        private val orderItemsCache = ConcurrentHashMap<String, CachedOrderItems>()

        fun clearSessionCache() {
            orderItemsCache.clear()
        }
    }

    private fun enforceAdminRole() {
        val currentRole = UserSessionManager.currentUser.value?.role
        if (currentRole != null && !OrderFlowRules.canManageUsers(currentRole)) {
            throw SecurityException("Chỉ Quản trị viên (ADMIN) mới có quyền truy cập Kiểm kê kho & Báo cáo dữ liệu thực!")
        }
    }

    private fun resolveAuthenticatedAdminUid(fallbackAdminUid: String): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: UserSessionManager.getActiveUserId()?.takeIf { it.isNotBlank() }
            ?: fallbackAdminUid.trim()
    }

    /**
     * Tải trọn gói dữ liệu báo cáo & kho một lần duy nhất khi mở màn hình (hoặc bấm Làm mới),
     * cho phép chuyển đổi mượt mà giữa mọi bộ lọc thời gian (`Hôm nay`, `7 ngày`, `30 ngày`, `Tháng này`, `Tất cả`)
     * và các Tab hoàn toàn trên bộ nhớ RAM với 0 lượt đọc Firestore phát sinh thêm.
     */
    suspend fun loadFullReportBundle(forceRefresh: Boolean = false): Result<AdminReportBundle> {
        return try {
            enforceAdminRole()
            if (forceRefresh) {
                clearSessionCache()
            }
            val source = if (forceRefresh) Source.SERVER else Source.DEFAULT

            coroutineScope {
                val productsDeferred = async {
                    val snap = getCollectionWithFallback("products", source)
                    snap.mapNotNull { doc ->
                        doc.toObject(Product::class.java)?.copy(productId = doc.id)
                    }
                }
                val brandsDeferred = async {
                    val snap = getCollectionWithFallback("brands", source)
                    snap.mapNotNull { doc ->
                        doc.toObject(Brand::class.java)?.copy(brandId = doc.id)
                    }
                }
                val categoriesDeferred = async {
                    val snap = getCollectionWithFallback("categories", source)
                    snap.mapNotNull { doc ->
                        doc.toObject(Category::class.java)?.copy(categoryId = doc.id)
                    }
                }
                val ordersDeferred = async {
                    val snap = getCollectionWithFallback("orders", source)
                    snap.mapNotNull { doc ->
                        doc.toObject(Order::class.java)?.copy(orderId = doc.id)
                    }
                }
                val returnsDeferred = async {
                    val snap = getCollectionWithFallback("returnRequests", source)
                    snap.mapNotNull { doc ->
                        doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id)
                    }
                }
                val reviewsDeferred = async {
                    val snap = getCollectionWithFallback("reviews", source)
                    snap.mapNotNull { doc ->
                        doc.toObject(Review::class.java)?.copy(reviewId = doc.id)
                    }
                }
                val logsDeferred = async {
                    // Lưu ý: Collection thực tế trên Firestore & firestore.rules là `inventory_logs` (snake_case)
                    val snap = try {
                        db.collection("inventory_logs")
                            .orderBy("createdAt", Query.Direction.DESCENDING)
                            .limit(MAX_INVENTORY_LOGS_FETCH)
                            .get(source)
                            .await()
                            .documents
                    } catch (_: Exception) {
                        getCollectionWithFallback("inventory_logs", Source.DEFAULT)
                    }
                    snap.mapNotNull { doc ->
                        doc.toObject(InventoryLog::class.java)?.copy(logId = doc.id)
                    }
                }

                val products = productsDeferred.await()
                val orders = ordersDeferred.await()

                val variantsDeferred = async {
                    loadVariantsForProducts(products, source)
                }
                val orderItemsDeferred = async {
                    loadEligibleOrderItems(orders)
                }

                AdminReportBundle(
                    products = products,
                    variantsByProductId = variantsDeferred.await(),
                    brands = brandsDeferred.await(),
                    categories = categoriesDeferred.await(),
                    orders = orders,
                    orderItemsByOrderId = orderItemsDeferred.await(),
                    returnRequests = returnsDeferred.await(),
                    reviews = reviewsDeferred.await(),
                    inventoryLogs = logsDeferred.await(),
                    loadedAtMillis = System.currentTimeMillis()
                )
            }.let { Result.success(it) }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Tính Top sản phẩm bán chạy 100% từ đơn hàng thực tế cho `AdminDashboardScreen` (thay thế số mẫu `Product.totalSoldCount`).
     * Tái sử dụng cache `orderItemsCache` và trả về ngay lập tức với 0 lượt đọc thêm nếu chưa có đơn hàng thực hợp lệ.
     */
    suspend fun fetchRealTopSellingProducts(
        orders: List<Order>,
        products: List<Product>,
        returnRequests: List<ReturnRequest> = emptyList(),
        limit: Int = 3
    ): Result<List<RealTopProductSummary>> {
        return try {
            enforceAdminRole()
            val eligibleOrders = orders.filter { order ->
                order.orderId.isNotBlank() &&
                    AdminReportAnalyticsEngine.hasCollectedMoney(order) &&
                    order.orderStatus.trim().uppercase(Locale.ROOT) != "CANCELLED"
            }
            if (eligibleOrders.isEmpty() || limit <= 0) {
                return Result.success(emptyList())
            }

            val itemsMap = loadEligibleOrderItems(eligibleOrders)
            val topList = AdminReportAnalyticsEngine.computeRealTopSellingProducts(
                orders = eligibleOrders,
                orderItemsByOrderId = itemsMap,
                returnRequests = returnRequests,
                products = products,
                variantsByProductId = emptyMap(),
                rangeMillis = DateRangeMillis(null, null),
                limit = limit
            )
            Result.success(topList)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Chụp cứng tồn kho hệ thống mới nhất trực tiếp từ Server (`Source.SERVER`) để mở phiên kiểm kê thực tế.
     *
     * @param scopeType `"ALL"` | `"BRAND"` | `"CATEGORY"` | `"LOW_STOCK"`
     * @param scopeFilterId `brandId` khi `scopeType == "BRAND"`, hoặc `categoryId` khi `scopeType == "CATEGORY"`
     */
    suspend fun fetchLiveCatalogVariants(
        scopeType: String = "ALL",
        scopeFilterId: String? = null
    ): Result<List<StocktakeEntryInput>> {
        return try {
            enforceAdminRole()
            val normScope = scopeType.trim().uppercase(Locale.ROOT)
            val cleanFilter = scopeFilterId?.trim()?.takeIf { it.isNotBlank() }

            val prodDocs = getCollectionWithFallback("products", Source.SERVER)
            val allProducts = prodDocs.mapNotNull { doc ->
                doc.toObject(Product::class.java)?.copy(productId = doc.id)
            }.filter { prod ->
                when (normScope) {
                    "BRAND" -> cleanFilter == null || prod.brandId.equals(cleanFilter, ignoreCase = true)
                    "CATEGORY" -> cleanFilter == null || prod.categoryId.equals(cleanFilter, ignoreCase = true)
                    "LOW_STOCK" -> prod.status.trim().uppercase(Locale.ROOT) != "DISABLED"
                    else -> true
                }
            }.sortedBy { it.name.lowercase(Locale.ROOT) }

            val variantsMap = loadVariantsForProducts(allProducts, Source.SERVER)
            val entries = mutableListOf<StocktakeEntryInput>()

            for (product in allProducts) {
                val variants = variantsMap[product.productId]
                    .orEmpty()
                    .sortedWith(compareBy<Variant> { it.color }.thenBy { it.size })

                for (variant in variants) {
                    val safeSysStock = variant.stock.coerceAtLeast(0)
                    if (normScope == "LOW_STOCK") {
                        if (variant.status.trim().uppercase(Locale.ROOT) == "DISABLED") continue
                        if (safeSysStock > AdminReportAnalyticsEngine.LOW_STOCK_SKU_THRESHOLD) continue
                    }
                    entries.add(
                        StocktakeEntryInput(
                            productId = product.productId,
                            productName = product.name,
                            brandId = product.brandId,
                            categoryId = product.categoryId,
                            variantId = variant.variantId,
                            sku = variant.sku,
                            color = variant.color,
                            size = variant.size,
                            unitPrice = variant.price,
                            systemStock = safeSysStock,
                            actualStock = safeSysStock,
                            reason = "",
                            variantStatus = variant.status
                        )
                    )
                }
            }

            Result.success(entries)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Chốt phiếu kiểm kê & Tự động cân bằng kho thực tế (Way A) bằng Firestore Transaction:
     * 1. Tuân thủ nghiêm ngặt `READ-before-WRITE` trên toàn bộ `DocumentReference`.
     * 2. Phát hiện xung đột đồng thời (TOCTOU): nếu biến thể đang điều chỉnh vừa bị đơn hàng mới thay đổi tồn kho
     *    và `allowOverwriteConcurrentChange == false`, ném `AuditConcurrencyConflictException` kèm tồn mới nhất để Admin xác nhận lại.
     * 3. Cập nhật `variants.stock = actualStock`, tính lại chính xác `products.totalStockQuantity` bằng tổng thực tế toàn bộ biến thể anh em,
     *    đồng bộ `status` (`ACTIVE`/`OUT_OF_STOCK` nhưng bảo toàn `DISABLED`), và ghi `inventory_logs` với `type = "AUDIT_ADJUSTMENT"`.
     * 4. Tự động chia lô an toàn theo biên giới `Product` cha (`<= 400 writes/transaction`) nếu phiên điều chỉnh vượt quá ~200 SKU cùng lúc.
     */
    suspend fun commitStocktakeAudit(
        scopeType: String,
        scopeLabel: String,
        adminUid: String,
        adminName: String,
        note: String?,
        entries: List<StocktakeEntryInput>,
        scopeFilterId: String? = null,
        autoBalanceStock: Boolean = true,
        allowOverwriteConcurrentChange: Boolean = false
    ): Result<InventoryAudit> {
        return try {
            enforceAdminRole()
            if (entries.isEmpty()) {
                return Result.failure(IllegalArgumentException("Danh sách biến thể kiểm kê không được để trống!"))
            }

            val effectiveAdminUid = resolveAuthenticatedAdminUid(adminUid)
            if (effectiveAdminUid.isBlank()) {
                return Result.failure(IllegalStateException("Không xác định được phiên đăng nhập Quản trị viên (ADMIN)!"))
            }
            val effectiveAdminName = adminName.trim().ifBlank {
                UserSessionManager.currentUser.value?.fullName?.takeIf { it.isNotBlank() } ?: "Quản trị viên"
            }

            val codeDateFmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
            val suffix = Random.nextInt(10, 99)
            val auditCode = "KK-${codeDateFmt.format(Date())}-$suffix"
            val auditRef = db.collection("inventoryAudits").document()

            val entriesByKey = entries.associateBy { "${it.productId}::${it.variantId}" }
            val chunkPlans = AdminReportAnalyticsEngine.planAuditTransactionChunks(
                entries = entries,
                autoBalanceStock = autoBalanceStock,
                maxWritesPerTransaction = AdminReportAnalyticsEngine.DEFAULT_MAX_TX_WRITES
            )

            // Tiền nạp danh sách variantId anh em của các Product có biến thể lệch bên ngoài Transaction
            // (Android Firestore Transaction.get chỉ nhận DocumentReference, không nhận Query)
            val allAffectedProductIds = chunkPlans.flatMap { it.productIds }.distinct()
            val siblingVariantIdsByProduct: Map<String, List<String>> = if (autoBalanceStock && allAffectedProductIds.isNotEmpty()) {
                coroutineScope {
                    val sem = Semaphore(VARIANTS_CONCURRENCY)
                    allAffectedProductIds.map { pid ->
                        async {
                            sem.withPermit {
                                val docs = getSubcollectionWithFallback(pid, "variants", Source.SERVER)
                                val dbIds = docs.map { it.id }
                                val inputIds = entries.filter { it.productId == pid }.map { it.variantId }
                                pid to (dbIds + inputIds).filter { it.isNotBlank() }.distinct()
                            }
                        }
                    }.awaitAll().toMap()
                }
            } else {
                emptyMap()
            }

            // Lưu lại tồn hệ thống thực tế tại thời điểm commit để biên bản phản ánh chuẩn xác 100% với inventory_logs
            val committedLiveSystemStockByKey = ConcurrentHashMap<String, Int>()
            var createdAuditResult: InventoryAudit? = null

            for (chunk in chunkPlans) {
                db.runTransaction { transaction ->
                    val now = Timestamp.now()

                    // =========================================================
                    // PHASE 1: READS ONLY (100% lệnh get chạy trước mọi lệnh write)
                    // =========================================================
                    val productSnaps = chunk.productIds.associateWith { pid ->
                        val pRef = db.collection("products").document(pid)
                        pRef to transaction.get(pRef)
                    }

                    val variantSnapsByProduct = chunk.productIds.associateWith { pid ->
                        val pRef = db.collection("products").document(pid)
                        val vIds = siblingVariantIdsByProduct[pid].orEmpty()
                        vIds.associateWith { vid ->
                            val vRef = pRef.collection("variants").document(vid)
                            vRef to transaction.get(vRef)
                        }
                    }

                    // Kiểm tra xung đột đồng thời (TOCTOU) trên các biến thể có thay đổi tồn kho
                    if (autoBalanceStock && !allowOverwriteConcurrentChange) {
                        val conflicts = mutableListOf<StockConflictItem>()
                        for (pid in chunk.productIds) {
                            val vMap = variantSnapsByProduct[pid].orEmpty()
                            for ((vid, pair) in vMap) {
                                val entry = entriesByKey["$pid::$vid"] ?: continue
                                if (entry.variance == 0) continue
                                val vSnap = pair.second
                                if (!vSnap.exists()) continue
                                val liveStock = (vSnap.getLong("stock")?.toInt() ?: 0).coerceAtLeast(0)
                                if (liveStock != entry.systemStock) {
                                    conflicts.add(
                                        StockConflictItem(
                                            productId = pid,
                                            productName = entry.productName,
                                            variantId = vid,
                                            sku = entry.sku,
                                            color = entry.color,
                                            size = entry.size,
                                            snapshotSystemStock = entry.systemStock,
                                            liveSystemStock = liveStock,
                                            enteredActualStock = entry.safeActualStock
                                        )
                                    )
                                }
                            }
                        }
                        if (conflicts.isNotEmpty()) {
                            val firstSku = conflicts.first()
                            throw AuditConcurrencyConflictException(
                                conflicts = conflicts,
                                message = "Tồn kho của ${conflicts.size} SKU (VD: ${firstSku.productName} - ${firstSku.color}/${firstSku.size}: ${firstSku.snapshotSystemStock} -> ${firstSku.liveSystemStock}) vừa thay đổi do có giao dịch mới. Vui lòng đối chiếu lại trước khi chốt!"
                            )
                        }
                    }

                    // =========================================================
                    // PHASE 2: WRITES ONLY
                    // =========================================================
                    if (autoBalanceStock) {
                        for (pid in chunk.productIds) {
                            val pPair = productSnaps[pid] ?: continue
                            val (pRef, pSnap) = pPair
                            val siblingMap = variantSnapsByProduct[pid].orEmpty()
                            var recalculatedParentTotalStock = 0

                            for ((vid, vPair) in siblingMap) {
                                val (vRef, vSnap) = vPair
                                if (!vSnap.exists()) continue

                                val liveStock = (vSnap.getLong("stock")?.toInt() ?: 0).coerceAtLeast(0)
                                val liveVarStatus = (vSnap.getString("status") ?: "ACTIVE").trim().uppercase(Locale.ROOT)
                                val entry = entriesByKey["$pid::$vid"]

                                if (entry != null) {
                                    committedLiveSystemStockByKey["$pid::$vid"] = liveStock
                                }

                                val targetStock = if (entry != null && entry.variance != 0) {
                                    entry.safeActualStock
                                } else {
                                    liveStock
                                }
                                recalculatedParentTotalStock += targetStock

                                val liveDelta = targetStock - liveStock
                                if (entry != null && liveDelta != 0) {
                                    val nextVarStatus = when {
                                        liveVarStatus == "DISABLED" -> "DISABLED"
                                        targetStock > 0 -> "ACTIVE"
                                        else -> "OUT_OF_STOCK"
                                    }
                                    transaction.update(
                                        vRef,
                                        mapOf(
                                            "stock" to targetStock,
                                            "status" to nextVarStatus,
                                            "updatedAt" to now
                                        )
                                    )

                                    val logRef = db.collection("inventory_logs").document()
                                    val cleanItemReason = entry.reason.trim()
                                    val fullLogReason = if (cleanItemReason.isNotBlank()) {
                                        "[#$auditCode] Kiểm kê kho: $cleanItemReason"
                                    } else {
                                        "[#$auditCode] Cân bằng tồn kho theo biên bản kiểm kê thực tế"
                                    }
                                    val auditLog = InventoryLog(
                                        logId = logRef.id,
                                        variantId = vid,
                                        productId = pid,
                                        type = "AUDIT_ADJUSTMENT",
                                        quantity = liveDelta,
                                        previousStock = liveStock,
                                        newStock = targetStock,
                                        reason = fullLogReason,
                                        createdBy = effectiveAdminUid,
                                        createdAt = now
                                    )
                                    transaction.set(logRef, auditLog)
                                }
                            }

                            if (pSnap.exists()) {
                                val liveParentStatus = (pSnap.getString("status") ?: "ACTIVE").trim().uppercase(Locale.ROOT)
                                val nextParentStatus = when {
                                    liveParentStatus == "DISABLED" -> "DISABLED"
                                    recalculatedParentTotalStock > 0 -> "ACTIVE"
                                    else -> "OUT_OF_STOCK"
                                }
                                transaction.update(
                                    pRef,
                                    mapOf(
                                        "totalStockQuantity" to recalculatedParentTotalStock,
                                        "status" to nextParentStatus,
                                        "updatedAt" to now
                                    )
                                )
                            }
                        }
                    }

                    if (chunk.includesAuditDocWrite) {
                        val normalizedEntries = entries.map { entry ->
                            val liveSys = committedLiveSystemStockByKey["${entry.productId}::${entry.variantId}"]
                                ?: entry.systemStock
                            entry.copy(systemStock = liveSys)
                        }
                        val finalSummary = AdminReportAnalyticsEngine.calculateAuditSummary(normalizedEntries)

                        // Đảm bảo kích thước document luôn nhỏ gọn dưới trần 1MB của Firestore (270 SKU ~ 59KB)
                        val itemsToPersist: List<AuditItemSnapshot> =
                            if (finalSummary.allItems.size <= AdminReportAnalyticsEngine.MAX_AUDIT_SNAPSHOT_ITEMS) {
                                finalSummary.allItems
                            } else {
                                val discrepant = finalSummary.discrepantItems
                                val matched = finalSummary.allItems.filter { it.variance == 0 }
                                (discrepant + matched).take(AdminReportAnalyticsEngine.MAX_AUDIT_SNAPSHOT_ITEMS)
                            }

                        val auditDoc = InventoryAudit(
                            auditId = auditRef.id,
                            auditCode = auditCode,
                            scopeType = scopeType.trim().uppercase(Locale.ROOT).ifBlank { "ALL" },
                            scopeFilterId = scopeFilterId?.trim()?.ifBlank { null },
                            scopeLabel = scopeLabel.trim().ifBlank { "Toàn kho" },
                            autoBalanced = autoBalanceStock,
                            createdBy = effectiveAdminUid,
                            createdByName = effectiveAdminName,
                            totalCheckedVariants = finalSummary.totalChecked,
                            matchedCount = finalSummary.matchedCount,
                            discrepancyCount = finalSummary.discrepancyCount,
                            surplusCount = finalSummary.surplusCount,
                            shortageCount = finalSummary.shortageCount,
                            surplusPairs = finalSummary.surplusPairs,
                            shortagePairs = finalSummary.shortagePairs,
                            totalVarianceQty = finalSummary.totalVarianceQty,
                            totalVarianceValue = finalSummary.totalVarianceValue,
                            note = note?.trim()?.ifBlank { null },
                            items = itemsToPersist,
                            createdAt = now
                        )
                        transaction.set(auditRef, auditDoc)
                        createdAuditResult = auditDoc
                    }
                }.await()
            }

            val committed = createdAuditResult
                ?: throw IllegalStateException("Không thể khởi tạo biên bản kiểm kê kho!")
            Result.success(committed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Tải danh sách lịch sử các biên bản kiểm kê đã chốt (mới nhất xếp trước — mỗi phiếu chỉ tốn đúng 1 Firestore Read).
     */
    suspend fun fetchAuditHistory(limit: Long = 50L): Result<List<InventoryAudit>> {
        return try {
            enforceAdminRole()
            val docs = try {
                db.collection("inventoryAudits")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(limit.coerceIn(1L, 200L))
                    .get()
                    .await()
                    .documents
            } catch (_: Exception) {
                db.collection("inventoryAudits")
                    .get()
                    .await()
                    .documents
            }

            val audits = docs.mapNotNull { doc ->
                doc.toObject(InventoryAudit::class.java)?.copy(auditId = doc.id)
            }.sortedByDescending { it.createdAt.seconds }

            Result.success(audits)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // =========================================================================
    // INTERNAL CONCURRENT LOADERS
    // =========================================================================

    private suspend fun loadVariantsForProducts(
        products: List<Product>,
        source: Source
    ): Map<String, List<Variant>> = coroutineScope {
        if (products.isEmpty()) return@coroutineScope emptyMap()
        val semaphore = Semaphore(VARIANTS_CONCURRENCY)
        products.filter { it.productId.isNotBlank() }.map { product ->
            async {
                semaphore.withPermit {
                    val docs = getSubcollectionWithFallback(product.productId, "variants", source)
                    val variants = docs.mapNotNull { d ->
                        d.toObject(Variant::class.java)?.copy(variantId = d.id)
                    }
                    product.productId to variants
                }
            }
        }.awaitAll().toMap()
    }

    private suspend fun loadEligibleOrderItems(
        orders: List<Order>
    ): Map<String, List<OrderItem>> = coroutineScope {
        val eligibleOrders = orders.filter { order ->
            val st = order.orderStatus.trim().uppercase(Locale.ROOT)
            order.orderId.isNotBlank() && st != "CANCELLED" && st != "AWAITING_PAYMENT"
        }
        if (eligibleOrders.isEmpty()) return@coroutineScope emptyMap()

        val semaphore = Semaphore(ORDER_ITEMS_CONCURRENCY)
        eligibleOrders.map { order ->
            async {
                val updatedSec = order.updatedAt.seconds
                val cached = orderItemsCache[order.orderId]
                if (cached != null && cached.updatedAtSeconds == updatedSec) {
                    order.orderId to cached.items
                } else {
                    semaphore.withPermit {
                        val snap = db.collection("orders")
                            .document(order.orderId)
                            .collection("items")
                            .get()
                            .await()
                        val items = snap.documents.mapNotNull { d ->
                            d.toObject(OrderItem::class.java)?.copy(itemId = d.id)
                        }
                        orderItemsCache[order.orderId] = CachedOrderItems(
                            updatedAtSeconds = updatedSec,
                            items = items
                        )
                        order.orderId to items
                    }
                }
            }
        }.awaitAll().toMap()
    }

    private suspend fun getCollectionWithFallback(
        collectionName: String,
        preferredSource: Source
    ): List<DocumentSnapshot> {
        return try {
            db.collection(collectionName).get(preferredSource).await().documents
        } catch (e: Exception) {
            if (preferredSource == Source.SERVER) {
                db.collection(collectionName).get(Source.DEFAULT).await().documents
            } else {
                throw e
            }
        }
    }

    private suspend fun getSubcollectionWithFallback(
        productId: String,
        subcollectionName: String,
        preferredSource: Source
    ): List<DocumentSnapshot> {
        val ref = db.collection("products").document(productId).collection(subcollectionName)
        return try {
            ref.get(preferredSource).await().documents
        } catch (e: Exception) {
            if (preferredSource == Source.SERVER) {
                ref.get(Source.DEFAULT).await().documents
            } else {
                throw e
            }
        }
    }
}
