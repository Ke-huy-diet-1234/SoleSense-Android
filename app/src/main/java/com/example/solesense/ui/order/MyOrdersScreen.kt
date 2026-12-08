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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.text.style.LineBreak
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
import com.example.solesense.ui.components.VietnamBankCatalog
import com.example.solesense.ui.components.VietnamBankInputSection
import com.example.solesense.ui.components.ZoomableImageDialog
import com.example.solesense.utils.CloudinaryHelper
import com.example.solesense.utils.UserSessionManager
import com.google.firebase.Timestamp
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.round

/**
 * Định dạng tiền tệ VNĐ dùng ký tự khoảng trắng không ngắt dòng (NBSP)
 * để ký hiệu ₫ không bao giờ bị rớt lẻ sang dòng mới.
 */
private fun formatVndNoBreak(numFormat: NumberFormat, amount: Long): String =
    "${numFormat.format(amount)}\u00A0₫"

/**
 * Lọc bỏ hoàn toàn thuật ngữ kỹ thuật nội bộ trong thông báo lỗi hiển thị cho người dùng.
 */
private fun sanitizeCustomerErrorMessage(raw: String?, fallback: String): String {
    val msg = raw?.trim().orEmpty()
    if (msg.isBlank()) return fallback
    val lower = msg.lowercase(Locale.ROOT)
    val technicalTokens = listOf(
        "cloudinary",
        "firestore",
        "transaction",
        "firebase",
        "permission_denied",
        "http ",
        "exception",
        "demo"
    )
    if (technicalTokens.any { lower.contains(it) }) {
        return fallback
    }
    return msg
}

/**
 * Phân giải nhãn trạng thái (Badge) cho thẻ đơn hàng phía khách hàng:
 * - Tách biệt rõ Đổi hàng (EXCHANGE) vs Trả hàng hoàn tiền (RETURN)
 * - Đầy đủ vòng đời hoàn tiền đơn hủy VietQR đã thanh toán
 */
