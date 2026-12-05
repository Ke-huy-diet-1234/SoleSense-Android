package com.example.solesense.ui.admin.order

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.solesense.model.order.Order
import com.example.solesense.model.order.OrderItem
import com.example.solesense.repository.NotificationRepository
import com.example.solesense.repository.OrderFlowRules
import com.example.solesense.repository.OrderRepository
import com.example.solesense.ui.components.DualModeImagePicker
import com.example.solesense.ui.components.RefundQuickCopyChips
import com.example.solesense.ui.components.ZoomableImageDialog
import com.example.solesense.ui.components.rememberDualModeImageState
import com.example.solesense.utils.UserSessionManager
import com.google.firebase.Timestamp
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Locale

private data class StatusBadgeStyle(
    val label: String,
    val bgColor: Color,
    val textColor: Color
)

private fun sanitizeOrderAdminError(raw: String?, fallback: String): String {
    val msg = raw?.trim().orEmpty()
    if (msg.isBlank()) return fallback
    val technicalTerms = listOf(
        "cloudinary",
        "firestore",
        "transaction",
        "inventorylog",
        "demo",
        "permission_denied",
        "firebase"
    )
    return if (technicalTerms.any { msg.contains(it, ignoreCase = true) }) fallback else msg
}

private fun resolveAdminPaymentBadge(order: Order): StatusBadgeStyle {
    val methodLabel = if (order.paymentMethod.uppercase() == "QR_CODE") "VietQR" else "COD"
    return when (order.paymentStatus.trim().uppercase()) {
        "AWAITING_BANK_INFO" -> StatusBadgeStyle(
            label = "$methodLabel • Chờ khách bổ sung STK",
            bgColor = Color(0xFFFFEDD5),
            textColor = Color(0xFFC2410C)
        )
        "READY_FOR_REFUND" -> StatusBadgeStyle(
            label = "$methodLabel • Sẵn sàng hoàn tiền",
            bgColor = Color(0xFFEDE9FE),
            textColor = Color(0xFF6D28D9)
        )
        "REFUND_PENDING" -> StatusBadgeStyle(
            label = "$methodLabel • Chờ hoàn tiền",
            bgColor = Color(0xFFFFEDD5),
            textColor = Color(0xFFC2410C)
        )
        "REFUND_SENT" -> StatusBadgeStyle(
            label = "$methodLabel • Đã chuyển tiền hoàn",
            bgColor = Color(0xFFE0F2FE),
            textColor = Color(0xFF0369A1)
        )
        "REFUND_DISPUTED" -> StatusBadgeStyle(
            label = "$methodLabel • Khiếu nại hoàn tiền",
            bgColor = Color(0xFFFEE2E2),
            textColor = Color(0xFFDC2626)
        )
        "REFUNDED" -> StatusBadgeStyle(
            label = "$methodLabel • Đã hoàn tiền",
            bgColor = Color(0xFFE0F2FE),
            textColor = Color(0xFF0369A1)
        )
        "SUCCESS", "PAID" -> StatusBadgeStyle(
            label = "$methodLabel • Đã thanh toán",
            bgColor = Color(0xFFDCFCE7),
            textColor = Color(0xFF15803D)
        )
        "CANCELLED", "FAILED" -> StatusBadgeStyle(
            label = "$methodLabel • Đã hủy thanh toán",
            bgColor = Color(0xFFFEE2E2),
            textColor = Color(0xFFB91C1C)
        )
        else -> StatusBadgeStyle(
            label = "$methodLabel • Chờ thanh toán",
            bgColor = Color(0xFFFEF3C7),
            textColor = Color(0xFFB45309)
        )
    }
}

