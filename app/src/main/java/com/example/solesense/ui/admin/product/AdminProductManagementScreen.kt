package com.example.solesense.ui.admin.product

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.solesense.data.repository.ProductRepository
import com.example.solesense.model.catalog.Brand
import com.example.solesense.model.catalog.Category
import com.example.solesense.model.catalog.Product
import com.example.solesense.model.catalog.Variant
import com.example.solesense.repository.BrandRepository
import com.example.solesense.repository.CategoryRepository
import com.example.solesense.ui.components.DualModeImagePicker
import com.example.solesense.ui.components.ImageInputMode
import com.example.solesense.ui.components.rememberDualModeImageState
import com.example.solesense.utils.DatabaseSeeder
import com.google.firebase.Timestamp
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

private val FALLBACK_BRANDS = listOf(
    Brand(brandId = "nike", name = "Nike"),
    Brand(brandId = "adidas", name = "Adidas"),
    Brand(brandId = "asics", name = "Asics"),
    Brand(brandId = "newbalance", name = "New Balance"),
    Brand(brandId = "converse", name = "Converse"),
    Brand(brandId = "puma", name = "Puma"),
    Brand(brandId = "reebok", name = "Reebok")
)

private val FALLBACK_CATEGORIES = listOf(
    Category(categoryId = "running", name = "Giày Chạy Bộ"),
    Category(categoryId = "lifestyle", name = "Giày Thời Trang"),
    Category(categoryId = "basketball", name = "Giày Bóng Rổ"),
    Category(categoryId = "training", name = "Giày Tập Luyện")
)

private val QUICK_STOCK_PRESETS = listOf(1, 5, 10, 20)