private fun resolveCustomerOrderBadge(
    order: Order,
    returnRequest: ReturnRequest?
): Triple<String, Color, Color> {
    val st = order.orderStatus.trim().uppercase()
    val pay = order.paymentStatus.trim().uppercase()
    val retSt = returnRequest?.status?.trim()?.uppercase()
        ?: order.returnStatus?.trim()?.uppercase().orEmpty()
    val reqType = returnRequest?.type?.trim()?.uppercase().orEmpty()

    val isExchange = reqType == "EXCHANGE" || (
        reqType.isEmpty() && st in setOf(
            "EXCHANGE_REQUESTED",
            "EXCHANGE_APPROVED",
            "EXCHANGE_PROCESSING",
            "EXCHANGE_SHIPPING",
            "EXCHANGE_DISPUTED",
            "EXCHANGED"
        )
    )
    val isReturn = reqType == "RETURN" || (
        reqType.isEmpty() && !isExchange && (
            st in setOf(
                "RETURN_REQUESTED",
                "RETURN_APPROVED",
                "RETURN_PROCESSING",
                "REFUND_SENT",
                "REFUND_DISPUTED",
                "RETURNED"
            ) || retSt in setOf(
                "AWAITING_BANK_INFO",
                "READY_FOR_REFUND",
                "REFUND_SENT",
                "REFUND_DISPUTED"
            )
        )
    )

    val hasOrderBank = OrderFlowRules.hasCompleteBankInfo(
        order.refundBankName,
        order.refundAccountNumber,
        order.refundAccountHolder
    )
    val effRetBank = returnRequest?.refundBankName?.takeIf { it.isNotBlank() } ?: order.refundBankName
    val effRetAccNo = returnRequest?.refundAccountNumber?.takeIf { it.isNotBlank() } ?: order.refundAccountNumber
    val effRetHolder = returnRequest?.refundAccountHolder?.takeIf { it.isNotBlank() } ?: order.refundAccountHolder
    val hasReturnBank = OrderFlowRules.hasCompleteBankInfo(effRetBank, effRetAccNo, effRetHolder)

    // 1. Đơn hủy VietQR đã thanh toán
    if (st == "CANCELLED") {
        return when (pay) {
            "AWAITING_BANK_INFO" ->
                Triple("Chờ bổ sung STK hoàn tiền", Color(0xFFFFEDD5), Color(0xFFC2410C))
            "READY_FOR_REFUND" ->
                Triple("Chờ cửa hàng hoàn tiền", Color(0xFFE0F2FE), Color(0xFF0369A1))
            "REFUND_PENDING" -> {
                if (hasOrderBank) {
                    Triple("Chờ cửa hàng hoàn tiền", Color(0xFFE0F2FE), Color(0xFF0369A1))
                } else {
                    Triple("Chờ bổ sung STK hoàn tiền", Color(0xFFFFEDD5), Color(0xFFC2410C))
                }
            }
            "REFUND_SENT" ->
                Triple("Đã chuyển tiền • Chờ xác nhận", Color(0xFFDCFCE7), Color(0xFF166534))
            "REFUND_DISPUTED" ->
                Triple("Đang đối soát hoàn tiền", Color(0xFFFFE4D6), Color(0xFFC2410C))
            "REFUNDED" ->
                Triple("Đã hoàn tiền", Color(0xFFDCFCE7), Color(0xFF15803D))
            else ->
                Triple("Đã hủy", Color(0xFFFEE2E2), Color(0xFFDC2626))
        }
    }

    // 2. Luồng Đổi hàng (EXCHANGE)
    if (isExchange && retSt != "REJECTED") {
        return when {
            retSt == "PENDING" || st == "EXCHANGE_REQUESTED" ->
                Triple("Chờ duyệt đổi hàng", Color(0xFFFEF3C7), Color(0xFFB45309))
            retSt == "APPROVED" || st == "EXCHANGE_APPROVED" ->
                Triple("Đã duyệt đổi hàng", Color(0xFFE0F2FE), Color(0xFF0369A1))
            retSt in setOf("INSPECTED_PASSED", "ITEM_RECEIVED") || st == "EXCHANGE_PROCESSING" ->
                Triple("Kho đã kiểm định • Chờ xuất đôi mới", Color(0xFFEDE9FE), Color(0xFF6D28D9))
            retSt == "EXCHANGE_SHIPPING" || st == "EXCHANGE_SHIPPING" ->
                Triple("Đang giao sản phẩm đổi", Color(0xFFE0F2FE), Color(0xFF0284C7))
            retSt == "EXCHANGE_DISPUTED" || st == "EXCHANGE_DISPUTED" ->
                Triple("Đang hỗ trợ khiếu nại đổi hàng", Color(0xFFFFE4D6), Color(0xFFC2410C))
            retSt == "INSPECTION_FAILED" || st == "INSPECTION_FAILED" ->
                Triple("Không đạt kiểm định kho", Color(0xFFFEE2E2), Color(0xFFB91C1C))
            st == "EXCHANGED" || retSt == "COMPLETED" ->
                Triple("Đã đổi hàng", Color(0xFFDCFCE7), Color(0xFF15803D))
            else ->
                Triple("Hoàn thành", Color(0xFFDCFCE7), Color(0xFF15803D))
        }
    }

    // 3. Luồng Trả hàng hoàn tiền (RETURN)
    if (isReturn && retSt != "REJECTED") {
        return when {
            retSt == "PENDING" || st == "RETURN_REQUESTED" ->
                Triple("Chờ duyệt trả hàng", Color(0xFFFEF3C7), Color(0xFFB45309))
            retSt == "APPROVED" || st == "RETURN_APPROVED" -> {
                if (!hasReturnBank) {
                    Triple("Đã duyệt trả hàng • Cần nhập STK", Color(0xFFFFEDD5), Color(0xFFC2410C))
                } else {
                    Triple("Đã duyệt trả hàng • Chờ thu hồi", Color(0xFFE0F2FE), Color(0xFF0369A1))
                }
            }
            retSt == "AWAITING_BANK_INFO" ->
                Triple("Đã kiểm định • Chờ nhập STK", Color(0xFFFFEDD5), Color(0xFFC2410C))
            retSt == "READY_FOR_REFUND" ->
                Triple("Sẵn sàng hoàn tiền", Color(0xFFE0F2FE), Color(0xFF0369A1))
            retSt in setOf("ITEM_RECEIVED", "INSPECTED_PASSED") || st == "RETURN_PROCESSING" -> {
                if (hasReturnBank) {
                    Triple("Sẵn sàng hoàn tiền", Color(0xFFE0F2FE), Color(0xFF0369A1))
                } else {
                    Triple("Đã kiểm định • Chờ nhập STK", Color(0xFFFFEDD5), Color(0xFFC2410C))
                }
            }
            retSt == "REFUND_SENT" || st == "REFUND_SENT" ->
                Triple("Đã chuyển tiền • Chờ xác nhận", Color(0xFFDCFCE7), Color(0xFF166534))
            retSt == "REFUND_DISPUTED" || st == "REFUND_DISPUTED" ->
                Triple("Đang đối soát hoàn tiền", Color(0xFFFFE4D6), Color(0xFFC2410C))
            retSt == "INSPECTION_FAILED" || st == "INSPECTION_FAILED" ->
                Triple("Không đạt kiểm định kho", Color(0xFFFEE2E2), Color(0xFFB91C1C))
            st == "RETURNED" || retSt == "COMPLETED" ->
                Triple("Đã trả hàng & hoàn tiền", Color(0xFFDCFCE7), Color(0xFF15803D))
            else ->
                Triple("Hoàn thành", Color(0xFFDCFCE7), Color(0xFF15803D))
        }
    }

    // 4. Trạng thái đơn hàng tiêu chuẩn
    return when {
        retSt == "INSPECTION_FAILED" || st == "INSPECTION_FAILED" ->
            Triple("Không đạt kiểm định kho", Color(0xFFFEE2E2), Color(0xFFB91C1C))
        st == "AWAITING_PAYMENT" ->
            Triple("Chờ thanh toán VietQR", Color(0xFFFEF3C7), Color(0xFFD97706))
        st == "PENDING" ->
            Triple("Chờ xác nhận", Color(0xFFE0F2FE), Color(0xFF0284C7))
        st in setOf("CONFIRMED", "PACKING") ->
            Triple("Đang đóng gói", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        st in setOf("SHIPPING", "IN_DELIVERY") ->
            Triple("Đang giao hàng", Color(0xFFF3F4F6), Color(0xFF1F2937))
        st == "EXCHANGED" ->
            Triple("Đã đổi hàng", Color(0xFFDCFCE7), Color(0xFF15803D))
        st == "RETURNED" ->
            Triple("Đã trả hàng & hoàn tiền", Color(0xFFDCFCE7), Color(0xFF15803D))
        st in setOf("DELIVERED", "COMPLETED") ->
            Triple("Hoàn thành", Color(0xFFDCFCE7), Color(0xFF15803D))
        else ->
            Triple(order.orderStatus, Color(0xFFF3F4F6), Color(0xFF374151))
    }
}

/**
 * Màn hình Quản lý đơn hàng của khách hàng:
 * - Tự động Lazy Auto-Confirm các khoản hoàn tiền (quá 72 giờ) và đơn đổi hàng (quá 5 ngày)
 * - Phân loại chính xác tab Đang xử lý vs Hoàn thành qua OrderFlowRules
 * - Tích hợp khép kín Hoàn tiền VietQR, Đổi hàng, Trả hàng hoàn tiền và Đánh giá sản phẩm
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
    var returnRequestsHistoryByOrderId by remember { mutableStateOf<Map<String, List<ReturnRequest>>>(emptyMap()) }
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
                var allReturnRequests = orderRepository.getUserReturnRequests(userId).getOrDefault(emptyList())
                var fetchedList = orderRepository.getUserOrdersWithItems(userId).getOrNull()

                if (fetchedList != null) {
                    val plainOrders = fetchedList.map { it.first }
                    val autoConfirmed = orderRepository.autoConfirmExpiredRefundsAndExchanges(
                        orders = plainOrders,
                        returnRequests = allReturnRequests
                    )
                    if (autoConfirmed > 0) {
                        allReturnRequests = orderRepository.getUserReturnRequests(userId)
                            .getOrDefault(allReturnRequests)
                        orderRepository.getUserOrdersWithItems(userId).onSuccess { refreshed ->
                            fetchedList = refreshed
                        }
                    }

                    val finalOrdersList = fetchedList.orEmpty()
                    ordersWithItems = finalOrdersList
                    when {
                        !keepTrackingOrderId.isNullOrBlank() -> {
                            trackingOrderPair = finalOrdersList.find { it.first.orderId == keepTrackingOrderId }
                        }
                        !hasConsumedInitialTrack && !initialOrderIdToTrack.isNullOrBlank() && trackingOrderPair == null -> {
                            hasConsumedInitialTrack = true
                            trackingOrderPair = finalOrdersList.find { it.first.orderId == initialOrderIdToTrack }
                        }
                    }
                }

                val groupedHistory = allReturnRequests
                    .groupBy { it.orderId }
                    .mapValues { (_, list) -> list.sortedByDescending { it.createdAt.seconds } }
                returnRequestsHistoryByOrderId = groupedHistory
                returnRequestsByOrderId = groupedHistory.mapValues { (_, list) -> list.first() }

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

    BackHandler(enabled = trackingOrderPair == null && isSearchVisible) {
        isSearchVisible = false
        searchQuery = ""
    }

    if (trackingOrderPair != null) {
        val (order, items) = trackingOrderPair!!
        TrackOrderScreen(
            order = order,
            items = items,
            initialReturnRequest = returnRequestsByOrderId[order.orderId],
            initialReturnHistory = returnRequestsHistoryByOrderId[order.orderId].orEmpty(),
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
                    }.onFailure { err ->
                        Toast.makeText(
                            context,
                            sanitizeCustomerErrorMessage(err.message, "Không thể cập nhật trạng thái lúc này. Vui lòng thử lại."),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            },
            onCancelOrder = { cancelReason, bankName, accountNumber, accountHolder ->
                scope.launch {
                    val wasPaidQr = OrderFlowRules.isPaidOrderRequiringRefundOnCancel(
                        order.paymentMethod,
                        order.paymentStatus
                    )
                    val cleanBank = bankName?.trim()?.ifBlank { null }
                    val cleanAccNo = accountNumber?.trim()?.ifBlank { null }
                    val cleanHolder = accountHolder
                        ?.let { VietnamBankCatalog.normalizeAccountHolder(it) }
                        ?.ifBlank { null }
                    val hasValidBank = OrderFlowRules.hasCompleteBankInfo(cleanBank, cleanAccNo, cleanHolder)

                    orderRepository.cancelUserPendingOrder(
                        orderId = order.orderId,
                        items = items,
                        reason = cancelReason,
                        refundBankName = if (hasValidBank) cleanBank else null,
                        refundAccountNumber = if (hasValidBank) cleanAccNo else null,
                        refundAccountHolder = if (hasValidBank) cleanHolder else null
                    ).onSuccess {
                        if (wasPaidQr && hasValidBank && cleanBank != null && cleanAccNo != null) {
                            notificationRepository.notifyRefundBankInfoSubmittedToAdmin(
                                orderId = order.orderId,
                                orderCode = order.orderCode,
                                customerName = order.receiverName,
                                bankName = cleanBank,
                                accountNumber = cleanAccNo
                            )
                        }
                        val cancelledSnapshot = if (wasPaidQr) {
                            order.copy(
                                orderStatus = "CANCELLED",
                                paymentStatus = if (hasValidBank) "READY_FOR_REFUND" else "AWAITING_BANK_INFO",
                                refundAmount = order.totalAmount,
                                refundBankName = if (hasValidBank) cleanBank else null,
                                refundAccountNumber = if (hasValidBank) cleanAccNo else null,
                                refundAccountHolder = if (hasValidBank) cleanHolder else null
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
                            val toastText = if (hasValidBank) {
                                "Đã hủy đơn và lưu STK! Đơn chuyển sang chờ cửa hàng hoàn tiền trong mục Đang xử lý."
                            } else {
                                "Đã hủy đơn! Vui lòng bổ sung STK ngân hàng trên chi tiết đơn để nhận hoàn tiền."
                            }
                            Toast.makeText(context, toastText, Toast.LENGTH_LONG).show()
                            selectedTab = "ACTIVE"
                            loadOrders(keepTrackingOrderId = order.orderId)
                        } else {
                            Toast.makeText(
                                context,
                                "Đã hủy đơn hàng thành công!",
                                Toast.LENGTH_SHORT
                            ).show()
                            trackingOrderPair = null
                            selectedTab = "COMPLETED"
                            loadOrders()
                        }
                    }.onFailure { err ->
                        Toast.makeText(
                            context,
                            sanitizeCustomerErrorMessage(err.message, "Không thể hủy đơn hàng lúc này. Vui lòng thử lại."),
                            Toast.LENGTH_LONG
                        ).show()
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

                    // 2 tab chính: Đang xử lý (ACTIVE) | Hoàn thành (COMPLETED)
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
            // Bộ lọc nhanh Tất cả | Đơn lẻ | Đơn gộp ở tab Hoàn thành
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
                                "Hiện tại bạn không có đơn hàng nào đang trong quá trình xử lý, đổi/trả hoặc chờ hoàn tiền."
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

    // Hộp thoại chọn sản phẩm cần đánh giá cho đơn gộp nhiều sản phẩm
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
                                        text = "Màu ${item.color} • Size ${item.size}",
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

    val stUpper = order.orderStatus.trim().uppercase()
    val payUpper = order.paymentStatus.trim().uppercase()
    val retStUpper = returnRequest?.status?.trim()?.uppercase()
        ?: order.returnStatus?.trim()?.uppercase().orEmpty()
    val isExchangeReq = returnRequest?.type?.trim()?.uppercase() == "EXCHANGE"
    val effBank = returnRequest?.refundBankName?.takeIf { it.isNotBlank() } ?: order.refundBankName
    val effAccNo = returnRequest?.refundAccountNumber?.takeIf { it.isNotBlank() } ?: order.refundAccountNumber
    val effHolder = returnRequest?.refundAccountHolder?.takeIf { it.isNotBlank() } ?: order.refundAccountHolder
    val hasBank = OrderFlowRules.hasCompleteBankInfo(effBank, effAccNo, effHolder)

    val needsBankAction = (stUpper == "CANCELLED" && payUpper in setOf("AWAITING_BANK_INFO", "REFUND_PENDING") && !hasBank) ||
        (!isExchangeReq && retStUpper in setOf("AWAITING_BANK_INFO", "APPROVED") && !hasBank && returnRequest != null)
    val needsRefundConfirmAction = payUpper == "REFUND_SENT" || retStUpper == "REFUND_SENT"
    val needsExchangeConfirmAction = retStUpper == "EXCHANGE_SHIPPING" || stUpper == "EXCHANGE_SHIPPING"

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
                    text = "${firstItem?.color ?: "Tiêu chuẩn"}  |  Size ${firstItem?.size ?: "41"}  |  Tổng SL: $totalQty",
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

                    if (retStUpper == "REJECTED") {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFFEF2F2))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (isExchangeReq) "Từ chối đổi hàng" else "Từ chối trả hàng",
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
                        val (btnLabel, btnBg) = when {
                            needsBankAction -> "Nhập STK hoàn tiền" to Color(0xFFEA580C)
                            needsRefundConfirmAction -> "Xác nhận tiền hoàn" to Color(0xFF15803D)
                            needsExchangeConfirmAction -> "Xác nhận hàng đổi" to Color(0xFF15803D)
                            OrderFlowRules.isRefundOrderPendingOrActive(payUpper) ||
                                retStUpper in setOf("READY_FOR_REFUND", "REFUND_DISPUTED") ->
                                "Xem hoàn tiền" to Color(0xFF0369A1)
                            else -> "Theo dõi đơn" to Color(0xFF111827)
                        }
                        Button(
                            onClick = onTrackOrderClick,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = btnBg,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text(
                                text = btnLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else {
                        val canReviewOrder = stUpper in setOf("DELIVERED", "COMPLETED", "EXCHANGED") &&
                            retStUpper != "INSPECTION_FAILED"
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
 * Màn hình Chi tiết & Theo dõi hành trình đơn hàng khép kín:
 * - Tải đầy đủ lịch sử yêu cầu đổi/trả để hỗ trợ gửi bổ sung tối đa 1 lần trong hạn 7 ngày (Q6=A)
 * - Biểu mẫu cung cấp/sửa STK ngân hàng chuẩn NAPAS (VietnamBankInputSection) cho cả đơn hủy VietQR lẫn đơn trả hàng
 * - Xác nhận 2 chiều REFUND_SENT & EXCHANGE_SHIPPING kèm xử lý khiếu nại và mở phòng chat CSKH
 * - Toàn bộ ảnh biên lai, ảnh minh chứng khách gửi và ảnh kiểm định kho đều phóng to bằng ZoomableImageDialog
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackOrderScreen(
    order: Order,
    items: List<OrderItem>,
    initialReturnRequest: ReturnRequest? = null,
    initialReturnHistory: List<ReturnRequest> = emptyList(),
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
    var liveItems by remember(items) { mutableStateOf(items) }
    var orderReturnHistory by remember(order.orderId, initialReturnHistory, initialReturnRequest) {
        mutableStateOf(
            if (initialReturnHistory.isNotEmpty()) {
                initialReturnHistory.sortedByDescending { it.createdAt.seconds }
            } else {
                listOfNotNull(initialReturnRequest)
            }
        )
    }
    var returnRequest by remember(order.orderId, initialReturnHistory, initialReturnRequest) {
        mutableStateOf(
            initialReturnRequest ?: initialReturnHistory.maxByOrNull { it.createdAt.seconds }
        )
    }
    var zoomingImageUrl by remember { mutableStateOf<String?>(null) }

    suspend fun reloadTrackState() {
        val uid = UserSessionManager.currentUser.value?.userId
            ?: UserSessionManager.getActiveUserId()
            ?: liveOrder.userId
        var latestOrder = liveOrder
        orderRepository.getOrderDetailWithItems(order.orderId).onSuccess { (freshOrder, freshItems) ->
            latestOrder = freshOrder
            liveOrder = freshOrder
            if (freshItems.isNotEmpty()) {
                liveItems = freshItems
            }
        }
        var latestHistory = orderReturnHistory
        orderRepository.getAllReturnRequestsForOrder(order.orderId, uid).onSuccess { history ->
            latestHistory = history
            orderReturnHistory = history
            returnRequest = history.maxByOrNull { it.createdAt.seconds }
        }
        val autoDone = orderRepository.autoConfirmExpiredRefundsAndExchanges(
            orders = listOf(latestOrder),
            returnRequests = latestHistory
        )
        if (autoDone > 0) {
            orderRepository.getOrderDetailWithItems(order.orderId).onSuccess { (freshOrder, freshItems) ->
                liveOrder = freshOrder
                if (freshItems.isNotEmpty()) {
                    liveItems = freshItems
                }
            }
            orderRepository.getAllReturnRequestsForOrder(order.orderId, uid).onSuccess { history ->
                orderReturnHistory = history
                returnRequest = history.maxByOrNull { it.createdAt.seconds }
            }
        }
    }

    LaunchedEffect(order.orderId) {
        val uid = UserSessionManager.currentUser.value?.userId
            ?: UserSessionManager.getActiveUserId()
            ?: order.userId
        if (uid.isNotBlank() && order.orderId.isNotBlank()) {
            notificationRepository.markOrderNotificationsAsRead(uid, order.orderId)
        }
        reloadTrackState()
    }

    val statusUpper = liveOrder.orderStatus.trim().uppercase()
    val payUpper = liveOrder.paymentStatus.trim().uppercase()
    val reqStatusUpper = returnRequest?.status?.trim()?.uppercase()
        ?: liveOrder.returnStatus?.trim()?.uppercase().orEmpty()
    val isExchangeReq = returnRequest?.type?.trim()?.uppercase() == "EXCHANGE" ||
        statusUpper in setOf(
            "EXCHANGE_REQUESTED",
            "EXCHANGE_APPROVED",
            "EXCHANGE_PROCESSING",
            "EXCHANGE_SHIPPING",
            "EXCHANGE_DISPUTED",
            "EXCHANGED"
        )

    val hasOrderBank = OrderFlowRules.hasCompleteBankInfo(
        liveOrder.refundBankName,
        liveOrder.refundAccountNumber,
        liveOrder.refundAccountHolder
    )
    val effRetBank = returnRequest?.refundBankName?.takeIf { it.isNotBlank() } ?: liveOrder.refundBankName
    val effRetAccNo = returnRequest?.refundAccountNumber?.takeIf { it.isNotBlank() } ?: liveOrder.refundAccountNumber
    val effRetHolder = returnRequest?.refundAccountHolder?.takeIf { it.isNotBlank() } ?: liveOrder.refundAccountHolder
    val hasReturnBank = OrderFlowRules.hasCompleteBankInfo(effRetBank, effRetAccNo, effRetHolder)

    val activeStep = when (statusUpper) {
        "PENDING", "AWAITING_PAYMENT", "CONFIRMED", "PACKING" -> 1
        "SHIPPING" -> 2
        "IN_DELIVERY", "EXCHANGE_SHIPPING" -> 3
        "CANCELLED" -> 0
        else -> 4
    }

    val (statusTitle, statusSubtitle) = when {
        statusUpper == "CANCELLED" && (payUpper == "AWAITING_BANK_INFO" || (payUpper == "REFUND_PENDING" && !hasOrderBank)) ->
            "Đơn hàng đã hủy" to "Chờ bổ sung STK nhận hoàn tiền"
        statusUpper == "CANCELLED" && (payUpper == "READY_FOR_REFUND" || (payUpper == "REFUND_PENDING" && hasOrderBank)) ->
            "Đơn hàng đã hủy" to "Đang chờ cửa hàng hoàn tiền"
        statusUpper == "CANCELLED" && payUpper == "REFUND_SENT" ->
            "Đơn hàng đã hủy" to "Đã chuyển tiền hoàn, chờ bạn xác nhận"
        statusUpper == "CANCELLED" && payUpper == "REFUND_DISPUTED" ->
            "Đơn hàng đã hủy" to "Đang đối soát khoản hoàn tiền"
        statusUpper == "CANCELLED" && payUpper == "REFUNDED" ->
            "Đơn hàng đã hủy" to "Đã hoàn tiền thành công"
        isExchangeReq && (reqStatusUpper == "PENDING" || statusUpper == "EXCHANGE_REQUESTED") ->
            "Chờ duyệt đổi hàng" to null
        isExchangeReq && (reqStatusUpper == "APPROVED" || statusUpper == "EXCHANGE_APPROVED") ->
            "Đã duyệt đổi hàng" to "Đang giữ chỗ sản phẩm đổi mới"
        isExchangeReq && (reqStatusUpper in setOf("INSPECTED_PASSED", "ITEM_RECEIVED") || statusUpper == "EXCHANGE_PROCESSING") ->
            "Kho đã kiểm định đạt" to "Đang chuẩn bị xuất đôi giày mới"
        isExchangeReq && (reqStatusUpper == "EXCHANGE_SHIPPING" || statusUpper == "EXCHANGE_SHIPPING") ->
            "Đang giao sản phẩm đổi" to null
        isExchangeReq && (reqStatusUpper == "EXCHANGE_DISPUTED" || statusUpper == "EXCHANGE_DISPUTED") ->
            "Khiếu nại đổi hàng" to "Chuyên viên CSKH đang hỗ trợ bạn"
        !isExchangeReq && returnRequest != null && (reqStatusUpper == "PENDING" || statusUpper == "RETURN_REQUESTED") ->
            "Chờ duyệt trả hàng" to null
        !isExchangeReq && returnRequest != null && (reqStatusUpper == "APPROVED" || statusUpper == "RETURN_APPROVED") -> {
            if (!hasReturnBank) {
                "Đã duyệt trả hàng" to "Cần bổ sung STK nhận hoàn tiền"
            } else {
                "Đã duyệt trả hàng" to "Đang chờ thu hồi sản phẩm về kho"
            }
        }
        !isExchangeReq && reqStatusUpper == "AWAITING_BANK_INFO" ->
            "Kho đã kiểm định đạt" to "Chờ bạn nhập STK nhận hoàn tiền"
        !isExchangeReq && (reqStatusUpper == "READY_FOR_REFUND" || (reqStatusUpper in setOf("ITEM_RECEIVED", "INSPECTED_PASSED") && hasReturnBank)) ->
            "Sẵn sàng hoàn tiền" to "Chờ cửa hàng chuyển khoản hoàn tiền"
        !isExchangeReq && (reqStatusUpper == "REFUND_SENT" || statusUpper == "REFUND_SENT") ->
            "Đã chuyển tiền hoàn" to "Vui lòng kiểm tra và xác nhận"
        !isExchangeReq && (reqStatusUpper == "REFUND_DISPUTED" || statusUpper == "REFUND_DISPUTED") ->
            "Đang đối soát hoàn tiền" to "Chuyên viên CSKH đang kiểm tra giúp bạn"
        reqStatusUpper == "INSPECTION_FAILED" || statusUpper == "INSPECTION_FAILED" ->
            "Không đạt kiểm định kho" to null
        statusUpper == "EXCHANGED" || (isExchangeReq && reqStatusUpper == "COMPLETED") ->
            "Đã đổi hàng thành công" to null
        statusUpper == "RETURNED" || (!isExchangeReq && returnRequest != null && reqStatusUpper == "COMPLETED") ->
            "Đã trả hàng & hoàn tiền" to "Quy trình hoàn tiền đã hoàn tất"
        statusUpper == "AWAITING_PAYMENT" ->
            "Chờ thanh toán VietQR" to "Vui lòng hoàn tất chuyển khoản"
        statusUpper == "PENDING" ->
            "Chờ cửa hàng xác nhận" to null
        statusUpper in setOf("CONFIRMED", "PACKING") ->
            "Đang đóng gói tại kho" to "Cửa hàng đã xác nhận đơn hàng"
        statusUpper in setOf("SHIPPING", "IN_DELIVERY") ->
            "Đơn hàng đang được giao" to "Sản phẩm đang trên đường đến bạn"
        statusUpper in setOf("DELIVERED", "COMPLETED") ->
            "Giao hàng thành công" to null
        statusUpper == "CANCELLED" ->
            "Đơn hàng đã hủy" to null
        else -> liveOrder.orderStatus to null
    }

    var showCancelDialog by remember { mutableStateOf(false) }
    var showReturnSheet by remember { mutableStateOf(false) }
    var showConfirmExchangeReceivedDialog by remember { mutableStateOf(false) }
    var showDisputeExchangeDialog by remember { mutableStateOf(false) }
    var showConfirmRefundReceivedDialog by remember { mutableStateOf(false) }
    var showDisputeRefundDialog by remember { mutableStateOf(false) }
    var disputeCreatedSuccessBanner by remember { mutableStateOf<String?>(null) }

    val canSubmitReturn = remember(liveOrder, orderReturnHistory) {
        OrderFlowRules.canSubmitReturnRequest(liveOrder, orderReturnHistory)
    }
    val returnDeadlineLabel = remember(liveOrder) {
        OrderFlowRules.getReturnDeadlineLabel(liveOrder)
    }

    val createdDate = liveOrder.createdAt.toDate()
    val updatedDate = liveOrder.updatedAt.toDate()
    val timelineEvents = remember(liveOrder, returnRequest) {
        buildList {
            if (payUpper == "REFUNDED") {
                val refDate = (liveOrder.refundedAt ?: returnRequest?.completedAt ?: liveOrder.updatedAt).toDate()
                val txRef = returnRequest?.refundTransactionRef?.takeIf { it.isNotBlank() }
                    ?: liveOrder.refundTransactionRef?.takeIf { it.isNotBlank() }
                add(
                    Triple(
                        "Đã hoàn tiền thành công - ${dateFormat.format(refDate)}",
                        if (txRef != null) "Mã giao dịch: $txRef" else "Đã xác nhận hoàn tất khoản hoàn tiền",
                        timeFormat.format(refDate)
                    )
                )
            } else if (payUpper == "REFUND_DISPUTED" || reqStatusUpper == "REFUND_DISPUTED") {
                val dispDate = (returnRequest?.disputedAt ?: liveOrder.refundDisputedAt ?: liveOrder.updatedAt).toDate()
                val dispReason = returnRequest?.disputeReason?.takeIf { it.isNotBlank() }
                    ?: liveOrder.refundDisputeReason?.takeIf { it.isNotBlank() }
                    ?: "Đang đối soát cùng chuyên viên CSKH"
                add(
                    Triple(
                        "Đang đối soát hoàn tiền - ${dateFormat.format(dispDate)}",
                        "Phản hồi của bạn: $dispReason",
                        timeFormat.format(dispDate)
                    )
                )
            } else if (payUpper == "REFUND_SENT" || reqStatusUpper == "REFUND_SENT") {
                val sentDate = (returnRequest?.refundSentAt ?: liveOrder.refundSentAt ?: liveOrder.updatedAt).toDate()
                add(
                    Triple(
                        "Đã chuyển tiền hoàn - ${dateFormat.format(sentDate)}",
                        "Cửa hàng đã đính kèm biên lai chuyển khoản, chờ bạn xác nhận",
                        timeFormat.format(sentDate)
                    )
                )
            }

            returnRequest?.let { req ->
                val reqDate = (req.completedAt ?: req.inspectedAt ?: req.updatedAt).toDate()
                val reqIsEx = req.type.uppercase() == "EXCHANGE"
                when (req.status.uppercase()) {
                    "COMPLETED" -> {
                        if (reqIsEx) {
                            val newVariantDesc = listOfNotNull(
                                req.requestedColor?.takeIf { it.isNotBlank() }?.let { "Màu $it" },
                                req.requestedSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
                            ).joinToString(" • ").ifBlank { "phiên bản mới" }
                            add(
                                Triple(
                                    "Hoàn tất đổi hàng - ${dateFormat.format(reqDate)}",
                                    "Bạn đã nhận thành công sản phẩm đổi ($newVariantDesc)",
                                    timeFormat.format(reqDate)
                                )
                            )
                        } else {
                            add(
                                Triple(
                                    "Hoàn tất trả hàng & hoàn tiền - ${dateFormat.format(reqDate)}",
                                    "Đã hoàn tất thu hồi sản phẩm và hoàn trả tiền đơn hàng",
                                    timeFormat.format(reqDate)
                                )
                            )
                        }
                    }
                    "INSPECTION_FAILED" -> {
                        add(
                            Triple(
                                "Không đạt kiểm định tại kho - ${dateFormat.format(reqDate)}",
                                req.warehouseQcNote?.ifBlank { "Sản phẩm gửi về chưa đạt điều kiện kiểm định kho" }
                                    ?: "Sản phẩm gửi về chưa đạt điều kiện kiểm định kho",
                                timeFormat.format(reqDate)
                            )
                        )
                    }
                    "EXCHANGE_DISPUTED" -> {
                        add(
                            Triple(
                                "Đang hỗ trợ khiếu nại đổi hàng - ${dateFormat.format(reqDate)}",
                                "Chuyên viên CSKH đang kiểm tra phản hồi: ${req.disputeReason ?: "sản phẩm đổi"}",
                                timeFormat.format(reqDate)
                            )
                        )
                    }
                    "EXCHANGE_SHIPPING" -> {
                        add(
                            Triple(
                                "Đang giao sản phẩm đổi - ${dateFormat.format(reqDate)}",
                                "Kho đã xuất sản phẩm đổi mới gửi đến địa chỉ của bạn",
                                timeFormat.format(reqDate)
                            )
                        )
                    }
                    "INSPECTED_PASSED", "ITEM_RECEIVED" -> {
                        add(
                            Triple(
                                "Kho đã kiểm định đạt sản phẩm - ${dateFormat.format(reqDate)}",
                                if (reqIsEx) "Đang chuẩn bị xuất kho giao đôi giày đổi mới" else "Đang chuyển sang bước hoàn tiền",
                                timeFormat.format(reqDate)
                            )
                        )
                    }
                    "AWAITING_BANK_INFO" -> {
                        add(
                            Triple(
                                "Đã kiểm định đạt • Chờ nhập STK - ${dateFormat.format(reqDate)}",
                                "Vui lòng cung cấp số tài khoản ngân hàng để nhận hoàn tiền",
                                timeFormat.format(reqDate)
                            )
                        )
                    }
                    "READY_FOR_REFUND" -> {
                        add(
                            Triple(
                                "Sẵn sàng hoàn tiền - ${dateFormat.format(reqDate)}",
                                "Đã đủ điều kiện và STK, chờ bộ phận tài chính chuyển khoản",
                                timeFormat.format(reqDate)
                            )
                        )
                    }
                    "APPROVED" -> {
                        add(
                            Triple(
                                "Đã duyệt yêu cầu ${if (reqIsEx) "đổi hàng" else "trả hàng"} - ${dateFormat.format(reqDate)}",
                                if (reqIsEx) "Đã giữ chỗ sản phẩm mới, chờ nhận đôi cũ về kho" else "Vui lòng đóng gói sản phẩm chờ thu hồi",
                                timeFormat.format(reqDate)
                            )
                        )
                    }
                    "REJECTED" -> {
                        add(
                            Triple(
                                "Chưa duyệt yêu cầu ${if (reqIsEx) "đổi hàng" else "trả hàng"} - ${dateFormat.format(reqDate)}",
                                req.adminNote?.ifBlank { "Yêu cầu chưa đủ điều kiện theo chính sách cửa hàng" }
                                    ?: "Yêu cầu chưa đủ điều kiện theo chính sách cửa hàng",
                                timeFormat.format(reqDate)
                            )
                        )
                    }
                    "PENDING" -> {
                        add(
                            Triple(
                                "Đã gửi yêu cầu ${if (reqIsEx) "đổi hàng" else "trả hàng"} - ${dateFormat.format(req.createdAt.toDate())}",
                                "Lý do: ${req.reason}",
                                timeFormat.format(req.createdAt.toDate())
                            )
                        )
                    }
                }
            }

            when {
                statusUpper == "CANCELLED" -> {
                    add(
                        Triple(
                            "Đơn hàng đã hủy - ${dateFormat.format(updatedDate)}",
                            "Lý do: ${liveOrder.cancelReason?.ifBlank { "Đơn hàng đã hủy & hoàn trả tồn kho" } ?: "Đơn hàng đã hủy & hoàn trả tồn kho"}",
                            timeFormat.format(updatedDate)
                        )
                    )
                }
                statusUpper in setOf(
                    "DELIVERED",
                    "COMPLETED",
                    "EXCHANGED",
                    "RETURNED",
                    "RETURN_REQUESTED",
                    "EXCHANGE_REQUESTED",
                    "RETURN_APPROVED",
                    "EXCHANGE_APPROVED",
                    "RETURN_PROCESSING",
                    "EXCHANGE_PROCESSING",
                    "EXCHANGE_SHIPPING",
                    "EXCHANGE_DISPUTED",
                    "REFUND_SENT",
                    "REFUND_DISPUTED",
                    "INSPECTION_FAILED"
                ) -> {
                    val deliveredDate = liveOrder.completedAt?.toDate() ?: updatedDate
                    add(
                        Triple(
                            "Giao hàng thành công - ${dateFormat.format(deliveredDate)}",
                            "Người nhận: ${liveOrder.receiverName} • Đã giao tại ${liveOrder.shippingAddress}",
                            timeFormat.format(deliveredDate)
                        )
                    )
                    add(
                        Triple(
                            "Đã xác nhận & đóng gói xuất kho - ${dateFormat.format(createdDate)}",
                            "Kho tổng SoleSense chính hãng • Kiểm định chất lượng & tem",
                            timeFormat.format(createdDate)
                        )
                    )
                }
                statusUpper in setOf("SHIPPING", "IN_DELIVERY") -> {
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
                            "Kho tổng SoleSense chính hãng",
                            timeFormat.format(createdDate)
                        )
                    )
                }
                statusUpper in setOf("CONFIRMED", "PACKING") -> {
                    add(
                        Triple(
                            "Cửa hàng đã xác nhận & đang đóng gói - ${dateFormat.format(updatedDate)}",
                            "Kiểm định chất lượng giày & đóng gói tiêu chuẩn tại kho SoleSense",
                            timeFormat.format(updatedDate)
                        )
                    )
                }
                statusUpper == "AWAITING_PAYMENT" -> {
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
                            fontSize = 17.sp,
                            color = Color(0xFF111827)
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding()
                .verticalScroll(rememberScrollState())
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
                            text = "Sản phẩm trong đơn (${liveItems.sumOf { it.quantity }.coerceAtLeast(1)})",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF374151)
                            )
                        )
                        Text(
                            text = OrderFlowRules.getOrderBundleBadgeText(liveItems),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (OrderFlowRules.isGroupOrder(liveItems)) Color(0xFF4338CA) else Color(0xFF475569)
                            )
                        )
                    }
                    liveItems.forEachIndexed { idx, item ->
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
                                    text = "Màu: ${item.color}  |  Size: ${item.size}  |  SL: x${item.quantity}",
                                    style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFF6B7280))
                                )
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = formatVndNoBreak(numFormat, (item.unitPrice * item.quantity).toLong()),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp,
                                        color = Color(0xFF111827)
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (idx < liveItems.lastIndex) {
                            HorizontalDivider(color = Color(0xFFF3F4F6))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2. Thanh tiến trình 4 bước giao hàng (ẩn khi đơn đang/đã trong quy trình đổi/trả để tập trung vào thẻ hậu mãi)
            val isReturnOrExchangeState = statusUpper in OrderFlowRules.ACTIVE_RETURN_ORDER_STATUSES ||
                statusUpper in setOf("RETURNED", "EXCHANGED", "INSPECTION_FAILED") ||
                (returnRequest != null && reqStatusUpper != "REJECTED")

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

            val statusTitleColor = when {
                payUpper == "REFUND_DISPUTED" || reqStatusUpper in setOf("REFUND_DISPUTED", "EXCHANGE_DISPUTED", "INSPECTION_FAILED") ->
                    Color(0xFFC2410C)
                statusUpper == "CANCELLED" && payUpper != "REFUNDED" ->
                    Color(0xFFDC2626)
                else -> Color(0xFF111827)
            }
            val statusSubtitleColor = when {
                payUpper == "REFUNDED" || statusUpper in setOf("RETURNED", "EXCHANGED") ||
                    (reqStatusUpper == "COMPLETED" && returnRequest != null) ->
                    Color(0xFF15803D)
                payUpper == "REFUND_SENT" || reqStatusUpper == "REFUND_SENT" ->
                    Color(0xFF166534)
                statusUpper == "CANCELLED" || payUpper == "REFUND_DISPUTED" ||
                    reqStatusUpper in setOf("REFUND_DISPUTED", "EXCHANGE_DISPUTED", "AWAITING_BANK_INFO") ->
                    Color(0xFFC2410C)
                else -> Color(0xFF4B5563)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = statusTitle,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.5.sp,
                        lineHeight = 21.sp,
                        lineBreak = LineBreak.Heading,
                        color = statusTitleColor
                    ),
                    textAlign = TextAlign.Center
                )
                if (!statusSubtitle.isNullOrBlank()) {
                    Text(
                        text = statusSubtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            lineBreak = LineBreak.Heading,
                            color = statusSubtitleColor
                        ),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Hiển thị hạn hỗ trợ đổi/trả 7 ngày trên đơn DELIVERED / COMPLETED
            if (statusUpper in setOf("DELIVERED", "COMPLETED") &&
                returnDeadlineLabel != null &&
                reqStatusUpper !in OrderFlowRules.ACTIVE_RETURN_REQUEST_STATUSES &&
                reqStatusUpper !in setOf("COMPLETED", "INSPECTION_FAILED")
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFECFDF5),
                    border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = Color(0xFF047857),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = returnDeadlineLabel,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF065F46)
                        )
                    }
                }
            }

            // Thông báo xác nhận vừa tạo phiếu CSKH ưu tiên cao (cho phép mở chat ngay)
            if (disputeCreatedSuccessBanner != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFFFF7ED),
                    border = BorderStroke(1.5.dp, Color(0xFFF97316)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Đã tạo phiếu CSKH ưu tiên cao",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            color = Color(0xFFC2410C)
                        )
                        Text(
                            text = disputeCreatedSuccessBanner!!,
                            fontSize = 12.5.sp,
                            color = Color(0xFF7C2D12)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onNavigateToSupportChat,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Mở phòng chat với CSKH ngay", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            TextButton(onClick = { disputeCreatedSuccessBanner = null }) {
                                Text("Ẩn", color = Color(0xFF6B7280))
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // LUỒNG A: ĐƠN HỦY VIETQR ĐÃ THANH TOÁN (CANCELLED + Hoàn tiền khép kín)
            // =========================================================================
            if (statusUpper == "CANCELLED" && (
                    OrderFlowRules.isRefundOrderPendingOrActive(payUpper) || payUpper == "REFUNDED"
                )
            ) {
                Spacer(modifier = Modifier.height(14.dp))
                val orderRefundAmt = (if (liveOrder.refundAmount > 0.0) liveOrder.refundAmount else liveOrder.totalAmount).toLong()

                when (payUpper) {
                    "AWAITING_BANK_INFO", "READY_FOR_REFUND", "REFUND_PENDING" -> {
                        RefundBankManagementCard(
                            title = if (hasOrderBank && liveOrder.bankErrorNote.isNullOrBlank()) {
                                "Chờ cửa hàng hoàn tiền: ${formatVndNoBreak(numFormat, orderRefundAmt)}"
                            } else {
                                "Cần bổ sung STK hoàn tiền: ${formatVndNoBreak(numFormat, orderRefundAmt)}"
                            },
                            subtitle = if (hasOrderBank && liveOrder.bankErrorNote.isNullOrBlank()) {
                                "Cửa hàng đã ghi nhận tài khoản ngân hàng của bạn và sẽ chuyển khoản hoàn trả kèm ảnh biên lai trong thời gian sớm nhất."
                            } else {
                                "Vui lòng chọn ngân hàng và điền chính xác số tài khoản nhận tiền để cửa hàng hoàn trả ${formatVndNoBreak(numFormat, orderRefundAmt)}."
                            },
                            initialBankName = liveOrder.refundBankName.orEmpty(),
                            initialAccountNumber = liveOrder.refundAccountNumber.orEmpty(),
                            initialAccountHolder = liveOrder.refundAccountHolder.orEmpty(),
                            bankInfoLocked = liveOrder.bankInfoLocked,
                            bankErrorNote = liveOrder.bankErrorNote,
                            refundedToBankSnapshot = liveOrder.refundedToBankSnapshot,
                            onSaveBankInfo = { bName, accNo, holder ->
                                val normalizedHolder = VietnamBankCatalog.normalizeAccountHolder(holder)
                                val res = orderRepository.submitCustomerRefundBankInfo(
                                    orderId = liveOrder.orderId,
                                    bankName = bName,
                                    accountNumber = accNo,
                                    accountHolder = normalizedHolder,
                                    returnId = null
                                )
                                res.onSuccess {
                                    notificationRepository.notifyRefundBankInfoSubmittedToAdmin(
                                        orderId = liveOrder.orderId,
                                        orderCode = liveOrder.orderCode,
                                        customerName = liveOrder.receiverName.ifBlank { "Khách hàng" },
                                        bankName = bName.trim(),
                                        accountNumber = accNo.trim()
                                    )
                                    reloadTrackState()
                                    onOrderOrReturnChanged(null)
                                    Toast.makeText(
                                        context,
                                        "Đã lưu tài khoản nhận hoàn tiền!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        sanitizeCustomerErrorMessage(err.message, "Không thể lưu thông tin tài khoản. Vui lòng thử lại."),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                                res.isSuccess
                            }
                        )
                    }

                    "REFUND_SENT" -> {
                        RefundSentTwoWayCard(
                            refundAmountLong = orderRefundAmt,
                            bankSnapshot = liveOrder.refundedToBankSnapshot
                                ?: listOfNotNull(liveOrder.refundBankName, liveOrder.refundAccountNumber, liveOrder.refundAccountHolder)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" - "),
                            transactionRef = liveOrder.refundTransactionRef,
                            proofImageUrl = liveOrder.refundProofUrl,
                            autoConfirmAt = liveOrder.refundAutoConfirmAt,
                            numFormat = numFormat,
                            fullDateFormat = fullDateFormat,
                            onZoomImage = { zoomingImageUrl = it },
                            onConfirmReceivedClick = { showConfirmRefundReceivedDialog = true },
                            onDisputeClick = { showDisputeRefundDialog = true }
                        )
                    }

                    "REFUND_DISPUTED" -> {
                        RefundDisputedCard(
                            refundAmountLong = orderRefundAmt,
                            bankSnapshot = liveOrder.refundedToBankSnapshot,
                            disputeReason = liveOrder.refundDisputeReason ?: "Đang đối soát khoản hoàn tiền",
                            disputeNote = liveOrder.refundDisputeNote,
                            proofImageUrl = liveOrder.refundProofUrl,
                            numFormat = numFormat,
                            onZoomImage = { zoomingImageUrl = it },
                            onOpenSupportChat = onNavigateToSupportChat,
                            onConfirmMoneyArrivedClick = { showConfirmRefundReceivedDialog = true }
                        )
                    }

                    "REFUNDED" -> {
                        RefundCompletedSummaryCard(
                            refundAmountLong = orderRefundAmt,
                            bankSnapshot = liveOrder.refundedToBankSnapshot
                                ?: listOfNotNull(liveOrder.refundBankName, liveOrder.refundAccountNumber, liveOrder.refundAccountHolder)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" - "),
                            transactionRef = liveOrder.refundTransactionRef,
                            refundedAt = liveOrder.refundedAt,
                            proofImageUrl = liveOrder.refundProofUrl,
                            confirmSource = liveOrder.refundConfirmSource,
                            numFormat = numFormat,
                            fullDateFormat = fullDateFormat,
                            onZoomImage = { zoomingImageUrl = it }
                        )
                    }
                }
            }

            // =========================================================================
            // LUỒNG B: ĐỔI HÀNG (EXCHANGE) & TRẢ HÀNG HOÀN TIỀN (RETURN)
            // =========================================================================
            if (returnRequest != null) {
                val req = returnRequest!!
                val reqStatus = req.status.trim().uppercase()
                val isExchange = req.type.trim().uppercase() == "EXCHANGE"
                val reqRefundAmt = (if (req.refundAmount > 0.0) req.refundAmount else if (liveOrder.refundAmount > 0.0) liveOrder.refundAmount else liveOrder.totalAmount).toLong()

                Spacer(modifier = Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = when (reqStatus) {
                        "REJECTED", "INSPECTION_FAILED" -> Color(0xFFFEF2F2)
                        else -> Color.White
                    },
                    border = BorderStroke(
                        1.5.dp,
                        when (reqStatus) {
                            "REJECTED", "INSPECTION_FAILED" -> Color(0xFFFCA5A5)
                            "COMPLETED" -> Color(0xFF86EFAC)
                            "REFUND_DISPUTED", "EXCHANGE_DISPUTED" -> Color(0xFFFDBA74)
                            else -> Color(0xFF93C5FD)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val cardHeaderText = if (isExchange) {
                            val fromLabel = listOfNotNull(
                                req.currentColor?.takeIf { it.isNotBlank() },
                                req.currentSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
                            ).joinToString(" • ").ifBlank { "Size ${req.currentSize ?: "?"}" }
                            val toLabel = listOfNotNull(
                                req.requestedColor?.takeIf { it.isNotBlank() },
                                req.requestedSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
                            ).joinToString(" • ").ifBlank { "Size ${req.requestedSize ?: "?"}" }
                            "Tiến trình đổi hàng ($fromLabel → $toLabel)"
                        } else {
                            "Tiến trình trả hàng & hoàn tiền"
                        }

                        Text(
                            text = cardHeaderText,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            color = if (reqStatus in setOf("REJECTED", "INSPECTION_FAILED")) {
                                Color(0xFFB91C1C)
                            } else {
                                Color(0xFF1E3A8A)
                            }
                        )

                        when (reqStatus) {
                            "REJECTED" -> {
                                Text(
                                    text = "Yêu cầu ${if (isExchange) "đổi hàng" else "trả hàng"} (lần ${req.attemptCount}) chưa được duyệt",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    color = Color(0xFFDC2626)
                                )
                                Text(
                                    text = "Lý do từ chối: ${req.adminNote?.ifBlank { "Chưa đủ điều kiện đổi/trả theo chính sách cửa hàng." } ?: "Chưa đủ điều kiện đổi/trả theo chính sách cửa hàng."}",
                                    fontSize = 13.sp,
                                    color = Color(0xFF7F1D1D)
                                )

                                if (req.imageUrls.isNotEmpty()) {
                                    ZoomableThumbnailStrip(
                                        label = "Ảnh minh chứng đã gửi (chạm để phóng to):",
                                        imageUrls = req.imageUrls,
                                        onImageClick = { zoomingImageUrl = it }
                                    )
                                }

                                if (canSubmitReturn) {
                                    Text(
                                        text = "Bạn còn 1 lượt gửi bổ sung trong thời hạn 7 ngày hỗ trợ. Vui lòng chụp rõ nét đủ thân giày, mặt dưới đế giày, tem mác và mô tả cụ thể để cửa hàng xét duyệt lại.",
                                        fontSize = 12.sp,
                                        color = Color(0xFF9A3412)
                                    )
                                    Button(
                                        onClick = { showReturnSheet = true },
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Gửi bổ sung yêu cầu đổi/trả (lần cuối)",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onNavigateToSupportChat,
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, Color(0xFF111827)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF111827)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Liên hệ hỗ trợ viên qua chat", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                    }
                                } else {
                                    val lockReasonText = if (orderReturnHistory.size >= 2 || req.attemptCount >= 2) {
                                        "Đơn hàng đã sử dụng hết 2 lượt gửi yêu cầu đổi/trả trực tuyến. Nếu cần hỗ trợ thêm, vui lòng trao đổi trực tiếp với chuyên viên CSKH."
                                    } else {
                                        "Đơn hàng đã quá thời hạn 7 ngày hỗ trợ gửi lại yêu cầu đổi/trả trực tuyến."
                                    }
                                    Text(
                                        text = lockReasonText,
                                        fontSize = 12.sp,
                                        color = Color(0xFF991B1B)
                                    )
                                    Button(
                                        onClick = onNavigateToSupportChat,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Liên hệ hỗ trợ viên qua chat", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                    }
                                }
                            }

                            "INSPECTION_FAILED" -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = Color(0xFFDC2626),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Sản phẩm gửi về không đạt kiểm định vật lý tại kho",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        color = Color(0xFFDC2626)
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, Color(0xFFFECACA)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Ghi chú kiểm định kho:",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF991B1B)
                                        )
                                        Text(
                                            text = req.warehouseQcNote?.ifBlank {
                                                "Sản phẩm thu hồi có dấu hiệu đã qua sử dụng hoặc không khớp tình trạng cam kết ban đầu."
                                            } ?: "Sản phẩm thu hồi có dấu hiệu đã qua sử dụng hoặc không khớp tình trạng cam kết ban đầu.",
                                            fontSize = 12.5.sp,
                                            color = Color(0xFF7F1D1D)
                                        )
                                        req.inspectedAt?.let {
                                            Text(
                                                text = "Thời điểm kiểm định: ${fullDateFormat.format(it.toDate())}",
                                                fontSize = 11.5.sp,
                                                color = Color(0xFF6B7280)
                                            )
                                        }
                                    }
                                }

                                if (req.warehouseQcImageUrls.isNotEmpty()) {
                                    ZoomableThumbnailStrip(
                                        label = "Ảnh mở kiện & kiểm định tại kho (chạm để phóng to):",
                                        imageUrls = req.warehouseQcImageUrls,
                                        onImageClick = { zoomingImageUrl = it }
                                    )
                                }

                                if (req.imageUrls.isNotEmpty()) {
                                    ZoomableThumbnailStrip(
                                        label = "Ảnh minh chứng bạn đã gửi (chạm để phóng to):",
                                        imageUrls = req.imageUrls,
                                        onImageClick = { zoomingImageUrl = it }
                                    )
                                }

                                Text(
                                    text = if (isExchange) {
                                        val relTarget = listOfNotNull(
                                            req.requestedColor?.takeIf { it.isNotBlank() }?.let { "Màu $it" },
                                            req.requestedSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
                                        ).joinToString(" • ").ifBlank { "đã đặt giữ" }
                                        "Sản phẩm đổi mới ($relTarget) đã được giải phóng giữ chỗ tại kho. Cửa hàng sẽ hoàn trả lại sản phẩm ban đầu về địa chỉ nhận hàng của bạn."
                                    } else {
                                        "Yêu cầu hoàn tiền không thể thực hiện do sản phẩm chưa đạt tiêu chuẩn kiểm định kho. Cửa hàng sẽ hoàn trả lại sản phẩm về địa chỉ của bạn."
                                    },
                                    fontSize = 12.sp,
                                    color = Color(0xFF991B1B)
                                )

                                Button(
                                    onClick = onNavigateToSupportChat,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Liên hệ CSKH đối chất qua chat",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp
                                    )
                                }
                            }

                            else -> {
                                // Thanh 4 bước tiến trình Đổi hàng vs Trả hàng
                                val returnStepIndex = when (reqStatus) {
                                    "PENDING" -> 1
                                    "APPROVED" -> 2
                                    "ITEM_RECEIVED", "INSPECTED_PASSED", "AWAITING_BANK_INFO", "READY_FOR_REFUND",
                                    "EXCHANGE_SHIPPING", "EXCHANGE_DISPUTED", "REFUND_SENT", "REFUND_DISPUTED" -> 3
                                    "COMPLETED" -> 4
                                    else -> 1
                                }
                                val stepLabels = if (isExchange) {
                                    listOf("Gửi yêu cầu", "Đã duyệt", "Kiểm định & giao", "Hoàn tất")
                                } else {
                                    listOf("Gửi yêu cầu", "Đã duyệt", "Kiểm định kho", "Hoàn tiền")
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
                                                fontSize = 10.sp,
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

                                if (req.imageUrls.isNotEmpty()) {
                                    ZoomableThumbnailStrip(
                                        label = "Ảnh minh chứng của bạn (chạm để phóng to):",
                                        imageUrls = req.imageUrls,
                                        onImageClick = { zoomingImageUrl = it }
                                    )
                                }

                                if (req.warehouseQcImageUrls.isNotEmpty()) {
                                    ZoomableThumbnailStrip(
                                        label = "Ảnh kiểm định tại kho (chạm để phóng to):",
                                        imageUrls = req.warehouseQcImageUrls,
                                        onImageClick = { zoomingImageUrl = it }
                                    )
                                }

                                // --- Chi tiết theo từng trạng thái EXCHANGE ---
                                if (isExchange) {
                                    val newVariantBadge = listOfNotNull(
                                        req.requestedColor?.takeIf { it.isNotBlank() }?.let { "Màu $it" },
                                        req.requestedSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
                                    ).joinToString(" • ").ifBlank { "Size ${req.requestedSize ?: "mới"}" }

                                    when (reqStatus) {
                                        "PENDING" -> {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = Color(0xFFFFFBEB),
                                                border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "Cửa hàng đang xem xét ảnh minh chứng để giữ chỗ sản phẩm đổi ($newVariantBadge) cho bạn.",
                                                    fontSize = 12.sp,
                                                    color = Color(0xFF92400E),
                                                    modifier = Modifier.padding(10.dp)
                                                )
                                            }
                                        }

                                        "APPROVED" -> {
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = Color(0xFFEFF6FF),
                                                border = BorderStroke(1.dp, Color(0xFF93C5FD)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "Đã giữ chỗ sản phẩm đổi: $newVariantBadge",
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 13.sp,
                                                        color = Color(0xFF1D4ED8)
                                                    )
                                                    req.exchangeReturnDeadlineAt?.let { dl ->
                                                        Text(
                                                            text = "Hạn gửi đôi cũ về kho: hết ngày ${OrderFlowRules.formatDateDdMmYyyy(dl.toDate())}",
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 12.5.sp,
                                                            color = Color(0xFFC2410C)
                                                        )
                                                    }
                                                    Text(
                                                        text = "Vui lòng đóng gói nguyên hộp kèm tem mác và bàn giao cho đơn vị thu hồi gửi về kho tổng SoleSense chính hãng trước thời hạn trên để không bị hủy giữ chỗ.",
                                                        fontSize = 12.sp,
                                                        color = Color(0xFF1E3A8A)
                                                    )
                                                }
                                            }
                                        }

                                        "INSPECTED_PASSED", "ITEM_RECEIVED" -> {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = Color(0xFFF5F3FF),
                                                border = BorderStroke(1.dp, Color(0xFFC4B5FD)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "Kho đã kiểm định đạt sản phẩm gửi về và đang đóng gói xuất kho phiên bản mới ($newVariantBadge) giao tới bạn.",
                                                    fontSize = 12.5.sp,
                                                    color = Color(0xFF5B21B6),
                                                    modifier = Modifier.padding(10.dp)
                                                )
                                            }
                                        }

                                        "EXCHANGE_SHIPPING" -> {
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = Color(0xFFF0FDF4),
                                                border = BorderStroke(1.5.dp, Color(0xFF86EFAC)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        text = "Đang giao sản phẩm đổi: $newVariantBadge",
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 13.5.sp,
                                                        color = Color(0xFF166534)
                                                    )
                                                    req.exchangeAutoConfirmAt?.let { autoAt ->
                                                        Text(
                                                            text = "Tự động hoàn tất sau ${fullDateFormat.format(autoAt.toDate())} nếu bạn không có khiếu nại.",
                                                            fontSize = 12.sp,
                                                            color = Color(0xFF15803D)
                                                        )
                                                    }
                                                    Button(
                                                        onClick = { showConfirmExchangeReceivedDialog = true },
                                                        shape = RoundedCornerShape(12.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            text = "Đã nhận đúng sản phẩm đổi & hài lòng",
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 12.5.sp
                                                        )
                                                    }
                                                    OutlinedButton(
                                                        onClick = { showDisputeExchangeDialog = true },
                                                        shape = RoundedCornerShape(12.dp),
                                                        border = BorderStroke(1.dp, Color(0xFFDC2626)),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            text = "Có khúc mắc / giao sai",
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 12.5.sp
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        "EXCHANGE_DISPUTED" -> {
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = Color(0xFFFFF7ED),
                                                border = BorderStroke(1.5.dp, Color(0xFFF97316)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        text = "Đang hỗ trợ khiếu nại đổi hàng",
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 13.5.sp,
                                                        color = Color(0xFFC2410C)
                                                    )
                                                    if (!req.disputeReason.isNullOrBlank()) {
                                                        Text(
                                                            text = "Vấn đề đã báo: ${req.disputeReason}",
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = Color(0xFF9A3412)
                                                        )
                                                    }
                                                    if (!req.disputeNote.isNullOrBlank()) {
                                                        Text(
                                                            text = "Chi tiết: ${req.disputeNote}",
                                                            fontSize = 12.sp,
                                                            color = Color(0xFF7C2D12)
                                                        )
                                                    }
                                                    Text(
                                                        text = "Đồng hồ tự động hoàn tất đang tạm dừng. Chuyên viên CSKH đang phối hợp xử lý cho bạn.",
                                                        fontSize = 12.sp,
                                                        color = Color(0xFF9A3412)
                                                    )
                                                    Button(
                                                        onClick = onNavigateToSupportChat,
                                                        shape = RoundedCornerShape(12.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            text = "Mở phòng chat với CSKH",
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 12.5.sp
                                                        )
                                                    }
                                                    OutlinedButton(
                                                        onClick = { showConfirmExchangeReceivedDialog = true },
                                                        shape = RoundedCornerShape(12.dp),
                                                        border = BorderStroke(1.2.dp, Color(0xFF16A34A)),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF15803D)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Text(
                                                            text = "Đã giải quyết xong • Xác nhận nhận hàng",
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 12.sp
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        "COMPLETED" -> {
                                            Text(
                                                text = "✓ Đã hoàn tất đổi sản phẩm sang $newVariantBadge",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF15803D)
                                            )
                                        }
                                    }
                                } else {
                                    // --- Chi tiết theo từng trạng thái RETURN (Trả hàng hoàn tiền) ---
                                    when (reqStatus) {
                                        "PENDING" -> {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = Color(0xFFFFFBEB),
                                                border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "Dự kiến hoàn tiền: ${formatVndNoBreak(numFormat, reqRefundAmt)}. Ngay khi cửa hàng duyệt yêu cầu, bạn có thể cung cấp STK ngân hàng tại đây.",
                                                    fontSize = 12.sp,
                                                    color = Color(0xFF92400E),
                                                    modifier = Modifier.padding(10.dp)
                                                )
                                            }
                                        }

                                        "APPROVED", "AWAITING_BANK_INFO", "READY_FOR_REFUND", "ITEM_RECEIVED", "INSPECTED_PASSED" -> {
                                            val bankCardTitle = when {
                                                reqStatus == "APPROVED" && !hasReturnBank ->
                                                    "Đã duyệt trả hàng • Cần nhập STK nhận ${formatVndNoBreak(numFormat, reqRefundAmt)}"
                                                reqStatus == "APPROVED" && hasReturnBank ->
                                                    "Đã duyệt trả hàng • Chờ thu hồi về kho (${formatVndNoBreak(numFormat, reqRefundAmt)})"
                                                reqStatus == "AWAITING_BANK_INFO" || !hasReturnBank ->
                                                    "Kho đã kiểm định đạt • Chờ nhập STK hoàn ${formatVndNoBreak(numFormat, reqRefundAmt)}"
                                                else ->
                                                    "Sẵn sàng hoàn tiền: ${formatVndNoBreak(numFormat, reqRefundAmt)}"
                                            }
                                            val bankCardSubtitle = when {
                                                reqStatus == "APPROVED" && !hasReturnBank ->
                                                    "Vui lòng điền sẵn tài khoản ngân hàng của bạn và đóng gói giày chờ đơn vị vận chuyển thu hồi về kho tổng SoleSense chính hãng."
                                                reqStatus == "APPROVED" && hasReturnBank ->
                                                    "Đã lưu sẵn STK nhận tiền. Ngay sau khi kho nhận và kiểm định đạt sản phẩm gửi trả, khoản tiền hoàn sẽ được chuyển vào tài khoản này."
                                                reqStatus == "AWAITING_BANK_INFO" || !hasReturnBank ->
                                                    "Sản phẩm trả về đã đạt kiểm định kho! Vui lòng cung cấp số tài khoản ngân hàng để bộ phận tài chính chuyển khoản ngay."
                                                else ->
                                                    "Kho đã kiểm định đạt sản phẩm và ghi nhận đủ STK. Bộ phận tài chính sẽ chuyển khoản hoàn tiền kèm biên lai sớm nhất."
                                            }

                                            RefundBankManagementCard(
                                                title = bankCardTitle,
                                                subtitle = bankCardSubtitle,
                                                initialBankName = effRetBank.orEmpty(),
                                                initialAccountNumber = effRetAccNo.orEmpty(),
                                                initialAccountHolder = effRetHolder.orEmpty(),
                                                bankInfoLocked = req.bankInfoLocked || liveOrder.bankInfoLocked,
                                                bankErrorNote = req.bankErrorNote?.takeIf { it.isNotBlank() } ?: liveOrder.bankErrorNote,
                                                refundedToBankSnapshot = req.refundedToBankSnapshot ?: liveOrder.refundedToBankSnapshot,
                                                onSaveBankInfo = { bName, accNo, holder ->
                                                    val normalizedHolder = VietnamBankCatalog.normalizeAccountHolder(holder)
                                                    val res = orderRepository.submitCustomerRefundBankInfo(
                                                        orderId = liveOrder.orderId,
                                                        bankName = bName,
                                                        accountNumber = accNo,
                                                        accountHolder = normalizedHolder,
                                                        returnId = req.returnId
                                                    )
                                                    res.onSuccess {
                                                        notificationRepository.notifyRefundBankInfoSubmittedToAdmin(
                                                            orderId = liveOrder.orderId,
                                                            orderCode = liveOrder.orderCode,
                                                            customerName = liveOrder.receiverName.ifBlank { "Khách hàng" },
                                                            bankName = bName.trim(),
                                                            accountNumber = accNo.trim()
                                                        )
                                                        reloadTrackState()
                                                        onOrderOrReturnChanged(null)
                                                        Toast.makeText(
                                                            context,
                                                            "Đã lưu tài khoản ngân hàng nhận hoàn tiền!",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }.onFailure { err ->
                                                        Toast.makeText(
                                                            context,
                                                            sanitizeCustomerErrorMessage(err.message, "Không thể lưu số tài khoản lúc này. Vui lòng thử lại."),
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                    res.isSuccess
                                                }
                                            )
                                        }

                                        "REFUND_SENT" -> {
                                            val proofUrl = req.refundProofUrl?.takeIf { it.isNotBlank() }
                                                ?: liveOrder.refundProofUrl?.takeIf { it.isNotBlank() }
                                            val txRef = req.refundTransactionRef?.takeIf { it.isNotBlank() }
                                                ?: liveOrder.refundTransactionRef?.takeIf { it.isNotBlank() }
                                            val snap = req.refundedToBankSnapshot?.takeIf { it.isNotBlank() }
                                                ?: liveOrder.refundedToBankSnapshot?.takeIf { it.isNotBlank() }
                                                ?: listOfNotNull(effRetBank, effRetAccNo, effRetHolder)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" - ")
                                            val autoAt = req.refundAutoConfirmAt ?: liveOrder.refundAutoConfirmAt

                                            RefundSentTwoWayCard(
                                                refundAmountLong = reqRefundAmt,
                                                bankSnapshot = snap,
                                                transactionRef = txRef,
                                                proofImageUrl = proofUrl,
                                                autoConfirmAt = autoAt,
                                                numFormat = numFormat,
                                                fullDateFormat = fullDateFormat,
                                                onZoomImage = { zoomingImageUrl = it },
                                                onConfirmReceivedClick = { showConfirmRefundReceivedDialog = true },
                                                onDisputeClick = { showDisputeRefundDialog = true }
                                            )
                                        }

                                        "REFUND_DISPUTED" -> {
                                            val proofUrl = req.refundProofUrl?.takeIf { it.isNotBlank() }
                                                ?: liveOrder.refundProofUrl?.takeIf { it.isNotBlank() }
                                            val snap = req.refundedToBankSnapshot?.takeIf { it.isNotBlank() }
                                                ?: liveOrder.refundedToBankSnapshot
                                            RefundDisputedCard(
                                                refundAmountLong = reqRefundAmt,
                                                bankSnapshot = snap,
                                                disputeReason = req.disputeReason?.takeIf { it.isNotBlank() }
                                                    ?: liveOrder.refundDisputeReason
                                                    ?: "Đang đối soát khoản hoàn tiền",
                                                disputeNote = req.disputeNote?.takeIf { it.isNotBlank() }
                                                    ?: liveOrder.refundDisputeNote,
                                                proofImageUrl = proofUrl,
                                                numFormat = numFormat,
                                                onZoomImage = { zoomingImageUrl = it },
                                                onOpenSupportChat = onNavigateToSupportChat,
                                                onConfirmMoneyArrivedClick = { showConfirmRefundReceivedDialog = true }
                                            )
                                        }

                                        "COMPLETED" -> {
                                            val finalProofUrl = req.refundProofUrl?.takeIf { it.isNotBlank() }
                                                ?: liveOrder.refundProofUrl?.takeIf { it.isNotBlank() }
                                            val finalTxRef = req.refundTransactionRef?.takeIf { it.isNotBlank() }
                                                ?: liveOrder.refundTransactionRef?.takeIf { it.isNotBlank() }
                                            val snap = req.refundedToBankSnapshot?.takeIf { it.isNotBlank() }
                                                ?: liveOrder.refundedToBankSnapshot?.takeIf { it.isNotBlank() }
                                                ?: listOfNotNull(effRetBank, effRetAccNo, effRetHolder)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" - ")
                                            RefundCompletedSummaryCard(
                                                refundAmountLong = reqRefundAmt,
                                                bankSnapshot = snap,
                                                transactionRef = finalTxRef,
                                                refundedAt = liveOrder.refundedAt ?: req.completedAt,
                                                proofImageUrl = finalProofUrl,
                                                confirmSource = req.refundConfirmSource ?: liveOrder.refundConfirmSource,
                                                numFormat = numFormat,
                                                fullDateFormat = fullDateFormat,
                                                onZoomImage = { zoomingImageUrl = it }
                                            )
                                        }
                                    }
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
                        text = "Thông tin giao hàng & thanh toán",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF374151)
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
                            text = if (liveOrder.paymentMethod == "QR_CODE") {
                                "Chuyển khoản VietQR"
                            } else {
                                "Thanh toán khi nhận hàng (COD)"
                            },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF111827)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Trạng thái thanh toán", fontSize = 12.5.sp, color = Color(0xFF6B7280))
                        val (payLabel, payColor) = when (payUpper) {
                            "SUCCESS", "PAID" -> "Đã thanh toán" to Color(0xFF16A34A)
                            "AWAITING_BANK_INFO" -> "Chờ bổ sung STK hoàn tiền" to Color(0xFFC2410C)
                            "READY_FOR_REFUND" -> "Sẵn sàng hoàn tiền" to Color(0xFF0369A1)
                            "REFUND_PENDING" -> {
                                if (hasOrderBank) {
                                    "Chờ cửa hàng hoàn tiền" to Color(0xFF0369A1)
                                } else {
                                    "Chờ bổ sung STK hoàn tiền" to Color(0xFFC2410C)
                                }
                            }
                            "REFUND_SENT" -> "Đã chuyển tiền • Chờ xác nhận" to Color(0xFF166534)
                            "REFUND_DISPUTED" -> "Đang đối soát hoàn tiền" to Color(0xFFC2410C)
                            "REFUNDED" -> "Đã hoàn tiền" to Color(0xFF15803D)
                            "FAILED", "CANCELLED" -> "Đã hủy / thất bại" to Color(0xFFDC2626)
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
                        Text(
                            text = formatVndNoBreak(numFormat, liveOrder.subtotal.toLong()),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Phí vận chuyển", fontSize = 12.5.sp, color = Color(0xFF6B7280))
                        Text(
                            text = formatVndNoBreak(numFormat, liveOrder.shippingFee.toLong()),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (liveOrder.discount > 0) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Giảm giá voucher", fontSize = 12.5.sp, color = Color(0xFF16A34A))
                            Text(
                                "-${formatVndNoBreak(numFormat, liveOrder.discount.toLong())}",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF16A34A),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    HorizontalDivider(color = Color(0xFFF3F4F6))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Tổng thanh toán", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF111827))
                        Text(
                            formatVndNoBreak(numFormat, liveOrder.totalAmount.toLong()),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFFE53935),
                            maxLines = 1,
                            softWrap = false
                        )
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
            } else if (returnRequest == null && canSubmitReturn) {
                OutlinedButton(
                    onClick = { showReturnSheet = true },
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.2.dp, Color(0xFF111827)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF111827)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Yêu cầu đổi/trả hàng", fontWeight = FontWeight.Bold)
                }
            } else if (returnRequest == null && !canSubmitReturn && statusUpper in setOf("DELIVERED", "COMPLETED")) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFF9FAFB),
                    border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Đơn hàng đã quá thời hạn 7 ngày hỗ trợ đổi/trả trực tuyến kể từ ngày hoàn tất.",
                            fontSize = 12.5.sp,
                            color = Color(0xFF4B5563)
                        )
                        OutlinedButton(
                            onClick = onNavigateToSupportChat,
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, Color(0xFF111827)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF111827)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Liên hệ hỗ trợ viên qua chat", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    // Trình xem ảnh phóng to toàn màn hình dùng chung (biên lai, ảnh minh chứng khách, ảnh kiểm định kho)
    if (zoomingImageUrl != null) {
        ZoomableImageDialog(
            imageUrl = zoomingImageUrl!!,
            onDismiss = { zoomingImageUrl = null }
        )
    }

    // Hộp thoại xác nhận đã nhận đủ tiền hoàn (dùng chung cho cả RETURN và đơn hủy VietQR)
    if (showConfirmRefundReceivedDialog) {
        var isConfirmingRefund by remember { mutableStateOf(false) }
        val activeRefundAmt = (
            returnRequest?.refundAmount?.takeIf { it > 0.0 }
                ?: liveOrder.refundAmount.takeIf { it > 0.0 }
                ?: liveOrder.totalAmount
            ).toLong()

        AlertDialog(
            onDismissRequest = { if (!isConfirmingRefund) showConfirmRefundReceivedDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Xác nhận đã nhận đủ tiền hoàn?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Text(
                    text = "Bạn xác nhận đã kiểm tra tài khoản ngân hàng và nhận đủ số tiền hoàn ${formatVndNoBreak(numFormat, activeRefundAmt)} cho đơn hàng #${liveOrder.orderCode}?",
                    fontSize = 13.5.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isConfirmingRefund = true
                            val res = orderRepository.customerConfirmRefundReceived(
                                orderId = liveOrder.orderId,
                                returnId = returnRequest?.returnId
                            )
                            isConfirmingRefund = false
                            res.onSuccess {
                                showConfirmRefundReceivedDialog = false
                                disputeCreatedSuccessBanner = null
                                reloadTrackState()
                                onOrderOrReturnChanged("COMPLETED")
                                Toast.makeText(
                                    context,
                                    "Đã xác nhận nhận đủ tiền hoàn! Đơn hàng đã chuyển sang mục Hoàn thành.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeCustomerErrorMessage(err.message, "Không thể xác nhận lúc này. Vui lòng thử lại."),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isConfirmingRefund,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Text(
                        text = if (isConfirmingRefund) "Đang xử lý..." else "Đã nhận đủ tiền hoàn",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmRefundReceivedDialog = false },
                    enabled = !isConfirmingRefund
                ) {
                    Text("Đóng")
                }
            }
        )
    }

    // Hộp thoại báo chưa nhận được tiền / có khúc mắc khoản hoàn tiền -> REFUND_DISPUTED + tạo phiếu CSKH ưu tiên cao
    if (showDisputeRefundDialog) {
        val disputeReasons = listOf(
            "Chưa nhận được tiền",
            "Sai số tiền hoàn",
            "Biên lai mờ hoặc sai STK",
            "Khác"
        )
        var selectedDisputeReason by remember { mutableStateOf(disputeReasons.first()) }
        var disputeNote by remember { mutableStateOf("") }
        var isSubmittingDispute by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isSubmittingDispute) showDisputeRefundDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Phản hồi về khoản hoàn tiền",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Chọn vấn đề bạn đang gặp phải để cửa hàng tạm dừng tự động hoàn tất và ưu tiên đối soát ngay:",
                        fontSize = 12.5.sp,
                        color = Color(0xFF4B5563)
                    )
                    disputeReasons.forEach { r ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectedDisputeReason = r }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedDisputeReason == r,
                                onClick = { selectedDisputeReason = r }
                            )
                            Text(r, fontSize = 13.sp, color = Color(0xFF111827))
                        }
                    }
                    OutlinedTextField(
                        value = disputeNote,
                        onValueChange = { disputeNote = it },
                        label = { Text("Ghi chú chi tiết thêm") },
                        placeholder = { Text("VD: Đã kiểm tra sao kê đến 15:00 vẫn chưa thấy tiền vào...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isSubmittingDispute = true
                            val activeUser = UserSessionManager.currentUser.value
                            val res = orderRepository.customerDisputeRefund(
                                orderId = liveOrder.orderId,
                                orderCode = liveOrder.orderCode,
                                returnId = returnRequest?.returnId,
                                reason = selectedDisputeReason,
                                note = disputeNote,
                                customerName = liveOrder.receiverName.ifBlank { activeUser?.fullName.orEmpty() },
                                customerEmail = activeUser?.email.orEmpty()
                            )
                            isSubmittingDispute = false
                            res.onSuccess {
                                showDisputeRefundDialog = false
                                reloadTrackState()
                                onOrderOrReturnChanged("ACTIVE")
                                disputeCreatedSuccessBanner =
                                    "Hệ thống đã tạm dừng tự động hoàn tất và chuyển phiếu đối soát hoàn tiền của đơn #${liveOrder.orderCode} sang chuyên viên CSKH với mức ưu tiên cao."
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeCustomerErrorMessage(err.message, "Không thể gửi phản hồi lúc này. Vui lòng thử lại."),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isSubmittingDispute,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text(
                        text = if (isSubmittingDispute) "Đang gửi..." else "Gửi khiếu nại đối soát",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisputeRefundDialog = false },
                    enabled = !isSubmittingDispute
                ) {
                    Text("Hủy")
                }
            }
        )
    }

    // Hộp thoại xác nhận đã nhận đúng sản phẩm đổi & hài lòng (EXCHANGE_SHIPPING / EXCHANGE_DISPUTED -> EXCHANGED)
    if (showConfirmExchangeReceivedDialog && returnRequest != null) {
        val req = returnRequest!!
        var isCompleting by remember { mutableStateOf(false) }
        val newVariantLabel = listOfNotNull(
            req.requestedColor?.takeIf { it.isNotBlank() }?.let { "Màu $it" },
            req.requestedSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
        ).joinToString(" • ").ifBlank { "Size ${req.requestedSize ?: "mới"}" }

        AlertDialog(
            onDismissRequest = { if (!isCompleting) showConfirmExchangeReceivedDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Xác nhận nhận sản phẩm đổi?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Text(
                    text = "Bạn xác nhận đã nhận đúng đôi giày đổi mới ($newVariantLabel) nguyên vẹn và hài lòng với sản phẩm?",
                    fontSize = 13.5.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isCompleting = true
                            val res = orderRepository.customerConfirmExchangeReceived(
                                returnId = req.returnId,
                                orderId = liveOrder.orderId
                            )
                            isCompleting = false
                            res.onSuccess {
                                showConfirmExchangeReceivedDialog = false
                                disputeCreatedSuccessBanner = null
                                try {
                                    notificationRepository.notifyReturnStepUpdated(
                                        returnId = req.returnId,
                                        targetUserId = liveOrder.userId,
                                        orderId = liveOrder.orderId,
                                        orderCode = liveOrder.orderCode,
                                        type = req.type,
                                        stepStatus = "COMPLETED"
                                    )
                                } catch (_: Exception) {}
                                reloadTrackState()
                                onOrderOrReturnChanged("COMPLETED")
                                Toast.makeText(
                                    context,
                                    "Đã hoàn tất đổi hàng! Đơn hàng đã chuyển sang mục Hoàn thành.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeCustomerErrorMessage(err.message, "Không thể xác nhận lúc này. Vui lòng thử lại."),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isCompleting,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Text(
                        text = if (isCompleting) "Đang xử lý..." else "Xác nhận hài lòng",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmExchangeReceivedDialog = false }, enabled = !isCompleting) {
                    Text("Đóng")
                }
            }
        )
    }

    // Hộp thoại báo có khúc mắc / giao sai sản phẩm đổi -> EXCHANGE_DISPUTED + tạo phiếu CSKH ưu tiên cao
    if (showDisputeExchangeDialog && returnRequest != null) {
        val req = returnRequest!!
        val exchangeDisputeReasons = listOf(
            "Giao nhầm size/màu",
            "Giày đổi bị lỗi",
            "Chưa nhận được hàng",
            "Khác"
        )
        var selectedReason by remember { mutableStateOf(exchangeDisputeReasons.first()) }
        var disputeNote by remember { mutableStateOf("") }
        var isSubmitting by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isSubmitting) showDisputeExchangeDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Báo khúc mắc về sản phẩm đổi",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Chọn vấn đề bạn gặp phải để chuyên viên CSKH tiếp nhận xử lý ưu tiên:",
                        fontSize = 12.5.sp,
                        color = Color(0xFF4B5563)
                    )
                    exchangeDisputeReasons.forEach { r ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectedReason = r }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedReason == r,
                                onClick = { selectedReason = r }
                            )
                            Text(r, fontSize = 13.sp, color = Color(0xFF111827))
                        }
                    }
                    OutlinedTextField(
                        value = disputeNote,
                        onValueChange = { disputeNote = it },
                        label = { Text("Mô tả chi tiết tình trạng") },
                        placeholder = { Text("VD: Đôi gửi lại là size 41 thay vì size 42 đã duyệt...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isSubmitting = true
                            val activeUser = UserSessionManager.currentUser.value
                            val res = orderRepository.customerDisputeExchange(
                                orderId = liveOrder.orderId,
                                orderCode = liveOrder.orderCode,
                                returnId = req.returnId,
                                reason = selectedReason,
                                note = disputeNote,
                                customerName = liveOrder.receiverName.ifBlank { activeUser?.fullName.orEmpty() },
                                customerEmail = activeUser?.email.orEmpty()
                            )
                            isSubmitting = false
                            res.onSuccess {
                                showDisputeExchangeDialog = false
                                reloadTrackState()
                                onOrderOrReturnChanged("ACTIVE")
                                disputeCreatedSuccessBanner =
                                    "Đã tạm dừng tự động hoàn tất và mở phiếu hỗ trợ đổi hàng ưu tiên cao cho đơn #${liveOrder.orderCode}. Bạn có thể trao đổi ngay với chuyên viên CSKH."
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeCustomerErrorMessage(err.message, "Không thể gửi phản hồi lúc này. Vui lòng thử lại."),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isSubmitting,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text(
                        text = if (isSubmitting) "Đang gửi..." else "Gửi yêu cầu hỗ trợ",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisputeExchangeDialog = false },
                    enabled = !isSubmitting
                ) {
                    Text("Hủy")
                }
            }
        )
    }

    // Hộp thoại hủy đơn hàng phía khách (tích hợp VietnamBankInputSection tùy chọn cho đơn đã thanh toán VietQR)
    if (showCancelDialog) {
        val isPaidQr = OrderFlowRules.isPaidOrderRequiringRefundOnCancel(
            liveOrder.paymentMethod,
            liveOrder.paymentStatus
        )
        val reasons = listOf(
            "Muốn thay đổi địa chỉ hoặc số điện thoại nhận hàng",
            "Muốn đổi kích cỡ (size), màu sắc hoặc áp dụng mã giảm giá",
            "Tìm thấy mẫu giày khác phù hợp hơn",
            "Đổi ý, chưa có nhu cầu mua lúc này"
        )
        var selectedReason by remember { mutableStateOf(reasons.first()) }
        var provideBankNow by remember {
            mutableStateOf(
                !liveOrder.refundBankName.isNullOrBlank() || !liveOrder.refundAccountNumber.isNullOrBlank()
            )
        }
        var refundBank by remember { mutableStateOf(liveOrder.refundBankName.orEmpty()) }
        var refundAccNo by remember { mutableStateOf(liveOrder.refundAccountNumber.orEmpty()) }
        var refundHolder by remember { mutableStateOf(liveOrder.refundAccountHolder.orEmpty()) }

        val normalizedCancelHolder = VietnamBankCatalog.normalizeAccountHolder(refundHolder)
        val isCancelBankValid = OrderFlowRules.hasCompleteBankInfo(refundBank, refundAccNo, normalizedCancelHolder)
        val canConfirmCancel = !isPaidQr || !provideBankNow || isCancelBankValid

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
                                text = "Bạn đã thanh toán VietQR ${formatVndNoBreak(numFormat, liveOrder.totalAmount.toLong())}. Sau khi hủy, đơn hàng sẽ chuyển sang mục Đang xử lý để cửa hàng hoàn trả đầy đủ tiền cho bạn.",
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
                            text = "Tài khoản ngân hàng nhận hoàn tiền:",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF111827)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (provideBankNow) Color(0xFF111827) else Color(0xFFF3F4F6),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { provideBankNow = true }
                            ) {
                                Text(
                                    text = "Điền STK ngay",
                                    color = if (provideBankNow) Color.White else Color(0xFF374151),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (!provideBankNow) Color(0xFF111827) else Color(0xFFF3F4F6),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { provideBankNow = false }
                            ) {
                                Text(
                                    text = "Bổ sung STK sau",
                                    color = if (!provideBankNow) Color.White else Color(0xFF374151),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                                )
                            }
                        }

                        if (provideBankNow) {
                            VietnamBankInputSection(
                                bankName = refundBank,
                                onBankNameChange = { refundBank = it },
                                accountNumber = refundAccNo,
                                onAccountNumberChange = { refundAccNo = it },
                                accountHolder = refundHolder,
                                onAccountHolderChange = { refundHolder = it }
                            )
                        } else {
                            Text(
                                text = "Đơn hủy sẽ chuyển sang trạng thái chờ bổ sung STK. Bạn có thể mở lại chi tiết đơn bất kỳ lúc nào để nhập STK nhận hoàn tiền.",
                                fontSize = 12.sp,
                                color = Color(0xFF6B7280)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelDialog = false
                        if (isPaidQr && provideBankNow && isCancelBankValid) {
                            onCancelOrder(
                                selectedReason,
                                refundBank.trim(),
                                refundAccNo.trim(),
                                normalizedCancelHolder
                            )
                        } else {
                            onCancelOrder(selectedReason, null, null, null)
                        }
                    },
                    enabled = canConfirmCancel,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text(
                        text = when {
                            isPaidQr && provideBankNow -> "Xác nhận hủy & gửi STK"
                            isPaidQr -> "Xác nhận hủy & bổ sung STK sau"
                            else -> "Xác nhận hủy"
                        },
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

    // BottomSheet gửi yêu cầu Đổi hàng / Trả hàng hoàn tiền tách biệt hoàn toàn
    if (showReturnSheet) {
        ReturnRequestBottomSheet(
            order = liveOrder,
            items = liveItems,
            onDismiss = { showReturnSheet = false },
            onReturnSubmitted = { createdReq ->
                showReturnSheet = false
                val nextOrderSt = if (createdReq.type.uppercase() == "EXCHANGE") {
                    "EXCHANGE_REQUESTED"
                } else {
                    "RETURN_REQUESTED"
                }
                returnRequest = createdReq
                orderReturnHistory = listOf(createdReq) + orderReturnHistory.filterNot { it.returnId == createdReq.returnId }
                liveOrder = liveOrder.copy(
                    orderStatus = nextOrderSt,
                    activeReturnId = createdReq.returnId,
                    returnStatus = "PENDING"
                )
                scope.launch { reloadTrackState() }
                onOrderOrReturnChanged("ACTIVE")
            }
        )
    }
}

/**
 * Thẻ quản lý / cập nhật thông tin tài khoản ngân hàng nhận hoàn tiền dùng chung cho
 * cả đơn hủy VietQR lẫn đơn trả hàng hoàn tiền.
 */
@Composable
private fun RefundBankManagementCard(
    title: String,
    subtitle: String,
    initialBankName: String,
    initialAccountNumber: String,
    initialAccountHolder: String,
    bankInfoLocked: Boolean,
    bankErrorNote: String?,
    refundedToBankSnapshot: String?,
    onSaveBankInfo: suspend (bankName: String, accountNumber: String, accountHolder: String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    val hasCompleteInitial = OrderFlowRules.hasCompleteBankInfo(
        initialBankName,
        initialAccountNumber,
        initialAccountHolder
    )
    val hasBankError = !bankErrorNote.isNullOrBlank()

    var bankNameInput by remember(initialBankName) { mutableStateOf(initialBankName) }
    var accNumInput by remember(initialAccountNumber) { mutableStateOf(initialAccountNumber) }
    var accHolderInput by remember(initialAccountHolder) { mutableStateOf(initialAccountHolder) }
    var isEditing by remember(hasCompleteInitial, hasBankError, bankInfoLocked) {
        mutableStateOf(!bankInfoLocked && (!hasCompleteInitial || hasBankError))
    }
    var isSaving by remember { mutableStateOf(false) }

    val normalizedHolder = VietnamBankCatalog.normalizeAccountHolder(accHolderInput)
    val canSave = !isSaving &&
        bankNameInput.trim().isNotBlank() &&
        VietnamBankCatalog.isValidAccountNumber(accNumInput) &&
        normalizedHolder.isNotBlank()

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (hasBankError) Color(0xFFFEF2F2) else Color(0xFFFFF7ED),
        border = BorderStroke(
            1.5.dp,
            if (hasBankError) Color(0xFFEF4444) else Color(0xFFFDBA74)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.5.sp,
                color = if (hasBankError) Color(0xFFB91C1C) else Color(0xFFC2410C)
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = if (hasBankError) Color(0xFF7F1D1D) else Color(0xFF9A3412)
            )

            // Hộp cảnh báo đỏ rõ ràng khi Admin / Support báo sai thông tin STK
            if (hasBankError) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White,
                    border = BorderStroke(1.2.dp, Color(0xFFDC2626)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFDC2626),
                            modifier = Modifier.size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Tài khoản ngân hàng cần kiểm tra & cập nhật lại",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                color = Color(0xFFDC2626)
                            )
                            Text(
                                text = bankErrorNote.orEmpty(),
                                fontSize = 12.sp,
                                color = Color(0xFF7F1D1D)
                            )
                        }
                    }
                }
            }

            if (bankInfoLocked) {
                val readOnlyBank = refundedToBankSnapshot?.takeIf { it.isNotBlank() }
                    ?: listOfNotNull(initialBankName, initialAccountNumber, initialAccountHolder)
                        .filter { it.isNotBlank() }
                        .joinToString(" - ")
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Tài khoản nhận hoàn (đã khóa): $readOnlyBank",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF1F2937),
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else if (!isEditing && hasCompleteInitial) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Ngân hàng: $initialBankName",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF111827)
                        )
                        Text(
                            text = "Số tài khoản: $initialAccountNumber",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF1F2937)
                        )
                        Text(
                            text = "Chủ tài khoản: $initialAccountHolder",
                            fontSize = 12.sp,
                            color = Color(0xFF4B5563)
                        )
                    }
                }
                OutlinedButton(
                    onClick = { isEditing = true },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFFEA580C)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEA580C))
                ) {
                    Text("Cập nhật lại STK ngân hàng", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                VietnamBankInputSection(
                    bankName = bankNameInput,
                    onBankNameChange = { bankNameInput = it },
                    accountNumber = accNumInput,
                    onAccountNumberChange = { accNumInput = it },
                    accountHolder = accHolderInput,
                    onAccountHolderChange = { accHolderInput = it },
                    enabled = !isSaving
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                isSaving = true
                                val ok = onSaveBankInfo(
                                    bankNameInput.trim(),
                                    accNumInput.trim(),
                                    normalizedHolder
                                )
                                isSaving = false
                                if (ok) {
                                    isEditing = false
                                }
                            }
                        },
                        enabled = canSave,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isSaving) "Đang lưu..." else "Lưu STK nhận hoàn tiền",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }
                    if (hasCompleteInitial && !hasBankError) {
                        TextButton(
                            onClick = {
                                bankNameInput = initialBankName
                                accNumInput = initialAccountNumber
                                accHolderInput = initialAccountHolder
                                isEditing = false
                            },
                            enabled = !isSaving
                        ) {
                            Text("Hủy")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Thẻ xác nhận 2 chiều khi cửa hàng đã chuyển khoản hoàn tiền kèm ảnh biên lai (REFUND_SENT).
 */
@Composable
private fun RefundSentTwoWayCard(
    refundAmountLong: Long,
    bankSnapshot: String,
    transactionRef: String?,
    proofImageUrl: String?,
    autoConfirmAt: Timestamp?,
    numFormat: NumberFormat,
    fullDateFormat: SimpleDateFormat,
    onZoomImage: (String) -> Unit,
    onConfirmReceivedClick: () -> Unit,
    onDisputeClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFFF0FDF4),
        border = BorderStroke(1.5.dp, Color(0xFF86EFAC)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Cửa hàng đã chuyển tiền hoàn: ${formatVndNoBreak(numFormat, refundAmountLong)}",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                color = Color(0xFF166534)
            )
            if (bankSnapshot.isNotBlank()) {
                Text(
                    text = "Tài khoản nhận (đã khóa): $bankSnapshot",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF1F2937)
                )
            }
            if (!transactionRef.isNullOrBlank()) {
                Text(
                    text = "Mã giao dịch ngân hàng: $transactionRef",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF15803D)
                )
            }
            if (!proofImageUrl.isNullOrBlank()) {
                Text(
                    text = "Ảnh biên lai chuyển khoản (chạm để phóng to):",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF374151)
                )
                AsyncImage(
                    model = proofImageUrl,
                    contentDescription = "Biên lai chuyển khoản hoàn tiền",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFF86EFAC), RoundedCornerShape(12.dp))
                        .clickable { onZoomImage(proofImageUrl) },
                    contentScale = ContentScale.Crop
                )
            }
            if (autoConfirmAt != null) {
                Text(
                    text = "Tự động hoàn tất sau ${fullDateFormat.format(autoConfirmAt.toDate())} nếu bạn không có khiếu nại",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF047857)
                )
            }
            Button(
                onClick = onConfirmReceivedClick,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Đã nhận đủ tiền hoàn",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            OutlinedButton(
                onClick = onDisputeClick,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFFDC2626)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Chưa nhận được / Có khúc mắc",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )
            }
        }
    }
}

