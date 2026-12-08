package com.example.solesense.ui.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.solesense.R
import com.example.solesense.data.repository.ProductRepository
import com.example.solesense.model.order.Order
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.model.user.User
import com.example.solesense.push.PushNavigationBus
import com.example.solesense.repository.AdminReportRepository
import com.example.solesense.repository.RealTopProductSummary
import com.example.solesense.utils.DatabaseSeeder
import com.example.solesense.ui.admin.notification.AdminNotificationManagementScreen
import com.example.solesense.ui.admin.ops.AdminCustomerOpsScreen
import com.example.solesense.ui.admin.order.AdminOrderManagementScreen
import com.example.solesense.ui.admin.product.AdminProductManagementScreen
import com.example.solesense.ui.admin.report.AdminInventoryReportScreen
import com.example.solesense.ui.admin.voucher.AdminVoucherManagementScreen
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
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

    // Số liệu thống kê thực tế tải trực tiếp từ Firestore (Không dùng số liệu giả!)
    var isLoadingStats by remember { mutableStateOf(true) }
    var totalOrdersCount by remember { mutableStateOf(0) }
    var todayOrdersCount by remember { mutableStateOf(0) }
    var pendingOrdersCount by remember { mutableStateOf(0) }
    var pendingRefundCount by remember { mutableStateOf(0) }
    var cancelledOrdersCount by remember { mutableStateOf(0) }
    var confirmedRevenue by remember { mutableStateOf(0.0) }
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

            val db = FirebaseFirestore.getInstance()
            val ordersSnap = db.collection("orders").get().await()
            val orders = ordersSnap.documents.mapNotNull { doc ->
                doc.toObject(Order::class.java)?.copy(orderId = doc.id)
            }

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

            // Quy tắc tính doanh thu chuẩn:
            // - Không tính đơn CANCELLED hoặc RETURNED (đã hoàn tiền)
            // - Doanh thu thực nhận chỉ tính đơn đã thanh toán (SUCCESS/PAID) hoặc đã giao thành công (DELIVERED/COMPLETED/EXCHANGED)
            val nonCancelledOrders = orders.filter {
                it.orderStatus.uppercase() !in setOf("CANCELLED", "RETURNED")
            }
            totalOrderValue = nonCancelledOrders.sumOf { it.totalAmount }
            confirmedRevenue = nonCancelledOrders.filter { o ->
                o.paymentStatus.uppercase() in setOf("SUCCESS", "PAID") ||
                        o.orderStatus.uppercase() in setOf("DELIVERED", "COMPLETED", "EXCHANGED")
            }.sumOf { it.totalAmount }

            val allProds = ProductRepository().getAllProductsForAdmin().getOrDefault(emptyList())
            val activeProds = allProds.filter { it.status.uppercase() != "DISABLED" }
            activeProductsCount = activeProds.size
            lowStockProductsCount = activeProds.count { it.totalStockQuantity <= 10 }
            totalStockPairs = activeProds.sumOf { it.totalStockQuantity }

            val returnsSnap = db.collection("returnRequests").get().await()
            val returnRequests = returnsSnap.documents.mapNotNull { doc ->
                doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id)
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

            // 100% doanh số thật từ orders/{oid}/items (đã trừ hàng hoàn trả, bỏ qua Product.totalSoldCount mẫu)
            topSellingProducts = AdminReportRepository()
                .fetchRealTopSellingProducts(
                    orders = orders,
                    products = allProds,
                    returnRequests = returnRequests,
                    limit = 3
                )
                .getOrDefault(emptyList())
        } catch (_: Exception) {}
        isLoadingStats = false
    }

    BackHandler(enabled = activeSubScreen != null) {
        activeSubScreen = null
        activeOpsInitialTab = "USERS"
        activeOrderInitialFilter = "ALL"
    }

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
                onBackClick = { activeSubScreen = null }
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
            item {
                val cancelRate = if (totalOrdersCount > 0) {
                    (cancelledOrdersCount * 100) / totalOrdersCount
                } else 0
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AdminStatCard(
                        title = "Tổng đơn hàng",
                        value = if (isLoadingStats) "..." else "$totalOrdersCount đơn",
                        subtitle = "+$todayOrdersCount hôm nay • Hủy: $cancelRate%",
                        accentColor = Color(0xFF1E88E5),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { activeSubScreen = "ORDER" }
                    )
                    AdminStatCard(
                        title = "Doanh thu thực nhận",
                        value = if (isLoadingStats) "..." else "${numFormat.format(confirmedRevenue.toLong())}\u00A0₫",
                        subtitle = "Tổng đặt: ${numFormat.format(totalOrderValue.toLong())}\u00A0₫",
                        accentColor = Color(0xFF2E7D32),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { activeSubScreen = "ORDER" }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AdminStatCard(
                        title = "Sản phẩm đang bán",
                        value = if (isLoadingStats) "..." else "$activeProductsCount mẫu",
                        subtitle = "Tổng kho: $totalStockPairs đôi • Sắp hết: $lowStockProductsCount",
                        accentColor = Color(0xFFF57C00),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { activeSubScreen = "PRODUCT" }
                    )
                    AdminStatCard(
                        title = "Đơn chờ xử lý / QR",
                        value = if (isLoadingStats) "..." else "$pendingOrdersCount đơn",
                        subtitle = "Chờ hoàn tiền: $pendingRefundCount • Đổi/trả: $pendingReturnCount",
                        accentColor = Color(0xFFE53935),
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                activeOrderInitialFilter = if (pendingRefundCount > 0 && pendingOrdersCount == 0) "REFUND_PENDING" else "ALL"
                                activeSubScreen = "ORDER"
                            }
                    )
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { activeSubScreen = "REPORT" }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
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
                                    lineHeight = 17.sp
                                )
                            } else {
                                topSellingProducts.forEachIndexed { idx, p ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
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
                                        Text(
                                            text = "Bán thực: ${p.soldPairs} • Kho: ${p.currentStock}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFF15803D),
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
}

@Composable
private fun AdminStatCard(
    title: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        shadowElevation = 2.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = Color(0xFF757575),
                    fontWeight = FontWeight.Medium
                )
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    color = accentColor,
                    fontSize = 18.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = Color(0xFF9E9E9E),
                    lineHeight = 14.sp
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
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