private val QUICK_STOCK_REASONS = listOf(
    "Nhập bổ sung lô hàng",
    "Kiểm kê thực tế",
    "Hàng lỗi / hư hỏng"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdminProductManagementScreen(
    adminUid: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val productRepository = remember { ProductRepository() }
    val brandRepository = remember { BrandRepository() }
    val categoryRepository = remember { CategoryRepository() }
    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }

    var products by remember { mutableStateOf<List<Product>>(emptyList()) }
    var brands by remember { mutableStateOf<List<Brand>>(FALLBACK_BRANDS) }
    var categories by remember { mutableStateOf<List<Category>>(FALLBACK_CATEGORIES) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedStatusFilter by remember { mutableStateOf("ALL") } // ALL, ACTIVE, LOW_STOCK, OUT_OF_STOCK, DISABLED

    var editingProduct by remember { mutableStateOf<Product?>(null) }
    var isCreatingNewProduct by remember { mutableStateOf(false) }
    var managingVariantsForProduct by remember { mutableStateOf<Product?>(null) }
    var productPendingToggleStatus by remember { mutableStateOf<Product?>(null) }
    var isTogglingStatus by remember { mutableStateOf(false) }
    var isSeedingCatalog by remember { mutableStateOf(false) }

    fun refreshProducts() {
        scope.launch {
            isLoading = true
            productRepository.getAllProductsForAdmin().onSuccess { list ->
                products = list
            }.onFailure { e ->
                Toast.makeText(context, "Lỗi tải danh sách sản phẩm: ${e.message}", Toast.LENGTH_SHORT).show()
            }
            isLoading = false
        }
    }

    fun triggerCatalogSync() {
        if (isSeedingCatalog) return
        scope.launch {
            isSeedingCatalog = true
            val report = DatabaseSeeder().seedCatalogWithReport(forceOverwrite = false)
            Toast.makeText(
                context,
                report.message.ifBlank {
                    if (report.success) "Đã đồng bộ dữ liệu giày thành công!" else "Không thể đồng bộ dữ liệu mẫu"
                },
                Toast.LENGTH_LONG
            ).show()
            if (report.success) {
                productRepository.getAllProductsForAdmin().onSuccess { list ->
                    products = list
                }
            }
            isSeedingCatalog = false
        }
    }

    LaunchedEffect(Unit) {
        refreshProducts()
        brandRepository.getActiveBrands().onSuccess { fetched ->
            if (fetched.isNotEmpty()) brands = fetched
        }
        categoryRepository.getActiveCategories().onSuccess { fetched ->
            if (fetched.isNotEmpty()) categories = fetched
        }
    }

    val brandMap = remember(brands) { brands.associateBy { it.brandId.lowercase() } }
    val categoryMap = remember(categories) { categories.associateBy { it.categoryId.lowercase() } }

    // Đảm bảo nút Back hệ thống đóng các hộp thoại/sheet con trước, sau đó quay về Bảng điều khiển Admin
    BackHandler {
        when {
            productPendingToggleStatus != null -> {
                if (!isTogglingStatus) productPendingToggleStatus = null
            }
            managingVariantsForProduct != null -> {
                managingVariantsForProduct = null
                refreshProducts()
            }
            isCreatingNewProduct || editingProduct != null -> {
                isCreatingNewProduct = false
                editingProduct = null
            }
            else -> onBackClick()
        }
    }

    val statusTabs = listOf(
        "ALL" to "Tất cả (${products.size})",
        "ACTIVE" to "Đang bán",
        "LOW_STOCK" to "Sắp hết (≤10)",
        "OUT_OF_STOCK" to "Hết hàng",
        "DISABLED" to "Đã ẩn"
    )

    val filteredProducts = remember(products, searchQuery, selectedStatusFilter, brandMap, categoryMap) {
        val q = searchQuery.trim().lowercase()
        products.filter { p ->
            val brandName = brandMap[p.brandId.lowercase()]?.name.orEmpty().lowercase()
            val catName = categoryMap[p.categoryId.lowercase()]?.name.orEmpty().lowercase()
            val matchQuery = q.isEmpty() ||
                    p.name.lowercase().contains(q) ||
                    p.productId.lowercase().contains(q) ||
                    p.brandId.lowercase().contains(q) ||
                    p.categoryId.lowercase().contains(q) ||
                    brandName.contains(q) ||
                    catName.contains(q)
            val st = p.status.uppercase()
            val matchStatus = when (selectedStatusFilter) {
                "ACTIVE" -> st == "ACTIVE" && p.totalStockQuantity > 0
                "LOW_STOCK" -> st != "DISABLED" && p.totalStockQuantity in 1..10
                "OUT_OF_STOCK" -> st == "OUT_OF_STOCK" || (st != "DISABLED" && p.totalStockQuantity <= 0)
                "DISABLED" -> st == "DISABLED"
                else -> true
            }
            matchQuery && matchStatus
        }
    }

    Scaffold(
        containerColor = Color(0xFFF6F7FB),
        topBar = {
            Surface(color = Color.White, shadowElevation = 1.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        IconButton(onClick = onBackClick, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sản phẩm & tồn kho",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.5.sp
                                ),
                                color = Color(0xFF111827),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${products.size} mẫu giày đang quản lý",
                                fontSize = 11.5.sp,
                                color = Color(0xFF6B7280),
                                maxLines = 1
                            )
                        }
                    }

                    Button(
                        onClick = {
                            editingProduct = null
                            isCreatingNewProduct = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Thêm SP",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        },
        modifier = modifier
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Tìm theo tên giày, mã SP, thương hiệu...", fontSize = 13.sp, maxLines = 1) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Xóa tìm kiếm", modifier = Modifier.size(18.dp))
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(statusTabs) { (code, label) ->
                    val isSel = selectedStatusFilter == code
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isSel) Color(0xFF111827) else Color.White,
                        border = BorderStroke(1.dp, if (isSel) Color(0xFF111827) else Color(0xFFE5E7EB)),
                        modifier = Modifier.clickable { selectedStatusFilter = code }
                    ) {
                        Text(
                            text = label,
                            color = if (isSel) Color.White else Color(0xFF4B5563),
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFFEEF2FF),
                        border = BorderStroke(1.dp, Color(0xFFC7D2FE)),
                        modifier = Modifier.clickable(enabled = !isSeedingCatalog) { triggerCatalogSync() }
                    ) {
                        Text(
                            text = if (isSeedingCatalog) "Đang nạp..." else "Đồng bộ ${DatabaseSeeder.EXPECTED_CATALOG_COUNT} mẫu",
                            color = Color(0xFF3730A3),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            if (!isLoading && products.size < DatabaseSeeder.EXPECTED_CATALOG_COUNT) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFF0FDF4),
                    border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp)
                        .clickable(enabled = !isSeedingCatalog) { triggerCatalogSync() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Kho hiện có ${products.size}/${DatabaseSeeder.EXPECTED_CATALOG_COUNT} mẫu giày chuẩn",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color(0xFF166534)
                            )
                            Text(
                                text = "Chạm để tự động đổ thêm ${DatabaseSeeder.EXPECTED_CATALOG_COUNT - products.size} mẫu giày mới & biến thể lên Firestore (không ghi đè đơn cũ).",
                                fontSize = 11.5.sp,
                                color = Color(0xFF15803D)
                            )
                        }
                        if (isSeedingCatalog) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF166534)
                            )
                        } else {
                            Text(
                                text = "Nạp ngay",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp,
                                color = Color(0xFF166534)
                            )
                        }
                    }
                }
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFF111827))
                }
            } else if (filteredProducts.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Không tìm thấy sản phẩm nào phù hợp", color = Color.Gray)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredProducts, key = { it.productId }) { product ->
                        val isDisabled = product.status.uppercase() == "DISABLED"
                        val isOut = product.totalStockQuantity <= 0 || product.status.uppercase() == "OUT_OF_STOCK"
                        val (badgeLabel, badgeBg, badgeTextCol) = when {
                            isDisabled -> Triple("ĐÃ ẨN", Color(0xFFF3F4F6), Color(0xFF6B7280))
                            isOut -> Triple("HẾT HÀNG", Color(0xFFFEE2E2), Color(0xFFDC2626))
                            product.totalStockQuantity <= 10 -> Triple("SẮP HẾT (${product.totalStockQuantity})", Color(0xFFFEF3C7), Color(0xFFD97706))
                            else -> Triple("ĐANG BÁN (${product.totalStockQuantity})", Color(0xFFDCFCE7), Color(0xFF15803D))
                        }

                        val brandLabel = brandMap[product.brandId.lowercase()]?.name
                            ?: product.brandId.uppercase()
                        val categoryLabel = categoryMap[product.categoryId.lowercase()]?.name
                            ?: product.categoryId

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                // Hàng 1 (full width): Thương hiệu • Danh mục + Badge trạng thái gọn gàng không bị cắt chữ
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "$brandLabel • $categoryLabel",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF6B7280),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(badgeBg)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = badgeLabel,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = badgeTextCol,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xFFF3F4F6)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AsyncImage(
                                            model = product.imageUrls.firstOrNull() ?: "",
                                            contentDescription = product.name,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(6.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = product.name,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 15.sp,
                                            lineHeight = 19.sp,
                                            color = Color(0xFF111827),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        val salePrice = product.salePrice
                                        if (salePrice != null && salePrice > 0.0 && salePrice < product.basePrice) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = "Giá bán: ${numFormat.format(salePrice.toLong())}\u00A0₫",
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFFE53935),
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.align(Alignment.CenterVertically)
                                                )
                                                Text(
                                                    text = "${numFormat.format(product.basePrice.toLong())}\u00A0₫",
                                                    fontSize = 11.5.sp,
                                                    color = Color(0xFF9CA3AF),
                                                    textDecoration = TextDecoration.LineThrough,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.align(Alignment.CenterVertically)
                                                )
                                            }
                                        } else {
                                            Text(
                                                text = "Giá bán: ${numFormat.format(product.basePrice.toLong())}\u00A0₫",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFE53935),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }

                                        Text(
                                            text = "Kho: ${product.totalStockQuantity}\u00A0đôi • Đã bán: ${product.totalSoldCount}",
                                            fontSize = 12.sp,
                                            color = Color(0xFF4B5563),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                HorizontalDivider(color = Color(0xFFF3F4F6))
                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Button(
                                        onClick = { managingVariantsForProduct = product },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(1.38f)
                                            .heightIn(min = 36.dp)
                                    ) {
                                        Text(
                                            text = "Biến thể & Kho",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            editingProduct = product
                                            isCreatingNewProduct = false
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(0.78f)
                                            .heightIn(min = 36.dp)
                                    ) {
                                        Text(
                                            text = "Sửa SP",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = { productPendingToggleStatus = product },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, if (isDisabled) Color(0xFF16A34A) else Color(0xFFDC2626)),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = if (isDisabled) Color(0xFF16A34A) else Color(0xFFDC2626)
                                        ),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(0.84f)
                                            .heightIn(min = 36.dp)
                                    ) {
                                        Text(
                                            text = if (isDisabled) "Hiện SP" else "Ẩn SP",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // Hộp thoại xác nhận Ẩn SP / Mở bán
    // =========================================================================
    productPendingToggleStatus?.let { target ->
        val isCurrentlyDisabled = target.status.uppercase() == "DISABLED"
        val nextActionLabel = if (isCurrentlyDisabled) "Mở bán lại" else "Ẩn sản phẩm"
        AlertDialog(
            onDismissRequest = { if (!isTogglingStatus) productPendingToggleStatus = null },
            containerColor = Color.White,
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (isCurrentlyDisabled) Color(0xFF16A34A) else Color(0xFFDC2626)
                )
            },
            title = {
                Text(
                    text = if (isCurrentlyDisabled) "Xác nhận mở bán sản phẩm?" else "Xác nhận ẩn sản phẩm?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Sản phẩm: ${target.name}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color(0xFF111827)
                    )
                    Text(
                        text = if (isCurrentlyDisabled) {
                            "Sản phẩm sẽ được hiển thị trở lại với khách hàng (trạng thái mới: ${if (target.totalStockQuantity > 0) "ĐANG BÁN" else "HẾT HÀNG"} — tồn kho: ${target.totalStockQuantity} đôi)."
                        } else {
                            "Sản phẩm sẽ chuyển sang trạng thái ĐÃ ẨN và không còn xuất hiện trên gian hàng của khách."
                        },
                        fontSize = 13.sp,
                        color = Color(0xFF4B5563)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isTogglingStatus = true
                            productRepository.toggleProductStatus(
                                productId = target.productId,
                                currentStatus = target.status,
                                totalStock = target.totalStockQuantity
                            ).onSuccess { newSt ->
                                val statusText = when (newSt.uppercase()) {
                                    "DISABLED" -> "Đã ẩn"
                                    "OUT_OF_STOCK" -> "Hết hàng"
                                    else -> "Đang bán"
                                }
                                Toast.makeText(
                                    context,
                                    "Đã chuyển ${target.name} sang trạng thái $statusText",
                                    Toast.LENGTH_SHORT
                                ).show()
                                productPendingToggleStatus = null
                                refreshProducts()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    "Lỗi đổi trạng thái: ${err.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            isTogglingStatus = false
                        }
                    },
                    enabled = !isTogglingStatus,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCurrentlyDisabled) Color(0xFF16A34A) else Color(0xFFDC2626)
                    )
                ) {
                    Text(
                        text = if (isTogglingStatus) "Đang xử lý..." else nextActionLabel,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { productPendingToggleStatus = null },
                    enabled = !isTogglingStatus
                ) {
                    Text("Hủy", color = Color(0xFF6B7280))
                }
            }
        )
    }

    // =========================================================================
    // ẢNH 6: Dialog Thêm mới hoặc Chỉnh sửa Sản phẩm (rộng rãi + Dropdown + XOR Image + Confirm)
    // =========================================================================
    if (isCreatingNewProduct || editingProduct != null) {
        AddOrEditProductDialog(
            current = editingProduct,
            brands = brands,
            categories = categories,
            numFormat = numFormat,
            productRepository = productRepository,
            onDismiss = {
                isCreatingNewProduct = false
                editingProduct = null
            },
            onSaved = { savedName ->
                Toast.makeText(context, "Đã lưu sản phẩm $savedName!", Toast.LENGTH_SHORT).show()
                isCreatingNewProduct = false
                editingProduct = null
                refreshProducts()
            }
        )
    }

    // =========================================================================
    // ẢNH 4, 5 & 10: BottomSheet Quản lý Biến thể & Nhập/Xuất Tồn kho
    // =========================================================================
    managingVariantsForProduct?.let { targetProd ->
        VariantAndStockManagementBottomSheet(
            targetProd = targetProd,
            adminUid = adminUid,
            productRepository = productRepository,
            onDismiss = {
                managingVariantsForProduct = null
                refreshProducts()
            },
            onProductMutated = { refreshProducts() }
        )
    }
}