/**
 * Thẻ trạng thái đang đối soát khiếu nại hoàn tiền (REFUND_DISPUTED).
 */
@Composable
private fun RefundDisputedCard(
    refundAmountLong: Long,
    bankSnapshot: String?,
    disputeReason: String,
    disputeNote: String?,
    proofImageUrl: String?,
    numFormat: NumberFormat,
    onZoomImage: (String) -> Unit,
    onOpenSupportChat: () -> Unit,
    onConfirmMoneyArrivedClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFFFFF7ED),
        border = BorderStroke(1.5.dp, Color(0xFFF97316)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Đang đối soát khoản hoàn tiền (${formatVndNoBreak(numFormat, refundAmountLong)})",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                color = Color(0xFFC2410C)
            )
            Text(
                text = "Lý do khúc mắc đã gửi: $disputeReason",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF9A3412)
            )
            if (!disputeNote.isNullOrBlank()) {
                Text(
                    text = "Ghi chú của bạn: $disputeNote",
                    fontSize = 12.sp,
                    color = Color(0xFF7C2D12)
                )
            }
            if (!bankSnapshot.isNullOrBlank()) {
                Text(
                    text = "Tài khoản nhận: $bankSnapshot",
                    fontSize = 12.sp,
                    color = Color(0xFF4B5563)
                )
            }
            if (!proofImageUrl.isNullOrBlank()) {
                Text(
                    text = "Ảnh biên lai hiện có (chạm để phóng to):",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF374151)
                )
                AsyncImage(
                    model = proofImageUrl,
                    contentDescription = "Biên lai hoàn tiền đang đối soát",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(165.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFFFDBA74), RoundedCornerShape(12.dp))
                        .clickable { onZoomImage(proofImageUrl) },
                    contentScale = ContentScale.Crop
                )
            }
            Button(
                onClick = onOpenSupportChat,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Mở phòng chat với CSKH",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )
            }
            OutlinedButton(
                onClick = onConfirmMoneyArrivedClick,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.2.dp, Color(0xFF16A34A)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF15803D)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Tiền đã về • Xác nhận đã nhận đủ",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
    }
}