private fun resolveAdminOrderStatusBadge(order: Order): StatusBadgeStyle {
    val retUpper = order.returnStatus?.trim()?.uppercase().orEmpty()
    return when (order.orderStatus.trim().uppercase()) {
        "AWAITING_PAYMENT" -> StatusBadgeStyle("Chờ duyệt VietQR", Color(0xFFFEF3C7), Color(0xFFD97706))
        "PENDING" -> StatusBadgeStyle("Chờ xác nhận", Color(0xFFE0F2FE), Color(0xFF0284C7))
        "CONFIRMED" -> StatusBadgeStyle("Đã xác nhận", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "PACKING" -> StatusBadgeStyle("Đang đóng gói", Color(0xFFE0E7FF), Color(0xFF4338CA))
        "SHIPPING", "IN_DELIVERY" -> StatusBadgeStyle("Đang giao hàng", Color(0xFFF1F5F9), Color(0xFF1E293B))
        "DELIVERED", "COMPLETED" -> {
            if (retUpper == "INSPECTION_FAILED") {
                StatusBadgeStyle("Đã giao • Không đạt kiểm định", Color(0xFFFEE2E2), Color(0xFFB91C1C))
            } else {
                StatusBadgeStyle("Đã giao", Color(0xFFDCFCE7), Color(0xFF15803D))
            }
        }
        "RETURN_REQUESTED" -> StatusBadgeStyle("Yêu cầu trả hàng", Color(0xFFFFEDD5), Color(0xFFC2410C))
        "EXCHANGE_REQUESTED" -> StatusBadgeStyle("Yêu cầu đổi hàng", Color(0xFFE0F2FE), Color(0xFF1D4ED8))
        "RETURN_APPROVED" -> StatusBadgeStyle("Đã duyệt trả hàng", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "EXCHANGE_APPROVED" -> StatusBadgeStyle("Đã duyệt đổi hàng", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "RETURN_PROCESSING" -> StatusBadgeStyle("Đang xử lý trả hàng", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "EXCHANGE_PROCESSING" -> StatusBadgeStyle("Đạt kiểm định đổi hàng", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "EXCHANGE_SHIPPING" -> StatusBadgeStyle("Đang giao sản phẩm đổi", Color(0xFFE0F2FE), Color(0xFF0284C7))
        "EXCHANGE_DISPUTED" -> StatusBadgeStyle("Khiếu nại sản phẩm đổi", Color(0xFFFEE2E2), Color(0xFFDC2626))
        "REFUND_SENT" -> StatusBadgeStyle("Đã chuyển tiền hoàn", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "REFUND_DISPUTED" -> StatusBadgeStyle("Khiếu nại hoàn tiền", Color(0xFFFEE2E2), Color(0xFFDC2626))
        "INSPECTION_FAILED" -> StatusBadgeStyle("Không đạt kiểm định", Color(0xFFFEE2E2), Color(0xFFB91C1C))
        "EXCHANGED" -> StatusBadgeStyle("Đã đổi hàng", Color(0xFFDCFCE7), Color(0xFF15803D))
        "RETURNED" -> StatusBadgeStyle("Đã trả & hoàn tiền", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "CANCELLED" -> StatusBadgeStyle("Đã hủy", Color(0xFFFEE2E2), Color(0xFFDC2626))
        else -> StatusBadgeStyle("Đang xử lý", Color(0xFFF3F4F6), Color(0xFF374151))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminOrderManagementScreen(
    initialFilter: String = "ALL",
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val orderRepository = remember { OrderRepository() }
    val notificationRepository = remember { NotificationRepository() }
    val currentUser by UserSessionManager.currentUser.collectAsState()
    val adminUid = currentUser?.userId ?: UserSessionManager.getActiveUserId().orEmpty()
    val isAdmin = OrderFlowRules.canConfirmFinancialRefund(currentUser?.role ?: "ADMIN")

    var ordersWithItems by remember { mutableStateOf<List<Pair<Order, List<OrderItem>>>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedFilter by remember(initialFilter) { mutableStateOf(initialFilter) }
    var searchQuery by remember { mutableStateOf("") }
    var processingOrderId by remember { mutableStateOf<String?>(null) }

    var selectedOrderForDetail by remember { mutableStateOf<Pair<Order, List<OrderItem>>?>(null) }
    var orderPendingAdminCancel by remember { mutableStateOf<Pair<Order, List<OrderItem>>?>(null) }
    var orderPendingAdvance by remember { mutableStateOf<Triple<Order, String, String>?>(null) }
    var orderPendingRefundConfirm by remember { mutableStateOf<Order?>(null) }
    var orderPendingInvalidBank by remember { mutableStateOf<Order?>(null) }
    var orderPendingBankEscalation by remember { mutableStateOf<Order?>(null) }
    var zoomingProofUrl by remember { mutableStateOf<String?>(null) }

    fun refreshOrders() {
        scope.launch {
            isLoading = true
            orderRepository.getAllOrdersForAdmin().onSuccess { initialList ->
                val fetchedOrders = initialList.map { it.first }
                val autoConfirmed = runCatching {
                    orderRepository.autoConfirmExpiredRefundsAndExchanges(fetchedOrders, emptyList())
                }.getOrDefault(0)

                val finalList = if (autoConfirmed > 0) {
                    orderRepository.getAllOrdersForAdmin().getOrDefault(initialList)
                } else {
                    initialList
                }
                ordersWithItems = finalList
                selectedOrderForDetail?.let { (cur, _) ->
                    selectedOrderForDetail = finalList.find { it.first.orderId == cur.orderId }
                }
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    sanitizeOrderAdminError(err.message, "Không thể tải danh sách đơn hàng lúc này!"),
                    Toast.LENGTH_SHORT
                ).show()
            }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        refreshOrders()
    }

    val pendingRefundCount = remember(ordersWithItems) {
        ordersWithItems.count { (order, _) ->
            order.orderStatus.trim().uppercase() == "CANCELLED" &&
                OrderFlowRules.isRefundOrderPendingOrActive(order.paymentStatus)
        }
    }

    val filterTabs = remember(pendingRefundCount) {
        listOf(
            "ALL" to "Tất cả",
            "REFUND_PENDING" to if (pendingRefundCount > 0) "Chờ hoàn tiền ($pendingRefundCount)" else "Chờ hoàn tiền",
            "AWAITING_PAYMENT" to "Chờ duyệt VietQR",
            "PENDING" to "Chờ xác nhận",
            "CONFIRMED" to "Đang chuẩn bị",
            "SHIPPING" to "Đang giao",
            "DELIVERED" to "Hoàn thành",
            "CANCELLED" to "Đã hủy"
        )
    }

    val filteredOrders = remember(ordersWithItems, selectedFilter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        ordersWithItems.filter { (order, items) ->
            val st = order.orderStatus.trim().uppercase()
            val paySt = order.paymentStatus.trim().uppercase()
            val matchTab = when (selectedFilter) {
                "REFUND_PENDING" -> st == "CANCELLED" && OrderFlowRules.isRefundOrderPendingOrActive(paySt)
                "AWAITING_PAYMENT" -> st == "AWAITING_PAYMENT" ||
                    (order.paymentMethod == "QR_CODE" && paySt == "PENDING" && st != "CANCELLED")
                "PENDING" -> st == "PENDING"
                "CONFIRMED" -> st in setOf("CONFIRMED", "PACKING")
                "SHIPPING" -> st in setOf("SHIPPING", "IN_DELIVERY", "EXCHANGE_SHIPPING")
                "DELIVERED" -> st in setOf("DELIVERED", "COMPLETED", "EXCHANGED", "RETURNED", "INSPECTION_FAILED")
                "CANCELLED" -> st == "CANCELLED"
                else -> true
            }
            val matchQuery = q.isEmpty() ||
                order.orderCode.lowercase().contains(q) ||
                order.receiverName.lowercase().contains(q) ||
                order.receiverPhone.lowercase().contains(q) ||
                items.any { it.productName.lowercase().contains(q) }
            matchTab && matchQuery
        }
    }

    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    // Đảm bảo nút Back hệ thống đóng ảnh phóng to / hộp thoại con trước, sau đó quay về Bảng điều khiển Admin
    BackHandler {
        when {
            zoomingProofUrl != null -> zoomingProofUrl = null
            orderPendingBankEscalation != null -> {
                if (processingOrderId == null) orderPendingBankEscalation = null
            }
            orderPendingInvalidBank != null -> {
                if (processingOrderId == null) orderPendingInvalidBank = null
            }
            orderPendingRefundConfirm != null -> orderPendingRefundConfirm = null
            orderPendingAdminCancel != null -> orderPendingAdminCancel = null
            orderPendingAdvance != null -> orderPendingAdvance = null
            selectedOrderForDetail != null -> selectedOrderForDetail = null
            else -> onBackClick()
        }
    }

    fun triggerBankReminder(order: Order) {
        scope.launch {
            processingOrderId = order.orderId
            val res = orderRepository.remindCustomerBankInfo(
                orderId = order.orderId,
                orderCode = order.orderCode,
                targetUserId = order.userId,
                returnId = null,
                staffName = currentUser?.fullName?.ifBlank { "Quản trị viên SoleSense" }
                    ?: "Quản trị viên SoleSense"
            )
            processingOrderId = null
            res.onSuccess {
                Toast.makeText(
                    context,
                    "Đã gửi thông báo & tin nhắn nhắc khách bổ sung STK!",
                    Toast.LENGTH_SHORT
                ).show()
                refreshOrders()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    sanitizeOrderAdminError(err.message, "Không thể gửi lời nhắc lúc này!"),
                    Toast.LENGTH_LONG
                ).show()
            }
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
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBackClick, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Quản lý đơn hàng (${ordersWithItems.size})",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 19.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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
                placeholder = {
                    Text(
                        text = "Tìm mã đơn, tên khách, SĐT...",
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Xóa tìm kiếm")
                        }
                    }
                },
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
                items(filterTabs) { (code, label) ->
                    val isSelected = selectedFilter == code
                    val isRefundUrgent = code == "REFUND_PENDING" && pendingRefundCount > 0 && !isSelected
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = when {
                            isSelected -> Color(0xFF1A1A1A)
                            isRefundUrgent -> Color(0xFFFFF7ED)
                            else -> Color.White
                        },
                        border = BorderStroke(
                            1.dp,
                            when {
                                isSelected -> Color(0xFF1A1A1A)
                                isRefundUrgent -> Color(0xFFF97316)
                                else -> Color(0xFFE5E7EB)
                            }
                        ),
                        modifier = Modifier.clickable { selectedFilter = code }
                    ) {
                        Text(
                            text = label,
                            color = when {
                                isSelected -> Color.White
                                isRefundUrgent -> Color(0xFFC2410C)
                                else -> Color(0xFF4B5563)
                            },
                            fontWeight = if (isSelected || isRefundUrgent) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFF1A1A1A))
                }
            } else if (filteredOrders.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Không có đơn hàng nào trong mục này", color = Color.Gray)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredOrders, key = { it.first.orderId }) { (order, items) ->
                        val stUpper = order.orderStatus.trim().uppercase()
                        val payUpper = order.paymentStatus.trim().uppercase()
                        val isCancelledRefundFlow = stUpper == "CANCELLED" &&
                            OrderFlowRules.isRefundOrderPendingOrActive(payUpper)
                        val hasCompleteBank = OrderFlowRules.hasCompleteBankInfo(
                            order.refundBankName,
                            order.refundAccountNumber,
                            order.refundAccountHolder
                        )
                        val nowSec = Timestamp.now().seconds
                        val slaBadge = if (isCancelledRefundFlow && !hasCompleteBank) {
                            OrderFlowRules.getMissingBankSlaBadge(order.updatedAt, nowSec)
                        } else null
                        val canRemindBank = OrderFlowRules.canSendBankReminder(order.lastBankReminderAt, nowSec)
                        val isOver72hMissingBank = isCancelledRefundFlow && !hasCompleteBank &&
                            (nowSec - order.updatedAt.seconds) >= 72L * 3600

                        val isQrUnpaid = order.paymentMethod == "QR_CODE" &&
                            payUpper !in setOf(
                                "SUCCESS",
                                "PAID",
                                "REFUND_PENDING",
                                "AWAITING_BANK_INFO",
                                "READY_FOR_REFUND",
                                "REFUND_SENT",
                                "REFUND_DISPUTED",
                                "REFUNDED"
                            ) &&
                            stUpper != "CANCELLED"
                        val isBusy = processingOrderId == order.orderId

                        val nextStatusPair = when {
                            isQrUnpaid || stUpper == "AWAITING_PAYMENT" -> "CONFIRMED" to "Duyệt VietQR"
                            stUpper == "PENDING" -> "CONFIRMED" to "Xác nhận đơn"
                            stUpper == "CONFIRMED" -> "PACKING" to "Đóng gói"
                            stUpper == "PACKING" -> "SHIPPING" to "Giao vận chuyển"
                            stUpper in setOf("SHIPPING", "IN_DELIVERY") -> "DELIVERED" to "Đã giao hàng"
                            else -> null
                        }

                        val canCancel = OrderFlowRules.canCancelOrder(stUpper, isAdminOverride = true)
                        val payBadge = resolveAdminPaymentBadge(order)
                        val orderBadge = resolveAdminOrderStatusBadge(order)

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White,
                            border = BorderStroke(
                                if (payUpper == "REFUND_DISPUTED") 1.5.dp else 1.dp,
                                when {
                                    payUpper == "REFUND_DISPUTED" -> Color(0xFFDC2626)
                                    isCancelledRefundFlow -> Color(0xFFFDBA74)
                                    else -> Color(0xFFE5E7EB)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedOrderForDetail = order to items }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "#${order.orderCode}",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 16.sp,
                                        color = Color(0xFF111827),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = dateFormat.format(order.createdAt.toDate()),
                                        fontSize = 11.5.sp,
                                        color = Color(0xFF6B7280),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(payBadge.bgColor)
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = payBadge.label,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = payBadge.textColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(orderBadge.bgColor)
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = orderBadge.label,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = orderBadge.textColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }

                                    if (slaBadge != null) {
                                        val isCriticalSla = slaBadge.contains("3 ngày")
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (isCriticalSla) Color(0xFFFEE2E2) else Color(0xFFFFEDD5))
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = "⏱ $slaBadge",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                color = if (isCriticalSla) Color(0xFFDC2626) else Color(0xFFC2410C),
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Khách: ${order.receiverName} • ${order.receiverPhone}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF374151)
                                )
                                Text(
                                    text = "Địa chỉ: ${order.shippingAddress}",
                                    fontSize = 12.sp,
                                    color = Color(0xFF6B7280),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Sản phẩm: ${items.joinToString { "${it.productName} (${it.color}, cỡ ${it.size} x${it.quantity})" }}",
                                    fontSize = 12.sp,
                                    color = Color(0xFF4B5563),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                // Khối tiến trình hoàn tiền cho đơn hủy VietQR đã thanh toán
                                if (isCancelledRefundFlow) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    CancelledOrderRefundPanel(
                                        order = order,
                                        isAdmin = isAdmin,
                                        isBusy = isBusy,
                                        hasCompleteBank = hasCompleteBank,
                                        canRemindBank = canRemindBank,
                                        isOver72hMissingBank = isOver72hMissingBank,
                                        numFormat = numFormat,
                                        dateFormat = dateFormat,
                                        onRemindBank = { triggerBankReminder(order) },
                                        onEscalateTicket = { orderPendingBankEscalation = order },
                                        onOpenRefundDialog = { orderPendingRefundConfirm = order },
                                        onReportInvalidBank = { orderPendingInvalidBank = order },
                                        onZoomProof = { url -> zoomingProofUrl = url }
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "${numFormat.format(order.totalAmount.toLong())}\u00A0₫",
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFFE53935),
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    )

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.align(Alignment.CenterVertically)
                                    ) {
                                        if (canCancel) {
                                            OutlinedButton(
                                                onClick = { orderPendingAdminCancel = order to items },
                                                enabled = !isBusy,
                                                shape = RoundedCornerShape(16.dp),
                                                border = BorderStroke(1.dp, Color(0xFFDC2626)),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                                modifier = Modifier.heightIn(min = 34.dp)
                                            ) {
                                                Text(
                                                    text = "Hủy đơn",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }

                                        if (nextStatusPair != null) {
                                            Button(
                                                onClick = {
                                                    orderPendingAdvance = Triple(order, nextStatusPair.first, nextStatusPair.second)
                                                },
                                                enabled = !isBusy,
                                                shape = RoundedCornerShape(16.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                modifier = Modifier.heightIn(min = 34.dp)
                                            ) {
                                                Text(
                                                    text = if (isBusy) "Đang xử lý..." else nextStatusPair.second,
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
        }
    }

    // Hộp thoại xác nhận chuyển trạng thái đơn hàng
    if (orderPendingAdvance != null) {
        val (order, nextStatus, actionLabel) = orderPendingAdvance!!
        val stUpper = order.orderStatus.trim().uppercase()
        val payUpper = order.paymentStatus.trim().uppercase()
        val isQrUnpaid = order.paymentMethod == "QR_CODE" &&
            payUpper !in setOf(
                "SUCCESS",
                "PAID",
                "REFUND_PENDING",
                "AWAITING_BANK_INFO",
                "READY_FOR_REFUND",
                "REFUND_SENT",
                "REFUND_DISPUTED",
                "REFUNDED"
            ) &&
            stUpper != "CANCELLED"
        AlertDialog(
            onDismissRequest = { orderPendingAdvance = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Xác nhận: $actionLabel",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Text(
                    text = if (isQrUnpaid || stUpper == "AWAITING_PAYMENT") {
                        "Bạn xác nhận đã nhận đủ ${numFormat.format(order.totalAmount.toLong())} ₫ chuyển khoản VietQR cho đơn #${order.orderCode} và chuyển sang trạng thái đã xác nhận?"
                    } else {
                        "Chuyển trạng thái đơn hàng #${order.orderCode} sang bước tiếp theo ($actionLabel)?"
                    },
                    fontSize = 13.5.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        orderPendingAdvance = null
                        scope.launch {
                            processingOrderId = order.orderId
                            val res = if (isQrUnpaid || stUpper == "AWAITING_PAYMENT") {
                                orderRepository.adminConfirmQrPaymentAndOrder(order.orderId)
                            } else {
                                orderRepository.updateOrderStatus(order.orderId, nextStatus)
                            }
                            res.onSuccess {
                                notificationRepository.notifyOrderStatusChanged(order, nextStatus)
                                Toast.makeText(
                                    context,
                                    "Đã cập nhật đơn #${order.orderCode}!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                refreshOrders()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOrderAdminError(err.message, "Không thể cập nhật trạng thái đơn hàng!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            processingOrderId = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Text("Xác nhận", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { orderPendingAdvance = null }) {
                    Text("Đóng")
                }
            }
        )
    }

    // Hộp thoại xem chi tiết đơn hàng phía quản trị
    if (selectedOrderForDetail != null) {
        val (order, items) = selectedOrderForDetail!!
        val stUpper = order.orderStatus.trim().uppercase()
        val payUpper = order.paymentStatus.trim().uppercase()
        val payBadge = resolveAdminPaymentBadge(order)
        val orderBadge = resolveAdminOrderStatusBadge(order)
        val isCancelledRefundFlow = stUpper == "CANCELLED" &&
            OrderFlowRules.isRefundOrderPendingOrActive(payUpper)
        val hasCompleteBank = OrderFlowRules.hasCompleteBankInfo(
            order.refundBankName,
            order.refundAccountNumber,
            order.refundAccountHolder
        )
        val nowSec = Timestamp.now().seconds
        val canRemindBank = OrderFlowRules.canSendBankReminder(order.lastBankReminderAt, nowSec)
        val isOver72hMissingBank = isCancelledRefundFlow && !hasCompleteBank &&
            (nowSec - order.updatedAt.seconds) >= 72L * 3600
        val slaBadge = if (isCancelledRefundFlow && !hasCompleteBank) {
            OrderFlowRules.getMissingBankSlaBadge(order.updatedAt, nowSec)
        } else null

        AlertDialog(
            onDismissRequest = { selectedOrderForDetail = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Chi tiết đơn hàng #${order.orderCode}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Trạng thái đơn: ${orderBadge.label}", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    Text("Thanh toán: ${payBadge.label}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = payBadge.textColor)
                    if (slaBadge != null) {
                        Text(
                            text = "Cảnh báo SLA: $slaBadge",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFDC2626)
                        )
                    }
                    Text("Người nhận: ${order.receiverName} — ${order.receiverPhone}", fontSize = 13.sp)
                    Text("Địa chỉ: ${order.shippingAddress}", fontSize = 12.5.sp, color = Color(0xFF4B5563))
                    if (!order.cancelReason.isNullOrBlank()) {
                        Text(
                            text = "Lý do hủy: ${order.cancelReason}",
                            fontSize = 12.5.sp,
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (isCancelledRefundFlow) {
                        HorizontalDivider(color = Color(0xFFE5E7EB))
                        CancelledOrderRefundPanel(
                            order = order,
                            isAdmin = isAdmin,
                            isBusy = processingOrderId == order.orderId,
                            hasCompleteBank = hasCompleteBank,
                            canRemindBank = canRemindBank,
                            isOver72hMissingBank = isOver72hMissingBank,
                            numFormat = numFormat,
                            dateFormat = dateFormat,
                            onRemindBank = { triggerBankReminder(order) },
                            onEscalateTicket = {
                                selectedOrderForDetail = null
                                orderPendingBankEscalation = order
                            },
                            onOpenRefundDialog = {
                                selectedOrderForDetail = null
                                orderPendingRefundConfirm = order
                            },
                            onReportInvalidBank = {
                                selectedOrderForDetail = null
                                orderPendingInvalidBank = order
                            },
                            onZoomProof = { url -> zoomingProofUrl = url }
                        )
                    } else if (payUpper == "REFUNDED") {
                        HorizontalDivider(color = Color(0xFFE5E7EB))
                        val refundAmt = (if (order.refundAmount > 0.0) order.refundAmount else order.totalAmount).toLong()
                        Text(
                            text = "Thông tin hoàn tiền (${numFormat.format(refundAmt)} ₫)",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            color = Color(0xFF0369A1)
                        )
                        if (!order.refundedToBankSnapshot.isNullOrBlank()) {
                            Text(
                                text = "Tài khoản nhận: ${order.refundedToBankSnapshot}",
                                fontSize = 12.5.sp,
                                color = Color(0xFF111827)
                            )
                        } else if (!order.refundAccountNumber.isNullOrBlank()) {
                            Text(
                                text = "STK khách nhận hoàn: ${order.refundBankName} • ${order.refundAccountNumber} (${order.refundAccountHolder})",
                                fontSize = 12.5.sp,
                                color = Color(0xFF111827)
                            )
                        }
                        if (!order.refundTransactionRef.isNullOrBlank()) {
                            Text(
                                text = "Mã giao dịch hoàn tiền: ${order.refundTransactionRef}",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF15803D)
                            )
                        }
                        order.refundedAt?.let {
                            Text(
                                text = "Thời gian hoàn tất: ${dateFormat.format(it.toDate())}",
                                fontSize = 12.sp,
                                color = Color(0xFF4B5563)
                            )
                        }
                        if (!order.refundProofUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = order.refundProofUrl,
                                contentDescription = "Chứng từ hoàn tiền",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(12.dp))
                                    .clickable { zoomingProofUrl = order.refundProofUrl },
                                contentScale = ContentScale.Crop
                            )
                            Text(
                                text = "Chạm vào ảnh biên lai để phóng to",
                                fontSize = 11.sp,
                                color = Color(0xFF0284C7)
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0xFFE5E7EB))
                    Text(
                        text = "Danh sách sản phẩm (${items.sumOf { it.quantity }}):",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.5.sp
                    )
                    items.forEach { it ->
                        Text(
                            text = "• ${it.productName} | màu ${it.color}, cỡ ${it.size} (SKU: ${it.skuSnapshot}) | SL: x${it.quantity} = ${numFormat.format((it.unitPrice * it.quantity).toLong())} ₫",
                            fontSize = 12.5.sp,
                            color = Color(0xFF111827)
                        )
                    }
                    HorizontalDivider(color = Color(0xFFE5E7EB))
                    Text("Tạm tính: ${numFormat.format(order.subtotal.toLong())} ₫", fontSize = 12.5.sp)
                    Text("Phí vận chuyển: ${numFormat.format(order.shippingFee.toLong())} ₫", fontSize = 12.5.sp)
                    if (order.discount > 0) {
                        Text("Giảm giá voucher: -${numFormat.format(order.discount.toLong())} ₫", fontSize = 12.5.sp, color = Color(0xFF16A34A))
                    }
                    Text(
                        text = "Tổng thanh toán: ${numFormat.format(order.totalAmount.toLong())} ₫",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = Color(0xFFE53935)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedOrderForDetail = null }) {
                    Text("Đóng", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // Hộp thoại hủy đơn hàng phía quản trị
    if (orderPendingAdminCancel != null) {
        val (order, items) = orderPendingAdminCancel!!
        val isPaidOrder = remember(order) {
            OrderFlowRules.isPaidOrderRequiringRefundOnCancel(order.paymentMethod, order.paymentStatus)
        }
        val paidPresetReasons = remember {
            listOf(
                "Hết hàng tại kho / sản phẩm lỗi trước khi đóng gói",
                "Hủy theo yêu cầu khách hàng",
                "Không thể giao hàng / sai địa chỉ"
            )
        }
        val defaultReason = remember(order, isPaidOrder) {
            when {
                isPaidOrder -> paidPresetReasons.first()
                order.paymentMethod.uppercase() == "QR_CODE" -> "Chưa nhận được thanh toán chuyển khoản VietQR"
                else -> "Hủy theo yêu cầu khách hàng / không liên hệ được người nhận"
            }
        }
        var cancelReasonInput by remember(order.orderId) { mutableStateOf(defaultReason) }
        var confirmedPaidRefundObligation by remember(order.orderId) { mutableStateOf(!isPaidOrder) }

        AlertDialog(
            onDismissRequest = { orderPendingAdminCancel = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = if (isPaidOrder) "Hủy đơn đã thanh toán #${order.orderCode}" else "Hủy đơn hàng #${order.orderCode}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    color = if (isPaidOrder) Color(0xFFC2410C) else Color(0xFF111827)
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isPaidOrder) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFFF7ED),
                            border = BorderStroke(1.5.dp, Color(0xFFF97316)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "⚠️ Đơn đã thanh toán VietQR ${numFormat.format(order.totalAmount.toLong())} ₫. Hủy đơn sẽ chuyển sang mục chờ hoàn tiền và gửi thông báo mời khách bổ sung STK ngân hàng!",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFC2410C),
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        Text(
                            text = "Chọn nhanh lý do hợp lệ:",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF374151)
                        )
                        paidPresetReasons.forEach { preset ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { cancelReasonInput = preset }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = cancelReasonInput == preset,
                                    onClick = { cancelReasonInput = preset }
                                )
                                Text(
                                    text = preset,
                                    fontSize = 12.5.sp,
                                    color = Color(0xFF111827)
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Tồn kho của các sản phẩm trong đơn sẽ được cộng lại tự động và gửi thông báo tới khách hàng.",
                            fontSize = 13.sp,
                            color = Color(0xFF4B5563)
                        )
                    }

                    OutlinedTextField(
                        value = cancelReasonInput,
                        onValueChange = { cancelReasonInput = it },
                        label = { Text("Lý do hủy đơn *") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (isPaidOrder) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { confirmedPaidRefundObligation = !confirmedPaidRefundObligation },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = confirmedPaidRefundObligation,
                                onCheckedChange = { confirmedPaidRefundObligation = it }
                            )
                            Text(
                                text = "Tôi xác nhận chuyển đơn này sang danh sách chờ hoàn tiền (${numFormat.format(order.totalAmount.toLong())} ₫).",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF7C2D12)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val reason = cancelReasonInput.trim().ifBlank { defaultReason }
                        orderPendingAdminCancel = null
                        scope.launch {
                            processingOrderId = order.orderId
                            orderRepository.cancelUserPendingOrder(
                                orderId = order.orderId,
                                items = items,
                                reason = reason,
                                isAdminOverride = true
                            ).onSuccess {
                                val hasValidBank = OrderFlowRules.hasCompleteBankInfo(
                                    order.refundBankName,
                                    order.refundAccountNumber,
                                    order.refundAccountHolder
                                )
                                val cancelOutcome = OrderFlowRules.resolveCancelOutcome(
                                    paymentMethod = order.paymentMethod,
                                    paymentStatus = order.paymentStatus,
                                    totalAmount = order.totalAmount,
                                    hasBankInfo = hasValidBank
                                )
                                val updatedOrderSnapshot = order.copy(
                                    orderStatus = cancelOutcome.orderStatus,
                                    paymentStatus = cancelOutcome.orderPaymentStatus,
                                    refundAmount = cancelOutcome.refundAmount
                                )
                                notificationRepository.notifyOrderCancelled(
                                    order = updatedOrderSnapshot,
                                    reason = "Đơn hàng #${order.orderCode} đã bị hủy bởi cửa hàng (lý do: $reason)."
                                )
                                Toast.makeText(
                                    context,
                                    if (isPaidOrder) {
                                        "Đã hủy đơn #${order.orderCode} & chuyển sang chờ hoàn tiền!"
                                    } else {
                                        "Đã hủy đơn #${order.orderCode} & hoàn kho!"
                                    },
                                    Toast.LENGTH_SHORT
                                ).show()
                                refreshOrders()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOrderAdminError(err.message, "Không thể hủy đơn hàng lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            processingOrderId = null
                        }
                    },
                    enabled = cancelReasonInput.isNotBlank() && confirmedPaidRefundObligation,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text(
                        text = if (isPaidOrder) "Hủy & chờ hoàn tiền" else "Xác nhận hủy đơn",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { orderPendingAdminCancel = null }) {
                    Text("Đóng")
                }
            }
        )
    }

    // Hộp thoại chuyển khoản hoàn tiền đơn hủy VietQR (bắt buộc biên lai + xác nhận 2 bước)
    if (orderPendingRefundConfirm != null) {
        val targetOrder = orderPendingRefundConfirm!!
        val refundAmt = if (targetOrder.refundAmount > 0.0) targetOrder.refundAmount else targetOrder.totalAmount
        val hasCompleteBank = OrderFlowRules.hasCompleteBankInfo(
            targetOrder.refundBankName,
            targetOrder.refundAccountNumber,
            targetOrder.refundAccountHolder
        )
        val isDisputeUpdate = targetOrder.paymentStatus.equals("REFUND_DISPUTED", ignoreCase = true)

        val proofImageState = rememberDualModeImageState(key = targetOrder.orderId)
        var transactionRefInput by remember(targetOrder.orderId) { mutableStateOf("") }
        var isSubmittingRefund by remember(targetOrder.orderId) { mutableStateOf(false) }
        var showFinalConfirmStep by remember(targetOrder.orderId) { mutableStateOf(false) }

        val proofValidationError = proofImageState.validateBeforeConfirm(required = true)

        if (showFinalConfirmStep) {
            AlertDialog(
                onDismissRequest = { if (!isSubmittingRefund) showFinalConfirmStep = false },
                containerColor = Color.White,
                title = {
                    Text(
                        text = "Xác nhận chuyển khoản hoàn tiền?",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Bạn xác nhận đã chuyển khoản hoàn trả ${numFormat.format(refundAmt.toLong())} ₫ cho đơn #${targetOrder.orderCode}?",
                            fontSize = 13.5.sp,
                            color = Color(0xFF111827),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "• Thụ hưởng: ${targetOrder.refundBankName} — ${targetOrder.refundAccountNumber} (${targetOrder.refundAccountHolder})",
                            fontSize = 12.5.sp,
                            color = Color(0xFF374151)
                        )
                        Text(
                            text = "• Mã giao dịch: ${transactionRefInput.trim().ifBlank { "Không nhập (đối chiếu qua biên lai)" }}",
                            fontSize = 12.5.sp,
                            color = Color(0xFF374151)
                        )
                        Text(
                            text = "• Biên lai: ${proofImageState.describeSourceForConfirmation()}",
                            fontSize = 12.5.sp,
                            color = Color(0xFF4B5563)
                        )
                        Text(
                            text = "Khách hàng sẽ nhận được ảnh biên lai để xác nhận nhận tiền (tự động hoàn tất sau 72 giờ nếu không có khiếu nại).",
                            fontSize = 12.sp,
                            color = Color(0xFF4B5563)
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            scope.launch {
                                isSubmittingRefund = true
                                val resolvedProof = proofImageState.resolveFinalImageUrl(
                                    context = context,
                                    filePrefix = "order_refund_proof"
                                )
                                val uploadedProofUrl = resolvedProof.getOrNull()?.trim().orEmpty()
                                if (resolvedProof.isFailure || uploadedProofUrl.isBlank()) {
                                    isSubmittingRefund = false
                                    Toast.makeText(
                                        context,
                                        sanitizeOrderAdminError(
                                            resolvedProof.exceptionOrNull()?.message,
                                            "Không thể tải ảnh biên lai lên. Vui lòng kiểm tra kết nối mạng và thử lại!"
                                        ),
                                        Toast.LENGTH_LONG
                                    ).show()
                                    return@launch
                                }

                                val res = orderRepository.adminSendOrderRefundWithTransaction(
                                    orderId = targetOrder.orderId,
                                    adminUid = adminUid,
                                    proofImageUrl = uploadedProofUrl,
                                    transactionRef = transactionRefInput.trim(),
                                    expectedBankName = targetOrder.refundBankName.orEmpty(),
                                    expectedAccountNumber = targetOrder.refundAccountNumber.orEmpty()
                                )
                                isSubmittingRefund = false
                                res.onSuccess {
                                    notificationRepository.notifyOrderRefundSent(
                                        order = targetOrder,
                                        refundAmount = refundAmt,
                                        transactionRef = transactionRefInput.trim().ifBlank { null },
                                        proofImageUrl = uploadedProofUrl
                                    )
                                    showFinalConfirmStep = false
                                    orderPendingRefundConfirm = null
                                    Toast.makeText(
                                        context,
                                        "Đã gửi biên lai hoàn tiền đơn #${targetOrder.orderCode}!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    refreshOrders()
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        sanitizeOrderAdminError(err.message, "Không thể xác nhận hoàn tiền lúc này!"),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        enabled = !isSubmittingRefund,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                    ) {
                        Text(
                            text = if (isSubmittingRefund) "Đang lưu..." else "Đồng ý & gửi biên lai",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showFinalConfirmStep = false },
                        enabled = !isSubmittingRefund
                    ) {
                        Text("Quay lại")
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = {
                    if (!isSubmittingRefund && !proofImageState.isUploading) {
                        orderPendingRefundConfirm = null
                    }
                },
                containerColor = Color.White,
                title = {
                    Text(
                        text = if (isDisputeUpdate) {
                            "Cập nhật biên lai bổ sung #${targetOrder.orderCode}"
                        } else {
                            "Xác nhận chuyển khoản hoàn tiền #${targetOrder.orderCode}"
                        },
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
                        if (!hasCompleteBank) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFFFFF7ED),
                                border = BorderStroke(1.5.dp, Color(0xFFF97316)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "⚠️ Khách hàng chưa cung cấp STK ngân hàng hợp lệ. Không thể chuyển khoản hoàn tiền cho tới khi khách bổ sung STK.",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFC2410C),
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFFFFF7ED),
                                border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = "Số tiền hoàn: ${numFormat.format(refundAmt.toLong())} ₫",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 14.sp,
                                        color = Color(0xFFC2410C)
                                    )
                                    Text(
                                        text = "Ngân hàng: ${targetOrder.refundBankName}",
                                        fontSize = 12.5.sp,
                                        color = Color(0xFF111827)
                                    )
                                    Text(
                                        text = "STK thụ hưởng: ${targetOrder.refundAccountNumber}",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF111827)
                                    )
                                    Text(
                                        text = "Chủ tài khoản: ${targetOrder.refundAccountHolder}",
                                        fontSize = 12.5.sp,
                                        color = Color(0xFF111827)
                                    )

                                    Spacer(modifier = Modifier.height(4.dp))
                                    RefundQuickCopyChips(
                                        accountNumber = targetOrder.refundAccountNumber.orEmpty(),
                                        refundAmountLong = refundAmt.toLong(),
                                        orderCode = targetOrder.orderCode
                                    )
                                }
                            }

                            DualModeImagePicker(
                                state = proofImageState,
                                label = "Ảnh biên lai chuyển khoản *",
                                filePrefix = "order_refund_proof",
                                helperText = "Bắt buộc đính kèm ảnh chụp màn hình chuyển khoản thành công",
                                enabled = !isSubmittingRefund
                            )

                            OutlinedTextField(
                                value = transactionRefInput,
                                onValueChange = { transactionRefInput = it },
                                label = { Text("Mã giao dịch ngân hàng (tùy chọn)") },
                                placeholder = { Text("Không bắt buộc — nhập thêm nếu trên biên lai có mã FT/Ref") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showFinalConfirmStep = true },
                        enabled = hasCompleteBank &&
                            proofValidationError == null &&
                            !isSubmittingRefund &&
                            !proofImageState.isUploading,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C))
                    ) {
                        Text("Tiếp tục xác nhận", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { orderPendingRefundConfirm = null },
                        enabled = !isSubmittingRefund && !proofImageState.isUploading
                    ) {
                        Text("Đóng")
                    }
                }
            )
        }
    }

    // Hộp thoại báo sai STK / mở khóa cho khách nhập lại STK trên đơn hủy VietQR
    if (orderPendingInvalidBank != null) {
        val targetOrder = orderPendingInvalidBank!!
        val presetReasons = remember {
            listOf(
                "Tên chủ tài khoản không khớp trên ngân hàng",
                "Số tài khoản thụ hưởng không tồn tại hoặc tạm khóa",
                "Ngân hàng từ chối lệnh chuyển khoản hoàn tiền"
            )
        }
        var reasonInput by remember(targetOrder.orderId) { mutableStateOf(presetReasons.first()) }
        val isBusy = processingOrderId == targetOrder.orderId

        AlertDialog(
            onDismissRequest = { if (!isBusy) orderPendingInvalidBank = null },
            containerColor = Color.White,
            title = {
                Text("Báo sai STK & mở khóa cho khách sửa", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Đơn #${targetOrder.orderCode} sẽ chuyển về trạng thái chờ khách bổ sung STK, mở khóa biểu mẫu ngân hàng và gửi thông báo hướng dẫn khách nhập lại chính xác.",
                        fontSize = 12.5.sp,
                        color = Color(0xFF4B5563)
                    )
                    presetReasons.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { reasonInput = preset }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = reasonInput == preset,
                                onClick = { reasonInput = preset }
                            )
                            Text(text = preset, fontSize = 12.5.sp, color = Color(0xFF111827))
                        }
                    }
                    OutlinedTextField(
                        value = reasonInput,
                        onValueChange = { reasonInput = it },
                        label = { Text("Lý do cụ thể gửi tới khách *") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanReason = reasonInput.trim()
                        scope.launch {
                            processingOrderId = targetOrder.orderId
                            val res = orderRepository.reportInvalidRefundBankInfo(
                                orderId = targetOrder.orderId,
                                returnId = null,
                                reason = cleanReason,
                                staffId = adminUid
                            )
                            processingOrderId = null
                            res.onSuccess {
                                orderPendingInvalidBank = null
                                Toast.makeText(
                                    context,
                                    "Đã mở khóa & thông báo khách sửa lại STK đơn #${targetOrder.orderCode}!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                refreshOrders()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOrderAdminError(err.message, "Không thể mở khóa STK lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isBusy && reasonInput.trim().isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text(
                        text = "Xác nhận gửi & mở khóa",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { orderPendingInvalidBank = null }, enabled = !isBusy) {
                    Text("Đóng")
                }
            }
        )
    }

    // Hộp thoại tạo phiếu CSKH ưu tiên cao khi đơn hủy chờ hoàn tiền quá 3 ngày chưa có STK
    if (orderPendingBankEscalation != null) {
        val targetOrder = orderPendingBankEscalation!!
        val isBusy = processingOrderId == targetOrder.orderId

        AlertDialog(
            onDismissRequest = { if (!isBusy) orderPendingBankEscalation = null },
            containerColor = Color.White,
            title = {
                Text("Tạo phiếu CSKH ưu tiên cao?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Text(
                    text = "Đơn #${targetOrder.orderCode} đã quá 3 ngày chờ bổ sung STK nhận hoàn tiền. Hệ thống sẽ tạo phiếu hỗ trợ ưu tiên cao và gửi tin nhắn tại phòng chat CSKH để chuyên viên liên hệ trực tiếp với ${targetOrder.receiverName} (${targetOrder.receiverPhone}).",
                    fontSize = 13.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            processingOrderId = targetOrder.orderId
                            val res = orderRepository.createBankEscalationSupportTicket(
                                orderId = targetOrder.orderId,
                                orderCode = targetOrder.orderCode,
                                targetUserId = targetOrder.userId,
                                customerName = targetOrder.receiverName,
                                receiverPhone = targetOrder.receiverPhone
                            )
                            processingOrderId = null
                            res.onSuccess {
                                orderPendingBankEscalation = null
                                Toast.makeText(
                                    context,
                                    "Đã tạo phiếu CSKH ưu tiên cao cho đơn #${targetOrder.orderCode}!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOrderAdminError(err.message, "Không thể tạo phiếu hỗ trợ lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Tạo phiếu ngay", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { orderPendingBankEscalation = null }, enabled = !isBusy) {
                    Text("Đóng")
                }
            }
        )
    }

    zoomingProofUrl?.let { url ->
        ZoomableImageDialog(
            imageUrl = url,
            onDismiss = { zoomingProofUrl = null },
            contentDescription = "Chứng từ hoàn tiền"
        )
    }
}

@Composable
private fun CancelledOrderRefundPanel(
    order: Order,
    isAdmin: Boolean,
    isBusy: Boolean,
    hasCompleteBank: Boolean,
    canRemindBank: Boolean,
    isOver72hMissingBank: Boolean,
    numFormat: NumberFormat,
    dateFormat: SimpleDateFormat,
    onRemindBank: () -> Unit,
    onEscalateTicket: () -> Unit,
    onOpenRefundDialog: () -> Unit,
    onReportInvalidBank: () -> Unit,
    onZoomProof: (String) -> Unit
) {
    val payUpper = order.paymentStatus.trim().uppercase()
    val refundAmt = (if (order.refundAmount > 0.0) order.refundAmount else order.totalAmount).toLong()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            // 1. Đã chuyển khoản hoàn tiền -> Chờ khách xác nhận hoặc tự động chốt sau 72h
            payUpper == "REFUND_SENT" -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFF0F9FF),
                    border = BorderStroke(1.dp, Color(0xFFBAE6FD)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "Đã chuyển khoản hoàn tiền: ${numFormat.format(refundAmt)} ₫",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.5.sp,
                            color = Color(0xFF0369A1)
                        )
                        Text(
                            text = "Đang chờ khách hàng xác nhận đã nhận tiền",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF075985)
                        )
                        if (!order.refundedToBankSnapshot.isNullOrBlank()) {
                            Text(
                                text = "Tài khoản nhận: ${order.refundedToBankSnapshot}",
                                fontSize = 11.5.sp,
                                color = Color(0xFF334155)
                            )
                        }
                        if (!order.refundTransactionRef.isNullOrBlank()) {
                            Text(
                                text = "Mã giao dịch: ${order.refundTransactionRef}",
                                fontSize = 11.5.sp,
                                color = Color(0xFF334155)
                            )
                        }
                        order.refundAutoConfirmAt?.let { autoTs ->
                            Text(
                                text = "Hạn tự động hoàn tất 72h: ${dateFormat.format(autoTs.toDate())}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0284C7)
                            )
                        }
                        if (!order.refundProofUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = order.refundProofUrl,
                                contentDescription = "Biên lai hoàn tiền",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(135.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, Color(0xFFBAE6FD), RoundedCornerShape(8.dp))
                                    .clickable { onZoomProof(order.refundProofUrl) },
                                contentScale = ContentScale.Crop
                            )
                            Text(
                                text = "Chạm vào ảnh biên lai để phóng to",
                                fontSize = 11.sp,
                                color = Color(0xFF0284C7)
                            )
                        }
                    }
                }
            }

            // 2. Khách hàng khiếu nại khoản hoàn tiền (REFUND_DISPUTED)
            payUpper == "REFUND_DISPUTED" -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFFEF2F2),
                    border = BorderStroke(1.2.dp, Color(0xFFDC2626)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "⚠️ Khiếu nại hoàn tiền (${numFormat.format(refundAmt)} ₫)",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.5.sp,
                            color = Color(0xFFB91C1C)
                        )
                        Text(
                            text = "Lý do: ${order.refundDisputeReason?.takeIf { it.isNotBlank() } ?: "Khách báo chưa nhận được khoản hoàn tiền"}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF991B1B)
                        )
                        if (!order.refundDisputeNote.isNullOrBlank()) {
                            Text(
                                text = "Ghi chú khách: ${order.refundDisputeNote}",
                                fontSize = 12.sp,
                                color = Color(0xFF7F1D1D)
                            )
                        }
                        if (hasCompleteBank) {
                            Text(
                                text = "STK hiện tại: ${order.refundBankName} • ${order.refundAccountNumber} (${order.refundAccountHolder})",
                                fontSize = 11.5.sp,
                                color = Color(0xFF374151)
                            )
                        }
                        if (!order.refundProofUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = order.refundProofUrl,
                                contentDescription = "Biên lai hiện có",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(130.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                    .clickable { onZoomProof(order.refundProofUrl) },
                                contentScale = ContentScale.Crop
                            )
                            Text(
                                text = "Biên lai hiện có (chạm để phóng to)",
                                fontSize = 11.sp,
                                color = Color(0xFFB91C1C)
                            )
                        }
                    }
                }

                if (!hasCompleteBank) {
                    MissingOrderBankGateActions(
                        refundAmtFormatted = numFormat.format(refundAmt),
                        bankErrorNote = order.bankErrorNote,
                        canRemindBank = canRemindBank,
                        isOver72hMissingBank = isOver72hMissingBank,
                        isBusy = isBusy,
                        onRemindBank = onRemindBank,
                        onEscalateTicket = onEscalateTicket
                    )
                } else if (isAdmin) {
                    Button(
                        onClick = onOpenRefundDialog,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 36.dp)
                    ) {
                        Text(
                            text = "Cập nhật biên lai bổ sung",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onReportInvalidBank,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFFDC2626)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 35.dp)
                    ) {
                        Text(
                            text = "Mở khóa cho khách sửa STK",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 3. Chưa có STK hợp lệ (AWAITING_BANK_INFO hoặc legacy thiếu STK) -> KHÓA CỨNG nút hoàn tiền
            payUpper == "AWAITING_BANK_INFO" || !hasCompleteBank -> {
                MissingOrderBankGateActions(
                    refundAmtFormatted = numFormat.format(refundAmt),
                    bankErrorNote = order.bankErrorNote,
                    canRemindBank = canRemindBank,
                    isOver72hMissingBank = isOver72hMissingBank,
                    isBusy = isBusy,
                    onRemindBank = onRemindBank,
                    onEscalateTicket = onEscalateTicket
                )
            }

            // 4. Đã có đủ STK hợp lệ (READY_FOR_REFUND / REFUND_PENDING) -> Sẵn sàng chuyển khoản & đính biên lai
            else -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFFFF7ED),
                    border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Cần hoàn trả: ${numFormat.format(refundAmt)}\u00A0₫",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.5.sp,
                            color = Color(0xFFC2410C)
                        )
                        Text(
                            text = "STK nhận hoàn: ${order.refundBankName} • ${order.refundAccountNumber} (${order.refundAccountHolder})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF7C2D12)
                        )
                    }
                }

                if (isAdmin) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onOpenRefundDialog,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 36.dp)
                        ) {
                            Text(
                                text = "Chuyển khoản & đính biên lai",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onReportInvalidBank,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFFDC2626)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 35.dp)
                        ) {
                            Text(
                                text = "Báo sai STK",
                                fontSize = 12.sp,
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

@Composable
private fun MissingOrderBankGateActions(
    refundAmtFormatted: String,
    bankErrorNote: String?,
    canRemindBank: Boolean,
    isOver72hMissingBank: Boolean,
    isBusy: Boolean,
    onRemindBank: () -> Unit,
    onEscalateTicket: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xFFFFF7ED),
            border = BorderStroke(1.2.dp, Color(0xFFF97316)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Cần hoàn trả: $refundAmtFormatted\u00A0₫",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.5.sp,
                    color = Color(0xFFC2410C)
                )
                Text(
                    text = "⚠️ Khách hàng chưa cung cấp STK ngân hàng hợp lệ. Không thể chuyển khoản hoàn tiền cho tới khi khách bổ sung STK.",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF9A3412)
                )
                if (!bankErrorNote.isNullOrBlank()) {
                    Text(
                        text = "Lý do báo sửa STK gần nhất: $bankErrorNote",
                        fontSize = 11.5.sp,
                        color = Color(0xFFDC2626)
                    )
                }
            }
        }

        Button(
            onClick = {},
            enabled = false,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 35.dp)
        ) {
            Text(
                text = "🔒 Đã khóa hoàn tiền (chờ khách nhập STK)",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        OutlinedButton(
            onClick = onRemindBank,
            enabled = canRemindBank && !isBusy,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                if (canRemindBank) Color(0xFFEA580C) else Color(0xFFD1D5DB)
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = if (canRemindBank) Color(0xFFC2410C) else Color(0xFF9CA3AF)
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 35.dp)
        ) {
            Text(
                text = if (canRemindBank) {
                    "🔔 Nhắc khách bổ sung STK"
                } else {
                    "Đã nhắc gần đây (chờ đủ 6 giờ)"
                },
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isOver72hMissingBank) {
            Button(
                onClick = onEscalateTicket,
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 35.dp)
            ) {
                Text(
                    text = "Tạo phiếu CSKH ưu tiên cao",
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