// =============================================================================
// ẢNH 6: Add / Edit Product Dialog
// =============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddOrEditProductDialog(
    current: Product?,
    brands: List<Brand>,
    categories: List<Category>,
    numFormat: NumberFormat,
    productRepository: ProductRepository,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val brandOptions = remember(brands, current) {
        val base = brands.ifEmpty { FALLBACK_BRANDS }.toMutableList()
        val existingId = current?.brandId?.trim()?.lowercase().orEmpty()
        if (existingId.isNotBlank() && base.none { it.brandId.equals(existingId, ignoreCase = true) }) {
            base.add(Brand(brandId = existingId, name = existingId.replaceFirstChar { it.uppercase() }))
        }
        base
    }

    val categoryOptions = remember(categories, current) {
        val base = categories.ifEmpty { FALLBACK_CATEGORIES }.toMutableList()
        val existingId = current?.categoryId?.trim()?.lowercase().orEmpty()
        if (existingId.isNotBlank() && base.none { it.categoryId.equals(existingId, ignoreCase = true) }) {
            base.add(Category(categoryId = existingId, name = existingId.replaceFirstChar { it.uppercase() }))
        }
        base
    }

    var name by remember(current) { mutableStateOf(current?.name ?: "") }
    var selectedBrandId by remember(current, brandOptions) {
        mutableStateOf(
            current?.brandId?.trim()?.lowercase()?.ifBlank { null }
                ?: brandOptions.firstOrNull()?.brandId
                ?: "nike"
        )
    }
    var selectedCategoryId by remember(current, categoryOptions) {
        mutableStateOf(
            current?.categoryId?.trim()?.lowercase()?.ifBlank { null }
                ?: categoryOptions.firstOrNull()?.categoryId
                ?: "running"
        )
    }
    var brandDropdownExpanded by remember { mutableStateOf(false) }
    var categoryDropdownExpanded by remember { mutableStateOf(false) }

    var basePriceStr by remember(current) {
        mutableStateOf(current?.basePrice?.toLong()?.takeIf { it > 0 }?.toString() ?: "2500000")
    }
    var salePriceStr by remember(current) {
        mutableStateOf(current?.salePrice?.toLong()?.takeIf { it > 0 }?.toString() ?: "")
    }
    var description by remember(current) { mutableStateOf(current?.description ?: "") }

    val existingImageUrl = current?.imageUrls?.firstOrNull().orEmpty()
    val productImageState = rememberDualModeImageState(
        key = current?.productId ?: "new_product",
        initialMode = if (existingImageUrl.isNotBlank()) ImageInputMode.DIRECT_URL else ImageInputMode.DEVICE_UPLOAD,
        initialDirectUrl = existingImageUrl
    )

    var showSaveConfirm by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    val selectedBrandObj = brandOptions.find { it.brandId.equals(selectedBrandId, ignoreCase = true) }
    val selectedCategoryObj = categoryOptions.find { it.categoryId.equals(selectedCategoryId, ignoreCase = true) }

    val brandDisplayText = selectedBrandObj?.let { "${it.name} (${it.brandId})" } ?: selectedBrandId
    val categoryDisplayText = selectedCategoryObj?.let { "${it.name} (${it.categoryId})" } ?: selectedCategoryId

    val parsedBasePrice = basePriceStr.trim().toLongOrNull()
    val parsedSalePrice = salePriceStr.trim().toLongOrNull()
    val isSalePriceInvalid = salePriceStr.isNotBlank() && (
        parsedSalePrice == null ||
            parsedSalePrice <= 0L ||
            (parsedBasePrice != null && parsedSalePrice >= parsedBasePrice)
        )

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color.White,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(vertical = 12.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 10.dp, top = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (current == null) "Thêm sản phẩm mới" else "Chỉnh sửa sản phẩm",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            color = Color(0xFF111827)
                        )
                        Text(
                            text = "Chọn thương hiệu, danh mục chuẩn & ảnh sản phẩm",
                            fontSize = 12.sp,
                            color = Color(0xFF6B7280)
                        )
                    }
                    IconButton(
                        onClick = { if (!isSaving) onDismiss() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                HorizontalDivider(color = Color(0xFFF3F4F6))

                // Form cuộn mượt với khoảng đệm trên/dưới rộng rãi, không bị sát mép header
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Tên mẫu giày *", maxLines = 1) },
                        placeholder = { Text("VD: Nike Air Zoom Pegasus 41", fontSize = 13.sp) },
                        singleLine = true,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Dropdown Thương hiệu (ExposedDropdownMenuBox từ BrandRepository)
                    ExposedDropdownMenuBox(
                        expanded = brandDropdownExpanded,
                        onExpandedChange = { if (!isSaving) brandDropdownExpanded = !brandDropdownExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = brandDisplayText,
                            onValueChange = {},
                            readOnly = true,
                            enabled = !isSaving,
                            label = { Text("Thương hiệu *", maxLines = 1) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = brandDropdownExpanded)
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color.White
                            ),
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !isSaving)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = brandDropdownExpanded,
                            onDismissRequest = { brandDropdownExpanded = false },
                            containerColor = Color.White
                        ) {
                            brandOptions.forEach { brand ->
                                val isSelected = brand.brandId.equals(selectedBrandId, ignoreCase = true)
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${brand.name} (${brand.brandId})",
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                color = Color(0xFF111827)
                                            )
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = Color(0xFF111827),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        selectedBrandId = brand.brandId.lowercase()
                                        brandDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Dropdown Danh mục (ExposedDropdownMenuBox từ CategoryRepository)
                    ExposedDropdownMenuBox(
                        expanded = categoryDropdownExpanded,
                        onExpandedChange = { if (!isSaving) categoryDropdownExpanded = !categoryDropdownExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = categoryDisplayText,
                            onValueChange = {},
                            readOnly = true,
                            enabled = !isSaving,
                            label = { Text("Danh mục *", maxLines = 1) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryDropdownExpanded)
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color.White
                            ),
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !isSaving)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = categoryDropdownExpanded,
                            onDismissRequest = { categoryDropdownExpanded = false },
                            containerColor = Color.White
                        ) {
                            categoryOptions.forEach { cat ->
                                val isSelected = cat.categoryId.equals(selectedCategoryId, ignoreCase = true)
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${cat.name} (${cat.categoryId})",
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                color = Color(0xFF111827)
                                            )
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = Color(0xFF111827),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        selectedCategoryId = cat.categoryId.lowercase()
                                        categoryDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Giá gốc (full width để label không bao giờ bị gãy 2 dòng + xem trước VNĐ)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = basePriceStr,
                            onValueChange = { input -> basePriceStr = input.filter { it.isDigit() } },
                            label = { Text("Giá gốc (VNĐ) *", maxLines = 1) },
                            placeholder = { Text("VD: 2500000") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = !isSaving,
                            isError = basePriceStr.isNotBlank() && (parsedBasePrice == null || parsedBasePrice <= 0L),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (parsedBasePrice != null && parsedBasePrice > 0L) {
                            Text(
                                text = "Hiển thị: ${numFormat.format(parsedBasePrice)} ₫",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF15803D),
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }

                    // Giá khuyến mãi (full width + kiểm tra salePrice < basePrice)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = salePriceStr,
                            onValueChange = { input -> salePriceStr = input.filter { it.isDigit() } },
                            label = { Text("Giá khuyến mãi (VNĐ - tùy chọn)", maxLines = 1) },
                            placeholder = { Text("Để trống nếu không giảm giá") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            enabled = !isSaving,
                            isError = isSalePriceInvalid,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        when {
                            isSalePriceInvalid -> {
                                Text(
                                    text = "Giá khuyến mãi phải lớn hơn 0 và nhỏ hơn giá gốc!",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFDC2626),
                                    modifier = Modifier.padding(start = 4.dp)
                                )
                            }
                            parsedSalePrice != null && parsedSalePrice > 0L && parsedBasePrice != null && parsedBasePrice > 0L -> {
                                val discountPct = (((parsedBasePrice - parsedSalePrice) * 100) / parsedBasePrice).toInt()
                                Text(
                                    text = "Hiển thị: ${numFormat.format(parsedSalePrice)} ₫ (Giảm $discountPct%)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFE53935),
                                    modifier = Modifier.padding(start = 4.dp)
                                )
                            }
                        }
                    }

                    // Ảnh đại diện sản phẩm: DualModeImagePicker (Chọn từ máy HOẶC nhập link trực tiếp)
                    DualModeImagePicker(
                        state = productImageState,
                        label = "Ảnh đại diện sản phẩm",
                        filePrefix = "product",
                        helperText = "Chỉ chọn 1 trong 2 nguồn: Chọn ảnh từ thiết bị HOẶC nhập link ảnh trực tiếp.",
                        enabled = !isSaving
                    )

                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Mô tả chi tiết", maxLines = 1) },
                        placeholder = { Text("Chất liệu, công nghệ đệm, phong cách phối đồ...") },
                        minLines = 3,
                        maxLines = 5,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider(color = Color(0xFFF3F4F6))

                // Footer buttons cố định — cân đối tỷ lệ và padding để không bao giờ bị cắt chữ
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (!isSaving) onDismiss() },
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 46.dp)
                    ) {
                        Text(
                            text = "Hủy",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Button(
                        onClick = {
                            val cleanName = name.trim()
                            val baseP = parsedBasePrice?.toDouble() ?: 0.0
                            val saleP = parsedSalePrice?.toDouble()
                            if (cleanName.isBlank() || baseP <= 0.0) {
                                Toast.makeText(context, "Vui lòng nhập Tên sản phẩm và Giá gốc > 0", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            if (salePriceStr.isNotBlank() && (saleP == null || saleP <= 0.0 || saleP >= baseP)) {
                                Toast.makeText(context, "Giá khuyến mãi phải nhỏ hơn giá gốc!", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val imageErr = productImageState.validateBeforeConfirm(
                                required = current != null && existingImageUrl.isNotBlank()
                            )
                            if (imageErr != null) {
                                Toast.makeText(context, imageErr, Toast.LENGTH_LONG).show()
                                return@Button
                            }
                            showSaveConfirm = true
                        },
                        enabled = !isSaving && !productImageState.isUploading,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1.65f)
                            .heightIn(min = 46.dp)
                    ) {
                        Text(
                            text = if (isSaving) "Đang lưu..." else if (current == null) "Thêm sản phẩm" else "Cập nhật SP",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    // Hộp thoại xác nhận bắt buộc trước khi lưu/cập nhật sản phẩm
    if (showSaveConfirm) {
        val baseVal = parsedBasePrice ?: 0L
        val saleVal = parsedSalePrice
        AlertDialog(
            onDismissRequest = { if (!isSaving) showSaveConfirm = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = if (current == null) "Xác nhận thêm sản phẩm mới?" else "Xác nhận cập nhật sản phẩm?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConfirmInfoRow("Tên sản phẩm", name.trim())
                    ConfirmInfoRow("Thương hiệu", brandDisplayText)
                    ConfirmInfoRow("Danh mục", categoryDisplayText)
                    ConfirmInfoRow("Giá gốc", "${numFormat.format(baseVal)} ₫")
                    ConfirmInfoRow(
                        "Giá khuyến mãi",
                        if (saleVal != null && saleVal > 0L) "${numFormat.format(saleVal)} ₫" else "Không áp dụng"
                    )
                    ConfirmInfoRow(
                        "Nguồn ảnh",
                        productImageState.describeSourceForConfirmation("Chưa chọn ảnh")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isSaving = true
                            val imageRes = productImageState.resolveFinalImageUrl(
                                context = context,
                                filePrefix = "product"
                            )
                            val resolvedUrl = imageRes.getOrElse { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Lỗi xử lý ảnh sản phẩm",
                                    Toast.LENGTH_LONG
                                ).show()
                                isSaving = false
                                showSaveConfirm = false
                                return@launch
                            }

                            val finalImageList = when {
                                resolvedUrl.isNotBlank() -> {
                                    // Giữ các ảnh phụ (nếu có) khi sửa mà URL ảnh chính không đổi, ngược lại đặt ảnh mới lên đầu
                                    val extra = current?.imageUrls?.drop(1).orEmpty()
                                        .filterNot { it == resolvedUrl }
                                    listOf(resolvedUrl) + extra
                                }
                                else -> emptyList()
                            }

                            val prodToSave = (current ?: Product()).copy(
                                name = name.trim(),
                                brandId = selectedBrandId.trim().lowercase(),
                                categoryId = selectedCategoryId.trim().lowercase(),
                                basePrice = baseVal.toDouble(),
                                salePrice = saleVal?.toDouble(),
                                description = description.trim(),
                                imageUrls = finalImageList,
                                status = current?.status ?: "ACTIVE",
                                createdAt = current?.createdAt ?: Timestamp.now()
                            )

                            productRepository.saveOrUpdateProduct(prodToSave).onSuccess { saved ->
                                showSaveConfirm = false
                                onSaved(saved.name)
                            }.onFailure { e ->
                                Toast.makeText(context, "Lỗi lưu sản phẩm: ${e.message}", Toast.LENGTH_LONG).show()
                                showSaveConfirm = false
                            }
                            isSaving = false
                        }
                    },
                    enabled = !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827))
                ) {
                    Text(
                        text = if (isSaving) "Đang lưu..." else "Xác nhận lưu",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSaveConfirm = false },
                    enabled = !isSaving
                ) {
                    Text("Quay lại", color = Color(0xFF6B7280))
                }
            }
        )
    }
}

// =============================================================================
// ẢNH 4, 5 & 10: Variant & Stock BottomSheet (Full-Height + Safe Insets + Redesigned Forms + Confirmations)
// =============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VariantAndStockManagementBottomSheet(
    targetProd: Product,
    adminUid: String,
    productRepository: ProductRepository,
    onDismiss: () -> Unit,
    onProductMutated: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    var variants by remember(targetProd.productId) { mutableStateOf<List<Variant>>(emptyList()) }
    var isLoadingVariants by remember { mutableStateOf(true) }

    // Trạng thái điều chỉnh kho (Ảnh 4 & 5)
    var selectedVariantForStock by remember { mutableStateOf<Variant?>(null) }
    var isStockInMode by remember { mutableStateOf(true) } // true = + Nhập kho, false = - Xuất/Giảm kho
    var stockQtyInput by remember { mutableStateOf("10") }
    var stockReasonInput by remember { mutableStateOf(QUICK_STOCK_REASONS[0]) }
    var showStockConfirmDialog by remember { mutableStateOf(false) }
    var isCommittingStock by remember { mutableStateOf(false) }

    // Trạng thái thêm biến thể mới (Ảnh 10)
    var isAddingVariant by remember { mutableStateOf(false) }
    var newVarColor by remember { mutableStateOf("Trắng") }
    var newVarSize by remember { mutableStateOf("41") }
    var newVarSku by remember { mutableStateOf("") }
    var newVarStock by remember { mutableStateOf("15") }
    val variantImageState = rememberDualModeImageState(
        key = "variant_form_${targetProd.productId}",
        initialMode = ImageInputMode.DEVICE_UPLOAD
    )
    var showAddVariantConfirmDialog by remember { mutableStateOf(false) }
    var isSavingVariant by remember { mutableStateOf(false) }

    fun loadVariants() {
        scope.launch {
            isLoadingVariants = true
            productRepository.getVariantsByProductId(targetProd.productId).onSuccess { list ->
                variants = list.sortedWith(compareBy({ it.color }, { it.size }))
            }.onFailure { err ->
                Toast.makeText(context, "Lỗi tải biến thể: ${err.message}", Toast.LENGTH_SHORT).show()
            }
            isLoadingVariants = false
        }
    }

    LaunchedEffect(targetProd.productId) {
        loadVariants()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        // Nút Back hệ thống đóng form nhập/xuất hoặc form thêm biến thể trước, sau đó đóng Sheet về danh sách sản phẩm
        BackHandler {
            when {
                isCommittingStock || isSavingVariant -> Unit
                showStockConfirmDialog -> showStockConfirmDialog = false
                showAddVariantConfirmDialog -> showAddVariantConfirmDialog = false
                selectedVariantForStock != null -> selectedVariantForStock = null
                isAddingVariant -> isAddingVariant = false
                else -> onDismiss()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Header cố định trên cùng của BottomSheet
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(
                        text = "Biến thể & Kho: ${targetProd.name}",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.5.sp,
                        color = Color(0xFF111827),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Mọi thao tác nhập/xuất đều được lưu lịch sử kho & đồng bộ tổng tồn kho",
                        fontSize = 11.5.sp,
                        color = Color(0xFF6B7280)
                    )
                }

                Button(
                    onClick = {
                        isAddingVariant = !isAddingVariant
                        if (isAddingVariant) {
                            selectedVariantForStock = null
                            scope.launch { listState.animateScrollToItem(0) }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isAddingVariant) Color(0xFF6B7280) else Color(0xFF1E88E5)
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 36.dp)
                ) {
                    Text(
                        text = if (isAddingVariant) "Đóng form" else "+ Thêm size/màu",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = Color(0xFFF3F4F6))

            // Nội dung cuộn 1 cấp mượt mà, không bị che bởi Navigation Bar hay bàn phím
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // -------------------------------------------------------------
                // ẢNH 10: Form thêm biến thể mới (2 hàng rộng rãi + DualModeImagePicker)
                // -------------------------------------------------------------
                if (isAddingVariant) {
                    item(key = "add_variant_card") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFFF8FAFC),
                            border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Thêm biến thể mới (chống trùng màu + size)",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                    color = Color(0xFF111827)
                                )

                                // Hàng 1: Màu sắc * + Size (EU) *
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = newVarColor,
                                        onValueChange = { newVarColor = it },
                                        label = { Text("Màu sắc *", maxLines = 1) },
                                        placeholder = { Text("VD: Đen, Trắng") },
                                        singleLine = true,
                                        enabled = !isSavingVariant,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = Color.White,
                                            unfocusedContainerColor = Color.White
                                        ),
                                        modifier = Modifier.weight(1.25f)
                                    )
                                    OutlinedTextField(
                                        value = newVarSize,
                                        onValueChange = { newVarSize = it },
                                        label = { Text("Size (EU) *", maxLines = 1) },
                                        placeholder = { Text("VD: 41") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        enabled = !isSavingVariant,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = Color.White,
                                            unfocusedContainerColor = Color.White
                                        ),
                                        modifier = Modifier.weight(0.75f)
                                    )
                                }

                                // Hàng 2: Tồn kho ban đầu + SKU (tùy chọn)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = newVarStock,
                                        onValueChange = { input -> newVarStock = input.filter { it.isDigit() } },
                                        label = { Text("Tồn kho ban đầu", maxLines = 1) },
                                        placeholder = { Text("0") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        enabled = !isSavingVariant,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = Color.White,
                                            unfocusedContainerColor = Color.White
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = newVarSku,
                                        onValueChange = { newVarSku = it },
                                        label = { Text("SKU (tùy chọn)", maxLines = 1) },
                                        placeholder = { Text("Tự động tạo") },
                                        singleLine = true,
                                        enabled = !isSavingVariant,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = Color.White,
                                            unfocusedContainerColor = Color.White
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                // DualModeImagePicker cho ảnh biến thể (Cloudinary XOR Link trực tiếp)
                                DualModeImagePicker(
                                    state = variantImageState,
                                    label = "Ảnh biến thể (Tùy chọn)",
                                    filePrefix = "variant",
                                    helperText = "Chỉ chọn 1 trong 2 nguồn. Nếu để trống sẽ tự dùng ảnh đại diện sản phẩm cha.",
                                    enabled = !isSavingVariant
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { isAddingVariant = false },
                                        enabled = !isSavingVariant,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 44.dp)
                                    ) {
                                        Text(
                                            text = "Hủy",
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            if (newVarColor.trim().isBlank() || newVarSize.trim().isBlank()) {
                                                Toast.makeText(context, "Vui lòng nhập màu sắc và size (EU)", Toast.LENGTH_SHORT).show()
                                                return@Button
                                            }
                                            val dup = variants.any {
                                                it.color.equals(newVarColor.trim(), ignoreCase = true) &&
                                                    it.size.equals(newVarSize.trim(), ignoreCase = true)
                                            }
                                            if (dup) {
                                                Toast.makeText(
                                                    context,
                                                    "Biến thể màu ${newVarColor.trim()} - size ${newVarSize.trim()} đã tồn tại!",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                                return@Button
                                            }
                                            val imgErr = variantImageState.validateBeforeConfirm(required = false)
                                            if (imgErr != null) {
                                                Toast.makeText(context, imgErr, Toast.LENGTH_LONG).show()
                                                return@Button
                                            }
                                            showAddVariantConfirmDialog = true
                                        },
                                        enabled = !isSavingVariant && !variantImageState.isUploading,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .weight(1.6f)
                                            .heightIn(min = 44.dp)
                                    ) {
                                        Text(
                                            text = if (isSavingVariant) "Đang lưu..." else "Lưu biến thể",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // -------------------------------------------------------------
                // ẢNH 4 & 5: Card điều chỉnh tồn kho thiết kế lại hoàn toàn
                // -------------------------------------------------------------
                selectedVariantForStock?.let { v ->
                    item(key = "stock_adjust_${v.variantId}") {
                        val qty = stockQtyInput.trim().toIntOrNull() ?: 0
                        val signedDelta = if (isStockInMode) qty else -qty
                        val projectedStock = v.stock + signedDelta
                        val isOverSubtract = !isStockInMode && qty > v.stock
                        val canSubmitStock = qty > 0 && !isOverSubtract && !isCommittingStock

                        val accentColor = if (isStockInMode) Color(0xFF15803D) else Color(0xFFDC2626)
                        val cardBg = if (isStockInMode) Color(0xFFF0FDF4) else Color(0xFFFEF2F2)

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = cardBg,
                            border = BorderStroke(1.3.dp, accentColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Tiêu đề biến thể đang điều chỉnh
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.White),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AsyncImage(
                                            model = v.imageUrls.firstOrNull().orEmpty()
                                                .ifBlank { targetProd.imageUrls.firstOrNull().orEmpty() },
                                            contentDescription = "${v.color} ${v.size}",
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(4.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Điều chỉnh kho: Màu ${v.color} • Size ${v.size}",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.sp,
                                            color = Color(0xFF111827)
                                        )
                                        Text(
                                            text = "Tồn kho hiện tại: ${v.stock} đôi  •  SKU: ${v.sku}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFF4B5563)
                                        )
                                    }
                                }

                                // Chọn chế độ: + Nhập kho vs - Xuất / Giảm kho (KHÔNG cần gõ dấu trừ)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    StockModeToggleButton(
                                        label = "+ Nhập kho",
                                        selected = isStockInMode,
                                        selectedColor = Color(0xFF15803D),
                                        onClick = {
                                            isStockInMode = true
                                            if (stockReasonInput == QUICK_STOCK_REASONS[1] || stockReasonInput == QUICK_STOCK_REASONS[2]) {
                                                stockReasonInput = QUICK_STOCK_REASONS[0]
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    StockModeToggleButton(
                                        label = "− Xuất / Giảm kho",
                                        selected = !isStockInMode,
                                        selectedColor = Color(0xFFDC2626),
                                        onClick = {
                                            isStockInMode = false
                                            if (stockReasonInput == QUICK_STOCK_REASONS[0]) {
                                                stockReasonInput = QUICK_STOCK_REASONS[1]
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                // Bộ chọn số lượng: nút [-] + ô nhập số nguyên dương + nút [+]
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = if (isStockInMode) "Số lượng nhập thêm (đôi):" else "Số lượng xuất / giảm (đôi):",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF374151)
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                val next = (qty - 1).coerceAtLeast(1)
                                                stockQtyInput = next.toString()
                                            },
                                            enabled = qty > 1 && !isCommittingStock,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = Color.White,
                                                contentColor = Color(0xFF111827)
                                            ),
                                            contentPadding = PaddingValues(0.dp),
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Text("−", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                        }

                                        OutlinedTextField(
                                            value = stockQtyInput,
                                            onValueChange = { input ->
                                                stockQtyInput = input.filter { it.isDigit() }.take(5)
                                            },
                                            singleLine = true,
                                            enabled = !isCommittingStock,
                                            isError = isOverSubtract,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            textStyle = LocalTextStyle.current.copy(
                                                textAlign = TextAlign.Center,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 18.sp
                                            ),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedContainerColor = Color.White,
                                                unfocusedContainerColor = Color.White
                                            ),
                                            modifier = Modifier.weight(1f)
                                        )

                                        FilledTonalButton(
                                            onClick = {
                                                val next = (qty + 1).coerceAtMost(99999)
                                                stockQtyInput = next.toString()
                                            },
                                            enabled = !isCommittingStock,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = Color.White,
                                                contentColor = Color(0xFF111827)
                                            ),
                                            contentPadding = PaddingValues(0.dp),
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Text("+", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                        }
                                    }

                                    // Chip cộng nhanh: +1, +5, +10, +20
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        QUICK_STOCK_PRESETS.forEach { preset ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = Color.White,
                                                border = BorderStroke(1.dp, Color(0xFFD1D5DB)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable(enabled = !isCommittingStock) {
                                                        val next = (qty + preset).coerceAtMost(99999)
                                                        stockQtyInput = next.toString()
                                                    }
                                            ) {
                                                Text(
                                                    text = "+$preset",
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFF111827),
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 7.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Banner xem trước tồn kho trực tiếp
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = when {
                                        isOverSubtract -> Color(0xFFFEE2E2)
                                        isStockInMode -> Color(0xFFDCFCE7)
                                        else -> Color(0xFFFEF3C7)
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        when {
                                            isOverSubtract -> Color(0xFFDC2626)
                                            isStockInMode -> Color(0xFF16A34A)
                                            else -> Color(0xFFD97706)
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (isOverSubtract) {
                                            Icon(
                                                imageVector = Icons.Default.Warning,
                                                contentDescription = null,
                                                tint = Color(0xFFDC2626),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Text(
                                            text = when {
                                                isOverSubtract ->
                                                    "Không đủ tồn kho! Hiện có ${v.stock} đôi, không thể xuất $qty đôi."
                                                qty <= 0 ->
                                                    "Vui lòng nhập số lượng lớn hơn 0."
                                                else ->
                                                    "Tồn kho sau cập nhật: ${v.stock} → $projectedStock đôi (${if (isStockInMode) "+$qty" else "-$qty"})"
                                            },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = when {
                                                isOverSubtract -> Color(0xFFDC2626)
                                                isStockInMode -> Color(0xFF15803D)
                                                else -> Color(0xFFB45309)
                                            }
                                        )
                                    }
                                }

                                // Lý do điều chỉnh kho (full width) + Quick reason chips
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = stockReasonInput,
                                        onValueChange = { stockReasonInput = it },
                                        label = { Text("Lý do điều chỉnh kho", maxLines = 1) },
                                        placeholder = { Text("Nhập lý do thay đổi tồn kho...") },
                                        singleLine = true,
                                        enabled = !isCommittingStock,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = Color.White,
                                            unfocusedContainerColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(QUICK_STOCK_REASONS) { reasonChip ->
                                            val isSelectedReason = stockReasonInput.trim() == reasonChip
                                            Surface(
                                                shape = RoundedCornerShape(16.dp),
                                                color = if (isSelectedReason) Color(0xFF111827) else Color.White,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isSelectedReason) Color(0xFF111827) else Color(0xFFD1D5DB)
                                                ),
                                                modifier = Modifier.clickable(enabled = !isCommittingStock) {
                                                    stockReasonInput = reasonChip
                                                }
                                            ) {
                                                Text(
                                                    text = reasonChip,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (isSelectedReason) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isSelectedReason) Color.White else Color(0xFF374151),
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Nút Hủy & Xác nhận cập nhật kho — gọn gàng, không bao giờ cắt chữ trên màn hẹp
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { selectedVariantForStock = null },
                                        enabled = !isCommittingStock,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 44.dp)
                                    ) {
                                        Text(
                                            text = "Hủy",
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.5.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Button(
                                        onClick = { showStockConfirmDialog = true },
                                        enabled = canSubmitStock,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .weight(1.6f)
                                            .heightIn(min = 44.dp)
                                    ) {
                                        Text(
                                            text = "Xác nhận",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // -------------------------------------------------------------
                // Danh sách biến thể hiện có (có ảnh thumbnail biến thể)
                // -------------------------------------------------------------
                item(key = "variants_header") {
                    Text(
                        text = "Danh sách biến thể (${variants.size})",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        color = Color(0xFF374151)
                    )
                }

                if (isLoadingVariants) {
                    item(key = "variants_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = Color(0xFF111827))
                        }
                    }
                } else if (variants.isEmpty()) {
                    item(key = "variants_empty") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFF9FAFB),
                            border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Sản phẩm này chưa có biến thể nào. Hãy bấm '+ Thêm size/màu'.",
                                color = Color(0xFF6B7280),
                                fontSize = 13.sp,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(variants, key = { it.variantId }) { v ->
                        val isSelectedForAdjust = selectedVariantForStock?.variantId == v.variantId
                        val variantThumbUrl = v.imageUrls.firstOrNull().orEmpty()
                            .ifBlank { targetProd.imageUrls.firstOrNull().orEmpty() }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelectedForAdjust) Color(0xFFF0FDF4) else Color(0xFFF9FAFB),
                            border = BorderStroke(
                                width = if (isSelectedForAdjust) 1.5.dp else 1.dp,
                                color = if (isSelectedForAdjust) Color(0xFF16A34A) else Color(0xFFE5E7EB)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Ảnh đại diện biến thể
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = variantThumbUrl,
                                        contentDescription = "Màu ${v.color} Size ${v.size}",
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(4.dp),
                                        contentScale = ContentScale.Fit
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = "Màu: ${v.color}",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp,
                                        color = Color(0xFF111827),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xFFEEF2FF))
                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "Size ${v.size}",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color(0xFF3730A3),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        Text(
                                            text = "Tồn: ${v.stock} đôi",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (v.stock <= 0) Color(0xFFDC2626) else Color(0xFF15803D),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Text(
                                        text = "SKU: ${v.sku}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF6B7280),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = {
                                        selectedVariantForStock = v
                                        isAddingVariant = false
                                        isStockInMode = true
                                        stockQtyInput = "10"
                                        stockReasonInput = QUICK_STOCK_REASONS[0]
                                        scope.launch { listState.animateScrollToItem(0) }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text(
                                        text = "Nhập / Xuất",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // Hộp thoại xác nhận bắt buộc trước khi ghi giao dịch tồn kho (Ảnh 4 & 5)
    // =========================================================================
    val pendingStockVariant = selectedVariantForStock
    if (showStockConfirmDialog && pendingStockVariant != null) {
        val qty = stockQtyInput.trim().toIntOrNull() ?: 0
        val signedDelta = if (isStockInMode) qty else -qty
        val projected = (pendingStockVariant.stock + signedDelta).coerceAtLeast(0)
        val effectiveReason = stockReasonInput.trim().ifBlank {
            if (isStockInMode) "Admin nhập thêm hàng vào kho" else "Admin điều chỉnh giảm tồn kho"
        }

        AlertDialog(
            onDismissRequest = { if (!isCommittingStock) showStockConfirmDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = if (isStockInMode) "Xác nhận nhập kho?" else "Xác nhận xuất / giảm kho?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConfirmInfoRow("Sản phẩm", targetProd.name)
                    ConfirmInfoRow("Biến thể", "Màu ${pendingStockVariant.color} • Size ${pendingStockVariant.size}")
                    ConfirmInfoRow(
                        "Thao tác",
                        if (isStockInMode) "+$qty đôi (Nhập kho)" else "-$qty đôi (Xuất / Giảm kho)"
                    )
                    ConfirmInfoRow("Tồn kho thay đổi", "${pendingStockVariant.stock} → $projected đôi")
                    ConfirmInfoRow("Lý do điều chỉnh", effectiveReason)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isCommittingStock = true
                            productRepository.adjustVariantStockWithTransaction(
                                productId = targetProd.productId,
                                variantId = pendingStockVariant.variantId,
                                deltaStock = signedDelta,
                                reason = effectiveReason,
                                adminId = adminUid
                            ).onSuccess { newSt ->
                                Toast.makeText(
                                    context,
                                    "Đã cập nhật tồn kho biến thể thành $newSt đôi & lưu lịch sử kho!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                showStockConfirmDialog = false
                                selectedVariantForStock = null
                                loadVariants()
                                onProductMutated()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Lỗi cập nhật kho", Toast.LENGTH_LONG).show()
                                showStockConfirmDialog = false
                            }
                            isCommittingStock = false
                        }
                    },
                    enabled = !isCommittingStock,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isStockInMode) Color(0xFF15803D) else Color(0xFFDC2626)
                    )
                ) {
                    Text(
                        text = if (isCommittingStock) "Đang cập nhật..." else "Xác nhận cập nhật",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showStockConfirmDialog = false },
                    enabled = !isCommittingStock
                ) {
                    Text("Quay lại", color = Color(0xFF6B7280))
                }
            }
        )
    }

    // =========================================================================
    // Hộp thoại xác nhận bắt buộc trước khi lưu biến thể mới (Ảnh 10)
    // =========================================================================
    if (showAddVariantConfirmDialog) {
        val initSt = newVarStock.trim().toIntOrNull() ?: 0
        AlertDialog(
            onDismissRequest = { if (!isSavingVariant) showAddVariantConfirmDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Xác nhận thêm biến thể mới?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConfirmInfoRow("Sản phẩm", targetProd.name)
                    ConfirmInfoRow("Màu sắc", newVarColor.trim())
                    ConfirmInfoRow("Size (EU)", newVarSize.trim())
                    ConfirmInfoRow("Tồn kho ban đầu", "$initSt đôi")
                    ConfirmInfoRow("SKU", newVarSku.trim().ifBlank { "Tự động tạo" })
                    ConfirmInfoRow(
                        "Ảnh biến thể",
                        variantImageState.describeSourceForConfirmation("Dùng ảnh sản phẩm cha")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isSavingVariant = true
                            val imgRes = variantImageState.resolveFinalImageUrl(
                                context = context,
                                filePrefix = "variant"
                            )
                            val resolvedUrl = imgRes.getOrElse { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Lỗi tải ảnh biến thể",
                                    Toast.LENGTH_LONG
                                ).show()
                                isSavingVariant = false
                                showAddVariantConfirmDialog = false
                                return@launch
                            }
                            val finalVariantImageUrl = resolvedUrl.ifBlank {
                                targetProd.imageUrls.firstOrNull().orEmpty()
                            }
                            val price = targetProd.salePrice ?: targetProd.basePrice
                            productRepository.addVariantToProduct(
                                productId = targetProd.productId,
                                color = newVarColor.trim(),
                                size = newVarSize.trim(),
                                sku = newVarSku.trim(),
                                price = price,
                                initialStock = initSt,
                                imageUrl = finalVariantImageUrl,
                                adminId = adminUid
                            ).onSuccess {
                                Toast.makeText(context, "Đã thêm biến thể & đồng bộ kho!", Toast.LENGTH_SHORT).show()
                                showAddVariantConfirmDialog = false
                                isAddingVariant = false
                                newVarSku = ""
                                variantImageState.reset(ImageInputMode.DEVICE_UPLOAD)
                                loadVariants()
                                onProductMutated()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Lỗi thêm biến thể", Toast.LENGTH_LONG).show()
                                showAddVariantConfirmDialog = false
                            }
                            isSavingVariant = false
                        }
                    },
                    enabled = !isSavingVariant,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Text(
                        text = if (isSavingVariant) "Đang lưu..." else "Xác nhận lưu",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAddVariantConfirmDialog = false },
                    enabled = !isSavingVariant
                ) {
                    Text("Quay lại", color = Color(0xFF6B7280))
                }
            }
        )
    }
}

@Composable
private fun StockModeToggleButton(
    label: String,
    selected: Boolean,
    selectedColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) selectedColor else Color.White,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) selectedColor else Color(0xFFD1D5DB)
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = label,
                color = if (selected) Color.White else Color(0xFF374151),
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                fontSize = 12.5.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ConfirmInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$label:",
            fontSize = 12.5.sp,
            color = Color(0xFF6B7280),
            modifier = Modifier.widthIn(min = 104.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF111827),
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}
