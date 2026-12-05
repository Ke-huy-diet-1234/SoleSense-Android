package com.example.solesense.ui.admin.ops

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.model.support.Review
import com.example.solesense.model.user.User
import com.example.solesense.model.user.toSafeUser
import com.example.solesense.repository.NotificationRepository
import com.example.solesense.repository.OrderFlowRules
import com.example.solesense.repository.OrderRepository
import com.example.solesense.repository.ReviewRepository
import com.example.solesense.ui.components.DualModeImagePicker
import com.example.solesense.ui.components.RefundQuickCopyChips
import com.example.solesense.ui.components.ZoomableImageDialog
import com.example.solesense.ui.components.rememberDualModeImageState
import com.example.solesense.utils.CloudinaryHelper
import com.example.solesense.utils.UserSessionManager
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Locale

private fun resolveReturnBadgeStyle(status: String, type: String = "RETURN"): Triple<String, Color, Color> {
    val isExchange = type.trim().uppercase() == "EXCHANGE"
    return when (status.trim().uppercase()) {
        "PENDING" -> Triple("Chờ duyệt", Color(0xFFFEF3C7), Color(0xFFB45309))
        "APPROVED" -> Triple("Đã duyệt • Chờ thu hồi", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "INSPECTED_PASSED" -> Triple("Đạt kiểm định • Chờ xuất đổi", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "ITEM_RECEIVED" -> {
            if (isExchange) {
                Triple("Đạt kiểm định • Chờ xuất đổi", Color(0xFFEDE9FE), Color(0xFF6D28D9))
            } else {
                Triple("Đạt kiểm định • Chờ hoàn tiền", Color(0xFFEDE9FE), Color(0xFF6D28D9))
            }
        }
        "INSPECTION_FAILED" -> Triple("Không đạt kiểm định", Color(0xFFFEE2E2), Color(0xFFB91C1C))
        "AWAITING_BANK_INFO" -> Triple("Chờ khách bổ sung STK", Color(0xFFFFEDD5), Color(0xFFC2410C))
        "READY_FOR_REFUND" -> Triple("Sẵn sàng hoàn tiền", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "REFUND_SENT" -> Triple("Đã chuyển tiền • Chờ khách xác nhận", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "REFUND_DISPUTED" -> Triple("Khiếu nại hoàn tiền", Color(0xFFFEE2E2), Color(0xFFDC2626))
        "EXCHANGE_SHIPPING" -> Triple("Đang giao sản phẩm đổi", Color(0xFFE0F2FE), Color(0xFF0284C7))
        "EXCHANGE_DISPUTED" -> Triple("Khiếu nại sản phẩm đổi", Color(0xFFFEE2E2), Color(0xFFDC2626))
        "COMPLETED" -> Triple("Hoàn tất", Color(0xFFDCFCE7), Color(0xFF15803D))
        "REJECTED" -> Triple("Đã từ chối", Color(0xFFFEE2E2), Color(0xFFDC2626))
        else -> Triple("Đang xử lý", Color(0xFFF3F4F6), Color(0xFF374151))
    }
}

private fun roleVietnameseLabel(role: String): String {
    return when (role.uppercase()) {
        "ADMIN" -> "Quản trị"
        "SUPPORT" -> "Hỗ trợ"
        else -> "Khách hàng"
    }
}

private fun resolveQcOutcomeLabel(outcome: String?): String {
    return when (outcome?.trim()?.uppercase()) {
        "PASSED_RESTOCK" -> "Đạt — nguyên vẹn (nhập lại kho bán)"
        "PASSED_DEFECTIVE" -> "Đạt — lỗi NSX / hư hỏng (kho lỗi, không bán lại)"
        "FAILED" -> "Không đạt kiểm định vật lý tại kho"
        else -> ""
    }
}

private fun sanitizeOpsError(raw: String?, fallback: String): String {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminCustomerOpsScreen(
    adminUid: String,
    currentUserRole: String = "ADMIN",
    initialTab: String = "USERS", // USERS, REVIEWS, RETURNS
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { FirebaseFirestore.getInstance() }
    val orderRepository = remember { OrderRepository() }
    val notificationRepository = remember { NotificationRepository() }
    val reviewRepository = remember { ReviewRepository() }
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }

    val sessionUser by UserSessionManager.currentUser.collectAsState()
    val effectiveRole = remember(currentUserRole, sessionUser?.role) {
        val sessionRole = sessionUser?.role?.trim()?.uppercase()
        val paramRole = currentUserRole.trim().uppercase()
        when {
            sessionRole != null && sessionRole != "ADMIN" -> sessionRole
            paramRole != "ADMIN" -> paramRole
            else -> "ADMIN"
        }
    }
    val isAdmin = OrderFlowRules.canManageUsers(effectiveRole)

    var activeTab by remember(isAdmin, initialTab) {
        mutableStateOf(OrderFlowRules.resolveSafeCustomerOpsTab(effectiveRole, initialTab))
    }
    LaunchedEffect(isAdmin) {
        if (!isAdmin && activeTab == "USERS") {
            activeTab = "RETURNS"
        }
    }

    var isLoading by remember { mutableStateOf(true) }
    var selectedReturnFilter by remember { mutableStateOf("ALL") }

    var users by remember { mutableStateOf<List<User>>(emptyList()) }
    var reviews by remember { mutableStateOf<List<Review>>(emptyList()) }
    var returnRequests by remember { mutableStateOf<List<ReturnRequest>>(emptyList()) }
    var ordersById by remember { mutableStateOf<Map<String, Order>>(emptyMap()) }
    var productNamesMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var zoomingImageUrl by remember { mutableStateOf<String?>(null) }

    var replyingToReview by remember { mutableStateOf<Review?>(null) }
    var storeReplyInput by remember { mutableStateOf("") }

    // State xác nhận phân quyền người dùng (chỉ ADMIN)
    var pendingRoleChange by remember { mutableStateOf<Pair<User, String>?>(null) }
    var pendingLockToggle by remember { mutableStateOf<User?>(null) }

    // State hộp thoại xử lý từng bước đổi / trả hàng
    var reviewingReturnPair by remember { mutableStateOf<Pair<ReturnRequest, Boolean>?>(null) }
    var convertingExchangePair by remember { mutableStateOf<Pair<ReturnRequest, String?>?>(null) } // req, outOfStockMsg?
    var cancellingExpiredExchange by remember { mutableStateOf<ReturnRequest?>(null) }
    var inspectingWarehouseReturn by remember { mutableStateOf<ReturnRequest?>(null) }
    var shippingExchangeReturn by remember { mutableStateOf<ReturnRequest?>(null) }
    var completingExchangeReturn by remember { mutableStateOf<ReturnRequest?>(null) }
    var resolvingExchangeDispute by remember { mutableStateOf<ReturnRequest?>(null) }
    var refundingReturnRequest by remember { mutableStateOf<ReturnRequest?>(null) }
    var reportingInvalidBankReturn by remember { mutableStateOf<ReturnRequest?>(null) }
    var escalatingMissingBankReturn by remember { mutableStateOf<ReturnRequest?>(null) }
    var isMutatingOps by remember { mutableStateOf(false) }

    fun loadAllOpsData() {
        scope.launch {
            isLoading = true
            try {
                if (isAdmin) {
                    val uSnap = db.collection("users").get().await()
                    users = uSnap.documents.map { it.toSafeUser(it.id) }
                } else {
                    users = emptyList()
                }

                val rSnap = db.collection("reviews").get().await()
                reviews = rSnap.documents.mapNotNull { doc ->
                    doc.toObject(Review::class.java)?.copy(reviewId = doc.id)
                }.sortedByDescending { it.createdAt.seconds }

                runCatching {
                    val prodSnap = db.collection("products").get().await()
                    val resolvedMap = mutableMapOf<String, String>()
                    prodSnap.documents.forEach { doc ->
                        val name = doc.getString("name").orEmpty().trim()
                        if (name.isNotBlank()) {
                            resolvedMap[doc.id] = name
                            val fieldId = doc.getString("productId").orEmpty().trim()
                            if (fieldId.isNotBlank()) {
                                resolvedMap[fieldId] = name
                            }
                        }
                    }
                    productNamesMap = resolvedMap
                }

                val retSnap = db.collection("returnRequests").get().await()
                var fetchedReturns = retSnap.documents.mapNotNull { doc ->
                    doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id)
                }.sortedByDescending { it.createdAt.seconds }

                // Tự động chốt các yêu cầu hoàn tiền quá 72 giờ hoặc giao đổi quá 5 ngày không có khiếu nại
                val autoConfirmed = runCatching {
                    orderRepository.autoConfirmExpiredRefundsAndExchanges(emptyList(), fetchedReturns)
                }.getOrDefault(0)
                if (autoConfirmed > 0) {
                    val refreshedSnap = db.collection("returnRequests").get().await()
                    fetchedReturns = refreshedSnap.documents.mapNotNull { doc ->
                        doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id)
                    }.sortedByDescending { it.createdAt.seconds }
                }
                returnRequests = fetchedReturns

                runCatching {
                    val ordSnap = db.collection("orders").get().await()
                    ordersById = ordSnap.documents.mapNotNull { doc ->
                        doc.toObject(Order::class.java)?.copy(orderId = doc.id)
                    }.associateBy { it.orderId }
                }
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    sanitizeOpsError(e.message, "Không thể tải dữ liệu lúc này. Vui lòng thử lại!"),
                    Toast.LENGTH_SHORT
                ).show()
            }
            isLoading = false
        }
    }

    LaunchedEffect(isAdmin) {
        loadAllOpsData()
    }

    // Đảm bảo nút Back hệ thống đóng ảnh phóng to / hộp thoại nghiệp vụ trước, sau đó quay về Dashboard Admin hoặc Support
    BackHandler {
        when {
            zoomingImageUrl != null -> zoomingImageUrl = null
            isMutatingOps -> Unit
            replyingToReview != null -> replyingToReview = null
            escalatingMissingBankReturn != null -> escalatingMissingBankReturn = null
            reportingInvalidBankReturn != null -> reportingInvalidBankReturn = null
            refundingReturnRequest != null -> refundingReturnRequest = null
            resolvingExchangeDispute != null -> resolvingExchangeDispute = null
            completingExchangeReturn != null -> completingExchangeReturn = null
            shippingExchangeReturn != null -> shippingExchangeReturn = null
            inspectingWarehouseReturn != null -> inspectingWarehouseReturn = null
            cancellingExpiredExchange != null -> cancellingExpiredExchange = null
            convertingExchangePair != null -> convertingExchangePair = null
            reviewingReturnPair != null -> reviewingReturnPair = null
            pendingLockToggle != null -> pendingLockToggle = null
            pendingRoleChange != null -> pendingRoleChange = null
            else -> onBackClick()
        }
    }

    val tabs = remember(isAdmin, users.size, reviews.size, returnRequests.size) {
        if (isAdmin) {
            listOf(
                "USERS" to "Người dùng (${users.size})",
                "REVIEWS" to "Đánh giá (${reviews.size})",
                "RETURNS" to "Đổi / trả (${returnRequests.size})"
            )
        } else {
            listOf(
                "REVIEWS" to "Đánh giá (${reviews.size})",
                "RETURNS" to "Đổi / trả (${returnRequests.size})"
            )
        }
    }

    val returnFilterOptions = remember(returnRequests) {
        val pendingCount = returnRequests.count { it.status.equals("PENDING", ignoreCase = true) }
        val qcCount = returnRequests.count { it.status.equals("APPROVED", ignoreCase = true) }
        val exchangeActiveCount = returnRequests.count {
            it.type.equals("EXCHANGE", ignoreCase = true) &&
                it.status.uppercase() in setOf("INSPECTED_PASSED", "ITEM_RECEIVED", "EXCHANGE_SHIPPING")
        }
        val refundBankCount = returnRequests.count {
            it.type.equals("RETURN", ignoreCase = true) &&
                it.status.uppercase() in setOf("AWAITING_BANK_INFO", "READY_FOR_REFUND", "ITEM_RECEIVED", "REFUND_SENT")
        }
        val disputeCount = returnRequests.count {
            it.status.uppercase() in setOf("REFUND_DISPUTED", "EXCHANGE_DISPUTED")
        }
        val closedCount = returnRequests.count {
            it.status.uppercase() in setOf("COMPLETED", "REJECTED", "INSPECTION_FAILED")
        }

        buildList {
            add("ALL" to "Tất cả (${returnRequests.size})")
            add("PENDING" to if (pendingCount > 0) "Chờ duyệt ($pendingCount)" else "Chờ duyệt")
            add("QC_PENDING" to if (qcCount > 0) "Chờ kiểm định ($qcCount)" else "Chờ kiểm định")
            if (exchangeActiveCount > 0) {
                add("EXCHANGE_ACTIVE" to "Đang xuất đổi ($exchangeActiveCount)")
            }
            add("REFUND_BANK" to if (refundBankCount > 0) "Chờ STK / hoàn tiền ($refundBankCount)" else "Chờ STK / hoàn tiền")
            add("DISPUTED" to if (disputeCount > 0) "Khiếu nại ($disputeCount)" else "Khiếu nại")
            add("CLOSED" to if (closedCount > 0) "Hoàn tất / từ chối ($closedCount)" else "Hoàn tất / từ chối")
        }
    }

    val filteredReturnRequests = remember(returnRequests, selectedReturnFilter) {
        returnRequests.filter { req ->
            val st = req.status.trim().uppercase()
            val isEx = req.type.trim().uppercase() == "EXCHANGE"
            when (selectedReturnFilter) {
                "PENDING" -> st == "PENDING"
                "QC_PENDING" -> st == "APPROVED"
                "EXCHANGE_ACTIVE" -> isEx && st in setOf("INSPECTED_PASSED", "ITEM_RECEIVED", "EXCHANGE_SHIPPING")
                "REFUND_BANK" -> !isEx && st in setOf("AWAITING_BANK_INFO", "READY_FOR_REFUND", "ITEM_RECEIVED", "REFUND_SENT")
                "DISPUTED" -> st in setOf("REFUND_DISPUTED", "EXCHANGE_DISPUTED")
                "CLOSED" -> st in setOf("COMPLETED", "REJECTED", "INSPECTION_FAILED")
                else -> true
            }
        }
    }

    Scaffold(
        containerColor = Color(0xFFF6F7FB),
        topBar = {
            Surface(color = Color.White, shadowElevation = 1.dp) {
                Column {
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
                            text = if (isAdmin) "Người dùng, đánh giá & đổi trả" else "Đánh giá & đổi trả",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 18.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        tabs.forEach { (code, label) ->
                            val isSel = activeTab == code
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSel) Color(0xFF111827) else Color(0xFFF3F4F6),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { activeTab = code }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (isSel) Color.White else Color(0xFF4B5563),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp,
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
        },
        modifier = modifier
    ) { paddingValues ->
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Color(0xFF111827))
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (activeTab) {
                    "USERS" -> {
                        if (!isAdmin) {
                            item {
                                Text("Tài khoản hỗ trợ viên không có quyền truy cập quản lý người dùng.", color = Color.Red)
                            }
                        } else if (users.isEmpty()) {
                            item {
                                Text("Chưa có người dùng nào trên hệ thống", color = Color.Gray)
                            }
                        } else {
                            items(users, key = { it.userId }) { u ->
                                val isBlocked = u.status.uppercase() == "BLOCKED"
                                val isSelf = u.userId == adminUid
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
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = u.fullName.ifBlank { "Người dùng SoleSense" },
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 15.sp,
                                                color = Color(0xFF111827),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (isBlocked) Color(0xFFFEE2E2) else Color(0xFFDCFCE7))
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = "${roleVietnameseLabel(u.role)} • ${if (isBlocked) "Đã khóa" else "Hoạt động"}",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (isBlocked) Color(0xFFDC2626) else Color(0xFF15803D),
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }

                                        Text(
                                            text = u.email.ifBlank { "Mã tài khoản: ${u.userId}" },
                                            fontSize = 12.5.sp,
                                            color = Color(0xFF6B7280),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        Spacer(modifier = Modifier.height(2.dp))

                                        val roleOptions = listOf(
                                            "CUSTOMER" to "Khách hàng",
                                            "SUPPORT" to "Hỗ trợ",
                                            "ADMIN" to "Quản trị"
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            roleOptions.forEach { (targetRole, roleLabel) ->
                                                val isCurrentRole = u.role.equals(targetRole, ignoreCase = true)
                                                val canAssign = OrderFlowRules.canChangeUserRole(
                                                    actorRole = effectiveRole,
                                                    actorUid = adminUid,
                                                    targetUid = u.userId,
                                                    targetNewRole = targetRole
                                                )
                                                OutlinedButton(
                                                    onClick = {
                                                        if (!isAdmin) return@OutlinedButton
                                                        if (!isCurrentRole && canAssign) {
                                                            pendingRoleChange = u to targetRole
                                                        }
                                                    },
                                                    enabled = isCurrentRole || canAssign,
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        containerColor = if (isCurrentRole) Color(0xFF111827) else Color.Transparent,
                                                        contentColor = if (isCurrentRole) Color.White else Color(0xFF374151),
                                                        disabledContainerColor = if (isCurrentRole) Color(0xFF111827) else Color(0xFFF9FAFB),
                                                        disabledContentColor = if (isCurrentRole) Color.White else Color(0xFF9CA3AF)
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(34.dp)
                                                ) {
                                                    Text(
                                                        text = roleLabel,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }

                                        if (OrderFlowRules.canToggleUserLock(effectiveRole, adminUid, u.userId)) {
                                            OutlinedButton(
                                                onClick = {
                                                    if (!isAdmin) return@OutlinedButton
                                                    pendingLockToggle = u
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isBlocked) Color(0xFF16A34A) else Color(0xFFDC2626)
                                                ),
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = if (isBlocked) Color(0xFF16A34A) else Color(0xFFDC2626)
                                                ),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(34.dp)
                                            ) {
                                                Text(
                                                    text = if (isBlocked) "Mở khóa tài khoản" else "Khóa tài khoản",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        } else if (isSelf) {
                                            Text(
                                                text = "Tài khoản quản trị viên đang đăng nhập (không thể tự khóa hoặc hạ quyền)",
                                                fontSize = 11.sp,
                                                color = Color(0xFF6B7280)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "REVIEWS" -> {
                        if (reviews.isEmpty()) {
                            item {
                                Text("Chưa có đánh giá sản phẩm nào", color = Color.Gray)
                            }
                        } else {
                            items(reviews, key = { it.reviewId }) { rev ->
                                val isHidden = rev.status.uppercase() == "HIDDEN"
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${rev.userName} • ★ ${rev.rating}/5",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 14.5.sp,
                                                color = Color(0xFF111827),
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (isHidden) Color(0xFFFEE2E2) else Color(0xFFDCFCE7))
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            ) {
                                                Text(
                                                    text = if (isHidden) "Đã ẩn" else "Hiển thị",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (isHidden) Color(0xFFDC2626) else Color(0xFF15803D),
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }

                                        val resolvedProductName = productNamesMap[rev.productId]
                                            ?.takeIf { it.isNotBlank() }
                                            ?: "Sản phẩm SoleSense"
                                        val variantSuffix = rev.variantInfo
                                            .trim()
                                            .takeIf { it.isNotBlank() }
                                            ?.let { " ($it)" }
                                            .orEmpty()
                                        Text(
                                            text = "Sản phẩm: $resolvedProductName$variantSuffix",
                                            fontSize = 11.5.sp,
                                            color = Color(0xFF6B7280)
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = rev.comment ?: "",
                                            fontSize = 13.sp,
                                            color = Color(0xFF111827)
                                        )

                                        if (rev.imageUrls.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(6.dp))
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(rev.imageUrls) { img ->
                                                    AsyncImage(
                                                        model = img,
                                                        contentDescription = "Ảnh đánh giá",
                                                        modifier = Modifier
                                                            .size(64.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(8.dp))
                                                            .clickable { zoomingImageUrl = img },
                                                        contentScale = ContentScale.Crop
                                                    )
                                                }
                                            }
                                        }

                                        if (!rev.storeReply.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = Color(0xFFF3F4F6),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "Phản hồi của cửa hàng: ${rev.storeReply}",
                                                    fontSize = 12.sp,
                                                    color = Color(0xFF374151),
                                                    modifier = Modifier.padding(8.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    replyingToReview = rev
                                                    storeReplyInput = rev.storeReply ?: "Cảm ơn bạn đã tin tưởng và ủng hộ SoleSense chính hãng!"
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                modifier = Modifier.heightIn(min = 32.dp)
                                            ) {
                                                Text(
                                                    text = "Phản hồi khách",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }

                                            OutlinedButton(
                                                onClick = {
                                                    val nextSt = if (isHidden) "APPROVED" else "HIDDEN"
                                                    scope.launch {
                                                        runCatching {
                                                            db.collection("reviews").document(rev.reviewId).update(
                                                                mapOf(
                                                                    "status" to nextSt,
                                                                    "updatedAt" to Timestamp.now()
                                                                )
                                                            ).await()
                                                            reviewRepository.recalculateProductRating(rev.productId)
                                                        }.onSuccess {
                                                            Toast.makeText(
                                                                context,
                                                                if (nextSt == "HIDDEN") "Đã ẩn đánh giá" else "Đã hiển thị lại đánh giá",
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                            loadAllOpsData()
                                                        }.onFailure { err ->
                                                            Toast.makeText(
                                                                context,
                                                                sanitizeOpsError(err.message, "Không thể cập nhật trạng thái đánh giá!"),
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                    }
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                modifier = Modifier.heightIn(min = 32.dp)
                                            ) {
                                                Text(
                                                    text = if (isHidden) "Hiện lại" else "Ẩn đánh giá",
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

                    "RETURNS" -> {
                        item {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(returnFilterOptions) { (code, label) ->
                                    val isSel = selectedReturnFilter == code
                                    val isUrgentDispute = code == "DISPUTED" && !isSel && returnRequests.any {
                                        it.status.uppercase() in setOf("REFUND_DISPUTED", "EXCHANGE_DISPUTED")
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = when {
                                            isSel -> Color(0xFF111827)
                                            isUrgentDispute -> Color(0xFFFEF2F2)
                                            else -> Color.White
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            when {
                                                isSel -> Color(0xFF111827)
                                                isUrgentDispute -> Color(0xFFDC2626)
                                                else -> Color(0xFFE5E7EB)
                                            }
                                        ),
                                        modifier = Modifier.clickable { selectedReturnFilter = code }
                                    ) {
                                        Text(
                                            text = label,
                                            color = when {
                                                isSel -> Color.White
                                                isUrgentDispute -> Color(0xFFDC2626)
                                                else -> Color(0xFF4B5563)
                                            },
                                            fontWeight = if (isSel || isUrgentDispute) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (filteredReturnRequests.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color.White,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (returnRequests.isEmpty()) {
                                            "Hiện chưa có yêu cầu đổi/trả hàng nào từ khách hàng."
                                        } else {
                                            "Không có yêu cầu nào khớp với bộ lọc đang chọn."
                                        },
                                        color = Color.Gray,
                                        modifier = Modifier.padding(20.dp)
                                    )
                                }
                            }
                        } else {
                            items(filteredReturnRequests, key = { it.returnId }) { req ->
                                val stUpper = req.status.trim().uppercase()
                                val isExchange = req.type.trim().uppercase() == "EXCHANGE"
                                val (statusText, statusBg, statusFg) = resolveReturnBadgeStyle(stUpper, req.type)
                                val displayCode = req.orderCode.ifBlank { req.orderId.take(10) }
                                val relatedOrder = ordersById[req.orderId]

                                val effectiveFault = remember(req.faultParty, req.type, req.reason) {
                                    req.faultParty.trim().takeIf { it.isNotBlank() }?.uppercase()
                                        ?: OrderFlowRules.resolveFaultParty(req.type, req.reason)
                                }
                                val isStoreFault = effectiveFault == "STORE_FAULT"

                                val effectiveBankName = req.refundBankName?.takeIf { it.isNotBlank() }
                                    ?: relatedOrder?.refundBankName?.takeIf { it.isNotBlank() }
                                val effectiveAccountNumber = req.refundAccountNumber?.takeIf { it.isNotBlank() }
                                    ?: relatedOrder?.refundAccountNumber?.takeIf { it.isNotBlank() }
                                val effectiveAccountHolder = req.refundAccountHolder?.takeIf { it.isNotBlank() }
                                    ?: relatedOrder?.refundAccountHolder?.takeIf { it.isNotBlank() }
                                val hasValidBank = OrderFlowRules.hasCompleteBankInfo(
                                    effectiveBankName,
                                    effectiveAccountNumber,
                                    effectiveAccountHolder
                                )

                                val effectiveProofUrl = req.refundProofUrl?.takeIf { it.isNotBlank() }
                                    ?: relatedOrder?.refundProofUrl?.takeIf { it.isNotBlank() }
                                val effectiveRefundAmt = if (req.refundAmount > 0.0) {
                                    req.refundAmount
                                } else {
                                    relatedOrder?.refundAmount?.takeIf { it > 0.0 } ?: 0.0
                                }
                                val latestReminderAt = listOfNotNull(
                                    req.lastBankReminderAt,
                                    relatedOrder?.lastBankReminderAt
                                ).maxByOrNull { it.seconds }
                                val nowSec = Timestamp.now().seconds
                                val canRemindBank = OrderFlowRules.canSendBankReminder(latestReminderAt, nowSec)
                                val missingBankSlaBadge = if (!isExchange && !hasValidBank &&
                                    stUpper !in setOf("REJECTED", "INSPECTION_FAILED", "COMPLETED")
                                ) {
                                    OrderFlowRules.getMissingBankSlaBadge(req.updatedAt, nowSec)
                                } else null
                                val isOver72hMissingBank = !isExchange && !hasValidBank &&
                                    (nowSec - req.updatedAt.seconds) >= 72L * 3600

                                val isDisputedCard = stUpper in setOf("REFUND_DISPUTED", "EXCHANGE_DISPUTED")

                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.White,
                                    border = BorderStroke(
                                        if (isDisputedCard) 1.5.dp else 1.dp,
                                        when {
                                            isDisputedCard -> Color(0xFFDC2626)
                                            stUpper == "AWAITING_BANK_INFO" -> Color(0xFFFDBA74)
                                            else -> Color(0xFFE5E7EB)
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        // Hàng 1: Mã đơn + Trạng thái chính
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Đơn #$displayCode",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 15.sp,
                                                color = Color(0xFF111827),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(statusBg)
                                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    text = statusText,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = statusFg,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }

                                        // Hàng 2: Nhãn loại (ĐỔI HÀNG vs TRẢ HÀNG HOÀN TIỀN), trách nhiệm, số lần gửi, giữ chỗ kho / SLA STK
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            // Nhãn loại
                                            OpsBadgePill(
                                                text = if (isExchange) "ĐỔI HÀNG" else "TRẢ HÀNG HOÀN TIỀN",
                                                bgColor = if (isExchange) Color(0xFFDBEAFE) else Color(0xFFFFEDD5),
                                                textColor = if (isExchange) Color(0xFF1D4ED8) else Color(0xFFC2410C)
                                            )

                                            // Nhãn trách nhiệm
                                            OpsBadgePill(
                                                text = if (isStoreFault) "Lỗi cửa hàng/NSX" else "Nhu cầu khách",
                                                bgColor = if (isStoreFault) Color(0xFFFEE2E2) else Color(0xFFF3F4F6),
                                                textColor = if (isStoreFault) Color(0xFFB91C1C) else Color(0xFF374151)
                                            )

                                            // Nhãn gửi bổ sung lần 2
                                            if (req.attemptCount > 1) {
                                                OpsBadgePill(
                                                    text = "Lần ${req.attemptCount} — Gửi bổ sung",
                                                    bgColor = Color(0xFFFEF3C7),
                                                    textColor = Color(0xFFB45309)
                                                )
                                            }

                                            // Nhãn giữ chỗ kho cho EXCHANGE
                                            if (isExchange && req.exchangeReserved) {
                                                OpsBadgePill(
                                                    text = "Đã giữ chỗ kho",
                                                    bgColor = Color(0xFFDCFCE7),
                                                    textColor = Color(0xFF15803D)
                                                )
                                            }

                                            // Nhãn phạm vi hoàn trả cho RETURN
                                            if (!isExchange) {
                                                OpsBadgePill(
                                                    text = if (req.isFullOrderReturn) "Trả toàn bộ đơn" else "Trả 1 phần đơn gộp",
                                                    bgColor = Color(0xFFF1F5F9),
                                                    textColor = Color(0xFF334155)
                                                )
                                            }

                                            // Nhãn SLA quá hạn thiếu STK
                                            if (missingBankSlaBadge != null) {
                                                val isCriticalSla = missingBankSlaBadge.contains("3 ngày")
                                                OpsBadgePill(
                                                    text = "⏱ $missingBankSlaBadge",
                                                    bgColor = if (isCriticalSla) Color(0xFFFEE2E2) else Color(0xFFFFEDD5),
                                                    textColor = if (isCriticalSla) Color(0xFFDC2626) else Color(0xFFC2410C)
                                                )
                                            }
                                        }

                                        if (req.productName.isNotBlank()) {
                                            Text(
                                                text = "Sản phẩm: ${req.productName} (SL: x${req.itemQuantity})",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF374151)
                                            )
                                        }

                                        Text(
                                            text = "Lý do: ${req.reason}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFF111827)
                                        )

                                        if (isExchange) {
                                            val oldVariantText = listOfNotNull(
                                                req.currentColor?.takeIf { it.isNotBlank() },
                                                req.currentSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
                                            ).joinToString(" / ").ifBlank { "Size ${req.currentSize ?: "?"}" }
                                            val newVariantText = listOfNotNull(
                                                req.requestedColor?.takeIf { it.isNotBlank() },
                                                req.requestedSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
                                            ).joinToString(" / ").ifBlank { "Size ${req.requestedSize ?: "?"}" }

                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = Color(0xFFEFF6FF),
                                                border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "Đổi biến thể: $oldVariantText → $newVariantText",
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFF1D4ED8)
                                                    )
                                                    req.exchangeReturnDeadlineAt?.let { deadlineTs ->
                                                        if (stUpper == "APPROVED") {
                                                            val isExpired = nowSec > deadlineTs.seconds
                                                            Text(
                                                                text = if (isExpired) {
                                                                    "⚠️ Đã quá hạn 7 ngày thu hồi đôi cũ (hạn: ${dateFormat.format(deadlineTs.toDate())})"
                                                                } else {
                                                                    "Hạn 7 ngày thu hồi đôi cũ: ${dateFormat.format(deadlineTs.toDate())}"
                                                                },
                                                                fontSize = 11.5.sp,
                                                                fontWeight = if (isExpired) FontWeight.ExtraBold else FontWeight.Medium,
                                                                color = if (isExpired) Color(0xFFDC2626) else Color(0xFF1E40AF)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = Color(0xFFFFF7ED),
                                                border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    if (effectiveRefundAmt > 0.0) {
                                                        Text(
                                                            text = "Số tiền hoàn: ${numFormat.format(effectiveRefundAmt.toLong())} ₫ (${if (req.isFullOrderReturn) "Trả toàn bộ đơn" else "Trả 1 phần đơn gộp"})",
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = Color(0xFFC2410C)
                                                        )
                                                    }
                                                    if (hasValidBank) {
                                                        Text(
                                                            text = "STK nhận hoàn: $effectiveBankName • $effectiveAccountNumber ($effectiveAccountHolder)",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = Color(0xFF7C2D12)
                                                        )
                                                    } else if (stUpper !in setOf("REJECTED", "INSPECTION_FAILED", "COMPLETED")) {
                                                        Text(
                                                            text = "⚠️ Khách hàng chưa cập nhật đầy đủ STK ngân hàng nhận hoàn tiền.",
                                                            fontSize = 11.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = Color(0xFF9A3412)
                                                        )
                                                    }
                                                    val bankErr = req.bankErrorNote?.takeIf { it.isNotBlank() }
                                                        ?: relatedOrder?.bankErrorNote?.takeIf { it.isNotBlank() }
                                                    if (!bankErr.isNullOrBlank()) {
                                                        Text(
                                                            text = "Lý do báo sửa STK gần nhất: $bankErr",
                                                            fontSize = 11.5.sp,
                                                            color = Color(0xFFDC2626)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        if (!req.description.isNullOrBlank() && req.description != req.reason) {
                                            Text(
                                                text = "Mô tả khách gửi: ${req.description}",
                                                fontSize = 12.sp,
                                                color = Color(0xFF4B5563)
                                            )
                                        }

                                        // Ảnh thực tế khách hàng đính kèm (chạm phóng to)
                                        if (req.imageUrls.isNotEmpty()) {
                                            Text(
                                                text = "Ảnh sản phẩm khách gửi (${req.imageUrls.size} ảnh — chạm để phóng to):",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF4B5563)
                                            )
                                            LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.padding(vertical = 2.dp)
                                            ) {
                                                items(req.imageUrls) { imgUrl ->
                                                    AsyncImage(
                                                        model = imgUrl,
                                                        contentDescription = "Ảnh minh chứng khách gửi",
                                                        modifier = Modifier
                                                            .size(66.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(10.dp))
                                                            .clickable { zoomingImageUrl = imgUrl },
                                                        contentScale = ContentScale.Crop
                                                    )
                                                }
                                            }
                                        }

                                        // Thông tin kiểm định vật lý tại kho (nếu đã kiểm định)
                                        val qcLabel = resolveQcOutcomeLabel(req.qcOutcome)
                                        if (qcLabel.isNotBlank() || req.warehouseQcImageUrls.isNotEmpty() || !req.warehouseQcNote.isNullOrBlank()) {
                                            val isQcFailed = req.qcOutcome.equals("FAILED", ignoreCase = true) || stUpper == "INSPECTION_FAILED"
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (isQcFailed) Color(0xFFFEF2F2) else Color(0xFFF0FDF4),
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isQcFailed) Color(0xFFFECACA) else Color(0xFFBBF7D0)
                                                ),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    if (qcLabel.isNotBlank()) {
                                                        Text(
                                                            text = "Kiểm định kho: $qcLabel",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (isQcFailed) Color(0xFFB91C1C) else Color(0xFF15803D)
                                                        )
                                                    }
                                                    if (!req.warehouseQcNote.isNullOrBlank()) {
                                                        Text(
                                                            text = "Ghi chú kho: ${req.warehouseQcNote}",
                                                            fontSize = 11.5.sp,
                                                            color = Color(0xFF374151)
                                                        )
                                                    }
                                                    if (req.warehouseQcImageUrls.isNotEmpty()) {
                                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            items(req.warehouseQcImageUrls) { qcUrl ->
                                                                AsyncImage(
                                                                    model = qcUrl,
                                                                    contentDescription = "Ảnh kiểm định tại kho",
                                                                    modifier = Modifier
                                                                        .size(62.dp)
                                                                        .clip(RoundedCornerShape(8.dp))
                                                                        .border(1.dp, Color(0xFFD1D5DB), RoundedCornerShape(8.dp))
                                                                        .clickable { zoomingImageUrl = qcUrl },
                                                                    contentScale = ContentScale.Crop
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        if (!req.adminNote.isNullOrBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (stUpper == "REJECTED") Color(0xFFFEF2F2) else Color(0xFFF3F4F6),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "Ghi chú cửa hàng: ${req.adminNote}",
                                                    fontSize = 12.sp,
                                                    color = if (stUpper == "REJECTED") Color(0xFFB91C1C) else Color(0xFF374151),
                                                    modifier = Modifier.padding(8.dp)
                                                )
                                            }
                                        }

                                        Text(
                                            text = "Gửi lúc: ${dateFormat.format(req.createdAt.toDate())}",
                                            fontSize = 11.sp,
                                            color = Color.Gray
                                        )

                                        // ==========================================================
                                        // CÁC NÚT THAO TÁC TỪNG BƯỚC THEO ĐÚNG STATE MACHINE & RBAC
                                        // ==========================================================
                                        when (stUpper) {
                                            "PENDING" -> {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Button(
                                                            onClick = { reviewingReturnPair = req to true },
                                                            enabled = !isMutatingOps,
                                                            shape = RoundedCornerShape(12.dp),
                                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .height(36.dp),
                                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                                        ) {
                                                            Text(
                                                                text = if (isExchange) "Duyệt đổi hàng" else "Duyệt trả hàng",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }

                                                        OutlinedButton(
                                                            onClick = { reviewingReturnPair = req to false },
                                                            enabled = !isMutatingOps,
                                                            shape = RoundedCornerShape(12.dp),
                                                            border = BorderStroke(1.dp, Color(0xFFDC2626)),
                                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .height(36.dp),
                                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                                        ) {
                                                            Text(
                                                                text = "Từ chối",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }

                                                    if (isExchange) {
                                                        OutlinedButton(
                                                            onClick = { convertingExchangePair = req to null },
                                                            enabled = !isMutatingOps,
                                                            shape = RoundedCornerShape(12.dp),
                                                            border = BorderStroke(1.dp, Color(0xFFEA580C)),
                                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFC2410C)),
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .height(35.dp),
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                                                        ) {
                                                            Text(
                                                                text = "Hết hàng → Chuyển sang trả hàng",
                                                                fontSize = 11.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            "APPROVED" -> {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    // Cổng kiểm định vật lý tại kho cho cả SUPPORT & ADMIN
                                                    Button(
                                                        onClick = { inspectingWarehouseReturn = req },
                                                        enabled = !isMutatingOps,
                                                        shape = RoundedCornerShape(12.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 38.dp)
                                                    ) {
                                                        Text(
                                                            text = "Kiểm định hàng hoàn tại kho",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }

                                                    // Bước 2 cho EXCHANGE: Hủy giữ chỗ quá hạn 7 ngày
                                                    if (isExchange) {
                                                        val isOverdue = req.exchangeReturnDeadlineAt != null &&
                                                            nowSec > req.exchangeReturnDeadlineAt.seconds
                                                        if (isOverdue) {
                                                            Button(
                                                                onClick = { cancellingExpiredExchange = req },
                                                                enabled = !isMutatingOps,
                                                                shape = RoundedCornerShape(12.dp),
                                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .heightIn(min = 36.dp)
                                                            ) {
                                                                Text(
                                                                    text = "Hủy quá hạn & giải phóng kho",
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    maxLines = 1,
                                                                    softWrap = false,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                            }
                                                        } else {
                                                            OutlinedButton(
                                                                onClick = { cancellingExpiredExchange = req },
                                                                enabled = !isMutatingOps,
                                                                shape = RoundedCornerShape(12.dp),
                                                                border = BorderStroke(1.dp, Color(0xFFDC2626)),
                                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .heightIn(min = 35.dp)
                                                            ) {
                                                                Text(
                                                                    text = "Hủy quá hạn & giải phóng kho",
                                                                    fontSize = 11.5.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    maxLines = 1,
                                                                    softWrap = false,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                            }
                                                        }
                                                    }

                                                    // Khi RETURN đang APPROVED nhưng chưa có STK: khóa hoàn tiền + cho phép nhắc sớm STK
                                                    if (!isExchange && !hasValidBank) {
                                                        MissingBankActionSection(
                                                            canRemindBank = canRemindBank,
                                                            isOver72hMissingBank = isOver72hMissingBank,
                                                            isBusy = isMutatingOps,
                                                            showLockedRefundButton = true,
                                                            onRemindClick = {
                                                                scope.launch {
                                                                    isMutatingOps = true
                                                                    val res = orderRepository.remindCustomerBankInfo(
                                                                        orderId = req.orderId,
                                                                        orderCode = req.orderCode,
                                                                        targetUserId = req.userId,
                                                                        returnId = req.returnId,
                                                                        staffName = sessionUser?.fullName?.ifBlank { "Chuyên viên SoleSense" }
                                                                            ?: "Chuyên viên SoleSense"
                                                                    )
                                                                    isMutatingOps = false
                                                                    res.onSuccess {
                                                                        Toast.makeText(
                                                                            context,
                                                                            "Đã gửi thông báo & tin nhắn nhắc khách bổ sung STK!",
                                                                            Toast.LENGTH_SHORT
                                                                        ).show()
                                                                        loadAllOpsData()
                                                                    }.onFailure { err ->
                                                                        Toast.makeText(
                                                                            context,
                                                                            sanitizeOpsError(err.message, "Không thể gửi lời nhắc lúc này!"),
                                                                            Toast.LENGTH_LONG
                                                                        ).show()
                                                                    }
                                                                }
                                                            },
                                                            onEscalateClick = { escalatingMissingBankReturn = req }
                                                        )
                                                    }
                                                }
                                            }

                                            "AWAITING_BANK_INFO" -> {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                MissingBankActionSection(
                                                    canRemindBank = canRemindBank,
                                                    isOver72hMissingBank = isOver72hMissingBank,
                                                    isBusy = isMutatingOps,
                                                    showLockedRefundButton = true,
                                                    onRemindClick = {
                                                        scope.launch {
                                                            isMutatingOps = true
                                                            val res = orderRepository.remindCustomerBankInfo(
                                                                orderId = req.orderId,
                                                                orderCode = req.orderCode,
                                                                targetUserId = req.userId,
                                                                returnId = req.returnId,
                                                                staffName = sessionUser?.fullName?.ifBlank { "Chuyên viên SoleSense" }
                                                                    ?: "Chuyên viên SoleSense"
                                                            )
                                                            isMutatingOps = false
                                                            res.onSuccess {
                                                                Toast.makeText(
                                                                    context,
                                                                    "Đã gửi thông báo & tin nhắn nhắc khách bổ sung STK!",
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                                loadAllOpsData()
                                                            }.onFailure { err ->
                                                                Toast.makeText(
                                                                    context,
                                                                    sanitizeOpsError(err.message, "Không thể gửi lời nhắc lúc này!"),
                                                                    Toast.LENGTH_LONG
                                                                ).show()
                                                            }
                                                        }
                                                    },
                                                    onEscalateClick = { escalatingMissingBankReturn = req }
                                                )
                                            }

                                            "INSPECTED_PASSED", "ITEM_RECEIVED", "READY_FOR_REFUND" -> {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                if (isExchange) {
                                                    Button(
                                                        onClick = { shippingExchangeReturn = req },
                                                        enabled = !isMutatingOps,
                                                        shape = RoundedCornerShape(12.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 38.dp)
                                                    ) {
                                                        Text(
                                                            text = "Xuất kho giao sản phẩm đổi",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                } else {
                                                    if (!hasValidBank) {
                                                        MissingBankActionSection(
                                                            canRemindBank = canRemindBank,
                                                            isOver72hMissingBank = isOver72hMissingBank,
                                                            isBusy = isMutatingOps,
                                                            showLockedRefundButton = true,
                                                            onRemindClick = {
                                                                scope.launch {
                                                                    isMutatingOps = true
                                                                    val res = orderRepository.remindCustomerBankInfo(
                                                                        orderId = req.orderId,
                                                                        orderCode = req.orderCode,
                                                                        targetUserId = req.userId,
                                                                        returnId = req.returnId,
                                                                        staffName = sessionUser?.fullName?.ifBlank { "Chuyên viên SoleSense" }
                                                                            ?: "Chuyên viên SoleSense"
                                                                    )
                                                                    isMutatingOps = false
                                                                    res.onSuccess {
                                                                        Toast.makeText(
                                                                            context,
                                                                            "Đã gửi thông báo & tin nhắn nhắc khách bổ sung STK!",
                                                                            Toast.LENGTH_SHORT
                                                                        ).show()
                                                                        loadAllOpsData()
                                                                    }.onFailure { err ->
                                                                        Toast.makeText(
                                                                            context,
                                                                            sanitizeOpsError(err.message, "Không thể gửi lời nhắc lúc này!"),
                                                                            Toast.LENGTH_LONG
                                                                        ).show()
                                                                    }
                                                                }
                                                            },
                                                            onEscalateClick = { escalatingMissingBankReturn = req }
                                                        )
                                                    } else if (isAdmin) {
                                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            Button(
                                                                onClick = { refundingReturnRequest = req },
                                                                enabled = !isMutatingOps,
                                                                shape = RoundedCornerShape(12.dp),
                                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .heightIn(min = 38.dp)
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
                                                                onClick = { reportingInvalidBankReturn = req },
                                                                enabled = !isMutatingOps,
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
                                                    } else {
                                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            Surface(
                                                                shape = RoundedCornerShape(10.dp),
                                                                color = Color(0xFFFFF7ED),
                                                                border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                                                                modifier = Modifier.fillMaxWidth()
                                                            ) {
                                                                Text(
                                                                    text = "🔒 Chỉ quản trị viên (ADMIN) mới có quyền xác nhận chuyển khoản hoàn tiền",
                                                                    fontSize = 12.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = Color(0xFFC2410C),
                                                                    modifier = Modifier.padding(10.dp)
                                                                )
                                                            }
                                                            OutlinedButton(
                                                                onClick = { reportingInvalidBankReturn = req },
                                                                enabled = !isMutatingOps,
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

                                            "EXCHANGE_SHIPPING" -> {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Surface(
                                                        shape = RoundedCornerShape(10.dp),
                                                        color = Color(0xFFF0F9FF),
                                                        border = BorderStroke(1.dp, Color(0xFFBAE6FD)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(10.dp),
                                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                                        ) {
                                                            Text(
                                                                text = "Đang chờ khách hàng xác nhận nhận sản phẩm đổi",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFF0369A1)
                                                            )
                                                            req.exchangeAutoConfirmAt?.let { autoTs ->
                                                                Text(
                                                                    text = "Tự động hoàn tất sau 5 ngày: ${dateFormat.format(autoTs.toDate())}",
                                                                    fontSize = 11.5.sp,
                                                                    color = Color(0xFF075985)
                                                                )
                                                            }
                                                        }
                                                    }
                                                    OutlinedButton(
                                                        onClick = { completingExchangeReturn = req },
                                                        enabled = !isMutatingOps,
                                                        shape = RoundedCornerShape(12.dp),
                                                        border = BorderStroke(1.dp, Color(0xFF16A34A)),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF15803D)),
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 36.dp)
                                                    ) {
                                                        Text(
                                                            text = "Hỗ trợ xác nhận hoàn tất đổi hàng",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }

                                            "EXCHANGE_DISPUTED" -> {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Surface(
                                                        shape = RoundedCornerShape(10.dp),
                                                        color = Color(0xFFFEF2F2),
                                                        border = BorderStroke(1.2.dp, Color(0xFFDC2626)),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(10.dp),
                                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                                        ) {
                                                            Text(
                                                                text = "⚠️ Khiếu nại sản phẩm đổi từ khách hàng",
                                                                fontSize = 12.5.sp,
                                                                fontWeight = FontWeight.ExtraBold,
                                                                color = Color(0xFFB91C1C)
                                                            )
                                                            Text(
                                                                text = "Lý do: ${req.disputeReason?.takeIf { it.isNotBlank() } ?: "Khách phản hồi về sản phẩm đổi mới"}",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = Color(0xFF991B1B)
                                                            )
                                                            if (!req.disputeNote.isNullOrBlank()) {
                                                                Text(
                                                                    text = "Chi tiết: ${req.disputeNote}",
                                                                    fontSize = 12.sp,
                                                                    color = Color(0xFF7F1D1D)
                                                                )
                                                            }
                                                        }
                                                    }

                                                    Button(
                                                        onClick = { resolvingExchangeDispute = req },
                                                        enabled = !isMutatingOps,
                                                        shape = RoundedCornerShape(12.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 38.dp)
                                                    ) {
                                                        Text(
                                                            text = "Đã giải quyết • Hoàn tất đổi hàng",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }

                                            "REFUND_SENT" -> {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = Color(0xFFF0F9FF),
                                                    border = BorderStroke(1.dp, Color(0xFFBAE6FD)),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(10.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = "Đang chờ khách hàng xác nhận đã nhận tiền",
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = Color(0xFF0369A1)
                                                        )
                                                        (req.refundAutoConfirmAt ?: relatedOrder?.refundAutoConfirmAt)?.let { autoTs ->
                                                            Text(
                                                                text = "Hạn tự động hoàn tất 72h: ${dateFormat.format(autoTs.toDate())}",
                                                                fontSize = 11.5.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = Color(0xFF075985)
                                                            )
                                                        }
                                                        val txRef = req.refundTransactionRef?.takeIf { it.isNotBlank() }
                                                            ?: relatedOrder?.refundTransactionRef?.takeIf { it.isNotBlank() }
                                                        if (!txRef.isNullOrBlank()) {
                                                            Text(
                                                                text = "Mã giao dịch: $txRef",
                                                                fontSize = 11.5.sp,
                                                                color = Color(0xFF334155)
                                                            )
                                                        }
                                                        if (!effectiveProofUrl.isNullOrBlank()) {
                                                            AsyncImage(
                                                                model = effectiveProofUrl,
                                                                contentDescription = "Biên lai hoàn tiền",
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .height(140.dp)
                                                                    .clip(RoundedCornerShape(10.dp))
                                                                    .border(1.dp, Color(0xFFBAE6FD), RoundedCornerShape(10.dp))
                                                                    .clickable { zoomingImageUrl = effectiveProofUrl },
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

                                            "REFUND_DISPUTED" -> {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                                                text = "⚠️ Khiếu nại khoản hoàn tiền cần đối soát",
                                                                fontSize = 12.5.sp,
                                                                fontWeight = FontWeight.ExtraBold,
                                                                color = Color(0xFFB91C1C)
                                                            )
                                                            val dReason = req.disputeReason?.takeIf { it.isNotBlank() }
                                                                ?: relatedOrder?.refundDisputeReason?.takeIf { it.isNotBlank() }
                                                                ?: "Khách báo chưa nhận được tiền hoàn"
                                                            Text(
                                                                text = "Lý do: $dReason",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = Color(0xFF991B1B)
                                                            )
                                                            val dNote = req.disputeNote?.takeIf { it.isNotBlank() }
                                                                ?: relatedOrder?.refundDisputeNote?.takeIf { it.isNotBlank() }
                                                            if (!dNote.isNullOrBlank()) {
                                                                Text(
                                                                    text = "Ghi chú khách: $dNote",
                                                                    fontSize = 12.sp,
                                                                    color = Color(0xFF7F1D1D)
                                                                )
                                                            }
                                                            if (!effectiveProofUrl.isNullOrBlank()) {
                                                                AsyncImage(
                                                                    model = effectiveProofUrl,
                                                                    contentDescription = "Biên lai hoàn tiền hiện có",
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .height(130.dp)
                                                                        .clip(RoundedCornerShape(8.dp))
                                                                        .border(1.dp, Color(0xFFFECACA), RoundedCornerShape(8.dp))
                                                                        .clickable { zoomingImageUrl = effectiveProofUrl },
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

                                                    if (!hasValidBank) {
                                                        MissingBankActionSection(
                                                            canRemindBank = canRemindBank,
                                                            isOver72hMissingBank = isOver72hMissingBank,
                                                            isBusy = isMutatingOps,
                                                            showLockedRefundButton = true,
                                                            onRemindClick = {
                                                                scope.launch {
                                                                    isMutatingOps = true
                                                                    val res = orderRepository.remindCustomerBankInfo(
                                                                        orderId = req.orderId,
                                                                        orderCode = req.orderCode,
                                                                        targetUserId = req.userId,
                                                                        returnId = req.returnId,
                                                                        staffName = sessionUser?.fullName?.ifBlank { "Chuyên viên SoleSense" }
                                                                            ?: "Chuyên viên SoleSense"
                                                                    )
                                                                    isMutatingOps = false
                                                                    res.onSuccess {
                                                                        Toast.makeText(
                                                                            context,
                                                                            "Đã gửi thông báo nhắc khách bổ sung STK!",
                                                                            Toast.LENGTH_SHORT
                                                                        ).show()
                                                                        loadAllOpsData()
                                                                    }.onFailure { err ->
                                                                        Toast.makeText(
                                                                            context,
                                                                            sanitizeOpsError(err.message, "Không thể gửi lời nhắc lúc này!"),
                                                                            Toast.LENGTH_LONG
                                                                        ).show()
                                                                    }
                                                                }
                                                            },
                                                            onEscalateClick = { escalatingMissingBankReturn = req }
                                                        )
                                                    } else if (isAdmin) {
                                                        Button(
                                                            onClick = { refundingReturnRequest = req },
                                                            enabled = !isMutatingOps,
                                                            shape = RoundedCornerShape(12.dp),
                                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .heightIn(min = 38.dp)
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
                                                            onClick = { reportingInvalidBankReturn = req },
                                                            enabled = !isMutatingOps,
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
                                                    } else {
                                                        Surface(
                                                            shape = RoundedCornerShape(10.dp),
                                                            color = Color(0xFFFFF7ED),
                                                            border = BorderStroke(1.dp, Color(0xFFFED7AA)),
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            Text(
                                                                text = "🔒 Chỉ quản trị viên (ADMIN) mới có quyền cập nhật biên lai chuyển khoản hoàn tiền",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFFC2410C),
                                                                modifier = Modifier.padding(10.dp)
                                                            )
                                                        }
                                                        OutlinedButton(
                                                            onClick = { reportingInvalidBankReturn = req },
                                                            enabled = !isMutatingOps,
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
                                            }

                                            "COMPLETED" -> {
                                                if (!isExchange) {
                                                    val txRef = req.refundTransactionRef?.takeIf { it.isNotBlank() }
                                                        ?: relatedOrder?.refundTransactionRef?.takeIf { it.isNotBlank() }
                                                    Text(
                                                        text = buildString {
                                                            append("✓ Đã hoàn tất hoàn tiền")
                                                            if (!txRef.isNullOrBlank()) append(" • Mã GD: $txRef")
                                                        },
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFF15803D)
                                                    )
                                                    if (!effectiveProofUrl.isNullOrBlank()) {
                                                        AsyncImage(
                                                            model = effectiveProofUrl,
                                                            contentDescription = "Biên lai hoàn tiền",
                                                            modifier = Modifier
                                                                .size(72.dp)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(10.dp))
                                                                .clickable { zoomingImageUrl = effectiveProofUrl },
                                                            contentScale = ContentScale.Crop
                                                        )
                                                    }
                                                } else {
                                                    Text(
                                                        text = "✓ Đã hoàn tất đổi sản phẩm",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFF15803D)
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
    }

    // =========================================================================
    // HỘP THOẠI ĐỔI QUYỀN NGƯỜI DÙNG (CHỈ ADMIN)
    // =========================================================================
    if (pendingRoleChange != null && isAdmin) {
        val (targetUser, nextRole) = pendingRoleChange!!
        AlertDialog(
            onDismissRequest = { pendingRoleChange = null },
            containerColor = Color.White,
            title = {
                Text("Xác nhận thay đổi vai trò?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Text(
                    text = "Bạn có chắc chắn muốn chuyển tài khoản \"${targetUser.fullName.ifBlank { targetUser.email }}\" sang vai trò ${roleVietnameseLabel(nextRole).lowercase()} ($nextRole)?",
                    fontSize = 13.5.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isAdmin || !OrderFlowRules.canChangeUserRole(effectiveRole, adminUid, targetUser.userId, nextRole)) {
                            pendingRoleChange = null
                            return@Button
                        }
                        val capturedUser = targetUser
                        val capturedRole = nextRole
                        pendingRoleChange = null
                        scope.launch {
                            try {
                                db.collection("users").document(capturedUser.userId).update(
                                    mapOf(
                                        "role" to capturedRole,
                                        "updatedAt" to Timestamp.now()
                                    )
                                ).await()
                                Toast.makeText(
                                    context,
                                    "Đã cập nhật quyền ${roleVietnameseLabel(capturedRole).lowercase()} cho ${capturedUser.fullName}!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                loadAllOpsData()
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(e.message, "Không thể thay đổi vai trò tài khoản lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827))
                ) {
                    Text("Xác nhận", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRoleChange = null }) {
                    Text("Hủy")
                }
            }
        )
    }

    // =========================================================================
    // HỘP THOẠI KHÓA / MỞ KHÓA TÀI KHOẢN (CHỈ ADMIN)
    // =========================================================================
    if (pendingLockToggle != null && isAdmin) {
        val targetUser = pendingLockToggle!!
        val currentlyBlocked = targetUser.status.uppercase() == "BLOCKED"
        AlertDialog(
            onDismissRequest = { pendingLockToggle = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = if (currentlyBlocked) "Xác nhận mở khóa tài khoản?" else "Xác nhận khóa tài khoản?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Text(
                    text = if (currentlyBlocked) {
                        "Cho phép tài khoản \"${targetUser.fullName.ifBlank { targetUser.email }}\" đăng nhập và mua sắm trở lại?"
                    } else {
                        "Tài khoản \"${targetUser.fullName.ifBlank { targetUser.email }}\" sẽ bị đăng xuất ngay lập tức và không thể đặt hàng cho đến khi được mở khóa."
                    },
                    fontSize = 13.5.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isAdmin || !OrderFlowRules.canToggleUserLock(effectiveRole, adminUid, targetUser.userId)) {
                            pendingLockToggle = null
                            return@Button
                        }
                        val nextStatus = if (currentlyBlocked) "ACTIVE" else "BLOCKED"
                        pendingLockToggle = null
                        scope.launch {
                            try {
                                db.collection("users").document(targetUser.userId).update(
                                    mapOf(
                                        "status" to nextStatus,
                                        "updatedAt" to Timestamp.now()
                                    )
                                ).await()
                                Toast.makeText(
                                    context,
                                    if (nextStatus == "BLOCKED") "Đã khóa tài khoản ${targetUser.fullName}" else "Đã mở khóa tài khoản ${targetUser.fullName}",
                                    Toast.LENGTH_SHORT
                                ).show()
                                loadAllOpsData()
                            } catch (e: Exception) {
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(e.message, "Không thể cập nhật trạng thái tài khoản!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (currentlyBlocked) Color(0xFF16A34A) else Color(0xFFDC2626)
                    )
                ) {
                    Text(if (currentlyBlocked) "Mở khóa" else "Khóa tài khoản", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLockToggle = null }) {
                    Text("Hủy")
                }
            }
        )
    }

    // =========================================================================
    // BƯỚC 1: HỘP THOẠI DUYỆT / TỪ CHỐI TÁCH BIỆT ĐỔI HÀNG vs TRẢ HÀNG
    // =========================================================================
    if (reviewingReturnPair != null) {
        val (req, isApprove) = reviewingReturnPair!!
        val isExchange = req.type.trim().uppercase() == "EXCHANGE"
        var noteInput by remember(req.returnId, isApprove) {
            mutableStateOf(
                if (isApprove) {
                    if (isExchange) {
                        val colorPart = req.requestedColor?.trim()?.takeIf { it.isNotBlank() }
                        val sizePart = "Size ${req.requestedSize ?: ""}".trim()
                        val targetLabel = if (colorPart != null) "$colorPart/$sizePart" else sizePart
                        "Cửa hàng đã duyệt yêu cầu đổi sang $targetLabel và đã giữ sẵn sản phẩm cho bạn. Vui lòng đóng gói đôi cũ gửi về kho trong vòng 7 ngày."
                    } else {
                        "Cửa hàng đã duyệt yêu cầu trả hàng hoàn tiền. Vui lòng cập nhật số tài khoản ngân hàng nhận hoàn tiền ngay trên đơn hàng và đóng gói sản phẩm chờ thu hồi."
                    }
                } else {
                    ""
                }
            )
        }

        val dialogTitle = when {
            isApprove && isExchange -> "Duyệt yêu cầu đổi hàng"
            isApprove && !isExchange -> "Duyệt yêu cầu trả hàng"
            !isApprove && isExchange -> "Từ chối yêu cầu đổi hàng"
            else -> "Từ chối yêu cầu trả hàng"
        }

        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) reviewingReturnPair = null },
            containerColor = Color.White,
            title = {
                Text(text = dialogTitle, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when {
                            isApprove && isExchange ->
                                "Hệ thống sẽ tạm giữ tồn kho biến thể đổi mới và đặt hạn 7 ngày để khách gửi sản phẩm cũ về kho kiểm định."
                            isApprove && !isExchange ->
                                "Đơn hàng sẽ chuyển sang trạng thái đã duyệt trả hàng và gửi thông báo mời khách bổ sung STK ngân hàng nhận hoàn tiền."
                            else ->
                                "Đơn hàng sẽ quay về mục hoàn thành của khách kèm thông báo lý do từ chối cụ thể."
                        },
                        fontSize = 13.sp,
                        color = Color(0xFF4B5563)
                    )
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text(if (isApprove) "Ghi chú hướng dẫn khách *" else "Lý do từ chối cụ thể *") },
                        placeholder = {
                            if (!isApprove) Text("VD: Sản phẩm đã qua sử dụng ngoài trời, mòn đế hoặc mất tem mác...")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanNote = noteInput.trim()
                        scope.launch {
                            isMutatingOps = true
                            val res = orderRepository.reviewReturnRequestWithTransaction(
                                returnId = req.returnId,
                                orderId = req.orderId,
                                approve = isApprove,
                                adminNote = cleanNote,
                                staffId = adminUid
                            )
                            isMutatingOps = false
                            res.onSuccess {
                                notificationRepository.notifyReturnRequestReviewed(
                                    returnId = req.returnId,
                                    targetUserId = req.userId,
                                    orderId = req.orderId,
                                    type = req.type,
                                    status = if (isApprove) "APPROVED" else "REJECTED",
                                    adminNote = cleanNote,
                                    orderCode = req.orderCode
                                )
                                reviewingReturnPair = null
                                Toast.makeText(
                                    context,
                                    if (isApprove) "Đã duyệt yêu cầu thành công!" else "Đã từ chối yêu cầu!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                val rawMsg = err.message.orEmpty()
                                if (rawMsg.startsWith("OUT_OF_STOCK:")) {
                                    val detail = rawMsg.removePrefix("OUT_OF_STOCK:").trim()
                                    reviewingReturnPair = null
                                    convertingExchangePair = req to detail
                                } else {
                                    Toast.makeText(
                                        context,
                                        sanitizeOpsError(rawMsg, "Không thể xử lý yêu cầu lúc này. Vui lòng thử lại!"),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    },
                    enabled = !isMutatingOps && noteInput.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isApprove) Color(0xFF16A34A) else Color(0xFFDC2626)
                    )
                ) {
                    Text(if (isApprove) "Xác nhận duyệt" else "Xác nhận từ chối", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { reviewingReturnPair = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // =========================================================================
    // BƯỚC 1B: HẾT HÀNG BIẾN THỂ ĐỔI -> CHUYỂN SANG TRẢ HÀNG HOÀN TIỀN
    // =========================================================================
    if (convertingExchangePair != null) {
        val (req, outOfStockDetail) = convertingExchangePair!!
        var convertNoteInput by remember(req.returnId) {
            mutableStateOf(
                "Biến thể màu/size bạn chọn hiện đã hết hàng trong kho. Cửa hàng đã chuyển yêu cầu sang trả hàng hoàn tiền và duyệt ngay — vui lòng mở chi tiết đơn để cung cấp số tài khoản nhận hoàn tiền."
            )
        }

        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) convertingExchangePair = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = if (!outOfStockDetail.isNullOrBlank()) {
                        "Biến thể đổi đã hết hàng"
                    } else {
                        "Chuyển yêu cầu đổi sang trả hàng hoàn tiền?"
                    },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    color = Color(0xFFC2410C)
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!outOfStockDetail.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFFFF7ED),
                            border = BorderStroke(1.dp, Color(0xFFF97316)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "⚠️ $outOfStockDetail",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFC2410C),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    Text(
                        text = "Yêu cầu sẽ được chuyển sang trả hàng hoàn tiền ở trạng thái đã duyệt, tự động tính số tiền hoàn và gửi thông báo mời khách nhập STK ngân hàng.",
                        fontSize = 13.sp,
                        color = Color(0xFF374151)
                    )
                    OutlinedTextField(
                        value = convertNoteInput,
                        onValueChange = { convertNoteInput = it },
                        label = { Text("Ghi chú gửi khách hàng *") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanNote = convertNoteInput.trim()
                        scope.launch {
                            isMutatingOps = true
                            val res = orderRepository.convertExchangeToReturnWithTransaction(
                                returnId = req.returnId,
                                orderId = req.orderId,
                                staffNote = cleanNote,
                                staffId = adminUid
                            )
                            isMutatingOps = false
                            res.onSuccess {
                                notificationRepository.notifyReturnStepUpdated(
                                    returnId = req.returnId,
                                    targetUserId = req.userId,
                                    orderId = req.orderId,
                                    orderCode = req.orderCode,
                                    type = "RETURN",
                                    stepStatus = "EXCHANGE_CONVERTED_TO_RETURN",
                                    note = cleanNote
                                )
                                convertingExchangePair = null
                                Toast.makeText(
                                    context,
                                    "Đã chuyển sang trả hàng hoàn tiền và thông báo cho khách!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(err.message, "Không thể chuyển đổi yêu cầu lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isMutatingOps && convertNoteInput.trim().isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C))
                ) {
                    Text(
                        text = "Chuyển sang trả hàng",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { convertingExchangePair = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // =========================================================================
    // BƯỚC 2: HỦY GIỮ CHỖ QUÁ HẠN 7 NGÀY CHO YÊU CẦU ĐỔI HÀNG
    // =========================================================================
    if (cancellingExpiredExchange != null) {
        val req = cancellingExpiredExchange!!
        val isPastDeadline = req.exchangeReturnDeadlineAt != null &&
            Timestamp.now().seconds > req.exchangeReturnDeadlineAt.seconds
        var cancelReasonInput by remember(req.returnId) {
            mutableStateOf("Quá thời hạn 7 ngày khách hàng chưa gửi sản phẩm cũ về kho để đổi hàng.")
        }

        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) cancellingExpiredExchange = null },
            containerColor = Color.White,
            title = {
                Text("Hủy đổi hàng quá hạn & giải phóng kho?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isPastDeadline && req.exchangeReturnDeadlineAt != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFFEF3C7),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Lưu ý: Hạn 7 ngày thu hồi của yêu cầu này là ${dateFormat.format(req.exchangeReturnDeadlineAt.toDate())}. Hãy chắc chắn khách đã xác nhận không gửi hàng trước khi hủy sớm.",
                                fontSize = 12.sp,
                                color = Color(0xFFB45309),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    Text(
                        text = "Tồn kho biến thể đổi mới đã giữ chỗ sẽ được cộng trả lại kho bán và đơn hàng quay về trạng thái đã giao.",
                        fontSize = 13.sp,
                        color = Color(0xFF374151)
                    )
                    OutlinedTextField(
                        value = cancelReasonInput,
                        onValueChange = { cancelReasonInput = it },
                        label = { Text("Lý do hủy giữ chỗ *") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanReason = cancelReasonInput.trim()
                        scope.launch {
                            isMutatingOps = true
                            val res = orderRepository.cancelExpiredExchangeWithTransaction(
                                returnId = req.returnId,
                                orderId = req.orderId,
                                reason = cleanReason,
                                staffId = adminUid
                            )
                            isMutatingOps = false
                            res.onSuccess {
                                notificationRepository.notifyReturnStepUpdated(
                                    returnId = req.returnId,
                                    targetUserId = req.userId,
                                    orderId = req.orderId,
                                    orderCode = req.orderCode,
                                    type = "EXCHANGE",
                                    stepStatus = "EXCHANGE_EXPIRED",
                                    note = cleanReason
                                )
                                cancellingExpiredExchange = null
                                Toast.makeText(
                                    context,
                                    "Đã hủy yêu cầu đổi quá hạn & giải phóng kho!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(err.message, "Không thể hủy yêu cầu đổi lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isMutatingOps && cancelReasonInput.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Xác nhận hủy & mở kho", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { cancellingExpiredExchange = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // =========================================================================
    // BƯỚC 3: CỔNG KIỂM ĐỊNH VẬT LÝ TẠI KHO (WAREHOUSE QC DIALOG — 3 KẾT QUẢ)
    // =========================================================================
    if (inspectingWarehouseReturn != null) {
        val req = inspectingWarehouseReturn!!
        var selectedOutcome by remember(req.returnId) { mutableStateOf("PASSED_RESTOCK") }
        var qcNoteInput by remember(req.returnId) { mutableStateOf("") }
        var qcImageUrls by remember(req.returnId) { mutableStateOf<List<String>>(emptyList()) }
        var isUploadingQcImages by remember(req.returnId) { mutableStateOf(false) }
        var qcUploadError by remember(req.returnId) { mutableStateOf<String?>(null) }
        var showConfirmQcStep by remember(req.returnId) { mutableStateOf(false) }

        val qcImagesPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetMultipleContents()
        ) { uris: List<Uri> ->
            if (uris.isNotEmpty()) {
                scope.launch {
                    isUploadingQcImages = true
                    qcUploadError = null
                    val newlyUploaded = mutableListOf<String>()
                    var failedAny = false
                    for (uri in uris.take(6)) {
                        val upRes = CloudinaryHelper.uploadImageUri(
                            context = context,
                            imageUri = uri,
                            filePrefix = "warehouse_qc"
                        )
                        upRes.fold(
                            onSuccess = { url -> newlyUploaded.add(url) },
                            onFailure = { failedAny = true }
                        )
                    }
                    if (newlyUploaded.isNotEmpty()) {
                        qcImageUrls = (qcImageUrls + newlyUploaded).distinct()
                    }
                    if (failedAny) {
                        qcUploadError = "Không thể tải một số ảnh lên hệ thống. Vui lòng kiểm tra kết nối mạng và thử lại!"
                    }
                    isUploadingQcImages = false
                }
            }
        }

        val isFailSelected = selectedOutcome == "FAILED"
        val isQcFormValid = !isUploadingQcImages && (
            !isFailSelected || (
                qcNoteInput.trim().isNotEmpty() &&
                    qcImageUrls.size >= OrderFlowRules.MIN_QC_FAIL_IMAGES
                )
            )

        val qcOptions = remember {
            listOf(
                Triple(
                    "PASSED_RESTOCK",
                    "Đạt — Nguyên vẹn (nhập lại kho bán)",
                    "Sản phẩm sạch mới, nguyên tem hộp; tự động cộng lại tồn kho bán hàng."
                ),
                Triple(
                    "PASSED_DEFECTIVE",
                    "Đạt — Lỗi NSX / hư hỏng (nhập kho lỗi, không bán lại)",
                    "Xác nhận lỗi kỹ thuật; ghi nhận kho lỗi và không cộng vào tồn kho bán."
                ),
                Triple(
                    "FAILED",
                    "Không đạt kiểm định (mang bẩn / mòn đế / sai hàng)",
                    "Từ chối đổi/trả, hoàn lại giày cho khách (bắt buộc nhập lý do & tối thiểu 2 ảnh)."
                )
            )
        }

        if (showConfirmQcStep) {
            AlertDialog(
                onDismissRequest = { if (!isMutatingOps) showConfirmQcStep = false },
                containerColor = Color.White,
                title = {
                    Text("Xác nhận kết quả kiểm định kho?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Đơn #${req.orderCode.ifBlank { req.orderId.take(8) }} • ${req.productName}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = Color(0xFF111827)
                        )
                        Text(
                            text = "• Kết quả: ${resolveQcOutcomeLabel(selectedOutcome)}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isFailSelected) Color(0xFFDC2626) else Color(0xFF15803D)
                        )
                        if (qcNoteInput.trim().isNotBlank()) {
                            Text(
                                text = "• Ghi chú kho: ${qcNoteInput.trim()}",
                                fontSize = 12.5.sp,
                                color = Color(0xFF374151)
                            )
                        }
                        if (qcImageUrls.isNotEmpty()) {
                            Text(
                                text = "• Ảnh kiểm định đính kèm: ${qcImageUrls.size} ảnh",
                                fontSize = 12.5.sp,
                                color = Color(0xFF4B5563)
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            scope.launch {
                                isMutatingOps = true
                                val res = orderRepository.inspectReturnedItemWithTransaction(
                                    returnId = req.returnId,
                                    orderId = req.orderId,
                                    qcOutcome = selectedOutcome,
                                    qcNote = qcNoteInput.trim(),
                                    qcImageUrls = qcImageUrls,
                                    staffId = adminUid
                                )
                                isMutatingOps = false
                                res.onSuccess { nextStatus ->
                                    notificationRepository.notifyReturnStepUpdated(
                                        returnId = req.returnId,
                                        targetUserId = req.userId,
                                        orderId = req.orderId,
                                        orderCode = req.orderCode,
                                        type = req.type,
                                        stepStatus = nextStatus,
                                        note = qcNoteInput.trim(),
                                        refundAmount = req.refundAmount
                                    )
                                    showConfirmQcStep = false
                                    inspectingWarehouseReturn = null
                                    val toastMsg = when (nextStatus) {
                                        "INSPECTION_FAILED" -> "Đã lưu kết quả không đạt kiểm định & thông báo cho khách!"
                                        "AWAITING_BANK_INFO" -> "Đạt kiểm định! Đã nhắc khách bổ sung STK nhận hoàn tiền."
                                        "READY_FOR_REFUND" -> "Đạt kiểm định! Đơn đã sẵn sàng để quản trị viên hoàn tiền."
                                        else -> "Đạt kiểm định! Sẵn sàng xuất kho giao sản phẩm đổi."
                                    }
                                    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                                    loadAllOpsData()
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        sanitizeOpsError(err.message, "Không thể lưu kết quả kiểm định lúc này!"),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        enabled = !isMutatingOps,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isFailSelected) Color(0xFFDC2626) else Color(0xFF4F46E5)
                        )
                    ) {
                        Text(if (isMutatingOps) "Đang lưu..." else "Đồng ý lưu kết quả", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showConfirmQcStep = false }, enabled = !isMutatingOps) {
                        Text("Quay lại")
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { if (!isMutatingOps && !isUploadingQcImages) inspectingWarehouseReturn = null },
                containerColor = Color.White,
                title = {
                    Text("Kiểm định hàng hoàn tại kho", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Đơn #${req.orderCode.ifBlank { req.orderId.take(8) }} • ${req.productName} (SL: x${req.itemQuantity})",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF374151)
                        )

                        qcOptions.forEach { (code, title, desc) ->
                            val isSelected = selectedOutcome == code
                            val isFailCode = code == "FAILED"
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = when {
                                    isSelected && isFailCode -> Color(0xFFFEF2F2)
                                    isSelected -> Color(0xFFEEF2FF)
                                    else -> Color(0xFFF9FAFB)
                                },
                                border = BorderStroke(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    when {
                                        isSelected && isFailCode -> Color(0xFFDC2626)
                                        isSelected -> Color(0xFF4F46E5)
                                        else -> Color(0xFFE5E7EB)
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedOutcome = code }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = { selectedOutcome = code }
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = title,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isFailCode && isSelected) Color(0xFFB91C1C) else Color(0xFF111827)
                                        )
                                        Text(
                                            text = desc,
                                            fontSize = 11.5.sp,
                                            color = Color(0xFF4B5563),
                                            lineHeight = 15.sp
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = qcNoteInput,
                            onValueChange = { qcNoteInput = it },
                            label = {
                                Text(
                                    if (isFailSelected) "Lý do không đạt kiểm định *"
                                    else "Ghi chú kiểm định kho (tùy chọn)"
                                )
                            },
                            placeholder = {
                                Text(
                                    if (isFailSelected) "VD: Đế giày bị mòn và bám bẩn nặng, mất tem mác gốc..."
                                    else "VD: Đã kiểm tra hộp, tem mác và đế giày đạt tiêu chuẩn"
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Khu vực tải ảnh chụp thực tế tại kho
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (isFailSelected) {
                                    "Ảnh chụp lúc khui kiện tại kho * (tối thiểu 2 ảnh — đã có ${qcImageUrls.size}/2):"
                                } else {
                                    "Ảnh chụp kiểm định tại kho (tùy chọn — đã có ${qcImageUrls.size} ảnh):"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isFailSelected && qcImageUrls.size < 2) Color(0xFFDC2626) else Color(0xFF374151)
                            )

                            if (qcImageUrls.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(qcImageUrls) { url ->
                                        Box(modifier = Modifier.size(76.dp)) {
                                            AsyncImage(
                                                model = url,
                                                contentDescription = "Ảnh kiểm định kho",
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .border(1.dp, Color(0xFFD1D5DB), RoundedCornerShape(10.dp))
                                                    .clickable { zoomingImageUrl = url },
                                                contentScale = ContentScale.Crop
                                            )
                                            IconButton(
                                                onClick = { qcImageUrls = qcImageUrls.filterNot { it == url } },
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(3.dp)
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xCC111827))
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Xóa ảnh",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (isUploadingQcImages) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color(0xFF4F46E5)
                                    )
                                    Text(
                                        text = "Đang tải ảnh kiểm định lên...",
                                        fontSize = 12.sp,
                                        color = Color(0xFF4F46E5),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            if (!qcUploadError.isNullOrBlank()) {
                                Text(
                                    text = qcUploadError!!,
                                    fontSize = 11.5.sp,
                                    color = Color(0xFFDC2626)
                                )
                            }

                            OutlinedButton(
                                onClick = { qcImagesPicker.launch("image/*") },
                                enabled = !isUploadingQcImages && !isMutatingOps,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Chọn ảnh kiểm định từ máy",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showConfirmQcStep = true },
                        enabled = isQcFormValid && !isMutatingOps,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isFailSelected) Color(0xFFDC2626) else Color(0xFF4F46E5)
                        )
                    ) {
                        Text("Tiếp tục xác nhận", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { inspectingWarehouseReturn = null },
                        enabled = !isMutatingOps && !isUploadingQcImages
                    ) {
                        Text("Đóng")
                    }
                }
            )
        }
    }

    // =========================================================================
    // BƯỚC 4A.1 (EXCHANGE): XUẤT KHO GIAO SẢN PHẨM ĐỔI
    // =========================================================================
    if (shippingExchangeReturn != null) {
        val req = shippingExchangeReturn!!
        val targetVariant = listOfNotNull(
            req.requestedColor?.takeIf { it.isNotBlank() },
            req.requestedSize?.takeIf { it.isNotBlank() }?.let { "Size $it" }
        ).joinToString(" / ").ifBlank { "Size ${req.requestedSize ?: "mới"}" }

        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) shippingExchangeReturn = null },
            containerColor = Color.White,
            title = {
                Text("Xuất kho giao sản phẩm đổi?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Text(
                    text = if (req.exchangeReserved) {
                        "Đôi mới ($targetVariant, SL: x${req.itemQuantity}) đã được giữ chỗ kho từ bước duyệt nên không trừ kho lần hai. Hệ thống sẽ ghi nhận xuất kho giao sản phẩm đổi và đặt hạn tự động hoàn tất sau 5 ngày."
                    } else {
                        "Hệ thống sẽ trừ tồn kho $targetVariant (SL: x${req.itemQuantity}), ghi nhận xuất kho đổi hàng và chuyển sang trạng thái đang giao sản phẩm đổi (tự động hoàn tất sau 5 ngày)."
                    },
                    fontSize = 13.5.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isMutatingOps = true
                            val res = orderRepository.shipExchangeReplacementWithTransaction(
                                returnId = req.returnId,
                                orderId = req.orderId,
                                requestedVariantId = req.requestedVariantId,
                                staffId = adminUid
                            )
                            isMutatingOps = false
                            res.onSuccess {
                                notificationRepository.notifyReturnStepUpdated(
                                    returnId = req.returnId,
                                    targetUserId = req.userId,
                                    orderId = req.orderId,
                                    orderCode = req.orderCode,
                                    type = req.type,
                                    stepStatus = "EXCHANGE_SHIPPING"
                                )
                                shippingExchangeReturn = null
                                Toast.makeText(context, "Đã xuất kho giao sản phẩm đổi!", Toast.LENGTH_SHORT).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(err.message, "Không thể xuất kho sản phẩm đổi lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isMutatingOps,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                ) {
                    Text("Xác nhận xuất kho", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { shippingExchangeReturn = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // =========================================================================
    // BƯỚC 4A.2 (EXCHANGE): HỖ TRỢ XÁC NHẬN HOÀN TẤT ĐỔI HÀNG
    // =========================================================================
    if (completingExchangeReturn != null) {
        val req = completingExchangeReturn!!
        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) completingExchangeReturn = null },
            containerColor = Color.White,
            title = {
                Text("Hoàn tất đổi sản phẩm?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Text(
                    text = "Xác nhận khách hàng đã nhận đúng sản phẩm đổi mới và khép lại yêu cầu đổi hàng này?",
                    fontSize = 13.5.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isMutatingOps = true
                            val res = orderRepository.completeExchangeWithTransaction(
                                returnId = req.returnId,
                                orderId = req.orderId
                            )
                            isMutatingOps = false
                            res.onSuccess {
                                notificationRepository.notifyReturnStepUpdated(
                                    returnId = req.returnId,
                                    targetUserId = req.userId,
                                    orderId = req.orderId,
                                    orderCode = req.orderCode,
                                    type = req.type,
                                    stepStatus = "COMPLETED"
                                )
                                completingExchangeReturn = null
                                Toast.makeText(context, "Đã hoàn tất quy trình đổi hàng!", Toast.LENGTH_SHORT).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(err.message, "Không thể hoàn tất yêu cầu đổi lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isMutatingOps,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Text("Xác nhận hoàn tất", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { completingExchangeReturn = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // =========================================================================
    // BƯỚC 4A.3 (EXCHANGE_DISPUTED): ĐÃ GIẢI QUYẾT XONG KHIẾU NẠI ĐỔI HÀNG
    // =========================================================================
    if (resolvingExchangeDispute != null) {
        val req = resolvingExchangeDispute!!
        var resolutionNote by remember(req.returnId) {
            mutableStateOf("Đã hỗ trợ giải quyết phản hồi và hoàn tất đổi sản phẩm cùng khách hàng.")
        }

        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) resolvingExchangeDispute = null },
            containerColor = Color.White,
            title = {
                Text("Đóng khiếu nại & hoàn tất đổi hàng?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Xác nhận bạn đã trao đổi và giải quyết dứt điểm khúc mắc sản phẩm đổi với khách hàng trên đơn #${req.orderCode.ifBlank { req.orderId.take(8) }}?",
                        fontSize = 13.sp,
                        color = Color(0xFF374151)
                    )
                    OutlinedTextField(
                        value = resolutionNote,
                        onValueChange = { resolutionNote = it },
                        label = { Text("Ghi chú kết quả xử lý *") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanNote = resolutionNote.trim()
                        scope.launch {
                            isMutatingOps = true
                            val res = orderRepository.resolveExchangeDisputeWithTransaction(
                                returnId = req.returnId,
                                orderId = req.orderId,
                                staffNote = cleanNote
                            )
                            isMutatingOps = false
                            res.onSuccess {
                                notificationRepository.notifyReturnStepUpdated(
                                    returnId = req.returnId,
                                    targetUserId = req.userId,
                                    orderId = req.orderId,
                                    orderCode = req.orderCode,
                                    type = "EXCHANGE",
                                    stepStatus = "COMPLETED",
                                    note = cleanNote
                                )
                                resolvingExchangeDispute = null
                                Toast.makeText(context, "Đã giải quyết khiếu nại & hoàn tất đổi hàng!", Toast.LENGTH_SHORT).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(err.message, "Không thể cập nhật trạng thái lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isMutatingOps && resolutionNote.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Text("Xác nhận hoàn tất", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { resolvingExchangeDispute = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // =========================================================================
    // BƯỚC 4B.1 (RETURN - CHỈ ADMIN): CHUYỂN KHOẢN HOÀN TIỀN + ĐÍNH BIÊN LAI BẮT BUỘC
    // =========================================================================
    if (refundingReturnRequest != null && isAdmin) {
        val req = refundingReturnRequest!!
        val relatedOrder = ordersById[req.orderId]
        val effectiveBankName = req.refundBankName?.takeIf { it.isNotBlank() }
            ?: relatedOrder?.refundBankName?.takeIf { it.isNotBlank() }
        val effectiveAccountNumber = req.refundAccountNumber?.takeIf { it.isNotBlank() }
            ?: relatedOrder?.refundAccountNumber?.takeIf { it.isNotBlank() }
        val effectiveAccountHolder = req.refundAccountHolder?.takeIf { it.isNotBlank() }
            ?: relatedOrder?.refundAccountHolder?.takeIf { it.isNotBlank() }
        val hasValidBank = OrderFlowRules.hasCompleteBankInfo(
            effectiveBankName,
            effectiveAccountNumber,
            effectiveAccountHolder
        )
        val refundAmt = if (req.refundAmount > 0.0) {
            req.refundAmount
        } else {
            relatedOrder?.refundAmount?.takeIf { it > 0.0 } ?: relatedOrder?.totalAmount ?: 0.0
        }

        val proofImageState = rememberDualModeImageState(key = req.returnId)
        var txRefInput by remember(req.returnId) { mutableStateOf("") }
        var confirmStep by remember(req.returnId) { mutableStateOf(false) }

        val proofError = proofImageState.validateBeforeConfirm(required = true)
        val isDisputeUpdate = req.status.equals("REFUND_DISPUTED", ignoreCase = true)

        if (confirmStep) {
            AlertDialog(
                onDismissRequest = { if (!isMutatingOps) confirmStep = false },
                containerColor = Color.White,
                title = {
                    Text("Xác nhận chuyển khoản hoàn tiền?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Bạn xác nhận đã chuyển khoản ${numFormat.format(refundAmt.toLong())} ₫ cho đơn #${req.orderCode.ifBlank { req.orderId.take(8) }}?",
                            fontSize = 13.5.sp,
                            color = Color(0xFF111827),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "• Thụ hưởng: $effectiveBankName — $effectiveAccountNumber ($effectiveAccountHolder)",
                            fontSize = 12.5.sp,
                            color = Color(0xFF374151)
                        )
                        Text(
                            text = "• Mã giao dịch: ${txRefInput.trim().ifBlank { "Không nhập (đối chiếu qua biên lai)" }}",
                            fontSize = 12.5.sp,
                            color = Color(0xFF374151)
                        )
                        Text(
                            text = "• Biên lai: ${proofImageState.describeSourceForConfirmation()}",
                            fontSize = 12.5.sp,
                            color = Color(0xFF374151)
                        )
                        Text(
                            text = "Sau khi gửi, khách hàng sẽ nhận được ảnh biên lai để xác nhận nhận tiền (tự động hoàn tất sau 72 giờ nếu không có khiếu nại).",
                            fontSize = 12.sp,
                            color = Color(0xFF4B5563)
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (!isAdmin) return@Button
                            scope.launch {
                                isMutatingOps = true
                                val resolvedProof = proofImageState.resolveFinalImageUrl(
                                    context = context,
                                    filePrefix = "return_refund_proof"
                                )
                                val proofUrl = resolvedProof.getOrNull()?.trim().orEmpty()
                                if (resolvedProof.isFailure || proofUrl.isBlank()) {
                                    isMutatingOps = false
                                    Toast.makeText(
                                        context,
                                        sanitizeOpsError(
                                            resolvedProof.exceptionOrNull()?.message,
                                            "Không thể tải ảnh biên lai lên. Vui lòng kiểm tra kết nối mạng và thử lại!"
                                        ),
                                        Toast.LENGTH_LONG
                                    ).show()
                                    return@launch
                                }

                                val res = orderRepository.sendReturnRefundWithTransaction(
                                    returnId = req.returnId,
                                    orderId = req.orderId,
                                    adminUid = adminUid,
                                    proofImageUrl = proofUrl,
                                    transactionRef = txRefInput.trim(),
                                    expectedBankName = effectiveBankName.orEmpty(),
                                    expectedAccountNumber = effectiveAccountNumber.orEmpty()
                                )
                                isMutatingOps = false
                                res.onSuccess {
                                    notificationRepository.notifyReturnStepUpdated(
                                        returnId = req.returnId,
                                        targetUserId = req.userId,
                                        orderId = req.orderId,
                                        orderCode = req.orderCode,
                                        type = "RETURN",
                                        stepStatus = "REFUND_SENT",
                                        refundAmount = refundAmt,
                                        transactionRef = txRefInput.trim().ifBlank { null },
                                        proofImageUrl = proofUrl
                                    )
                                    confirmStep = false
                                    refundingReturnRequest = null
                                    Toast.makeText(
                                        context,
                                        "Đã gửi biên lai hoàn tiền cho khách hàng!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    loadAllOpsData()
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        sanitizeOpsError(err.message, "Không thể xác nhận hoàn tiền lúc này!"),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        enabled = !isMutatingOps,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                    ) {
                        Text(if (isMutatingOps) "Đang lưu..." else "Đồng ý & gửi biên lai", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmStep = false }, enabled = !isMutatingOps) {
                        Text("Quay lại")
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { if (!isMutatingOps && !proofImageState.isUploading) refundingReturnRequest = null },
                containerColor = Color.White,
                title = {
                    Text(
                        text = if (isDisputeUpdate) "Cập nhật biên lai hoàn tiền bổ sung" else "Xác nhận chuyển khoản hoàn tiền",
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
                        if (!hasValidBank) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFFFFF7ED),
                                border = BorderStroke(1.5.dp, Color(0xFFF97316)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "⚠️ Khách hàng chưa cung cấp STK ngân hàng hợp lệ. Không thể hoàn tiền lúc này.",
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
                                    Text("Ngân hàng: $effectiveBankName", fontSize = 12.5.sp, color = Color(0xFF111827))
                                    Text(
                                        text = "STK thụ hưởng: $effectiveAccountNumber",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF111827)
                                    )
                                    Text("Chủ tài khoản: $effectiveAccountHolder", fontSize = 12.5.sp, color = Color(0xFF111827))

                                    Spacer(modifier = Modifier.height(4.dp))
                                    RefundQuickCopyChips(
                                        accountNumber = effectiveAccountNumber.orEmpty(),
                                        refundAmountLong = refundAmt.toLong(),
                                        orderCode = req.orderCode.ifBlank { req.orderId.take(8) }
                                    )
                                }
                            }

                            DualModeImagePicker(
                                state = proofImageState,
                                label = "Ảnh biên lai chuyển khoản *",
                                filePrefix = "return_refund_proof",
                                helperText = "Bắt buộc đính kèm ảnh chụp màn hình giao dịch chuyển khoản thành công",
                                enabled = !isMutatingOps
                            )

                            OutlinedTextField(
                                value = txRefInput,
                                onValueChange = { txRefInput = it },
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
                        onClick = { confirmStep = true },
                        enabled = hasValidBank && proofError == null && !isMutatingOps && !proofImageState.isUploading,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C))
                    ) {
                        Text("Tiếp tục xác nhận", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { refundingReturnRequest = null },
                        enabled = !isMutatingOps && !proofImageState.isUploading
                    ) {
                        Text("Đóng")
                    }
                }
            )
        }
    }

    // =========================================================================
    // BƯỚC 4B.2: BÁO SAI STK / MỞ KHÓA CHO KHÁCH SỬA STK
    // =========================================================================
    if (reportingInvalidBankReturn != null) {
        val req = reportingInvalidBankReturn!!
        val presetReasons = remember {
            listOf(
                "Tên chủ tài khoản không khớp trên ngân hàng",
                "Số tài khoản thụ hưởng không tồn tại hoặc tạm khóa",
                "Ngân hàng từ chối lệnh chuyển khoản hoàn tiền"
            )
        }
        var reasonInput by remember(req.returnId) { mutableStateOf(presetReasons.first()) }

        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) reportingInvalidBankReturn = null },
            containerColor = Color.White,
            title = {
                Text("Báo sai STK & mở khóa cho khách nhập lại", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Hệ thống sẽ mở khóa biểu mẫu ngân hàng trên đơn #${req.orderCode.ifBlank { req.orderId.take(8) }} và gửi thông báo để khách kiểm tra, cập nhật lại STK chính xác.",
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
                            isMutatingOps = true
                            val res = orderRepository.reportInvalidRefundBankInfo(
                                orderId = req.orderId,
                                returnId = req.returnId,
                                reason = cleanReason,
                                staffId = adminUid
                            )
                            isMutatingOps = false
                            res.onSuccess {
                                reportingInvalidBankReturn = null
                                Toast.makeText(
                                    context,
                                    "Đã mở khóa & thông báo khách cập nhật lại STK!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(err.message, "Không thể gửi thông báo sửa STK lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isMutatingOps && reasonInput.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Xác nhận gửi & mở khóa", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { reportingInvalidBankReturn = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // =========================================================================
    // BƯỚC 4B.3: TẠO PHIẾU CSKH ƯU TIÊN CAO KHI QUÁ 3 NGÀY CHƯA CÓ STK
    // =========================================================================
    if (escalatingMissingBankReturn != null) {
        val req = escalatingMissingBankReturn!!
        val relatedOrder = ordersById[req.orderId]
        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) escalatingMissingBankReturn = null },
            containerColor = Color.White,
            title = {
                Text("Tạo phiếu CSKH ưu tiên cao?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Text(
                    text = "Đơn #${req.orderCode.ifBlank { req.orderId.take(8) }} đã quá 3 ngày chờ bổ sung STK. Hệ thống sẽ tạo phiếu hỗ trợ ưu tiên cao và mở tin nhắn tại phòng chat CSKH để chuyên viên liên hệ trực tiếp với khách hàng.",
                    fontSize = 13.sp,
                    color = Color(0xFF374151)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isMutatingOps = true
                            val res = orderRepository.createBankEscalationSupportTicket(
                                orderId = req.orderId,
                                orderCode = req.orderCode,
                                targetUserId = req.userId,
                                customerName = relatedOrder?.receiverName.orEmpty().ifBlank { "Khách hàng" },
                                receiverPhone = relatedOrder?.receiverPhone.orEmpty()
                            )
                            isMutatingOps = false
                            res.onSuccess {
                                escalatingMissingBankReturn = null
                                Toast.makeText(
                                    context,
                                    "Đã tạo phiếu CSKH ưu tiên cao cho đơn #${req.orderCode}!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(err.message, "Không thể tạo phiếu hỗ trợ lúc này!"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = !isMutatingOps,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Tạo phiếu ngay", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { escalatingMissingBankReturn = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // =========================================================================
    // HỘP THOẠI PHẢN HỒI ĐÁNH GIÁ SẢN PHẨM
    // =========================================================================
    if (replyingToReview != null) {
        val targetRev = replyingToReview!!
        AlertDialog(
            onDismissRequest = { replyingToReview = null },
            containerColor = Color.White,
            title = {
                Text("Phản hồi đánh giá của ${targetRev.userName}", fontWeight = FontWeight.ExtraBold, fontSize = 16.5.sp)
            },
            text = {
                OutlinedTextField(
                    value = storeReplyInput,
                    onValueChange = { storeReplyInput = it },
                    label = { Text("Nội dung phản hồi từ SoleSense") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val cleanReply = storeReplyInput.trim()
                            runCatching {
                                db.collection("reviews").document(targetRev.reviewId).update(
                                    mapOf(
                                        "storeReply" to cleanReply,
                                        "updatedAt" to Timestamp.now()
                                    )
                                ).await()
                            }.onSuccess {
                                if (cleanReply.isNotBlank()) {
                                    notificationRepository.notifyStoreRepliedToReview(
                                        reviewId = targetRev.reviewId,
                                        targetUserId = targetRev.userId,
                                        productId = targetRev.productId,
                                        storeReply = cleanReply
                                    )
                                }
                                Toast.makeText(context, "Đã lưu phản hồi cửa hàng!", Toast.LENGTH_SHORT).show()
                                replyingToReview = null
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    sanitizeOpsError(err.message, "Không thể lưu phản hồi lúc này!"),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827))
                ) {
                    Text("Gửi phản hồi", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { replyingToReview = null }) {
                    Text("Đóng")
                }
            }
        )
    }

    zoomingImageUrl?.let { url ->
        ZoomableImageDialog(
            imageUrl = url,
            onDismiss = { zoomingImageUrl = null },
            contentDescription = "Xem ảnh phóng to"
        )
    }
}

@Composable
private fun OpsBadgePill(
    text: String,
    bgColor: Color,
    textColor: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bgColor)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun MissingBankActionSection(
    canRemindBank: Boolean,
    isOver72hMissingBank: Boolean,
    isBusy: Boolean,
    showLockedRefundButton: Boolean,
    onRemindClick: () -> Unit,
    onEscalateClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xFFFFF7ED),
            border = BorderStroke(1.2.dp, Color(0xFFF97316)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Khách hàng chưa cung cấp STK ngân hàng. Không thể hoàn tiền cho tới khi có STK hợp lệ.",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFC2410C),
                modifier = Modifier.padding(10.dp)
            )
        }

        if (showLockedRefundButton) {
            Button(
                onClick = {},
                enabled = false,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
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
        }

        OutlinedButton(
            onClick = onRemindClick,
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
                .heightIn(min = 36.dp)
        ) {
            Text(
                text = if (canRemindBank) {
                    "🔔 Nhắc khách bổ sung STK"
                } else {
                    "Đã nhắc gần đây (chờ đủ 6 giờ)"
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isOver72hMissingBank) {
            Button(
                onClick = onEscalateClick,
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
            ) {
                Text(
                    text = "Tạo phiếu CSKH ưu tiên cao",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
