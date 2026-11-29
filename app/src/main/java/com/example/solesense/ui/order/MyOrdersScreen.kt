package com.example.solesense.ui.order

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.solesense.R
import com.example.solesense.data.repository.ProductRepository
import com.example.solesense.model.catalog.Variant
import com.example.solesense.model.order.Order
import com.example.solesense.model.order.OrderItem
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.push.PendingPushNavigation
import com.example.solesense.push.PushNavigationBus
import com.example.solesense.repository.NotificationRepository
import com.example.solesense.repository.OrderFlowRules
import com.example.solesense.repository.OrderRepository
import com.example.solesense.repository.ReviewRepository
import com.example.solesense.utils.CloudinaryHelper
import com.example.solesense.utils.UserSessionManager
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun resolveCustomerOrderBadge(
    order: Order,
    returnRequest: ReturnRequest?
): Triple<String, Color, Color> {
    val st = order.orderStatus.uppercase()
    val pay = order.paymentStatus.uppercase()
    val retSt = returnRequest?.status?.uppercase() ?: order.returnStatus?.uppercase().orEmpty()
    val isExchange = returnRequest?.type?.uppercase() == "EXCHANGE"

    return when {
        st == "CANCELLED" && pay == "REFUND_PENDING" ->
            Triple("Chờ hoàn tiền", Color(0xFFFFEDD5), Color(0xFFC2410C))
        st == "CANCELLED" && pay == "REFUNDED" ->
            Triple("Đã hoàn tiền", Color(0xFFE0F2FE), Color(0xFF0369A1))
        st == "RETURN_REQUESTED" || retSt == "PENDING" ->
            Triple(if (isExchange) "Chờ duyệt Đổi size" else "Chờ duyệt Trả hàng", Color(0xFFFEF3C7), Color(0xFFB45309))
        st == "RETURN_APPROVED" || retSt == "APPROVED" ->
            Triple("Đã duyệt Đổi/Trả", Color(0xFFE0F2FE), Color(0xFF0369A1))
        st == "RETURN_PROCESSING" || retSt == "ITEM_RECEIVED" ->
            Triple("Kho đã nhận hàng hoàn", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        st == "EXCHANGE_SHIPPING" || retSt == "EXCHANGE_SHIPPING" ->
            Triple("Đang giao hàng đổi", Color(0xFFE0F2FE), Color(0xFF0284C7))
        st == "EXCHANGED" ->
            Triple("Đã đổi hàng", Color(0xFFDCFCE7), Color(0xFF15803D))
        st == "RETURNED" ->
            Triple("Đã hoàn tiền", Color(0xFFE0F2FE), Color(0xFF0369A1))
        st == "AWAITING_PAYMENT" ->
            Triple("Chờ thanh toán QR", Color(0xFFFEF3C7), Color(0xFFD97706))
        st == "PENDING" ->
            Triple("Chờ xác nhận", Color(0xFFE0F2FE), Color(0xFF0284C7))
        st in setOf("CONFIRMED", "PACKING") ->
            Triple("Đang đóng gói", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        st in setOf("SHIPPING", "IN_DELIVERY") ->
            Triple("Đang giao hàng", Color(0xFFF3F4F6), Color(0xFF1F2937))
        st in setOf("DELIVERED", "COMPLETED") ->
            Triple("Hoàn thành", Color(0xFFDCFCE7), Color(0xFF15803D))
        st == "CANCELLED" ->
            Triple("Đã hủy", Color(0xFFFEE2E2), Color(0xFFDC2626))
        else ->
            Triple(order.orderStatus, Color(0xFFF3F4F6), Color(0xFF374151))
    }
}

/**
 * Màn hình Quản lý Đơn hàng của Khách hàng (My Orders):
 * - Phân loại chuẩn xác Tab Đang xử lý (ACTIVE) vs Hoàn thành (COMPLETED) qua OrderFlowRules
 * - Tách bạch Đơn gộp vs Đơn lẻ + Hiển thị ngày hoàn tất (dd/MM/yyyy)
 * - Tích hợp đầy đủ Hoàn tiền VietQR, Vòng đời Đổi size / Trả hàng & Đánh giá sản phẩm
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyOrdersScreen(
    initialOrderIdToTrack: String? = null,
    onBackClick: () -> Unit,
    onBuyAgainProductClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val orderRepository = remember { OrderRepository() }
    val reviewRepository = remember { ReviewRepository() }
    val notificationRepository = remember { NotificationRepository() }
    val currentUser by UserSessionManager.currentUser.collectAsState()
    val userId = currentUser?.userId ?: UserSessionManager.getActiveUserId().orEmpty()

    var ordersWithItems by remember { mutableStateOf<List<Pair<Order, List<OrderItem>>>>(emptyList()) }
    var returnRequestsByOrderId by remember { mutableStateOf<Map<String, ReturnRequest>>(emptyMap()) }
    var reviewedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isLoading by remember { mutableStateOf(true) }

    var selectedTab by remember { mutableStateOf("ACTIVE") } // ACTIVE, COMPLETED
    var completedBundleFilter by remember { mutableStateOf("ALL") } // ALL, SINGLE, GROUP
    var isSearchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var trackingOrderPair by remember { mutableStateOf<Pair<Order, List<OrderItem>>?>(null) }
    var hasConsumedInitialTrack by remember(initialOrderIdToTrack) { mutableStateOf(false) }
    var reviewTarget by remember { mutableStateOf<Pair<Order, OrderItem>?>(null) }
    var multiItemReviewPicker by remember { mutableStateOf<Pair<Order, List<OrderItem>>?>(null) }

    fun loadOrders(keepTrackingOrderId: String? = null) {
        scope.launch {
            isLoading = true
            if (userId.isNotBlank()) {
                val returnsRes = orderRepository.getUserReturnRequests(userId).getOrDefault(emptyList())
                val mappedReturns = returnsRes
                    .groupBy { it.orderId }
                    .mapValues { (_, list) -> list.maxByOrNull { it.createdAt.seconds }!! }
                returnRequestsByOrderId = mappedReturns

                orderRepository.getUserOrdersWithItems(userId).onSuccess { list ->
                    ordersWithItems = list
                    when {
                        !keepTrackingOrderId.isNullOrBlank() -> {
                            trackingOrderPair = list.find { it.first.orderId == keepTrackingOrderId }
                        }
                        !hasConsumedInitialTrack && !initialOrderIdToTrack.isNullOrBlank() && trackingOrderPair == null -> {
                            hasConsumedInitialTrack = true
                            trackingOrderPair = list.find { it.first.orderId == initialOrderIdToTrack }
                        }
                    }
                }
                reviewedKeys = reviewRepository.getReviewedOrderProductKeys(userId)
            }
            isLoading = false
        }
    }

    LaunchedEffect(userId, initialOrderIdToTrack) {
        loadOrders()
    }

    BackHandler(enabled = trackingOrderPair != null) {
        hasConsumedInitialTrack = true
        trackingOrderPair = null
        loadOrders()
    }

    if (trackingOrderPair != null) {
        val (order, items) = trackingOrderPair!!
        TrackOrderScreen(
            order = order,
            items = items,
            initialReturnRequest = returnRequestsByOrderId[order.orderId],
            onBackClick = {
                hasConsumedInitialTrack = true
                trackingOrderPair = null
                loadOrders()
            },
            onConfirmReceived = {
                scope.launch {
                    orderRepository.updateOrderStatus(order.orderId, "DELIVERED").onSuccess {
                        notificationRepository.notifyOrderStatusChanged(order, "DELIVERED")
                        Toast.makeText(
                            context,
                            "Đã xác nhận nhận hàng thành công! Bạn có thể đánh giá sản phẩm ngay.",
                            Toast.LENGTH_SHORT
                        ).show()
                        trackingOrderPair = null
                        selectedTab = "COMPLETED"
                        loadOrders()
                    }
                }
            },
            onCancelOrder = { cancelReason, bankName, accountNumber, accountHolder ->
                scope.launch {
                    val wasPaidQr = OrderFlowRules.isPaidOrderRequiringRefundOnCancel(
                        order.paymentMethod,
                        order.paymentStatus
                    )
                    orderRepository.cancelUserPendingOrder(order.orderId, items, cancelReason)
                        .onSuccess {
                            if (wasPaidQr && !bankName.isNullOrBlank() && !accountNumber.isNullOrBlank() && !accountHolder.isNullOrBlank()) {
                                orderRepository.submitCustomerRefundBankInfo(
                                    orderId = order.orderId,
                                    bankName = bankName,
                                    accountNumber = accountNumber,
                                    accountHolder = accountHolder
                                )
                                notificationRepository.notifyRefundBankInfoSubmittedToAdmin(
                                    orderId = order.orderId,
                                    orderCode = order.orderCode,
                                    customerName = order.receiverName,
                                    bankName = bankName,
                                    accountNumber = accountNumber
                                )
                            }
                            val cancelledSnapshot = if (wasPaidQr) {
                                order.copy(
                                    orderStatus = "CANCELLED",
                                    paymentStatus = "REFUND_PENDING",
                                    refundAmount = order.totalAmount
                                )
                            } else {
                                order.copy(
                                    orderStatus = "CANCELLED",
                                    paymentStatus = "CANCELLED"
                                )
                            }
                            notificationRepository.notifyOrderCancelled(
                                cancelledSnapshot,
                                "Bạn đã hủy đơn hàng #${order.orderCode} (Lý do: $cancelReason)."
                            )
                            if (wasPaidQr) {
                                Toast.makeText(
                                    context,
                                    "Đã hủy đơn! Đơn chuyển sang Chờ hoàn tiền trong mục Đang xử lý.",
                                    Toast.LENGTH_LONG
                                ).show()
                                selectedTab = "ACTIVE"
                                loadOrders(keepTrackingOrderId = order.orderId)
                            } else {
                                Toast.makeText(context, "Đã hủy đơn hàng & hoàn kho thành công!", Toast.LENGTH_SHORT).show()
                                trackingOrderPair = null
                                selectedTab = "COMPLETED"
                                loadOrders()
                            }
                        }
                        .onFailure { err ->
                            Toast.makeText(context, err.message ?: "Không thể hủy đơn", Toast.LENGTH_LONG).show()
                        }
                }
            },
            onOrderOrReturnChanged = { moveToTab ->
                if (moveToTab != null) {
                    selectedTab = moveToTab
                }
                loadOrders(keepTrackingOrderId = order.orderId)
            },
            onNavigateToSupportChat = {
                trackingOrderPair = null
                PushNavigationBus.emit(
                    PendingPushNavigation(
                        deepLinkRoute = "chat",
                        targetRole = "CUSTOMER"
                    )
                )
            }
        )
        return
    }

    val activeOrders = remember(ordersWithItems, returnRequestsByOrderId, searchQuery) {
        val q = searchQuery.trim().lowercase()
        ordersWithItems.filter { (order, items) ->
            val retReq = returnRequestsByOrderId[order.orderId]
            val isAct = OrderFlowRules.isOrderInActiveTab(order, retReq)
            val matchQ = q.isEmpty() ||
                order.orderCode.lowercase().contains(q) ||
                items.any { it.productName.lowercase().contains(q) }
            isAct && matchQ
        }
    }

    val allCompletedOrders = remember(ordersWithItems, returnRequestsByOrderId, searchQuery) {
        val q = searchQuery.trim().lowercase()
        ordersWithItems.filter { (order, items) ->
            val retReq = returnRequestsByOrderId[order.orderId]
            val isComp = OrderFlowRules.isOrderInCompletedTab(order, retReq)
            val matchQ = q.isEmpty() ||
                order.orderCode.lowercase().contains(q) ||
                items.any { it.productName.lowercase().contains(q) }
            isComp && matchQ
        }
    }

    val filteredCompletedOrders = remember(allCompletedOrders, completedBundleFilter) {
        allCompletedOrders.filter { (_, items) ->
            OrderFlowRules.matchesCompletedBundleFilter(items, completedBundleFilter)
        }
    }

    val displayedOrders = if (selectedTab == "ACTIVE") activeOrders else filteredCompletedOrders

    Scaffold(
        containerColor = Color(0xFFF8F9FC),
        topBar = {
            Surface(color = Color.White, shadowElevation = 1.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onBackClick) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Quay lại",
                                    tint = Color(0xFF111827)
                                )
                            }
                            Text(
                                text = "Đơn hàng của tôi",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 21.sp,
                                    color = Color(0xFF111827)
                                )
                            )
                        }

                        IconButton(onClick = { isSearchVisible = !isSearchVisible }) {
                            Icon(
                                imageVector = if (isSearchVisible) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "Tìm kiếm đơn hàng",
                                tint = Color(0xFF111827)
                            )
                        }
                    }

                    if (isSearchVisible) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .height(42.dp)
                                .clip(RoundedCornerShape(21.dp))
                                .background(Color(0xFFF3F4F6))
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = Color(0xFF111827),
                                    fontSize = 14.sp
                                ),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { innerTextField ->
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Tìm mã đơn (#SOLE...) hoặc tên giày...",
                                            color = Color(0xFF9CA3AF),
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    innerTextField()
                                }
                            )
                        }
                    }

                    // 2 Tab chính: Đang xử lý (ACTIVE) | Hoàn thành (COMPLETED)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        val isAct = selectedTab == "ACTIVE"
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTab = "ACTIVE" }
                                .padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Đang xử lý (${activeOrders.size})",
                                fontWeight = if (isAct) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (isAct) Color(0xFF111827) else Color(0xFF9CA3AF),
                                fontSize = 15.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .background(if (isAct) Color(0xFF111827) else Color(0xFFE5E7EB))
                            )
                        }

                        val isComp = selectedTab == "COMPLETED"
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTab = "COMPLETED" }
                                .padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Hoàn thành (${allCompletedOrders.size})",
                                fontWeight = if (isComp) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (isComp) Color(0xFF111827) else Color(0xFF9CA3AF),
                                fontSize = 15.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .background(if (isComp) Color(0xFF111827) else Color(0xFFE5E7EB))
                            )
                        }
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
            // [Ảnh 13] Bộ lọc nhanh Tất cả | Đơn lẻ | Đơn gộp ở Tab Hoàn thành
            if (selectedTab == "COMPLETED" && allCompletedOrders.isNotEmpty()) {
                val singleCount = remember(allCompletedOrders) {
                    allCompletedOrders.count { !OrderFlowRules.isGroupOrder(it.second) }
                }
                val groupCount = remember(allCompletedOrders) {
                    allCompletedOrders.count { OrderFlowRules.isGroupOrder(it.second) }
                }
                val chips = listOf(
                    "ALL" to "Tất cả (${allCompletedOrders.size})",
                    "SINGLE" to "Đơn lẻ ($singleCount)",
                    "GROUP" to "Đơn gộp ($groupCount)"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 12.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    chips.forEach { (code, label) ->
                        val isSel = completedBundleFilter == code
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (isSel) Color(0xFF111827) else Color.White,
                            border = BorderStroke(
                                1.dp,
                                if (isSel) Color(0xFF111827) else Color(0xFFE5E7EB)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { completedBundleFilter = code }
                        ) {
                            Text(
                                text = label,
                                color = if (isSel) Color.White else Color(0xFF4B5563),
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color(0xFF111827))
                }
            } else if (displayedOrders.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            painter = painterResource(id = R.drawable.img_not_found),
                            contentDescription = "Chưa có đơn hàng",
                            modifier = Modifier.size(150.dp),
                            contentScale = ContentScale.Fit
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Không có đơn hàng nào",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp,
                                color = Color(0xFF111827)
                            ),
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (selectedTab == "ACTIVE") {
                                "Hiện tại bạn không có đơn hàng nào đang trong quá trình xử lý, đổi trả hoặc chờ hoàn tiền."
                            } else {
                                "Chưa có đơn hàng nào phù hợp với bộ lọc này."
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = Color(0xFF6B7280),
                                lineHeight = 20.sp
                            ),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(displayedOrders, key = { it.first.orderId }) { (order, items) ->
                        val primaryItem = items.firstOrNull()
                        val unreviewedItems = items.filter {
                            it.productId.isNotBlank() && !reviewedKeys.contains("${order.orderId}_${it.productId}")
                        }
                        val isAllReviewed = unreviewedItems.isEmpty()
                        val retReq = returnRequestsByOrderId[order.orderId]

                        MyOrderCardItem(
                            order = order,
                            items = items,
                            returnRequest = retReq,
                            isCompletedTab = selectedTab == "COMPLETED",
                            unreviewedCount = unreviewedItems.size,
                            isReviewed = isAllReviewed,
                            onTrackOrderClick = {
                                trackingOrderPair = Pair(order, items)
                            },
                            onLeaveReviewClick = {
                                when {
                                    unreviewedItems.size == 1 -> {
                                        reviewTarget = Pair(order, unreviewedItems.first())
                                    }
                                    unreviewedItems.size > 1 -> {
                                        multiItemReviewPicker = Pair(order, unreviewedItems)
                                    }
                                    primaryItem != null -> {
                                        reviewTarget = Pair(order, primaryItem)
                                    }
                                }
                            },
                            onBuyAgainClick = {
                                if (primaryItem != null && primaryItem.productId.isNotBlank()) {
                                    onBuyAgainProductClick(primaryItem.productId)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Hộp thoại chọn sản phẩm cần đánh giá cho Đơn gộp nhiều sản phẩm
    if (multiItemReviewPicker != null) {
        val (targetOrder, unreviewedList) = multiItemReviewPicker!!
        AlertDialog(
            onDismissRequest = { multiItemReviewPicker = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Chọn sản phẩm muốn đánh giá",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Đơn gộp #${targetOrder.orderCode} còn ${unreviewedList.size} sản phẩm chưa đánh giá:",
                        fontSize = 12.5.sp,
                        color = Color(0xFF4B5563)
                    )
                    unreviewedList.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFF9FAFB),
                            border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    multiItemReviewPicker = null
                                    reviewTarget = targetOrder to item
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = item.imageSnapshot ?: "",
                                    contentDescription = item.productName,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.productName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        color = Color(0xFF111827),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Màu ${item.color} • Cỡ ${item.size}",
                                        fontSize = 12.sp,
                                        color = Color(0xFF6B7280)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { multiItemReviewPicker = null }) {
                    Text("Đóng", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (reviewTarget != null) {
        val (targetOrder, targetItem) = reviewTarget!!
        LeaveReviewBottomSheet(
            order = targetOrder,
            item = targetItem,
            onDismiss = { reviewTarget = null },
            onReviewSubmitted = {
                reviewTarget = null
                loadOrders()
                Toast.makeText(context, "Cảm ơn bạn đã gửi đánh giá sản phẩm!", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyOrderCardItem(
    order: Order,
    items: List<OrderItem>,
    returnRequest: ReturnRequest?,
    isCompletedTab: Boolean,
    unreviewedCount: Int,
    isReviewed: Boolean,
    onTrackOrderClick: () -> Unit,
    onLeaveReviewClick: () -> Unit,
    onBuyAgainClick: () -> Unit
) {
    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }
    val firstItem = items.firstOrNull()
    val totalQty = items.sumOf { it.quantity }.coerceAtLeast(1)
    val isGroup = OrderFlowRules.isGroupOrder(items)
    val bundleText = OrderFlowRules.getOrderBundleBadgeText(items)
    val (statusBadgeText, statusBgColor, statusTextColor) = resolveCustomerOrderBadge(order, returnRequest)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.White,
        shadowElevation = 1.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable { onTrackOrderClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(86.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFFF4F5F7)),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = firstItem?.imageSnapshot ?: "",
                    contentDescription = firstItem?.productName,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = firstItem?.productName ?: "Đơn hàng #${order.orderCode}",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.5.sp,
                        color = Color(0xFF111827)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    text = "${firstItem?.color ?: "Tiêu chuẩn"}  |  Cỡ ${firstItem?.size ?: "41"}  |  Tổng SL: $totalQty",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = Color(0xFF6B7280),
                        fontSize = 12.sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isGroup) {
                    Text(
                        text = "+ ${items.size - 1} sản phẩm khác • #${order.orderCode}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = Color(0xFF4F46E5),
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Hàng Badge: Trạng thái đơn + Phân biệt rõ Đơn gộp vs Đơn lẻ ở Tab Hoàn thành
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(statusBgColor)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = statusBadgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = statusTextColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    if (isCompletedTab) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isGroup) Color(0xFFEEF2FF) else Color(0xFFF1F5F9),
                            border = BorderStroke(
                                1.dp,
                                if (isGroup) Color(0xFFC7D2FE) else Color(0xFFE2E8F0)
                            )
                        ) {
                            Text(
                                text = bundleText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isGroup) Color(0xFF4338CA) else Color(0xFF475569),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp
                                ),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (returnRequest?.status?.uppercase() == "REJECTED") {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFFEF2F2))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Từ chối Đổi/Trả",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = Color(0xFFB91C1C),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // [Ảnh 13] Ngày hoàn tất định dạng rõ dd/MM/yyyy ở Tab Hoàn thành
                if (isCompletedTab) {
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = OrderFlowRules.formatCompletedOrderDateLabel(order),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = Color(0xFF6B7280),
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.5.sp
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${numFormat.format(order.totalAmount.toLong())}đ",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp,
                            color = Color(0xFF111827)
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    if (!isCompletedTab) {
                        Button(
                            onClick = onTrackOrderClick,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (order.paymentStatus.uppercase() == "REFUND_PENDING") {
                                    Color(0xFFEA580C)
                                } else {
                                    Color(0xFF111827)
                                },
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text(
                                text = if (order.paymentStatus.uppercase() == "REFUND_PENDING") "Xem hoàn tiền" else "Theo dõi đơn",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else {
                        val canReviewOrder = order.orderStatus.uppercase() in setOf("DELIVERED", "COMPLETED", "EXCHANGED")
                        if (canReviewOrder && !isReviewed) {
                            Button(
                                onClick = onLeaveReviewClick,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF111827),
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(
                                    text = if (unreviewedCount > 1) "Đánh giá ($unreviewedCount)" else "Đánh giá",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        } else {
                            Button(
                                onClick = onBuyAgainClick,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF111827),
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(
                                    text = "Mua lại",
                                    fontSize = 11.sp,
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

/**
 * Màn hình Chi tiết & Theo dõi hành trình Đơn hàng (Track Order):
 * - Tự động đánh dấu đã đọc toàn bộ thông báo của đơn hàng (Ảnh 1)
 * - Hiển thị thẻ Chờ hoàn tiền & biểu mẫu nhập STK ngân hàng (Ảnh 8)
 * - Hiển thị Tiến trình Đổi/Trả, Lý do từ chối + nút Chat CSKH, nút Đã nhận sản phẩm đổi mới, và ẩn nút gửi lặp (Ảnh 13)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackOrderScreen(
    order: Order,
    items: List<OrderItem>,
    initialReturnRequest: ReturnRequest? = null,
    onBackClick: () -> Unit,
    onConfirmReceived: () -> Unit,
    onCancelOrder: (reason: String, bankName: String?, accountNumber: String?, accountHolder: String?) -> Unit,
    onOrderOrReturnChanged: (moveToTab: String?) -> Unit = {},
    onNavigateToSupportChat: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val orderRepository = remember { OrderRepository() }
    val notificationRepository = remember { NotificationRepository() }
    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }
    val dateFormat = remember { SimpleDateFormat("dd 'thg' MM", Locale.forLanguageTag("vi-VN")) }
    val fullDateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("vi-VN")) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.forLanguageTag("vi-VN")) }

    var liveOrder by remember(order) { mutableStateOf(order) }
    var returnRequest by remember(order.orderId, initialReturnRequest) { mutableStateOf(initialReturnRequest) }

    // [Ảnh 1] Đánh dấu đã đọc đồng loạt thông báo cùng orderId ngay khi mở TrackOrderScreen + Tải ReturnRequest thực tế
    LaunchedEffect(order.orderId) {
        val uid = UserSessionManager.currentUser.value?.userId
            ?: UserSessionManager.getActiveUserId()
            ?: order.userId
        if (uid.isNotBlank() && order.orderId.isNotBlank()) {
            notificationRepository.markOrderNotificationsAsRead(uid, order.orderId)
        }
        orderRepository.getOrderDetailWithItems(order.orderId).onSuccess { (freshOrder, _) ->
            liveOrder = freshOrder
        }
        orderRepository.getReturnRequestForOrder(order.orderId, uid).onSuccess { req ->
            returnRequest = req
        }
    }

    val statusUpper = liveOrder.orderStatus.uppercase()
    val payUpper = liveOrder.paymentStatus.uppercase()
    val activeStep = when (statusUpper) {
        "PENDING", "AWAITING_PAYMENT", "CONFIRMED", "PACKING" -> 1
        "SHIPPING" -> 2
        "IN_DELIVERY", "EXCHANGE_SHIPPING" -> 3
        "DELIVERED", "COMPLETED", "EXCHANGED", "RETURNED", "RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_PROCESSING" -> 4
        else -> 0 // CANCELLED
    }

    val statusHeadline = when {
        statusUpper == "CANCELLED" && payUpper == "REFUND_PENDING" ->
            "Đơn đã hủy • Chờ cửa hàng hoàn tiền"
        statusUpper == "CANCELLED" && payUpper == "REFUNDED" ->
            "Đơn đã hủy • Đã hoàn tiền thành công"
        statusUpper == "RETURN_REQUESTED" ->
            "Chờ cửa hàng duyệt yêu cầu Đổi / Trả"
        statusUpper == "RETURN_APPROVED" ->
            "Đã duyệt Đổi / Trả • Chờ thu hồi hàng"
        statusUpper == "RETURN_PROCESSING" ->
            "Kho đã nhận hàng hoàn"
        statusUpper == "EXCHANGE_SHIPPING" ->
            "Đang giao sản phẩm đổi mới đến bạn"
        statusUpper == "EXCHANGED" ->
            "Đã đổi sản phẩm thành công"
        statusUpper == "RETURNED" ->
            "Đã trả hàng & hoàn tiền thành công"
        statusUpper == "AWAITING_PAYMENT" ->
            "Đơn hàng đang chờ thanh toán VietQR"
        statusUpper == "PENDING" ->
            "Đơn hàng đang chờ cửa hàng xác nhận"
        statusUpper in setOf("CONFIRMED", "PACKING") ->
            "Đã xác nhận & đang đóng gói tại kho"
        statusUpper in setOf("SHIPPING", "IN_DELIVERY") ->
            "Đơn hàng đang trên đường giao đến bạn"
        statusUpper in setOf("DELIVERED", "COMPLETED") ->
            "Đơn hàng đã giao thành công"
        statusUpper == "CANCELLED" ->
            "Đơn hàng đã bị hủy"
        else -> liveOrder.orderStatus
    }

    var showCancelDialog by remember { mutableStateOf(false) }
    var showReturnSheet by remember { mutableStateOf(false) }
    var showConfirmExchangeReceivedDialog by remember { mutableStateOf(false) }
    var showBankInfoForm by remember(liveOrder.paymentStatus, liveOrder.refundAccountNumber) {
        mutableStateOf(payUpper == "REFUND_PENDING" && liveOrder.refundAccountNumber.isNullOrBlank())
    }
    var isSavingBankInfo by remember { mutableStateOf(false) }

    val canSubmitReturn = remember(liveOrder, returnRequest) {
        OrderFlowRules.canSubmitReturnRequest(liveOrder, returnRequest)
    }

    val createdDate = liveOrder.createdAt.toDate()
    val updatedDate = liveOrder.updatedAt.toDate()
    val timelineEvents = remember(liveOrder, returnRequest) {
        buildList {
            if (payUpper == "REFUNDED") {
                val refDate = (liveOrder.refundedAt ?: liveOrder.updatedAt).toDate()
                add(
                    Triple(
                        "Đã hoàn tiền thành công - ${dateFormat.format(refDate)}",
                        "Mã giao dịch: ${liveOrder.refundTransactionRef ?: "Đã xác nhận"}",
                        timeFormat.format(refDate)
                    )
                )
            }
            when (statusUpper) {
                "CANCELLED" -> {
                    add(
                        Triple(
                            "Đơn hàng đã bị hủy - ${dateFormat.format(updatedDate)}",
                            "Lý do: ${liveOrder.cancelReason?.ifBlank { "Đơn hàng đã hủy & hoàn trả tồn kho" } ?: "Đơn hàng đã hủy & hoàn trả tồn kho"}",
                            timeFormat.format(updatedDate)
                        )
                    )
                }
                "EXCHANGED" -> {
                    add(
                        Triple(
                            "Hoàn tất đổi sản phẩm - ${dateFormat.format(updatedDate)}",
                            "Bạn đã nhận thành công sản phẩm Size ${returnRequest?.requestedSize ?: "mới"}",
                            timeFormat.format(updatedDate)
                        )
                    )
                }
                "RETURNED" -> {
                    add(
                        Triple(
                            "Hoàn tất trả hàng & hoàn tiền - ${dateFormat.format(updatedDate)}",
                            "Kho đã kiểm định và hoàn trả tiền cho đơn hàng",
                            timeFormat.format(updatedDate)
                        )
                    )
                }
                "DELIVERED", "COMPLETED", "RETURN_REQUESTED", "RETURN_APPROVED", "RETURN_PROCESSING", "EXCHANGE_SHIPPING" -> {
                    add(
                        Triple(
                            "Giao hàng thành công - ${dateFormat.format(updatedDate)}",
                            "Người nhận: ${liveOrder.receiverName} • Đã giao tại ${liveOrder.shippingAddress}",
                            timeFormat.format(updatedDate)
                        )
                    )
                    add(
                        Triple(
                            "Đã xác nhận & đóng gói xuất kho - ${dateFormat.format(createdDate)}",
                            "Kho tổng SoleSense Chính Hãng • Kiểm định chất lượng & tem",
                            timeFormat.format(createdDate)
                        )
                    )
                }
                "SHIPPING", "IN_DELIVERY" -> {
                    add(
                        Triple(
                            "Đang giao đến địa chỉ người nhận - ${dateFormat.format(updatedDate)}",
                            "Đơn vị vận chuyển đang giao tới: ${liveOrder.shippingAddress}",
                            timeFormat.format(updatedDate)
                        )
                    )
                    add(
                        Triple(
                            "Đã xác nhận & bàn giao vận chuyển - ${dateFormat.format(createdDate)}",
                            "Kho tổng SoleSense Chính Hãng",
                            timeFormat.format(createdDate)
                        )
                    )
                }
                "CONFIRMED", "PACKING" -> {
                    add(
                        Triple(
                            "Cửa hàng đã xác nhận & đang đóng gói - ${dateFormat.format(updatedDate)}",
                            "Kiểm định chất lượng giày & đóng gói tiêu chuẩn tại Kho SoleSense",
                            timeFormat.format(updatedDate)
                        )
                    )
                }
                "AWAITING_PAYMENT" -> {
                    add(
                        Triple(
                            "Đang chờ xác nhận thanh toán VietQR - ${dateFormat.format(createdDate)}",
                            "Hệ thống tạm giữ tồn kho 5 phút chờ chuyển khoản",
                            timeFormat.format(createdDate)
                        )
                    )
                }
            }
            add(
                Triple(
                    "Đã tạo đơn hàng #${liveOrder.orderCode} - ${dateFormat.format(createdDate)}",
                    "Phương thức: ${if (liveOrder.paymentMethod == "QR_CODE") "VietQR" else "COD"} • Người nhận: ${liveOrder.receiverName} (${liveOrder.receiverPhone})",
                    timeFormat.format(createdDate)
                )
            )
        }
    }

    Scaffold(
        containerColor = Color(0xFFF8F9FC),
        topBar = {
            Surface(color = Color.White, shadowElevation = 1.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                            tint = Color(0xFF111827)
                        )
                    }
                    Text(
                        text = "Đơn hàng #${liveOrder.orderCode}",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            color = Color(0xFF111827)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            // 1. Danh sách sản phẩm trong đơn hàng
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
                shadowElevation = 1.5.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SẢN PHẨM TRONG ĐƠN (${items.sumOf { it.quantity }.coerceAtLeast(1)})",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF6B7280)
                            )
                        )
                        Text(
                            text = OrderFlowRules.getOrderBundleBadgeText(items),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (OrderFlowRules.isGroupOrder(items)) Color(0xFF4338CA) else Color(0xFF475569)
                            )
                        )
                    }
                    items.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFFF4F5F7)),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = item.imageSnapshot ?: "",
                                    contentDescription = item.productName,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(6.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.productName,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp,
                                        color = Color(0xFF111827)
                                    )
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "Màu: ${item.color}  |  Cỡ: ${item.size}  |  SL: x${item.quantity}",
                                    style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFF6B7280))
                                )
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = "${numFormat.format((item.unitPrice * item.quantity).toLong())} ₫",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp,
                                        color = Color(0xFF111827)
                                    )
                                )
                            }
                        }
                        if (idx < items.lastIndex) {
                            HorizontalDivider(color = Color(0xFFF3F4F6))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2. Thanh tiến trình 4 bước giao hàng (ẩn khi đơn đang/đã Đổi/Trả để tránh trùng lặp với thẻ Tiến trình Đổi/Trả bên dưới)
            val isReturnOrExchangeState = statusUpper in setOf(
                "RETURN_REQUESTED",
                "RETURN_APPROVED",
                "RETURN_PROCESSING",
                "EXCHANGE_SHIPPING",
                "RETURNED",
                "EXCHANGED"
            )

            if (!isReturnOrExchangeState) {
                val steps = listOf(
                    Icons.Default.ShoppingCart to 1,
                    Icons.AutoMirrored.Filled.Send to 2,
                    Icons.Default.LocationOn to 3,
                    Icons.Default.CheckCircle to 4
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    steps.forEachIndexed { idx, (iconVec, stepNum) ->
                        val isDone = activeStep >= stepNum
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = iconVec,
                                contentDescription = null,
                                tint = if (isDone) Color(0xFF111827) else Color(0xFFD1D5DB),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.height(5.dp))
                            Box(
                                modifier = Modifier
                                    .size(15.dp)
                                    .clip(CircleShape)
                                    .background(if (isDone) Color(0xFF111827) else Color(0xFFD1D5DB)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(9.dp)
                                )
                            }
                        }

                        if (idx < steps.lastIndex) {
                            Text(
                                text = "- - -",
                                color = if (activeStep > stepNum) Color(0xFF111827) else Color(0xFFD1D5DB),
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }

            Text(
                text = statusHeadline,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.5.sp,
                    lineHeight = 20.sp,
                    color = when {
                        payUpper == "REFUND_PENDING" -> Color(0xFFC2410C)
                        statusUpper == "CANCELLED" && payUpper != "REFUNDED" -> Color(0xFFDC2626)
                        else -> Color(0xFF111827)
                    }
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
            )

            // [Ảnh 8] Thẻ Trạng thái Hoàn tiền & Biểu mẫu cung cấp STK ngân hàng cho đơn REFUND_PENDING / REFUNDED
            if (payUpper == "REFUND_PENDING" || (statusUpper == "CANCELLED" && payUpper == "REFUNDED")) {
                Spacer(modifier = Modifier.height(14.dp))
                val refundAmt = (if (liveOrder.refundAmount > 0.0) liveOrder.refundAmount else liveOrder.totalAmount).toLong()
                var bankNameInput by remember(liveOrder.refundBankName) {
                    mutableStateOf(liveOrder.refundBankName.orEmpty())
                }
                var accNumInput by remember(liveOrder.refundAccountNumber) {
                    mutableStateOf(liveOrder.refundAccountNumber.orEmpty())
                }
                var accHolderInput by remember(liveOrder.refundAccountHolder) {
                    mutableStateOf(liveOrder.refundAccountHolder.orEmpty())
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (payUpper == "REFUNDED") Color(0xFFF0F9FF) else Color(0xFFFFF7ED),
                    border = BorderStroke(
                        1.5.dp,
                        if (payUpper == "REFUNDED") Color(0xFF7DD3FC) else Color(0xFFFDBA74)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (payUpper == "REFUNDED") {
                                "✓ ĐÃ HOÀN TIỀN THÀNH CÔNG: ${numFormat.format(refundAmt)} ₫"
                            } else {
                                "⏳ ĐANG CHỜ HOÀN TIỀN: ${numFormat.format(refundAmt)} ₫"
                            },
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            color = if (payUpper == "REFUNDED") Color(0xFF0369A1) else Color(0xFFC2410C)
                        )

                        if (payUpper == "REFUNDED") {
                            Text(
                                text = "Mã giao dịch hoàn tiền: ${liveOrder.refundTransactionRef ?: "Đã xác nhận"}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF15803D)
                            )
                            liveOrder.refundedAt?.let {
                                Text(
                                    text = "Thời gian hoàn trả: ${fullDateFormat.format(it.toDate())}",
                                    fontSize = 12.sp,
                                    color = Color(0xFF4B5563)
                                )
                            }
                            if (!liveOrder.refundProofUrl.isNullOrBlank()) {
                                Text(
                                    text = "Chứng từ chuyển khoản từ SoleSense:",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF374151)
                                )
                                AsyncImage(
                                    model = liveOrder.refundProofUrl,
                                    contentDescription = "Chứng từ hoàn tiền",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(1.dp, Color(0xFFBAE6FD), RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        } else {
                            if (!liveOrder.refundAccountNumber.isNullOrBlank() && !showBankInfoForm) {
                                Text(
                                    text = "Tài khoản nhận hoàn: ${liveOrder.refundBankName} • ${liveOrder.refundAccountNumber} (${liveOrder.refundAccountHolder})",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF7C2D12)
                                )
                                Text(
                                    text = "Quản trị viên SoleSense đang kiểm tra và sẽ chuyển khoản hoàn trả trong thời gian sớm nhất.",
                                    fontSize = 12.sp,
                                    color = Color(0xFF9A3412)
                                )
                                OutlinedButton(
                                    onClick = { showBankInfoForm = true },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color(0xFFEA580C)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEA580C))
                                ) {
                                    Text("Cập nhật lại STK ngân hàng", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Text(
                                    text = "Vui lòng cung cấp chính xác thông tin tài khoản ngân hàng để cửa hàng hoàn trả số tiền ${numFormat.format(refundAmt)} ₫:",
                                    fontSize = 12.5.sp,
                                    color = Color(0xFF9A3412)
                                )
                                OutlinedTextField(
                                    value = bankNameInput,
                                    onValueChange = { bankNameInput = it },
                                    label = { Text("Tên ngân hàng (VD: MB Bank, Vietcombank) *") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = accNumInput,
                                    onValueChange = { accNumInput = it },
                                    label = { Text("Số tài khoản nhận hoàn *") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = accHolderInput,
                                    onValueChange = { accHolderInput = it },
                                    label = { Text("Tên chủ tài khoản (IN HOA KHÔNG DẤU) *") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                isSavingBankInfo = true
                                                val res = orderRepository.submitCustomerRefundBankInfo(
                                                    orderId = liveOrder.orderId,
                                                    bankName = bankNameInput,
                                                    accountNumber = accNumInput,
                                                    accountHolder = accHolderInput
                                                )
                                                isSavingBankInfo = false
                                                res.onSuccess {
                                                    liveOrder = liveOrder.copy(
                                                        refundBankName = bankNameInput.trim(),
                                                        refundAccountNumber = accNumInput.trim(),
                                                        refundAccountHolder = accHolderInput.trim().uppercase()
                                                    )
                                                    notificationRepository.notifyRefundBankInfoSubmittedToAdmin(
                                                        orderId = liveOrder.orderId,
                                                        orderCode = liveOrder.orderCode,
                                                        customerName = liveOrder.receiverName,
                                                        bankName = bankNameInput.trim(),
                                                        accountNumber = accNumInput.trim()
                                                    )
                                                    showBankInfoForm = false
                                                    onOrderOrReturnChanged(null)
                                                    Toast.makeText(
                                                        context,
                                                        "Đã lưu tài khoản nhận hoàn tiền!",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }.onFailure { err ->
                                                    Toast.makeText(context, err.message ?: "Lỗi lưu STK", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        },
                                        enabled = !isSavingBankInfo &&
                                            bankNameInput.isNotBlank() &&
                                            accNumInput.isNotBlank() &&
                                            accHolderInput.isNotBlank(),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            text = if (isSavingBankInfo) "Đang lưu..." else "Lưu thông tin nhận hoàn tiền",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp
                                        )
                                    }
                                    if (!liveOrder.refundAccountNumber.isNullOrBlank()) {
                                        TextButton(onClick = { showBankInfoForm = false }) {
                                            Text("Hủy")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // [Ảnh 13] Thẻ Tiến trình Đổi size / Trả hàng hoàn tiền khi đã có ReturnRequest
            if (returnRequest != null) {
                val req = returnRequest!!
                val reqStatus = req.status.uppercase()
                val isExchange = req.type.uppercase() == "EXCHANGE"
                Spacer(modifier = Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (reqStatus == "REJECTED") Color(0xFFFEF2F2) else Color.White,
                    border = BorderStroke(
                        1.5.dp,
                        when (reqStatus) {
                            "REJECTED" -> Color(0xFFFCA5A5)
                            "COMPLETED" -> Color(0xFF86EFAC)
                            else -> Color(0xFF93C5FD)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isExchange) {
                                "TIẾN TRÌNH ĐỔI SIZE (${req.currentSize ?: "?"} → ${req.requestedSize ?: "?"})"
                            } else {
                                "TIẾN TRÌNH TRẢ HÀNG & HOÀN TIỀN"
                            },
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            color = if (reqStatus == "REJECTED") Color(0xFFB91C1C) else Color(0xFF1E3A8A)
                        )

                        if (reqStatus == "REJECTED") {
                            // Locked Rule #2: Banner Lý do từ chối + khóa gửi lại + nút liên hệ CSKH qua Chat
                            Text(
                                text = "Yêu cầu đã bị từ chối bởi cửa hàng",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                color = Color(0xFFDC2626)
                            )
                            Text(
                                text = "Lý do từ chối: ${req.adminNote?.ifBlank { "Chưa đủ điều kiện đổi/trả theo chính sách cửa hàng." } ?: "Chưa đủ điều kiện đổi/trả theo chính sách cửa hàng."}",
                                fontSize = 13.sp,
                                color = Color(0xFF7F1D1D)
                            )
                            Text(
                                text = "Lưu ý: Mỗi đơn hàng chỉ gửi yêu cầu Đổi/Trả trực tuyến 1 lần để tránh trùng lặp. Nếu bạn cần khiếu nại hoặc bổ sung bằng chứng, vui lòng liên hệ trực tiếp chuyên viên Hỗ trợ.",
                                fontSize = 12.sp,
                                color = Color(0xFF991B1B)
                            )
                            Button(
                                onClick = onNavigateToSupportChat,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Liên hệ Hỗ trợ viên qua Chat", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        } else {
                            val returnStepIndex = when (reqStatus) {
                                "PENDING" -> 1
                                "APPROVED" -> 2
                                "ITEM_RECEIVED", "EXCHANGE_SHIPPING" -> 3
                                "COMPLETED" -> 4
                                else -> 1
                            }
                            val stepLabels = if (isExchange) {
                                listOf("Gửi YC", "Đã duyệt", "Xuất đổi", "Hoàn tất")
                            } else {
                                listOf("Gửi YC", "Đã duyệt", "Kho nhận", "Hoàn tiền")
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                stepLabels.forEachIndexed { idx, sLabel ->
                                    val done = returnStepIndex >= (idx + 1)
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(if (done) Color(0xFF2563EB) else Color(0xFFE5E7EB)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "${idx + 1}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (done) Color.White else Color(0xFF6B7280)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = sLabel,
                                            fontSize = 10.5.sp,
                                            fontWeight = if (done) FontWeight.Bold else FontWeight.Normal,
                                            color = if (done) Color(0xFF1E3A8A) else Color(0xFF6B7280),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            Text(
                                text = "Lý do của bạn: ${req.reason}",
                                fontSize = 12.5.sp,
                                color = Color(0xFF374151)
                            )

                            if (!req.adminNote.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFFF3F4F6),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Phản hồi từ cửa hàng: ${req.adminNote}",
                                        fontSize = 12.sp,
                                        color = Color(0xFF1F2937),
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            if (reqStatus == "EXCHANGE_SHIPPING") {
                                Button(
                                    onClick = { showConfirmExchangeReceivedDialog = true },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    Text(
                                        text = "Đã nhận sản phẩm đổi mới",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                            }

                            val finalProofUrl = req.refundProofUrl?.ifBlank { null } ?: liveOrder.refundProofUrl?.ifBlank { null }
                            val finalTxRef = req.refundTransactionRef?.ifBlank { null } ?: liveOrder.refundTransactionRef?.ifBlank { null }
                            if (reqStatus == "COMPLETED" && !isExchange) {
                                Text(
                                    text = "✓ Đã hoàn tiền thành công${if (finalTxRef != null) " (Mã GD: $finalTxRef)" else ""}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF15803D)
                                )
                                if (finalProofUrl != null) {
                                    AsyncImage(
                                        model = finalProofUrl,
                                        contentDescription = "Biên lai hoàn tiền trả hàng",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(160.dp)
                                            .clip(RoundedCornerShape(12.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 3. Thông tin giao hàng & Chi tiết thanh toán
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "THÔNG TIN GIAO HÀNG & THANH TOÁN",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF6B7280)
                        )
                    )
                    Text(
                        text = "Người nhận: ${liveOrder.receiverName} • ${liveOrder.receiverPhone}",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF111827)
                    )
                    Text(
                        text = "Địa chỉ: ${liveOrder.shippingAddress}",
                        fontSize = 12.5.sp,
                        color = Color(0xFF4B5563)
                    )
                    if (!liveOrder.note.isNullOrBlank()) {
                        Text(
                            text = "Ghi chú: ${liveOrder.note}",
                            fontSize = 12.sp,
                            color = Color(0xFF6B7280)
                        )
                    }
                    HorizontalDivider(color = Color(0xFFF3F4F6))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Phương thức thanh toán", fontSize = 12.5.sp, color = Color(0xFF6B7280))
                        Text(
                            text = if (liveOrder.paymentMethod == "QR_CODE") "Chuyển khoản VietQR" else "Thanh toán khi nhận hàng (COD)",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF111827)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Trạng thái thanh toán", fontSize = 12.5.sp, color = Color(0xFF6B7280))
                        val (payLabel, payColor) = when (payUpper) {
                            "SUCCESS", "PAID" -> "Đã thanh toán" to Color(0xFF16A34A)
                            "REFUND_PENDING" -> "Chờ hoàn tiền" to Color(0xFFC2410C)
                            "REFUNDED" -> "Đã hoàn tiền" to Color(0xFF0369A1)
                            "FAILED", "CANCELLED" -> "Đã hủy / Thất bại" to Color(0xFFDC2626)
                            else -> "Chưa thanh toán" to Color(0xFFD97706)
                        }
                        Text(
                            text = payLabel,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = payColor
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Tạm tính tiền hàng", fontSize = 12.5.sp, color = Color(0xFF6B7280))
                        Text("${numFormat.format(liveOrder.subtotal.toLong())} ₫", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Phí vận chuyển", fontSize = 12.5.sp, color = Color(0xFF6B7280))
                        Text("${numFormat.format(liveOrder.shippingFee.toLong())} ₫", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                    if (liveOrder.discount > 0) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Giảm giá Voucher", fontSize = 12.5.sp, color = Color(0xFF16A34A))
                            Text("-${numFormat.format(liveOrder.discount.toLong())} ₫", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF16A34A))
                        }
                    }
                    HorizontalDivider(color = Color(0xFFF3F4F6))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Tổng thanh toán", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827))
                        Text("${numFormat.format(liveOrder.totalAmount.toLong())} ₫", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFE53935))
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 4. Lịch sử cập nhật trạng thái
            Text(
                text = "Lịch sử trạng thái đơn hàng",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    color = Color(0xFF111827)
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            timelineEvents.forEachIndexed { index, (title, subtitle, timeStr) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, Color(0xFF111827), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (index == 0) Color(0xFF111827) else Color(0xFF6B7280))
                            )
                        }

                        if (index < timelineEvents.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .width(1.5.dp)
                                    .height(36.dp)
                                    .background(Color(0xFFD1D5DB))
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF111827),
                                    fontSize = 14.sp
                                )
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = Color(0xFF6B7280),
                                    fontSize = 12.sp
                                )
                            )
                        }

                        Text(
                            text = timeStr,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = Color(0xFF6B7280),
                                fontSize = 11.sp
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 5. Các nút thao tác nghiệp vụ đơn hàng
            if (statusUpper in setOf("PENDING", "AWAITING_PAYMENT", "CONFIRMED", "PACKING", "SHIPPING", "IN_DELIVERY")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (OrderFlowRules.canCancelOrder(statusUpper, isAdminOverride = false)) {
                        OutlinedButton(
                            onClick = { showCancelDialog = true },
                            shape = RoundedCornerShape(24.dp),
                            border = BorderStroke(1.2.dp, Color(0xFFDC2626)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Hủy đơn hàng", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (statusUpper in setOf("SHIPPING", "IN_DELIVERY")) {
                        Button(
                            onClick = onConfirmReceived,
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Đã nhận được hàng", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else if (canSubmitReturn) {
                // [Ảnh 13] Chỉ hiển thị nút Yêu cầu Đổi size / Trả hàng khi canSubmitReturnRequest == true
                OutlinedButton(
                    onClick = { showReturnSheet = true },
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.2.dp, Color(0xFF111827)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF111827)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Yêu cầu Đổi size / Trả hàng", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // Dialog Xác nhận khách đã nhận sản phẩm đổi mới (EXCHANGE_SHIPPING -> COMPLETED / EXCHANGED)
    if (showConfirmExchangeReceivedDialog && returnRequest != null) {
        val req = returnRequest!!
        var isCompleting by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!isCompleting) showConfirmExchangeReceivedDialog = false },
            containerColor = Color.White,
            title = {
                Text("Xác nhận đã nhận sản phẩm đổi mới?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Text(
                    text = "Bạn xác nhận đã nhận đôi giày Size ${req.requestedSize ?: "mới"} nguyên vẹn và hài lòng với sản phẩm đổi mới?",
                    fontSize = 13.5.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isCompleting = true
                            val res = orderRepository.completeExchangeWithTransaction(
                                returnId = req.returnId,
                                orderId = liveOrder.orderId
                            )
                            isCompleting = false
                            res.onSuccess {
                                showConfirmExchangeReceivedDialog = false
                                notificationRepository.notifyReturnStepUpdated(
                                    returnId = req.returnId,
                                    targetUserId = liveOrder.userId,
                                    orderId = liveOrder.orderId,
                                    orderCode = liveOrder.orderCode,
                                    type = req.type,
                                    stepStatus = "COMPLETED"
                                )
                                orderRepository.getOrderDetailWithItems(liveOrder.orderId).onSuccess { (f, _) ->
                                    liveOrder = f
                                }
                                val activeUid = UserSessionManager.currentUser.value?.userId
                                    ?: UserSessionManager.getActiveUserId()
                                    ?: liveOrder.userId
                                orderRepository.getReturnRequestForOrder(liveOrder.orderId, activeUid).onSuccess { r ->
                                    returnRequest = r
                                }
                                onOrderOrReturnChanged("COMPLETED")
                                Toast.makeText(
                                    context,
                                    "Đã hoàn tất đổi size! Đơn hàng đã chuyển sang mục Hoàn thành.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Lỗi xác nhận", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    enabled = !isCompleting,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Text(if (isCompleting) "Đang xử lý..." else "Đã nhận hàng đổi", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmExchangeReceivedDialog = false }, enabled = !isCompleting) {
                    Text("Đóng")
                }
            }
        )
    }

    // Hộp thoại Hủy đơn hàng phía Khách (kèm cảnh báo tài chính rõ ràng + nhập STK nếu đơn đã thanh toán VietQR)
    if (showCancelDialog) {
        val isPaidQr = OrderFlowRules.isPaidOrderRequiringRefundOnCancel(
            liveOrder.paymentMethod,
            liveOrder.paymentStatus
        )
        val reasons = listOf(
            "Muốn thay đổi địa chỉ hoặc số điện thoại nhận hàng",
            "Muốn đổi kích cỡ (Size) / màu sắc hoặc áp dụng mã giảm giá",
            "Tìm thấy mẫu giày khác phù hợp hơn",
            "Đổi ý, chưa có nhu cầu mua lúc này"
        )
        var selectedReason by remember { mutableStateOf(reasons.first()) }
        var refundBank by remember { mutableStateOf(liveOrder.refundBankName.orEmpty()) }
        var refundAccNo by remember { mutableStateOf(liveOrder.refundAccountNumber.orEmpty()) }
        var refundHolder by remember { mutableStateOf(liveOrder.refundAccountHolder.orEmpty()) }

        AlertDialog(
            onDismissRequest = { showCancelDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Xác nhận hủy đơn #${liveOrder.orderCode}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isPaidQr) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFFF7ED),
                            border = BorderStroke(1.5.dp, Color(0xFFF97316)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "💳 Bạn đã thanh toán VietQR ${numFormat.format(liveOrder.totalAmount.toLong())} ₫. Sau khi hủy, đơn hàng sẽ chuyển sang trạng thái Chờ hoàn tiền (nằm tại mục Đang xử lý) cho tới khi Quản trị viên chuyển khoản hoàn trả đầy đủ!",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFC2410C),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    } else {
                        Text(
                            text = "Vui lòng chọn lý do hủy đơn hàng (sản phẩm sẽ được hoàn trả tồn kho ngay lập tức):",
                            fontSize = 13.sp,
                            color = Color(0xFF4B5563)
                        )
                    }

                    reasons.forEach { r ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedReason = r }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedReason == r,
                                onClick = { selectedReason = r }
                            )
                            Text(
                                text = r,
                                fontSize = 12.5.sp,
                                color = Color(0xFF111827)
                            )
                        }
                    }

                    if (isPaidQr) {
                        HorizontalDivider(color = Color(0xFFE5E7EB))
                        Text(
                            text = "Thông tin tài khoản ngân hàng nhận hoàn tiền (khuyến khích điền ngay):",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF111827)
                        )
                        OutlinedTextField(
                            value = refundBank,
                            onValueChange = { refundBank = it },
                            label = { Text("Tên ngân hàng (VD: MB Bank, VCB)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = refundAccNo,
                            onValueChange = { refundAccNo = it },
                            label = { Text("Số tài khoản") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = refundHolder,
                            onValueChange = { refundHolder = it },
                            label = { Text("Chủ tài khoản (IN HOA)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelDialog = false
                        onCancelOrder(
                            selectedReason,
                            refundBank.trim().ifBlank { null },
                            refundAccNo.trim().ifBlank { null },
                            refundHolder.trim().ifBlank { null }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text(
                        text = if (isPaidQr) "Xác nhận hủy & Chờ hoàn tiền" else "Xác nhận hủy",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelDialog = false }) {
                    Text("Đóng", color = Color(0xFF4B5563))
                }
            }
        )
    }

    // [Ảnh 12 & 13] BottomSheet Gửi yêu cầu Đổi size / Trả hàng hoàn tiền
    if (showReturnSheet) {
        ReturnRequestBottomSheet(
            order = liveOrder,
            items = items,
            onDismiss = { showReturnSheet = false },
            onReturnSubmitted = { createdReq ->
                showReturnSheet = false
                returnRequest = createdReq
                liveOrder = liveOrder.copy(
                    orderStatus = "RETURN_REQUESTED",
                    activeReturnId = createdReq.returnId,
                    returnStatus = "PENDING"
                )
                onOrderOrReturnChanged("ACTIVE")
            }
        )
    }
}

/**
 * [Ảnh 12 & 13] BottomSheet Đổi size / Trả hàng:
 * - skipPartiallyExpanded = true + verticalScroll + navigationBarsPadding() + imePadding() (không bao giờ bị khuất nút!)
 * - Tải biến thể còn hàng thực tế từ ProductRepository khi chọn EXCHANGE
 * - Yêu cầu thông tin tài khoản nhận hoàn tiền + đính kèm ảnh minh chứng Cloudinary khi chọn RETURN
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReturnRequestBottomSheet(
    order: Order,
    items: List<OrderItem>,
    onDismiss: () -> Unit,
    onReturnSubmitted: (ReturnRequest) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val orderRepository = remember { OrderRepository() }
    val productRepository = remember { ProductRepository() }
    val notificationRepository = remember { NotificationRepository() }

    val returnReasons = listOf(
        "Muốn đổi sang kích cỡ (Size) khác cho vừa chân",
        "Sản phẩm có lỗi kỹ thuật / bung keo từ nhà sản xuất",
        "Cửa hàng giao nhầm mẫu hoặc nhầm size so với đơn đặt",
        "Sản phẩm thực tế không giống mô tả"
    )

    var selectedItemIndex by remember { mutableIntStateOf(0) }
    val selectedItem = items.getOrNull(selectedItemIndex) ?: items.firstOrNull()

    var requestType by remember { mutableStateOf("EXCHANGE") } // EXCHANGE hoặc RETURN
    var selectedReason by remember { mutableStateOf(returnReasons.first()) }
    var description by remember { mutableStateOf("") }

    // Biến thể thực tế còn tồn kho cho EXCHANGE
    var availableExchangeVariants by remember { mutableStateOf<List<Variant>>(emptyList()) }
    var isLoadingVariants by remember { mutableStateOf(false) }
    var selectedExchangeVariant by remember { mutableStateOf<Variant?>(null) }

    // Thông tin ngân hàng cho RETURN
    var refundBankName by remember { mutableStateOf(order.refundBankName.orEmpty()) }
    var refundAccountNumber by remember { mutableStateOf(order.refundAccountNumber.orEmpty()) }
    var refundAccountHolder by remember { mutableStateOf(order.refundAccountHolder.orEmpty()) }

    // Ảnh minh chứng upload lên Cloudinary
    var evidenceUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var isSubmittingReturn by remember { mutableStateOf(false) }

    val evidencePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            evidenceUris = (evidenceUris + uris).distinct().take(CloudinaryHelper.MAX_REVIEW_IMAGES)
        }
    }

    LaunchedEffect(selectedItem?.productId, selectedItem?.variantId, selectedItem?.size) {
        val pid = selectedItem?.productId.orEmpty()
        if (pid.isNotBlank()) {
            isLoadingVariants = true
            productRepository.getVariantsByProductId(pid).onSuccess { allVars ->
                val needQty = (selectedItem?.quantity ?: 1).coerceAtLeast(1)
                val filtered = allVars.filter { v ->
                    v.stock >= needQty &&
                        v.status.uppercase() != "DISABLED" &&
                        !(v.variantId == selectedItem?.variantId ||
                            (v.size.equals(selectedItem?.size.orEmpty(), ignoreCase = true) &&
                                v.color.equals(selectedItem?.color.orEmpty(), ignoreCase = true)))
                }.sortedBy { it.size }
                availableExchangeVariants = filtered
                selectedExchangeVariant = filtered.firstOrNull()
            }.onFailure {
                availableExchangeVariants = emptyList()
                selectedExchangeVariant = null
            }
            isLoadingVariants = false
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { if (!isSubmittingReturn) onDismiss() },
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Yêu cầu Đổi / Trả hàng (#${order.orderCode})",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                color = Color(0xFF111827)
            )

            // Nếu là Đơn gộp nhiều sản phẩm -> cho chọn sản phẩm cần đổi/trả
            if (items.size > 1) {
                Text("Chọn sản phẩm trong đơn:", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items.forEachIndexed { idx, it ->
                        val isChosen = idx == selectedItemIndex
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isChosen) Color(0xFFEEF2FF) else Color(0xFFF9FAFB),
                            border = BorderStroke(
                                1.dp,
                                if (isChosen) Color(0xFF4F46E5) else Color(0xFFE5E7EB)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedItemIndex = idx }
                        ) {
                            Text(
                                text = "${it.productName} (Màu ${it.color}, Cỡ ${it.size} x${it.quantity})",
                                fontSize = 12.5.sp,
                                fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Medium,
                                color = Color(0xFF111827),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("EXCHANGE" to "Đổi Size / Mẫu", "RETURN" to "Trả hàng hoàn tiền").forEach { (typeCode, label) ->
                    val isSel = requestType == typeCode
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSel) Color(0xFF111827) else Color(0xFFF3F4F6),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { requestType = typeCode }
                    ) {
                        Text(
                            text = label,
                            color = if (isSel) Color.White else Color(0xFF374151),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)
                        )
                    }
                }
            }

            Text("Chọn lý do:", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            returnReasons.forEach { reasonItem ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { selectedReason = reasonItem },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedReason == reasonItem,
                        onClick = { selectedReason = reasonItem }
                    )
                    Text(reasonItem, fontSize = 13.sp, color = Color(0xFF111827))
                }
            }

            if (requestType == "EXCHANGE") {
                Text(
                    text = "Chọn kích cỡ (Size) còn hàng trong kho (Hiện tại: Cỡ ${selectedItem?.size ?: "?"}):",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = Color(0xFF111827)
                )
                if (isLoadingVariants) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Đang kiểm tra tồn kho các size...", fontSize = 12.5.sp, color = Color.Gray)
                    }
                } else if (availableExchangeVariants.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFFFF7ED),
                        border = BorderStroke(1.dp, Color(0xFFFDBA74)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Hiện các size khác của sản phẩm này đang tạm hết hàng trong kho. Bạn có thể chuyển sang mục 'Trả hàng hoàn tiền'.",
                            fontSize = 12.5.sp,
                            color = Color(0xFFC2410C),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        availableExchangeVariants.forEach { v ->
                            val isPicked = selectedExchangeVariant?.variantId == v.variantId
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isPicked) Color(0xFF111827) else Color(0xFFF3F4F6),
                                border = BorderStroke(
                                    1.dp,
                                    if (isPicked) Color(0xFF111827) else Color(0xFFD1D5DB)
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedExchangeVariant = v }
                            ) {
                                Text(
                                    text = "Size ${v.size} (${v.color}) • Còn ${v.stock}",
                                    color = if (isPicked) Color.White else Color(0xFF1F2937),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "Tài khoản ngân hàng nhận hoàn tiền:",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = Color(0xFF111827)
                )
                val quickBanks = listOf("MB Bank", "Vietcombank", "Techcombank", "BIDV", "ACB")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(quickBanks) { bank ->
                        val isBankSel = refundBankName.equals(bank, ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isBankSel) Color(0xFF111827) else Color(0xFFF3F4F6),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { refundBankName = bank }
                        ) {
                            Text(
                                text = bank,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isBankSel) Color.White else Color(0xFF374151),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = refundBankName,
                    onValueChange = { refundBankName = it },
                    label = { Text("Tên ngân hàng *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = refundAccountNumber,
                    onValueChange = { refundAccountNumber = it },
                    label = { Text("Số tài khoản nhận hoàn *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = refundAccountHolder,
                    onValueChange = { refundAccountHolder = it },
                    label = { Text("Tên chủ tài khoản (IN HOA KHÔNG DẤU) *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Mô tả chi tiết tình trạng sản phẩm") },
                modifier = Modifier.fillMaxWidth()
            )

            // Đính kèm ảnh minh chứng thực tế (Tối đa 4 ảnh)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ảnh minh chứng (${evidenceUris.size}/${CloudinaryHelper.MAX_REVIEW_IMAGES}):",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF374151)
                )
                if (evidenceUris.size < CloudinaryHelper.MAX_REVIEW_IMAGES) {
                    Text(
                        text = "+ Đính kèm ảnh",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF4F46E5),
                        modifier = Modifier.clickable { evidencePickerLauncher.launch("image/*") }
                    )
                }
            }

            if (evidenceUris.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(evidenceUris) { uri ->
                        Box(modifier = Modifier.size(68.dp)) {
                            AsyncImage(
                                model = uri,
                                contentDescription = "Ảnh minh chứng",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xCC111827))
                                    .clickable { evidenceUris = evidenceUris.filterNot { it == uri } },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Xóa", tint = Color.White, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                }
            }

            val canSubmitForm = !isSubmittingReturn && selectedItem != null && (
                if (requestType == "EXCHANGE") {
                    selectedExchangeVariant != null
                } else {
                    refundBankName.isNotBlank() && refundAccountNumber.isNotBlank() && refundAccountHolder.isNotBlank()
                }
            )

            Button(
                onClick = {
                    val targetItem = selectedItem ?: return@Button
                    scope.launch {
                        isSubmittingReturn = true
                        val uploadedUrls = mutableListOf<String>()
                        for (uri in evidenceUris) {
                            val up = CloudinaryHelper.uploadImageUri(context, uri)
                            if (up.isFailure) {
                                isSubmittingReturn = false
                                Toast.makeText(
                                    context,
                                    "Không thể tải ảnh minh chứng lên. Vui lòng kiểm tra kết nối mạng và thử lại!",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@launch
                            }
                            up.getOrNull()?.let { uploadedUrls.add(it) }
                        }

                        val res = orderRepository.submitReturnRequestWithTransaction(
                            order = order,
                            item = targetItem,
                            type = requestType,
                            reason = selectedReason,
                            description = description.ifBlank { selectedReason },
                            imageUrls = uploadedUrls,
                            requestedVariantId = if (requestType == "EXCHANGE") selectedExchangeVariant?.variantId else null,
                            requestedSize = if (requestType == "EXCHANGE") selectedExchangeVariant?.size else null,
                            refundBankName = if (requestType == "RETURN") refundBankName else null,
                            refundAccountNumber = if (requestType == "RETURN") refundAccountNumber else null,
                            refundAccountHolder = if (requestType == "RETURN") refundAccountHolder else null
                        )
                        isSubmittingReturn = false
                        res.onSuccess { createdReq ->
                            try {
                                notificationRepository.notifyReturnRequestCreated(
                                    returnId = createdReq.returnId,
                                    orderId = order.orderId,
                                    orderCode = order.orderCode,
                                    type = requestType,
                                    customerName = order.receiverName.ifBlank { "Khách hàng" },
                                    reason = selectedReason
                                )
                            } catch (_: Exception) {}
                            Toast.makeText(
                                context,
                                "Đã gửi yêu cầu thành công! Đơn hàng đã chuyển sang mục Đang xử lý để theo dõi tiến độ.",
                                Toast.LENGTH_LONG
                            ).show()
                            onReturnSubmitted(createdReq)
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Lỗi gửi yêu cầu", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                enabled = canSubmitForm,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    text = if (isSubmittingReturn) "Đang gửi yêu cầu..." else "Gửi yêu cầu Đổi / Trả",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * [Ảnh 11] BottomSheet Đánh giá sản phẩm:
 * - Bổ sung skipPartiallyExpanded = true + verticalScroll + navigationBarsPadding() + imePadding()
 *   đảm bảo ngôi sao, ô nhận xét, khung ảnh và nút Gửi đánh giá luôn hiển thị trọn vẹn!
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaveReviewBottomSheet(
    order: Order,
    item: OrderItem,
    onDismiss: () -> Unit,
    onReviewSubmitted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reviewRepository = remember { ReviewRepository() }
    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }

    var rating by remember { mutableIntStateOf(5) }
    var comment by remember { mutableStateOf("") }
    var selectedImageUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var isSubmitting by remember { mutableStateOf(false) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val combined = (selectedImageUris + uris).distinct()
            if (combined.size > CloudinaryHelper.MAX_REVIEW_IMAGES) {
                Toast.makeText(
                    context,
                    "Chỉ được chọn tối đa ${CloudinaryHelper.MAX_REVIEW_IMAGES} ảnh đánh giá!",
                    Toast.LENGTH_SHORT
                ).show()
            }
            selectedImageUris = combined.take(CloudinaryHelper.MAX_REVIEW_IMAGES)
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Đánh giá sản phẩm",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    color = Color(0xFF111827)
                )
            )

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color(0xFFF3F4F6))
            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFFF9FAFB),
                border = BorderStroke(1.dp, Color(0xFFF3F4F6)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = item.imageSnapshot ?: "",
                            contentDescription = item.productName,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp),
                            contentScale = ContentScale.Fit
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.productName,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.5.sp,
                            color = Color(0xFF111827)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${item.color}  |  Cỡ ${item.size}  |  SL: ${item.quantity}",
                            fontSize = 12.sp,
                            color = Color(0xFF6B7280)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFDCFCE7))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Hoàn thành",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF15803D)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${numFormat.format(item.subtotal.toLong())}đ",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = Color(0xFF111827)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Đơn hàng của bạn thế nào?",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    color = Color(0xFF111827)
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Hãy chọn mức sao đánh giá & chia sẻ cảm nhận kèm tối đa 4 ảnh thực tế nhé...",
                style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFF6B7280)),
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (s in 1..5) {
                    val isSelected = s <= rating
                    Icon(
                        imageVector = if (isSelected) Icons.Default.Star else Icons.Outlined.Star,
                        contentDescription = "$s sao",
                        tint = if (isSelected) Color(0xFF111827) else Color(0xFFD1D5DB),
                        modifier = Modifier
                            .size(36.dp)
                            .clickable { rating = s }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.5.dp, Color(0xFF111827), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (comment.isEmpty()) {
                            Text(
                                text = "Sản phẩm rất êm và giao hàng nhanh!...",
                                color = Color(0xFF9CA3AF),
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = comment,
                            onValueChange = { comment = it },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = Color(0xFF111827),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    IconButton(
                        onClick = {
                            if (selectedImageUris.size >= CloudinaryHelper.MAX_REVIEW_IMAGES) {
                                Toast.makeText(
                                    context,
                                    "Bạn đã chọn đủ tối đa 4 ảnh!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                imagePickerLauncher.launch("image/*")
                            }
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Thêm ảnh đánh giá (Tối đa 4 ảnh)",
                            tint = Color(0xFF111827),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Hình ảnh đính kèm (${selectedImageUris.size}/${CloudinaryHelper.MAX_REVIEW_IMAGES} ảnh):",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = Color(0xFF4B5563),
                        fontWeight = FontWeight.SemiBold
                    )
                )
                if (selectedImageUris.size < CloudinaryHelper.MAX_REVIEW_IMAGES) {
                    Text(
                        text = "+ Chọn ảnh",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = Color(0xFF4F46E5),
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.clickable { imagePickerLauncher.launch("image/*") }
                    )
                }
            }

            if (selectedImageUris.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(selectedImageUris) { uri ->
                        Box(modifier = Modifier.size(72.dp)) {
                            AsyncImage(
                                model = uri,
                                contentDescription = "Ảnh đã chọn",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 4.dp, y = (-4).dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF111827))
                                    .clickable {
                                        selectedImageUris = selectedImageUris.filterNot { it == uri }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Xóa ảnh",
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider(color = Color(0xFFF3F4F6))
            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFF3F4F6),
                        contentColor = Color(0xFF111827)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text("Hủy", fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = {
                        scope.launch {
                            isSubmitting = true
                            val variantLabel = "Màu ${item.color} - Size ${item.size}"
                            val res = reviewRepository.submitProductReview(
                                context = context,
                                orderId = order.orderId,
                                orderItemId = item.itemId,
                                productId = item.productId,
                                variantInfo = variantLabel,
                                rating = rating,
                                comment = comment.ifBlank { "Sản phẩm rất tốt, đóng gói cẩn thận!" },
                                selectedImageUris = selectedImageUris
                            )
                            isSubmitting = false
                            res.fold(
                                onSuccess = { onReviewSubmitted() },
                                onFailure = { err ->
                                    Toast.makeText(
                                        context,
                                        err.message ?: "Gửi đánh giá thất bại",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            )
                        }
                    },
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF111827),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(
                        text = if (isSubmitting) "Đang tải lên..." else "Gửi đánh giá",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
