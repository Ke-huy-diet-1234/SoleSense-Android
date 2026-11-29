package com.example.solesense.ui.admin.order

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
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
import com.example.solesense.ui.components.ZoomableImageDialog
import com.example.solesense.utils.CloudinaryHelper
import com.example.solesense.utils.UserSessionManager
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Locale

private data class StatusBadgeStyle(
    val label: String,
    val bgColor: Color,
    val textColor: Color
)

private fun resolveAdminPaymentBadge(order: Order): StatusBadgeStyle {
    val methodLabel = if (order.paymentMethod.uppercase() == "QR_CODE") "VietQR" else "COD"
    return when (order.paymentStatus.uppercase()) {
        "REFUND_PENDING" -> StatusBadgeStyle(
            label = "$methodLabel • Chờ hoàn tiền",
            bgColor = Color(0xFFFFEDD5),
            textColor = Color(0xFFC2410C)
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
            label = "$methodLabel • Đã hủy TT",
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
    return when (order.orderStatus.uppercase()) {
        "AWAITING_PAYMENT" -> StatusBadgeStyle("Chờ duyệt QR", Color(0xFFFEF3C7), Color(0xFFD97706))
        "PENDING" -> StatusBadgeStyle("Chờ xác nhận", Color(0xFFE0F2FE), Color(0xFF0284C7))
        "CONFIRMED" -> StatusBadgeStyle("Đã xác nhận", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "PACKING" -> StatusBadgeStyle("Đang đóng gói", Color(0xFFE0E7FF), Color(0xFF4338CA))
        "SHIPPING", "IN_DELIVERY" -> StatusBadgeStyle("Đang giao hàng", Color(0xFFF1F5F9), Color(0xFF1E293B))
        "DELIVERED", "COMPLETED" -> StatusBadgeStyle("Đã giao", Color(0xFFDCFCE7), Color(0xFF15803D))
        "RETURN_REQUESTED" -> StatusBadgeStyle("Yêu cầu Đổi/Trả", Color(0xFFFFEDD5), Color(0xFFC2410C))
        "RETURN_APPROVED" -> StatusBadgeStyle("Đã duyệt Đổi/Trả", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "RETURN_PROCESSING" -> StatusBadgeStyle("Kho đã nhận hoàn", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "EXCHANGE_SHIPPING" -> StatusBadgeStyle("Đang giao hàng đổi", Color(0xFFE0F2FE), Color(0xFF0284C7))
        "EXCHANGED" -> StatusBadgeStyle("Đã đổi hàng", Color(0xFFDCFCE7), Color(0xFF15803D))
        "RETURNED" -> StatusBadgeStyle("Đã trả & hoàn tiền", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "CANCELLED" -> StatusBadgeStyle("Đã hủy", Color(0xFFFEE2E2), Color(0xFFDC2626))
        else -> StatusBadgeStyle(order.orderStatus, Color(0xFFF3F4F6), Color(0xFF374151))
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
    var orderPendingAdvance by remember { mutableStateOf<Triple<Order, String, String>?>(null) } // Order, nextStatus, actionLabel
    var orderPendingRefundConfirm by remember { mutableStateOf<Order?>(null) }
    var zoomingProofUrl by remember { mutableStateOf<String?>(null) }

    fun refreshOrders() {
        scope.launch {
            isLoading = true
            orderRepository.getAllOrdersForAdmin().onSuccess { list ->
                ordersWithItems = list
                selectedOrderForDetail?.let { (cur, _) ->
                    selectedOrderForDetail = list.find { it.first.orderId == cur.orderId }
                }
            }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        refreshOrders()
    }

    val pendingRefundCount = remember(ordersWithItems) {
        ordersWithItems.count { it.first.paymentStatus.uppercase() == "REFUND_PENDING" }
    }

    val filterTabs = remember(pendingRefundCount) {
        listOf(
            "ALL" to "Tất cả",
            "REFUND_PENDING" to if (pendingRefundCount > 0) "Chờ hoàn tiền ($pendingRefundCount)" else "Chờ hoàn tiền",
            "AWAITING_PAYMENT" to "Chờ duyệt QR",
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
            val st = order.orderStatus.uppercase()
            val paySt = order.paymentStatus.uppercase()
            val matchTab = when (selectedFilter) {
                "REFUND_PENDING" -> paySt == "REFUND_PENDING"
                "AWAITING_PAYMENT" -> st == "AWAITING_PAYMENT" ||
                    (order.paymentMethod == "QR_CODE" && paySt == "PENDING" && st != "CANCELLED")
                "PENDING" -> st == "PENDING"
                "CONFIRMED" -> st in setOf("CONFIRMED", "PACKING")
                "SHIPPING" -> st in setOf("SHIPPING", "IN_DELIVERY", "EXCHANGE_SHIPPING")
                "DELIVERED" -> st in setOf("DELIVERED", "COMPLETED", "EXCHANGED", "RETURNED")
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
                        text = "Quản lý Đơn hàng (${ordersWithItems.size})",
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
            // [Ảnh 3] Thanh tìm kiếm luôn gọn trên 1 dòng + nút xóa nhanh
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
                        val stUpper = order.orderStatus.uppercase()
                        val payUpper = order.paymentStatus.uppercase()
                        val isQrUnpaid = order.paymentMethod == "QR_CODE" &&
                            payUpper !in setOf("SUCCESS", "PAID", "REFUND_PENDING", "REFUNDED") &&
                            stUpper != "CANCELLED"
                        val isBusy = processingOrderId == order.orderId

                        val nextStatusPair = when {
                            isQrUnpaid || stUpper == "AWAITING_PAYMENT" -> "CONFIRMED" to "Duyệt QR & Xác nhận"
                            stUpper == "PENDING" -> "CONFIRMED" to "Xác nhận đơn"
                            stUpper == "CONFIRMED" -> "PACKING" to "Đóng gói"
                            stUpper == "PACKING" -> "SHIPPING" to "Giao vận chuyển"
                            stUpper in setOf("SHIPPING", "IN_DELIVERY") -> "DELIVERED" to "Xác nhận đã giao"
                            else -> null
                        }

                        val canCancel = OrderFlowRules.canCancelOrder(stUpper, isAdminOverride = true)
                        val payBadge = resolveAdminPaymentBadge(order)
                        val orderBadge = resolveAdminOrderStatusBadge(order)

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White,
                            border = BorderStroke(
                                1.dp,
                                if (payUpper == "REFUND_PENDING") Color(0xFFFDBA74) else Color(0xFFE5E7EB)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedOrderForDetail = order to items }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                // [Ảnh 3] Hàng 1: Mã đơn bên trái + Thời gian đặt bên phải (Không bao giờ bóp méo badge)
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

                                // [Ảnh 3] Hàng 2: FlowRow chứa Badge Thanh toán & Badge Trạng thái đơn tiếng Việt rõ ràng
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
                                    text = "Sản phẩm: ${items.joinToString { "${it.productName} (${it.color}, Cỡ ${it.size} x${it.quantity})" }}",
                                    fontSize = 12.sp,
                                    color = Color(0xFF4B5563),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                // [Ảnh 8] Khung thông tin STK hoàn tiền cho đơn REFUND_PENDING
                                if (payUpper == "REFUND_PENDING") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    val refundAmt = (if (order.refundAmount > 0.0) order.refundAmount else order.totalAmount).toLong()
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
                                                text = "Cần hoàn trả: ${numFormat.format(refundAmt)} ₫",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 12.5.sp,
                                                color = Color(0xFFC2410C)
                                            )
                                            if (!order.refundAccountNumber.isNullOrBlank()) {
                                                Text(
                                                    text = "STK nhận hoàn: ${order.refundBankName} • ${order.refundAccountNumber} (${order.refundAccountHolder})",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color(0xFF7C2D12)
                                                )
                                            } else {
                                                Text(
                                                    text = "Khách chưa cập nhật STK nhận hoàn (Có thể hoàn về tài khoản chuyển VietQR ban đầu hoặc chờ khách bổ sung)",
                                                    fontSize = 11.5.sp,
                                                    color = Color(0xFF9A3412)
                                                )
                                            }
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
                                        text = "${numFormat.format(order.totalAmount.toLong())} ₫",
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFFE53935),
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (payUpper == "REFUND_PENDING" && isAdmin) {
                                            Button(
                                                onClick = { orderPendingRefundConfirm = order },
                                                enabled = !isBusy,
                                                shape = RoundedCornerShape(16.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) {
                                                Text(
                                                    text = "Xác nhận đã hoàn tiền",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }

                                        if (canCancel) {
                                            OutlinedButton(
                                                onClick = { orderPendingAdminCancel = order to items },
                                                enabled = !isBusy,
                                                shape = RoundedCornerShape(16.dp),
                                                border = BorderStroke(1.dp, Color(0xFFDC2626)),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                                modifier = Modifier.height(34.dp)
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
                                                modifier = Modifier.height(34.dp)
                                            ) {
                                                Text(
                                                    text = if (isBusy) "Đang xử lý..." else nextStatusPair.second,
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
            }
        }
    }

    // Dialog Xác nhận chuyển trạng thái đơn hàng
    if (orderPendingAdvance != null) {
        val (order, nextStatus, actionLabel) = orderPendingAdvance!!
        val stUpper = order.orderStatus.uppercase()
        val isQrUnpaid = order.paymentMethod == "QR_CODE" &&
            order.paymentStatus.uppercase() !in setOf("SUCCESS", "PAID") &&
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
                        "Bạn xác nhận đã nhận đủ ${numFormat.format(order.totalAmount.toLong())} ₫ chuyển khoản VietQR cho đơn #${order.orderCode} và chuyển sang trạng thái Đã xác nhận?"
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
                                    "Lỗi cập nhật: ${err.message}",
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

    // Dialog Xem Chi tiết Đơn hàng phía Admin
    if (selectedOrderForDetail != null) {
        val (order, items) = selectedOrderForDetail!!
        val payUpper = order.paymentStatus.uppercase()
        val payBadge = resolveAdminPaymentBadge(order)
        val orderBadge = resolveAdminOrderStatusBadge(order)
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
                    Text("Người nhận: ${order.receiverName} - ${order.receiverPhone}", fontSize = 13.sp)
                    Text("Địa chỉ: ${order.shippingAddress}", fontSize = 12.5.sp, color = Color(0xFF4B5563))
                    if (!order.cancelReason.isNullOrBlank()) {
                        Text(
                            text = "Lý do hủy: ${order.cancelReason}",
                            fontSize = 12.5.sp,
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (payUpper in setOf("REFUND_PENDING", "REFUNDED")) {
                        HorizontalDivider(color = Color(0xFFE5E7EB))
                        val refundAmt = (if (order.refundAmount > 0.0) order.refundAmount else order.totalAmount).toLong()
                        Text(
                            text = "THÔNG TIN HOÀN TIỀN (${numFormat.format(refundAmt)} ₫)",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.5.sp,
                            color = if (payUpper == "REFUNDED") Color(0xFF0369A1) else Color(0xFFC2410C)
                        )
                        if (!order.refundAccountNumber.isNullOrBlank()) {
                            Text(
                                text = "STK khách nhận hoàn: ${order.refundBankName} • ${order.refundAccountNumber} (${order.refundAccountHolder})",
                                fontSize = 12.5.sp,
                                color = Color(0xFF111827)
                            )
                        } else {
                            Text(
                                text = "Khách chưa cập nhật STK nhận hoàn",
                                fontSize = 12.sp,
                                color = Color(0xFF9A3412)
                            )
                        }
                        if (payUpper == "REFUNDED") {
                            Text(
                                text = "Mã GD hoàn tiền: ${order.refundTransactionRef ?: "N/A"}",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF15803D)
                            )
                            order.refundedAt?.let {
                                Text(
                                    text = "Thời gian hoàn tiền: ${dateFormat.format(it.toDate())}",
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
                            }
                        }
                    }

                    HorizontalDivider(color = Color(0xFFE5E7EB))
                    Text("DANH SÁCH SẢN PHẨM (${items.sumOf { it.quantity }}):", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                    items.forEach { it ->
                        Text(
                            text = "• ${it.productName} | Màu ${it.color}, Cỡ ${it.size} (SKU: ${it.skuSnapshot}) | SL: x${it.quantity} = ${numFormat.format((it.unitPrice * it.quantity).toLong())} ₫",
                            fontSize = 12.5.sp,
                            color = Color(0xFF111827)
                        )
                    }
                    HorizontalDivider(color = Color(0xFFE5E7EB))
                    Text("Tạm tính: ${numFormat.format(order.subtotal.toLong())} ₫", fontSize = 12.5.sp)
                    Text("Phí vận chuyển: ${numFormat.format(order.shippingFee.toLong())} ₫", fontSize = 12.5.sp)
                    if (order.discount > 0) {
                        Text("Giảm giá Voucher: -${numFormat.format(order.discount.toLong())} ₫", fontSize = 12.5.sp, color = Color(0xFF16A34A))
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (order.paymentStatus.uppercase() == "REFUND_PENDING" && isAdmin) {
                        Button(
                            onClick = {
                                selectedOrderForDetail = null
                                orderPendingRefundConfirm = order
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C))
                        ) {
                            Text("Xác nhận đã hoàn tiền", fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { selectedOrderForDetail = null }) {
                        Text("Đóng", fontWeight = FontWeight.Bold)
                    }
                }
            }
        )
    }

    // [Ảnh 8] Dialog Admin Hủy đơn hàng: Phân tách rõ Đơn đã thanh toán VietQR vs Đơn chưa thanh toán
    if (orderPendingAdminCancel != null) {
        val (order, items) = orderPendingAdminCancel!!
        val isPaidOrder = remember(order) {
            OrderFlowRules.isPaidOrderRequiringRefundOnCancel(order.paymentMethod, order.paymentStatus)
        }
        val paidPresetReasons = remember {
            listOf(
                "Hết hàng tại kho / Hàng lỗi trước khi đóng gói",
                "Hủy theo yêu cầu khách hàng",
                "Không thể giao hàng / Sai địa chỉ"
            )
        }
        val defaultReason = remember(order, isPaidOrder) {
            when {
                isPaidOrder -> paidPresetReasons.first()
                order.paymentMethod.uppercase() == "QR_CODE" -> "Chưa nhận được thanh toán chuyển khoản VietQR"
                else -> "Hủy theo yêu cầu khách hàng / Không liên hệ được người nhận"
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
                                text = "⚠️ Đơn đã thanh toán VietQR ${numFormat.format(order.totalAmount.toLong())} ₫. Hủy đơn sẽ chuyển sang trạng thái Chờ hoàn tiền và bắt buộc hoàn trả tiền cho khách!",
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
                            text = "Tồn kho của các sản phẩm trong đơn sẽ được hoàn trả tự động và gửi thông báo tới khách hàng.",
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
                                text = "Tôi xác nhận chuyển đơn này sang danh sách Chờ hoàn tiền (${numFormat.format(order.totalAmount.toLong())} ₫).",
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
                                val updatedOrderSnapshot = if (isPaidOrder) {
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
                                    order = updatedOrderSnapshot,
                                    reason = "Đơn hàng #${order.orderCode} đã bị hủy bởi cửa hàng (Lý do: $reason)."
                                )
                                Toast.makeText(
                                    context,
                                    if (isPaidOrder) {
                                        "Đã hủy đơn #${order.orderCode} & chuyển sang Chờ hoàn tiền!"
                                    } else {
                                        "Đã hủy đơn #${order.orderCode} & hoàn kho!"
                                    },
                                    Toast.LENGTH_SHORT
                                ).show()
                                refreshOrders()
                            }.onFailure { err ->
                                Toast.makeText(context, "Lỗi hủy đơn: ${err.message}", Toast.LENGTH_LONG).show()
                            }
                            processingOrderId = null
                        }
                    },
                    enabled = cancelReasonInput.isNotBlank() && confirmedPaidRefundObligation,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text(
                        text = if (isPaidOrder) "Xác nhận hủy & Chờ hoàn tiền" else "Xác nhận hủy đơn",
                        fontWeight = FontWeight.Bold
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

    // [Ảnh 8] Dialog Xác nhận đã hoàn tiền (kèm upload ảnh chứng từ Cloudinary + bước xác nhận lần 2)
    if (orderPendingRefundConfirm != null) {
        val targetOrder = orderPendingRefundConfirm!!
        val refundAmt = (if (targetOrder.refundAmount > 0.0) targetOrder.refundAmount else targetOrder.totalAmount)
        var transactionRefInput by remember(targetOrder.orderId) { mutableStateOf("") }
        var proofUri by remember(targetOrder.orderId) { mutableStateOf<Uri?>(null) }
        var isSubmittingRefund by remember(targetOrder.orderId) { mutableStateOf(false) }
        var showFinalConfirmStep by remember(targetOrder.orderId) { mutableStateOf(false) }

        val proofPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent()
        ) { uri: Uri? ->
            if (uri != null) {
                proofUri = uri
            }
        }

        if (showFinalConfirmStep) {
            AlertDialog(
                onDismissRequest = { if (!isSubmittingRefund) showFinalConfirmStep = false },
                containerColor = Color.White,
                title = {
                    Text(
                        text = "Xác nhận hoàn tất hoàn tiền?",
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
                            text = "• Mã giao dịch: ${transactionRefInput.trim()}",
                            fontSize = 13.sp,
                            color = Color(0xFF374151)
                        )
                        Text(
                            text = "• Chứng từ đính kèm: ${if (proofUri != null) "Có ảnh biên lai chuyển khoản" else "Không đính kèm ảnh"}",
                            fontSize = 12.5.sp,
                            color = Color(0xFF4B5563)
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            scope.launch {
                                isSubmittingRefund = true
                                var uploadedProofUrl: String? = null
                                if (proofUri != null) {
                                    val upRes = CloudinaryHelper.uploadImageUri(context, proofUri!!)
                                    if (upRes.isFailure) {
                                        isSubmittingRefund = false
                                        Toast.makeText(
                                            context,
                                            "Không thể tải ảnh biên lai lên. Vui lòng kiểm tra kết nối mạng và thử lại!",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        return@launch
                                    }
                                    uploadedProofUrl = upRes.getOrNull()
                                }

                                val res = orderRepository.adminConfirmOrderRefund(
                                    orderId = targetOrder.orderId,
                                    adminUid = adminUid,
                                    transactionRef = transactionRefInput.trim(),
                                    proofImageUrl = uploadedProofUrl
                                )
                                isSubmittingRefund = false
                                res.onSuccess {
                                    notificationRepository.notifyOrderRefunded(
                                        order = targetOrder,
                                        transactionRef = transactionRefInput.trim(),
                                        refundAmount = refundAmt
                                    )
                                    showFinalConfirmStep = false
                                    orderPendingRefundConfirm = null
                                    Toast.makeText(
                                        context,
                                        "Đã xác nhận hoàn tiền đơn #${targetOrder.orderCode} thành công!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    refreshOrders()
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        "Lỗi xác nhận hoàn tiền: ${err.message}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        enabled = !isSubmittingRefund,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                    ) {
                        Text(
                            text = if (isSubmittingRefund) "Đang lưu..." else "Đồng ý & Hoàn tất",
                            fontWeight = FontWeight.Bold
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
                onDismissRequest = { if (!isSubmittingRefund) orderPendingRefundConfirm = null },
                containerColor = Color.White,
                title = {
                    Text(
                        text = "Hoàn tiền đơn #${targetOrder.orderCode}",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.5.sp
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFFF7ED),
                            border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Số tiền hoàn: ${numFormat.format(refundAmt.toLong())} ₫",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                    color = Color(0xFFC2410C)
                                )
                                if (!targetOrder.refundAccountNumber.isNullOrBlank()) {
                                    Text(
                                        text = "Ngân hàng: ${targetOrder.refundBankName}",
                                        fontSize = 12.5.sp,
                                        color = Color(0xFF111827)
                                    )
                                    Text(
                                        text = "Số TK: ${targetOrder.refundAccountNumber}",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF111827)
                                    )
                                    Text(
                                        text = "Chủ TK: ${targetOrder.refundAccountHolder}",
                                        fontSize = 12.5.sp,
                                        color = Color(0xFF111827)
                                    )
                                } else {
                                    Text(
                                        text = "Khách chưa cập nhật STK nhận hoàn (Hoàn về tài khoản VietQR gốc của khách).",
                                        fontSize = 12.sp,
                                        color = Color(0xFF9A3412)
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = transactionRefInput,
                            onValueChange = { transactionRefInput = it },
                            label = { Text("Mã giao dịch chuyển khoản (FT/UNC) *") },
                            placeholder = { Text("VD: FT26331998877") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Ảnh biên lai chuyển khoản (Tùy chọn):",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF374151)
                        )

                        if (proofUri != null) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                AsyncImage(
                                    model = proofUri,
                                    contentDescription = "Biên lai chuyển khoản",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(150.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                IconButton(
                                    onClick = { proofUri = null },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xCC111827))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Xóa ảnh",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = { proofPicker.launch("image/*") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Đính kèm ảnh biên lai từ thiết bị", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showFinalConfirmStep = true },
                        enabled = transactionRefInput.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C))
                    ) {
                        Text("Tiếp tục xác nhận", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { orderPendingRefundConfirm = null }) {
                        Text("Đóng")
                    }
                }
            )
        }
    }

    zoomingProofUrl?.let { url ->
        ZoomableImageDialog(
            imageUrl = url,
            onDismiss = { zoomingProofUrl = null },
            contentDescription = "Chứng từ hoàn tiền"
        )
    }
}
