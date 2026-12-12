package com.example.solesense.ui.admin

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.example.solesense.R
import com.example.solesense.model.user.User
import com.example.solesense.push.PushNavigationBus
import com.example.solesense.repository.AdminReportAnalyticsEngine
import com.example.solesense.repository.AdminReportRepository
import com.example.solesense.repository.DateRangeMillis
import com.example.solesense.repository.RealTopProductSummary
import com.example.solesense.utils.DatabaseSeeder
import com.example.solesense.ui.admin.notification.AdminNotificationManagementScreen
import com.example.solesense.ui.admin.ops.AdminCustomerOpsScreen
import com.example.solesense.ui.admin.order.AdminOrderManagementScreen
import com.example.solesense.ui.admin.product.AdminProductManagementScreen
import com.example.solesense.ui.admin.report.AdminInventoryReportScreen
import com.example.solesense.ui.admin.report.formatCompactVnd
import com.example.solesense.ui.admin.voucher.AdminVoucherManagementScreen
import com.example.solesense.ui.product.ProductDetailScreen
import com.example.solesense.ui.product.ProductDetailViewModel
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale

@Composable
fun AdminDashboardScreen(
    user: User,
    onSwitchToCustomerView: () -> Unit = {},
    onLogoutClick: () -> Unit
) {
    var activeSubScreen by rememberSaveable { mutableStateOf<String?>(null) } // "VOUCHER", "ORDER", "NOTIFICATION", "PRODUCT", "OPS", "REPORT"
    var activeOrderInitialFilter by rememberSaveable { mutableStateOf("ALL") }
    var activeOpsInitialTab by rememberSaveable { mutableStateOf("USERS") }
    // Ngăn xếp xem trước màn hình chi tiết sản phẩm (giữ nguyên trạng thái tab/scroll phía sau khi nhấn Back)
    var previewProductStack by rememberSaveable(
        stateSaver = listSaver(
            save = { it },
            restore = { it }
        )
    ) { mutableStateOf<List<String>>(emptyList()) }

    fun openProductPreview(productId: String) {
        val cleanId = productId.trim()
        if (cleanId.isBlank()) return
        if (previewProductStack.lastOrNull() != cleanId) {
            previewProductStack = previewProductStack + cleanId
        }
    }

    fun popProductPreview() {
        if (previewProductStack.isNotEmpty()) {
            previewProductStack = previewProductStack.dropLast(1)
        }
    }

    // Lắng nghe Deep-Link khi Admin bấm vào Thông báo màn hình (FCM)
    val pendingPushNav by PushNavigationBus.pendingNavigation.collectAsState()
    LaunchedEffect(pendingPushNav) {
        val nav = pendingPushNav ?: return@LaunchedEffect
        val route = nav.deepLinkRoute
        when (route) {
            "admin_order" -> {
                activeSubScreen = "ORDER"
                PushNavigationBus.consume()
            }
            "admin_product" -> {
                activeSubScreen = "PRODUCT"
                PushNavigationBus.consume()
            }
            "admin_voucher" -> {
                activeSubScreen = "VOUCHER"
                PushNavigationBus.consume()
            }
            "admin_notification" -> {
                activeSubScreen = "NOTIFICATION"
                PushNavigationBus.consume()
            }
            "admin_ops_returns" -> {
                activeOpsInitialTab = "RETURNS"
                activeSubScreen = "OPS"
                PushNavigationBus.consume()
            }
            "admin_ops_reviews" -> {
                activeOpsInitialTab = "REVIEWS"
                activeSubScreen = "OPS"
                PushNavigationBus.consume()
            }
            "admin_report" -> {
                activeSubScreen = "REPORT"
                PushNavigationBus.consume()
            }
        }
    }

    // Số liệu thống kê thực tế tải trực tiếp qua AdminReportAnalyticsEngine (đồng nhất 100% với Tab Báo cáo!)
    var isLoadingStats by remember { mutableStateOf(true) }
    var totalOrdersCount by remember { mutableStateOf(0) }
    var todayOrdersCount by remember { mutableStateOf(0) }
    var pendingOrdersCount by remember { mutableStateOf(0) }
    var pendingRefundCount by remember { mutableStateOf(0) }
    var cancelledOrdersCount by remember { mutableStateOf(0) }
    var netRevenue by remember { mutableStateOf(0.0) }
    var grossCollected by remember { mutableStateOf(0.0) }
    var refundedAmount by remember { mutableStateOf(0.0) }
    var totalOrderValue by remember { mutableStateOf(0.0) }
    var activeProductsCount by remember { mutableStateOf(0) }
    var lowStockProductsCount by remember { mutableStateOf(0) }
    var totalStockPairs by remember { mutableStateOf(0) }
    var pendingReturnCount by remember { mutableStateOf(0) }
    var topSellingProducts by remember { mutableStateOf<List<RealTopProductSummary>>(emptyList()) }

    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }

    LaunchedEffect(activeSubScreen) {
        if (activeSubScreen != null) return@LaunchedEffect
        isLoadingStats = true
        try {
            // Tự động bổ sung danh mục chuẩn mới nhất (48 mẫu) nếu Firestore chưa cập nhật
            runCatching { DatabaseSeeder().ensureRichCatalogSeeded() }

            val bundle = AdminReportRepository().loadFullReportBundle(forceRefresh = false).getOrNull()
            if (bundle != null) {
                val allTimeReport = AdminReportAnalyticsEngine.computeBusinessReport(
                    bundle = bundle,
                    rangeMillis = DateRangeMillis(null, null)
                )
                val orders = bundle.orders
                val returnRequests = bundle.returnRequests

                val startOfToday = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis

                totalOrdersCount = orders.size
                todayOrdersCount = orders.count { it.createdAt.toDate().time >= startOfToday }
                cancelledOrdersCount = orders.count { it.orderStatus.uppercase() == "CANCELLED" }
                pendingRefundCount = orders.count {
                    it.orderStatus.uppercase() == "CANCELLED" &&
                        it.paymentStatus.uppercase() in setOf(
                            "REFUND_PENDING",
                            "AWAITING_BANK_INFO",
                            "READY_FOR_REFUND",
                            "REFUND_SENT",
                            "REFUND_DISPUTED"
                        )
                }
                pendingOrdersCount = orders.count {
                    it.orderStatus.uppercase() in setOf("PENDING", "AWAITING_PAYMENT")
                }

                // Đồng nhất 100% số liệu tài chính & kho thực với AdminInventoryReportScreen (kỳ Tất cả)
                totalOrderValue = allTimeReport.gmv
                grossCollected = allTimeReport.grossCollected
                refundedAmount = allTimeReport.refundedAmount
                netRevenue = allTimeReport.netRevenue
                totalStockPairs = allTimeReport.totalStockPairs

                val activeProds = bundle.products.filter { it.status.uppercase() != "DISABLED" }
                activeProductsCount = activeProds.size
                lowStockProductsCount = activeProds.count { prod ->
                    val realProdStock = bundle.variantsByProductId[prod.productId]
                        ?.sumOf { it.stock.coerceAtLeast(0) }
                        ?: prod.totalStockQuantity.coerceAtLeast(0)
                    realProdStock <= 10
                }

                pendingReturnCount = returnRequests.count {
                    it.status.ifBlank { "PENDING" }.uppercase() in setOf(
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
                }

                topSellingProducts = allTimeReport.topSellingProducts.take(3)
            }
        } catch (_: Exception) {}
        isLoadingStats = false
    }

    BackHandler(enabled = activeSubScreen != null && previewProductStack.isEmpty()) {
        activeSubScreen = null
        activeOpsInitialTab = "USERS"
        activeOrderInitialFilter = "ALL"
    }

    Box(modifier = Modifier.fillMaxSize()) {
    when (activeSubScreen) {
        "VOUCHER" -> {
            AdminVoucherManagementScreen(onBackClick = { activeSubScreen = null })
        }
        "ORDER" -> {
            AdminOrderManagementScreen(
                initialFilter = activeOrderInitialFilter,
                onBackClick = {
                    activeSubScreen = null
                    activeOrderInitialFilter = "ALL"
                }
            )
        }
        "NOTIFICATION" -> {
            AdminNotificationManagementScreen(
                adminUid = user.userId,
                onBackClick = { activeSubScreen = null }
            )
        }
        "PRODUCT" -> {
            AdminProductManagementScreen(
                adminUid = user.userId,
                onBackClick = { activeSubScreen = null }
            )
        }
        "OPS" -> {
            AdminCustomerOpsScreen(
                adminUid = user.userId,
                currentUserRole = user.role.ifBlank { "ADMIN" },
                initialTab = activeOpsInitialTab,
                onBackClick = {
                    activeSubScreen = null
                    activeOpsInitialTab = "USERS"
                }
            )
        }
        "REPORT" -> {
            AdminInventoryReportScreen(
                adminUid = user.userId,
                adminName = user.fullName.ifBlank { user.email.ifBlank { "Administrator" } },
                currentUserRole = user.role.ifBlank { "ADMIN" },
                onBackClick = { activeSubScreen = null },
                onOpenProduct = { productId -> openProductPreview(productId) }
            )
        }
        else -> {
            val subtitleText = if (user.email.isNotBlank()) {
                "${user.fullName} (${user.email})"
            } else {
                user.fullName.ifBlank { "Administrator" }
            }

            Scaffold(
        containerColor = Color(0xFFF6F7FB),
        topBar = {
            Surface(
                color = Color.White,
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 4.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_solesense_logo),
                            contentDescription = "SoleSense Admin",
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Fit
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bảng điều khiển quản trị",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.5.sp,
                                    lineHeight = 20.sp,
                                    color = Color(0xFF1A1A1A)
                                ),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFFFFEBEE))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "ADMIN",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = Color(0xFFE53935),
                                            fontWeight = FontWeight.Bold
                                        ),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.bodySmall.copy(color = Color.Gray),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    TextButton(
                        onClick = onLogoutClick,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Đăng xuất",
                            fontSize = 13.sp,
                            color = Color(0xFFE53935),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 4 hàng tổng quan toàn chiều rộng (Khoa học, không cắt chữ, khớp 100% với Tab Báo cáo!)
            item {
                val cancelRate = if (totalOrdersCount > 0) {
                    (cancelledOrdersCount * 100) / totalOrdersCount
                } else 0
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Hàng 1: Doanh thu thuần (Hero nổi bật — bấm mở Tab Báo cáo thực tế)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { activeSubScreen = "REPORT" }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Doanh thu thuần (Toàn thời gian)",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF4B5563)
                                )
                                Text(
                                    text = "Chi tiết →",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1D4ED8)
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isLoadingStats) "..." else "${numFormat.format(netRevenue.toLong())}\u00A0₫",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (netRevenue < 0.0) Color(0xFFDC2626) else Color(0xFF15803D),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (isLoadingStats) {
                                    "Đang tổng hợp từ chứng từ thực..."
                                } else {
                                    "Đã thu: ${formatCompactVnd(grossCollected)} • Hoàn: ${formatCompactVnd(refundedAmount)} • Tổng đặt: ${formatCompactVnd(totalOrderValue)}"
                                },
                                fontSize = 11.5.sp,
                                color = Color(0xFF6B7280),
                                lineHeight = 16.sp
                            )
                        }

                        HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                        // Hàng 2: Tổng đơn hàng
                        AdminMetricRow(
                            title = "Tổng đơn hàng",
                            subtitle = "+$todayOrdersCount hôm nay • Tỷ lệ hủy: $cancelRate%",
                            value = if (isLoadingStats) "..." else "$totalOrdersCount đơn",
                            accentColor = Color(0xFF1E88E5),
                            onClick = { activeSubScreen = "ORDER" }
                        )

                        HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                        // Hàng 3: Đơn chờ xử lý / VietQR
                        AdminMetricRow(
                            title = "Đơn chờ xử lý / VietQR",
                            subtitle = "Chờ hoàn tiền: $pendingRefundCount • Yêu cầu đổi/trả: $pendingReturnCount",
                            value = if (isLoadingStats) "..." else "$pendingOrdersCount đơn",
                            accentColor = Color(0xFFE53935),
                            onClick = {
                                activeOrderInitialFilter = if (pendingRefundCount > 0 && pendingOrdersCount == 0) "REFUND_PENDING" else "ALL"
                                activeSubScreen = "ORDER"
                            }
                        )

                        HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                        // Hàng 4: Kho sản phẩm đang bán
                        AdminMetricRow(
                            title = "Sản phẩm đang bán",
                            subtitle = "Tổng kho thực: ${numFormat.format(totalStockPairs)} đôi • Sắp hết: $lowStockProductsCount mẫu",
                            value = if (isLoadingStats) "..." else "$activeProductsCount mẫu",
                            accentColor = Color(0xFFF57C00),
                            onClick = { activeSubScreen = "PRODUCT" }
                        )
                    }
                }
            }

            if (!isLoadingStats && pendingRefundCount > 0) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFFFF7ED),
                        border = BorderStroke(1.dp, Color(0xFFFDBA74)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                activeOrderInitialFilter = "REFUND_PENDING"
                                activeSubScreen = "ORDER"
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "⚠️ Có $pendingRefundCount đơn hủy VietQR đang chờ hoàn tiền",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.5.sp,
                                    color = Color(0xFFC2410C)
                                )
                                Text(
                                    text = "Chạm để mở tab Chờ hoàn tiền, kiểm tra STK khách hàng và xác nhận chứng từ hoàn trả.",
                                    fontSize = 12.sp,
                                    color = Color(0xFF9A3412)
                                )
                            }
                        }
                    }
                }
            }

            // Top sản phẩm bán chạy 100% từ đơn hàng thực tế (bỏ qua trường số liệu mẫu)
            if (!isLoadingStats) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { activeSubScreen = "REPORT" }
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "TOP SẢN PHẨM BÁN CHẠY (100% ĐƠN THỰC)",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF6B7280)
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Chi tiết →",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1D4ED8),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            if (topSellingProducts.isEmpty()) {
                                Text(
                                    text = "Chưa có doanh số phát sinh từ đơn hàng thực tế (đã loại bỏ số liệu mẫu). Chạm để mở Báo cáo & Kiểm kê kho.",
                                    fontSize = 12.sp,
                                    color = Color(0xFF6B7280),
                                    lineHeight = 17.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { activeSubScreen = "REPORT" }
                                        .padding(vertical = 2.dp)
                                )
                            } else {
                                topSellingProducts.forEachIndexed { idx, p ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = p.productId.isNotBlank()) {
                                                openProductPreview(p.productId)
                                            }
                                            .padding(horizontal = 4.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp)
                                        ) {
                                            Text(
                                                text = "${idx + 1}. ${p.productName}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF111827),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Doanh thu thực: ${numFormat.format(p.revenue.toLong())}\u00A0₫",
                                                fontSize = 11.sp,
                                                color = Color(0xFF6B7280),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "Bán thực: ${p.soldPairs} • Kho: ${p.currentStock}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF15803D),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                contentDescription = "Xem sản phẩm",
                                                tint = Color(0xFF9CA3AF),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "CHỨC NĂNG QUẢN TRỊ HỆ THỐNG",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF616161)
                    ),
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            item {
                AdminModuleItem(
                    title = "1. Quản lý đơn hàng, duyệt VietQR & hủy đơn",
                    description = "Xem chi tiết đơn, duyệt thanh toán VietQR, cập nhật tiến độ giao hàng và xử lý hủy đơn, hoàn tiền.",
                    onClick = { activeSubScreen = "ORDER" }
                )
            }

            item {
                AdminModuleItem(
                    title = "2. Quản lý sản phẩm, biến thể & nhập/xuất tồn kho",
                    description = "Thêm, sửa, ẩn sản phẩm, quản lý biến thể size/màu, nhập xuất hàng và cập nhật tồn kho tự động.",
                    onClick = { activeSubScreen = "PRODUCT" }
                )
            }

            item {
                AdminModuleItem(
                    title = "3. Quản lý mã giảm giá & khuyến mãi",
                    description = "Cấu hình voucher, chỉnh sửa, bật/tắt trạng thái, giới hạn số lượt và thời gian hoạt động.",
                    onClick = { activeSubScreen = "VOUCHER" }
                )
            }

            item {
                AdminModuleItem(
                    title = "4. Quản lý thông báo & chiến dịch",
                    description = "Theo dõi thông báo tự động khi có đơn hàng mới và phát hành thông báo khuyến mãi, hệ thống.",
                    onClick = { activeSubScreen = "NOTIFICATION" }
                )
            }

            item {
                AdminModuleItem(
                    title = "5. Quản lý người dùng, đánh giá & đổi/trả hàng",
                    description = "Phân quyền tài khoản (khách hàng, hỗ trợ, quản trị), khóa/mở khóa người dùng, phản hồi đánh giá và xử lý đổi/trả.",
                    onClick = { activeSubScreen = "OPS" }
                )
            }

            item {
                AdminModuleItem(
                    title = "6. Kiểm kê kho & báo cáo dữ liệu thực",
                    description = "Báo cáo doanh thu, hoàn tiền, đánh giá thật từ chứng từ, bảng nhập-xuất-tồn, kiểm kê cân bằng kho và xuất CSV.",
                    onClick = { activeSubScreen = "REPORT" }
                )
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onSwitchToCustomerView,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .navigationBarsPadding()
                ) {
                    Text(
                        text = "Xem giao diện cửa hàng\n(Chế độ chỉ xem)",
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1A1A1A),
                        textAlign = TextAlign.Center,
                        lineHeight = 20.sp
                    )
                }
            }
        }
    }
        }
    }

    // Lớp phủ xem nhanh ProductDetailScreen ở chế độ chỉ xem (ADMIN) — giữ nguyên 100% trạng thái màn Báo cáo / Kiểm kê phía dưới
    val currentPreviewProductId = previewProductStack.lastOrNull()
    if (!currentPreviewProductId.isNullOrBlank()) {
        AdminProductPreviewOverlay(
            productId = currentPreviewProductId,
            onBackClick = { popProductPreview() },
            onRelatedProductClick = { relatedId -> openProductPreview(relatedId) },
            onReturnToDashboard = if (activeSubScreen == null) {
                { previewProductStack = emptyList() }
            } else {
                null
            }
        )
    }
    }
}