/**
 * Thẻ tóm tắt khoản hoàn tiền đã hoàn tất thành công (REFUNDED / COMPLETED).
 */
@Composable
private fun RefundCompletedSummaryCard(
    refundAmountLong: Long,
    bankSnapshot: String,
    transactionRef: String?,
    refundedAt: Timestamp?,
    proofImageUrl: String?,
    confirmSource: String?,
    numFormat: NumberFormat,
    fullDateFormat: SimpleDateFormat,
    onZoomImage: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFFF0F9FF),
        border = BorderStroke(1.5.dp, Color(0xFF7DD3FC)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "✓ Đã hoàn tiền thành công: ${formatVndNoBreak(numFormat, refundAmountLong)}",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                color = Color(0xFF0369A1)
            )
            if (bankSnapshot.isNotBlank()) {
                Text(
                    text = "Tài khoản nhận: $bankSnapshot",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF1F2937)
                )
            }
            if (!transactionRef.isNullOrBlank()) {
                Text(
                    text = "Mã giao dịch: $transactionRef",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF15803D)
                )
            }
            refundedAt?.let {
                val sourceNote = if (confirmSource?.uppercase() == "AUTO_TIMEOUT") {
                    " (tự động hoàn tất sau 72 giờ)"
                } else {
                    ""
                }
                Text(
                    text = "Thời gian hoàn tất: ${fullDateFormat.format(it.toDate())}$sourceNote",
                    fontSize = 12.sp,
                    color = Color(0xFF4B5563)
                )
            }
            if (!proofImageUrl.isNullOrBlank()) {
                Text(
                    text = "Ảnh biên lai chuyển khoản từ SoleSense (chạm để phóng to):",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF374151)
                )
                AsyncImage(
                    model = proofImageUrl,
                    contentDescription = "Biên lai hoàn tiền",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFFBAE6FD), RoundedCornerShape(12.dp))
                        .clickable { onZoomImage(proofImageUrl) },
                    contentScale = ContentScale.Crop
                )
            }
        }
    }
}

/**
 * Dải ảnh thu nhỏ chạm vào phóng to bằng ZoomableImageDialog.
 */
@Composable
private fun ZoomableThumbnailStrip(
    label: String,
    imageUrls: List<String>,
    onImageClick: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF374151)
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(imageUrls) { url ->
                AsyncImage(
                    model = url,
                    contentDescription = label,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, Color(0xFFD1D5DB), RoundedCornerShape(10.dp))
                        .clickable { onImageClick(url) },
                    contentScale = ContentScale.Crop
                )
            }
        }
    }
}

/**
 * BottomSheet gửi yêu cầu Đổi hàng vs Trả hàng hoàn tiền tách biệt hoàn toàn:
 * - Chuyển tab tự động reset lý do riêng (EXCHANGE_REASONS vs RETURN_REASONS)
 * - Hỗ trợ đơn gộp: Trả toàn bộ đơn hàng hoặc chọn lẻ 1 sản phẩm
 * - Tab EXCHANGE: lọc biến thể đồng giá qua OrderFlowRules.isExchangeVariantEligible, chọn Màu -> Size trực quan
 * - Tab RETURN: không bắt nhập STK ngay bước này, hiển thị bảng tính Số tiền hoàn dự kiến chuẩn kế toán
 * - Bắt buộc 2–5 ảnh thực tế có hướng dẫn góc chụp rõ ràng và xem trước phóng to bằng ZoomableImageDialog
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
    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }

    var requestType by remember { mutableStateOf("EXCHANGE") } // EXCHANGE hoặc RETURN
    var selectedReason by remember { mutableStateOf(OrderFlowRules.EXCHANGE_REASONS.first().first) }
    var isFullOrderReturn by remember { mutableStateOf(items.size > 1) }
    var selectedItemIndex by remember { mutableIntStateOf(0) }
    val selectedItem = items.getOrNull(selectedItemIndex) ?: items.firstOrNull()
    var description by remember { mutableStateOf("") }

    // Biến thể đồng giá còn hàng cho tab EXCHANGE
    var availableExchangeVariants by remember { mutableStateOf<List<Variant>>(emptyList()) }
    var isLoadingVariants by remember { mutableStateOf(false) }
    var selectedExchangeColor by remember { mutableStateOf("") }
    var selectedExchangeVariant by remember { mutableStateOf<Variant?>(null) }

    // Danh sách 2..5 ảnh minh chứng thực tế
    var selectedImages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var zoomingPreviewUrl by remember { mutableStateOf<String?>(null) }
    var isSubmittingReturn by remember { mutableStateOf(false) }

    val evidencePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val combined = (selectedImages + uris).distinct()
            if (combined.size > OrderFlowRules.MAX_RETURN_PROOF_IMAGES) {
                Toast.makeText(
                    context,
                    "Chỉ chọn tối đa ${OrderFlowRules.MAX_RETURN_PROOF_IMAGES} ảnh minh chứng!",
                    Toast.LENGTH_SHORT
                ).show()
            }
            selectedImages = combined.take(OrderFlowRules.MAX_RETURN_PROOF_IMAGES)
        }
    }

    LaunchedEffect(selectedItem?.productId, selectedItem?.variantId, selectedItem?.size, selectedItem?.color, selectedItem?.unitPrice) {
        val currentItem = selectedItem
        val pid = currentItem?.productId.orEmpty()
        if (currentItem != null && pid.isNotBlank()) {
            isLoadingVariants = true
            productRepository.getVariantsByProductId(pid).onSuccess { allVars ->
                val filtered = allVars.filter { v ->
                    OrderFlowRules.isExchangeVariantEligible(currentItem, v) &&
                        !(v.size.equals(currentItem.size, ignoreCase = true) &&
                            v.color.equals(currentItem.color, ignoreCase = true))
                }.sortedWith(
                    compareBy<Variant> { it.color }
                        .thenBy { it.size.toDoubleOrNull() ?: Double.MAX_VALUE }
                        .thenBy { it.size }
                )
                availableExchangeVariants = filtered
                val colors = filtered.map { it.color }.distinct()
                val preferredColor = colors.firstOrNull { it.equals(currentItem.color, ignoreCase = true) }
                    ?: colors.firstOrNull().orEmpty()
                selectedExchangeColor = preferredColor
                selectedExchangeVariant = filtered.firstOrNull {
                    it.color.equals(preferredColor, ignoreCase = true)
                } ?: filtered.firstOrNull()
            }.onFailure {
                availableExchangeVariants = emptyList()
                selectedExchangeColor = ""
                selectedExchangeVariant = null
            }
            isLoadingVariants = false
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentReasonOptions = if (requestType == "EXCHANGE") {
        OrderFlowRules.EXCHANGE_REASONS
    } else {
        OrderFlowRules.RETURN_REASONS
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSubmittingReturn) onDismiss() },
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Yêu cầu đổi/trả hàng (#${order.orderCode})",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                color = Color(0xFF111827)
            )

            // 2 tab riêng biệt: Đổi hàng vs Trả hàng hoàn tiền (chuyển tab reset ngay lý do về mục đầu tiên)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("EXCHANGE" to "Đổi hàng", "RETURN" to "Trả hàng hoàn tiền").forEach { (typeCode, label) ->
                    val isSel = requestType == typeCode
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSel) Color(0xFF111827) else Color(0xFFF3F4F6),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                if (requestType != typeCode) {
                                    requestType = typeCode
                                    selectedReason = if (typeCode == "EXCHANGE") {
                                        OrderFlowRules.EXCHANGE_REASONS.first().first
                                    } else {
                                        OrderFlowRules.RETURN_REASONS.first().first
                                    }
                                    if (typeCode == "EXCHANGE") {
                                        isFullOrderReturn = false
                                    }
                                }
                            }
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

            // Hỗ trợ đơn gộp nhiều sản phẩm (items.size > 1)
            if (items.size > 1) {
                Text(
                    text = if (requestType == "RETURN") {
                        "Chọn phạm vi trả hàng trong đơn gộp:"
                    } else {
                        "Chọn sản phẩm muốn đổi trong đơn:"
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = Color(0xFF111827)
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (requestType == "RETURN") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isFullOrderReturn) Color(0xFFEEF2FF) else Color(0xFFF9FAFB),
                            border = BorderStroke(
                                1.2.dp,
                                if (isFullOrderReturn) Color(0xFF4F46E5) else Color(0xFFE5E7EB)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { isFullOrderReturn = true }
                        ) {
                            Text(
                                text = "Trả toàn bộ đơn hàng (${items.size} sản phẩm)",
                                fontSize = 12.5.sp,
                                fontWeight = if (isFullOrderReturn) FontWeight.Bold else FontWeight.Medium,
                                color = Color(0xFF111827),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    items.forEachIndexed { idx, it ->
                        val isChosen = (requestType == "EXCHANGE" && idx == selectedItemIndex) ||
                            (requestType == "RETURN" && !isFullOrderReturn && idx == selectedItemIndex)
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
                                .clickable {
                                    isFullOrderReturn = false
                                    selectedItemIndex = idx
                                }
                        ) {
                            Text(
                                text = "${it.productName} (Màu ${it.color}, Size ${it.size} x${it.quantity})",
                                fontSize = 12.5.sp,
                                fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Medium,
                                color = Color(0xFF111827),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            // Danh sách lý do riêng của từng tab
            Text(
                text = if (requestType == "EXCHANGE") "Chọn lý do đổi hàng:" else "Chọn lý do trả hàng:",
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp,
                color = Color(0xFF111827)
            )
            currentReasonOptions.forEach { (reasonText, _) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { selectedReason = reasonText }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedReason == reasonText,
                        onClick = { selectedReason = reasonText }
                    )
                    Text(reasonText, fontSize = 13.sp, color = Color(0xFF111827))
                }
            }

            if (requestType == "EXCHANGE") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFEFF6FF),
                    border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Miễn phí đổi size/màu đồng giá lần đầu trong 7 ngày. Muốn đổi sang mẫu giày khác hoặc phiên bản chênh lệch giá? Vui lòng chọn Trả hàng hoàn tiền và đặt đơn mới.",
                        fontSize = 12.sp,
                        color = Color(0xFF1E3A8A),
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Text(
                    text = "Phiên bản hiện tại: Màu ${selectedItem?.color ?: "?"} • Size ${selectedItem?.size ?: "?"}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = Color(0xFF374151)
                )

                if (isLoadingVariants) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Đang kiểm tra tồn kho các màu và size đồng giá...", fontSize = 12.5.sp, color = Color.Gray)
                    }
                } else if (availableExchangeVariants.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFFFF7ED),
                        border = BorderStroke(1.dp, Color(0xFFFDBA74)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Hiện các màu/size đồng giá khác của mẫu giày này đã tạm hết hàng trong kho. Bạn có thể chuyển sang tab Trả hàng hoàn tiền.",
                                fontSize = 12.5.sp,
                                color = Color(0xFFC2410C)
                            )
                            OutlinedButton(
                                onClick = {
                                    requestType = "RETURN"
                                    selectedReason = OrderFlowRules.RETURN_REASONS.first().first
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFFEA580C)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEA580C))
                            ) {
                                Text("Chuyển sang Trả hàng hoàn tiền", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                } else {
                    val distinctColors = remember(availableExchangeVariants) {
                        availableExchangeVariants.map { it.color }.distinct()
                    }
                    val sizesForSelectedColor = remember(availableExchangeVariants, selectedExchangeColor) {
                        availableExchangeVariants.filter {
                            selectedExchangeColor.isBlank() || it.color.equals(selectedExchangeColor, ignoreCase = true)
                        }
                    }

                    Text(
                        text = "Chọn màu sắc muốn đổi sang:",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color(0xFF111827)
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        distinctColors.forEach { colorOption ->
                            val isColorPicked = colorOption.equals(selectedExchangeColor, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isColorPicked) Color(0xFF111827) else Color(0xFFF3F4F6),
                                border = BorderStroke(
                                    1.dp,
                                    if (isColorPicked) Color(0xFF111827) else Color(0xFFD1D5DB)
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        selectedExchangeColor = colorOption
                                        selectedExchangeVariant = availableExchangeVariants.firstOrNull {
                                            it.color.equals(colorOption, ignoreCase = true)
                                        }
                                    }
                            ) {
                                Text(
                                    text = colorOption,
                                    color = if (isColorPicked) Color.White else Color(0xFF1F2937),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "Chọn kích cỡ (size) còn hàng:",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color(0xFF111827)
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        sizesForSelectedColor.forEach { v ->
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
                                    text = "Size ${v.size} • Còn ${v.stock}",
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
                // Tab RETURN: Bảng tính Số tiền hoàn dự kiến + Khung giải thích chưa cần nhập STK ngay
                val effectiveFullOrderReturn = items.size <= 1 || isFullOrderReturn
                val chosenReturnItems = if (effectiveFullOrderReturn) {
                    items
                } else {
                    listOfNotNull(selectedItem)
                }
                val faultParty = OrderFlowRules.resolveFaultParty("RETURN", selectedReason)
                val estimatedRefund = OrderFlowRules.calculateReturnRefundAmount(
                    order = order,
                    allOrderItems = items,
                    selectedItems = chosenReturnItems,
                    isFullOrderReturn = effectiveFullOrderReturn,
                    faultParty = faultParty
                )

                val allItemsSum = items.sumOf { it.subtotal.takeIf { it > 0.0 } ?: (it.unitPrice * it.quantity) }
                val orderItemsSubtotal = order.subtotal.takeIf { it > 0.0 } ?: allItemsSum
                val selectedSubtotal = chosenReturnItems.sumOf {
                    it.subtotal.takeIf { s -> s > 0.0 } ?: (it.unitPrice * it.quantity)
                }
                val proratedDiscount = if (!effectiveFullOrderReturn && orderItemsSubtotal > 0.0 && order.discount > 0.0) {
                    round(order.discount * (selectedSubtotal / orderItemsSubtotal))
                } else {
                    0.0
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Số tiền hoàn dự kiến",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp,
                            color = Color(0xFF111827)
                        )

                        if (effectiveFullOrderReturn) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Tổng thanh toán đơn hàng", fontSize = 12.sp, color = Color(0xFF4B5563))
                                Text(
                                    formatVndNoBreak(numFormat, order.totalAmount.toLong()),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF111827),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            if (order.discount > 0.0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Đã bao gồm ưu đãi voucher", fontSize = 11.5.sp, color = Color(0xFF16A34A))
                                    Text(
                                        "-${formatVndNoBreak(numFormat, order.discount.toLong())}",
                                        fontSize = 11.5.sp,
                                        color = Color(0xFF16A34A),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (faultParty == "STORE_FAULT") {
                                        "Phí vận chuyển (lỗi cửa hàng/NSX)"
                                    } else {
                                        "Khấu trừ phí vận chuyển (nhu cầu cá nhân)"
                                    },
                                    fontSize = 12.sp,
                                    color = Color(0xFF4B5563),
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Text(
                                    text = if (faultParty == "STORE_FAULT") {
                                        "Hoàn đủ (${formatVndNoBreak(numFormat, order.shippingFee.toLong())})"
                                    } else {
                                        "-${formatVndNoBreak(numFormat, order.shippingFee.toLong())}"
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (faultParty == "STORE_FAULT") Color(0xFF16A34A) else Color(0xFFC2410C),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Giá trị sản phẩm trả lại", fontSize = 12.sp, color = Color(0xFF4B5563))
                                Text(
                                    formatVndNoBreak(numFormat, selectedSubtotal.toLong()),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF111827),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            if (proratedDiscount > 0.0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Giảm giá voucher phân bổ", fontSize = 12.sp, color = Color(0xFF16A34A))
                                    Text(
                                        "-${formatVndNoBreak(numFormat, proratedDiscount.toLong())}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF16A34A),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Phí vận chuyển đơn gộp", fontSize = 12.sp, color = Color(0xFF4B5563))
                                Text("Không hoàn khi trả lẻ", fontSize = 12.sp, color = Color(0xFF6B7280))
                            }
                        }

                        HorizontalDivider(color = Color(0xFFE2E8F0))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Tổng tiền hoàn dự kiến",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF111827)
                            )
                            Text(
                                formatVndNoBreak(numFormat, estimatedRefund.toLong()),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF0369A1),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Text(
                            text = if (faultParty == "STORE_FAULT") {
                                "Ghi chú phí ship: Miễn phí thu hồi hàng hoàn về kho do lỗi từ cửa hàng / nhà sản xuất / vận chuyển."
                            } else {
                                "Ghi chú phí ship: Trả hàng theo nhu cầu cá nhân — hoàn lại tiền sản phẩm sau khi kho kiểm định đạt."
                            },
                            fontSize = 11.5.sp,
                            color = Color(0xFF64748B)
                        )
                    }
                }

                // Khung giải thích KHÔNG bắt nhập STK ở bước gửi yêu cầu
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFECFDF5),
                    border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Bạn chưa cần nhập số tài khoản ở bước này. Ngay khi cửa hàng duyệt ảnh minh chứng, bạn sẽ nhận thông báo để cung cấp STK nhận hoàn tiền an toàn.",
                        fontSize = 12.sp,
                        color = Color(0xFF065F46),
                        modifier = Modifier.padding(11.dp)
                    )
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Mô tả chi tiết tình trạng sản phẩm") },
                placeholder = { Text("VD: Mới ướm thử trong nhà trên thảm sạch, còn nguyên tag và hộp...") },
                modifier = Modifier.fillMaxWidth()
            )

            // Hướng dẫn chụp 2 - 5 ảnh thực tế bắt buộc (Q4=A)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFF9FAFB),
                border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Hướng dẫn chụp ảnh thực tế bắt buộc (2 – 5 ảnh):",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        color = Color(0xFF111827)
                    )
                    Text("• Ảnh 1 (bắt buộc): Tổng thể thân giày 2 chiếc", fontSize = 11.5.sp, color = Color(0xFF374151))
                    Text("• Ảnh 2 (bắt buộc): Mặt dưới đế giày (outsole)", fontSize = 11.5.sp, color = Color(0xFF374151))
                    Text("• Ảnh 3: Tem, tag & hộp giày", fontSize = 11.5.sp, color = Color(0xFF4B5563))
                    Text("• Ảnh 4 – 5: Cận cảnh vị trí lỗi hoặc giao nhầm (nếu có)", fontSize = 11.5.sp, color = Color(0xFF4B5563))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ảnh chụp thực tế (${selectedImages.size}/${OrderFlowRules.MAX_RETURN_PROOF_IMAGES}) *:",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF111827)
                )
                if (selectedImages.size < OrderFlowRules.MAX_RETURN_PROOF_IMAGES) {
                    Text(
                        text = "+ Chọn ảnh từ máy",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF4F46E5),
                        modifier = Modifier.clickable { evidencePickerLauncher.launch("image/*") }
                    )
                }
            }

            if (selectedImages.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(selectedImages) { uri ->
                        Box(modifier = Modifier.size(72.dp)) {
                            AsyncImage(
                                model = uri,
                                contentDescription = "Ảnh minh chứng",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(10.dp))
                                    .clickable { zoomingPreviewUrl = uri.toString() },
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xCC111827))
                                    .clickable { selectedImages = selectedImages.filterNot { it == uri } },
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

            val hasEnoughPhotos = selectedImages.size in OrderFlowRules.MIN_RETURN_PROOF_IMAGES..OrderFlowRules.MAX_RETURN_PROOF_IMAGES
            if (!hasEnoughPhotos) {
                Text(
                    text = "Vui lòng đính kèm tối thiểu ${OrderFlowRules.MIN_RETURN_PROOF_IMAGES} ảnh chụp thực tế (thân giày và mặt dưới đế giày) để kích hoạt nút gửi.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFC2410C)
                )
            }

            val canSubmitForm = !isSubmittingReturn &&
                selectedItem != null &&
                hasEnoughPhotos &&
                (requestType == "RETURN" || selectedExchangeVariant != null)

            Button(
                onClick = {
                    val targetItem = selectedItem ?: return@Button
                    scope.launch {
                        isSubmittingReturn = true
                        val uploadedUrls = mutableListOf<String>()
                        for (uri in selectedImages) {
                            val up = CloudinaryHelper.uploadImageUri(context, uri, filePrefix = "return")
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

                        val effectiveFullReturn = requestType == "RETURN" && (items.size <= 1 || isFullOrderReturn)
                        val submittedSelectedItems = if (effectiveFullReturn) {
                            items
                        } else {
                            listOf(targetItem)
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
                            requestedColor = if (requestType == "EXCHANGE") selectedExchangeVariant?.color else null,
                            isFullOrderReturn = effectiveFullReturn,
                            selectedItems = submittedSelectedItems,
                            allOrderItems = items,
                            refundBankName = null,
                            refundAccountNumber = null,
                            refundAccountHolder = null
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
                            val doneToast = if (requestType == "EXCHANGE") {
                                "Đã gửi yêu cầu đổi hàng! Đơn hàng đã chuyển sang mục Đang xử lý để theo dõi tiến độ."
                            } else {
                                "Đã gửi yêu cầu trả hàng hoàn tiền! Đơn hàng đã chuyển sang mục Đang xử lý để theo dõi tiến độ."
                            }
                            Toast.makeText(context, doneToast, Toast.LENGTH_LONG).show()
                            onReturnSubmitted(createdReq)
                        }.onFailure { err ->
                            Toast.makeText(
                                context,
                                sanitizeCustomerErrorMessage(err.message, "Không thể gửi yêu cầu lúc này. Vui lòng thử lại."),
                                Toast.LENGTH_LONG
                            ).show()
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
                    text = when {
                        isSubmittingReturn -> "Đang gửi yêu cầu..."
                        requestType == "EXCHANGE" -> "Gửi yêu cầu đổi hàng"
                        else -> "Gửi yêu cầu trả hàng hoàn tiền"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    if (zoomingPreviewUrl != null) {
        ZoomableImageDialog(
            imageUrl = zoomingPreviewUrl!!,
            onDismiss = { zoomingPreviewUrl = null }
        )
    }
}

/**
 * BottomSheet đánh giá sản phẩm sau khi nhận hàng thành công.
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
    var zoomingReviewImage by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val combined = (selectedImageUris + uris).distinct()
            if (combined.size > CloudinaryHelper.MAX_REVIEW_IMAGES) {
                Toast.makeText(
                    context,
                    "Chỉ chọn tối đa ${CloudinaryHelper.MAX_REVIEW_IMAGES} ảnh đánh giá!",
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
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
                            text = "${item.color}  |  Size ${item.size}  |  SL: ${item.quantity}",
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
                            contentDescription = "Thêm ảnh đánh giá",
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
                                    .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(12.dp))
                                    .clickable { zoomingReviewImage = uri.toString() },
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
                                        sanitizeCustomerErrorMessage(
                                            err.message,
                                            "Không thể gửi đánh giá lúc này. Vui lòng kiểm tra kết nối mạng và thử lại."
                                        ),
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

    if (zoomingReviewImage != null) {
        ZoomableImageDialog(
            imageUrl = zoomingReviewImage!!,
            onDismiss = { zoomingReviewImage = null }
        )
    }
}