@Composable
private fun AdminProductPreviewOverlay(
    productId: String,
    onBackClick: () -> Unit,
    onRelatedProductClick: (String) -> Unit,
    onReturnToDashboard: (() -> Unit)?
) {
    val context = LocalContext.current
    val previewViewModelStore = remember(productId) { ViewModelStore() }
    val previewOwner = remember(previewViewModelStore) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = previewViewModelStore
        }
    }
    DisposableEffect(previewViewModelStore) {
        onDispose {
            previewViewModelStore.clear()
        }
    }

    val detailViewModel = remember(previewOwner, productId) {
        ViewModelProvider(
            owner = previewOwner,
            factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val handle = SavedStateHandle().apply {
                        set("productId", productId)
                    }
                    return ProductDetailViewModel(handle) as T
                }
            }
        )[ProductDetailViewModel::class.java]
    }

    BackHandler(onBack = onBackClick)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { /* Chặn chạm xuyên xuống màn quản trị phía dưới */ }
            },
        color = Color.White
    ) {
        ProductDetailScreen(
            viewModel = detailViewModel,
            onBackClick = onBackClick,
            onCartClick = {},
            onSearchClick = {
                Toast.makeText(
                    context,
                    "Đang xem nhanh sản phẩm từ Quản trị — bấm Quay lại để về màn trước",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onNavigateToCheckout = {},
            onNavigateToAuth = {},
            onNavigateToChat = null,
            onRelatedProductClick = onRelatedProductClick,
            onReturnToRoleDashboard = onReturnToDashboard
        )
    }
}

@Composable
private fun AdminMetricRow(
    title: String,
    subtitle: String,
    value: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1F2937),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = Color(0xFF6B7280),
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
            color = accentColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun AdminModuleItem(
    title: String,
    description: String,
    onClick: () -> Unit = {}
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        shadowElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1A1A1A),
                    fontSize = 15.sp
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = Color(0xFF616161),
                    lineHeight = 18.sp
                )
            )
        }
    }
}
