package com.example.solesense.ui.admin.ops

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
import com.example.solesense.model.support.ReturnRequest
import com.example.solesense.model.support.Review
import com.example.solesense.model.user.User
import com.example.solesense.model.user.toSafeUser
import com.example.solesense.repository.NotificationRepository
import com.example.solesense.repository.OrderFlowRules
import com.example.solesense.repository.OrderRepository
import com.example.solesense.ui.components.ZoomableImageDialog
import com.example.solesense.utils.CloudinaryHelper
import com.example.solesense.utils.UserSessionManager
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Locale

private fun resolveReturnBadgeStyle(status: String): Triple<String, Color, Color> {
    return when (status.uppercase()) {
        "PENDING" -> Triple("Chờ duyệt", Color(0xFFFEF3C7), Color(0xFFB45309))
        "APPROVED" -> Triple("Đã duyệt • Chờ nhận hoàn", Color(0xFFE0F2FE), Color(0xFF0369A1))
        "ITEM_RECEIVED" -> Triple("Kho đã nhận hàng", Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "EXCHANGE_SHIPPING" -> Triple("Đang giao hàng đổi", Color(0xFFE0F2FE), Color(0xFF0284C7))
        "COMPLETED" -> Triple("Đã hoàn tất", Color(0xFFDCFCE7), Color(0xFF15803D))
        "REJECTED" -> Triple("Đã từ chối", Color(0xFFFEE2E2), Color(0xFFDC2626))
        else -> Triple(status, Color(0xFFF3F4F6), Color(0xFF374151))
    }
}

private fun roleVietnameseLabel(role: String): String {
    return when (role.uppercase()) {
        "ADMIN" -> "Quản trị"
        "SUPPORT" -> "Hỗ trợ"
        else -> "Khách hàng"
    }
}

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
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    val numFormat = remember { NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }

    // [Ảnh 9] Kiểm tra kép phân quyền RBAC: kết hợp cả tham số truyền vào lẫn phiên UserSessionManager thực tế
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

    var users by remember { mutableStateOf<List<User>>(emptyList()) }
    var reviews by remember { mutableStateOf<List<Review>>(emptyList()) }
    var returnRequests by remember { mutableStateOf<List<ReturnRequest>>(emptyList()) }
    var productNamesMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var zoomingImageUrl by remember { mutableStateOf<String?>(null) }

    var replyingToReview by remember { mutableStateOf<Review?>(null) }
    var storeReplyInput by remember { mutableStateOf("") }

    // State xác nhận RBAC User (ADMIN only)
    var pendingRoleChange by remember { mutableStateOf<Pair<User, String>?>(null) }
    var pendingLockToggle by remember { mutableStateOf<User?>(null) }

    // State hộp thoại từng bước xử lý Đổi / Trả hàng (Ảnh 13)
    var reviewingReturnPair by remember { mutableStateOf<Pair<ReturnRequest, Boolean>?>(null) } // req, isApprove
    var receivingWarehouseReturn by remember { mutableStateOf<ReturnRequest?>(null) }
    var shippingExchangeReturn by remember { mutableStateOf<ReturnRequest?>(null) }
    var completingExchangeReturn by remember { mutableStateOf<ReturnRequest?>(null) }
    var refundingReturnRequest by remember { mutableStateOf<ReturnRequest?>(null) }
    var isMutatingOps by remember { mutableStateOf(false) }

    fun loadAllOpsData() {
        scope.launch {
            isLoading = true
            try {
                // [Ảnh 9] SUPPORT tuyệt đối KHÔNG truy vấn collection("users")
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
                returnRequests = retSnap.documents.mapNotNull { doc ->
                    doc.toObject(ReturnRequest::class.java)?.copy(returnId = doc.id)
                }.sortedByDescending { it.createdAt.seconds }
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi tải dữ liệu: ${e.message}", Toast.LENGTH_SHORT).show()
            }
            isLoading = false
        }
    }

    LaunchedEffect(isAdmin) {
        loadAllOpsData()
    }

    val tabs = remember(isAdmin, users.size, reviews.size, returnRequests.size) {
        if (isAdmin) {
            listOf(
                "USERS" to "Người dùng (${users.size})",
                "REVIEWS" to "Đánh giá (${reviews.size})",
                "RETURNS" to "Đổi / Trả (${returnRequests.size})"
            )
        } else {
            listOf(
                "REVIEWS" to "Đánh giá (${reviews.size})",
                "RETURNS" to "Đổi / Trả (${returnRequests.size})"
            )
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
                            text = if (isAdmin) "Người dùng, Đánh giá & Đổi trả" else "Đánh giá & Đổi trả",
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
                                        fontSize = 12.sp,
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
                                Text("Tài khoản Hỗ trợ viên không có quyền truy cập quản lý người dùng.", color = Color.Red)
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
                                        // [Ảnh 9] Hàng 1: Tên người dùng + Badge vai trò/trạng thái không bao giờ xuống dòng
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

                                        // [Ảnh 9] Hàng 2: Email trên 1 dòng riêng biệt
                                        Text(
                                            text = u.email.ifBlank { "UID: ${u.userId}" },
                                            fontSize = 12.5.sp,
                                            color = Color(0xFF6B7280),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        Spacer(modifier = Modifier.height(2.dp))

                                        // [Ảnh 9] Hàng 3: 3 nút phân quyền tiếng Việt cân đối, chữ luôn trên 1 dòng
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

                                        // [Ảnh 9] Hàng 4: Nút Khóa / Mở khóa nằm riêng 1 dòng (chặn tự khóa tài khoản của chính Admin)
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
                                                text = "Tài khoản Quản trị viên đang đăng nhập (Không thể tự khóa hoặc hạ quyền)",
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
                                                    text = if (isHidden) "ĐÃ ẨN" else "HIỂN THỊ",
                                                    fontSize = 10.sp,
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
                                                    text = "Phản hồi của Shop: ${rev.storeReply}",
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
                                                    storeReplyInput = rev.storeReply ?: "Cảm ơn bạn đã tin tưởng và ủng hộ SoleSense Chính Hãng!"
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                modifier = Modifier.height(32.dp)
                                            ) {
                                                Text("Phản hồi khách", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                            }

                                            OutlinedButton(
                                                onClick = {
                                                    val nextSt = if (isHidden) "APPROVED" else "HIDDEN"
                                                    scope.launch {
                                                        db.collection("reviews").document(rev.reviewId).update(
                                                            mapOf(
                                                                "status" to nextSt,
                                                                "updatedAt" to Timestamp.now()
                                                            )
                                                        ).await()
                                                        Toast.makeText(
                                                            context,
                                                            if (nextSt == "HIDDEN") "Đã ẩn đánh giá" else "Đã hiển thị lại đánh giá",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                        loadAllOpsData()
                                                    }
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                modifier = Modifier.height(32.dp)
                                            ) {
                                                Text(
                                                    text = if (isHidden) "Hiện lại" else "Ẩn đánh giá",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "RETURNS" -> {
                        if (returnRequests.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color.White,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Hiện chưa có yêu cầu Đổi / Trả hàng nào từ khách hàng.",
                                        color = Color.Gray,
                                        modifier = Modifier.padding(20.dp)
                                    )
                                }
                            }
                        } else {
                            items(returnRequests, key = { it.returnId }) { req ->
                                val stUpper = req.status.uppercase()
                                val isExchange = req.type.uppercase() == "EXCHANGE"
                                val (statusText, statusBg, statusFg) = resolveReturnBadgeStyle(stUpper)
                                val displayCode = req.orderCode.ifBlank { req.orderId.take(10) }

                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (isExchange) "ĐỔI SIZE (#$displayCode)" else "TRẢ HÀNG (#$displayCode)",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 14.sp,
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
                                            Text(
                                                text = "Đổi từ Cỡ ${req.currentSize ?: "?"} → Cỡ ${req.requestedSize ?: "?"}",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF0284C7)
                                            )
                                        } else {
                                            if (req.refundAmount > 0.0) {
                                                Text(
                                                    text = "Số tiền hoàn dự kiến: ${numFormat.format(req.refundAmount.toLong())} ₫",
                                                    fontSize = 12.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFFC2410C)
                                                )
                                            }
                                            if (!req.refundAccountNumber.isNullOrBlank()) {
                                                Text(
                                                    text = "STK khách nhận hoàn: ${req.refundBankName} • ${req.refundAccountNumber} (${req.refundAccountHolder})",
                                                    fontSize = 12.sp,
                                                    color = Color(0xFF374151)
                                                )
                                            }
                                        }

                                        if (!req.description.isNullOrBlank() && req.description != req.reason) {
                                            Text(
                                                text = "Mô tả: ${req.description}",
                                                fontSize = 12.sp,
                                                color = Color(0xFF4B5563)
                                            )
                                        }

                                        if (req.imageUrls.isNotEmpty()) {
                                            LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.padding(vertical = 2.dp)
                                            ) {
                                                items(req.imageUrls) { imgUrl ->
                                                    AsyncImage(
                                                        model = imgUrl,
                                                        contentDescription = "Ảnh minh chứng đổi trả",
                                                        modifier = Modifier
                                                            .size(64.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .border(1.dp, Color(0xFFE5E7EB), RoundedCornerShape(10.dp))
                                                            .clickable { zoomingImageUrl = imgUrl },
                                                        contentScale = ContentScale.Crop
                                                    )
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

                                        if (stUpper == "COMPLETED" && !isExchange && !req.refundTransactionRef.isNullOrBlank()) {
                                            Text(
                                                text = "✓ Đã hoàn tiền • Mã GD: ${req.refundTransactionRef}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF15803D)
                                            )
                                        }

                                        Text(
                                            text = "Gửi lúc: ${dateFormat.format(req.createdAt.toDate())}",
                                            fontSize = 11.sp,
                                            color = Color.Gray
                                        )

                                        // [Ảnh 13] Các nút thao tác từng bước rõ ràng theo đúng State Machine & RBAC
                                        when (stUpper) {
                                            "PENDING" -> {
                                                Spacer(modifier = Modifier.height(4.dp))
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
                                                        Text("Duyệt yêu cầu", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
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
                                                        Text("Từ chối", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                                                    }
                                                }
                                            }

                                            "APPROVED" -> {
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Button(
                                                    onClick = { receivingWarehouseReturn = req },
                                                    enabled = !isMutatingOps,
                                                    shape = RoundedCornerShape(12.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(38.dp)
                                                ) {
                                                    Text(
                                                        text = "Xác nhận kho đã nhận hàng hoàn",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }

                                            "ITEM_RECEIVED" -> {
                                                Spacer(modifier = Modifier.height(4.dp))
                                                if (isExchange) {
                                                    Button(
                                                        onClick = { shippingExchangeReturn = req },
                                                        enabled = !isMutatingOps,
                                                        shape = RoundedCornerShape(12.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(38.dp)
                                                    ) {
                                                        Text(
                                                            text = "Xuất kho & Gửi sản phẩm đổi mới",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                    }
                                                } else {
                                                    if (isAdmin) {
                                                        Button(
                                                            onClick = { refundingReturnRequest = req },
                                                            enabled = !isMutatingOps,
                                                            shape = RoundedCornerShape(12.dp),
                                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .height(38.dp)
                                                        ) {
                                                            Text(
                                                                text = "Xác nhận đã hoàn tiền & Hoàn tất",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                softWrap = false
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
                                                                text = "🔒 Chờ Quản trị viên (ADMIN) xác nhận chuyển khoản hoàn tiền",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFFC2410C),
                                                                modifier = Modifier.padding(10.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            "EXCHANGE_SHIPPING" -> {
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Button(
                                                    onClick = { completingExchangeReturn = req },
                                                    enabled = !isMutatingOps,
                                                    shape = RoundedCornerShape(12.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(38.dp)
                                                ) {
                                                    Text(
                                                        text = "Xác nhận khách đã nhận hàng đổi",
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
                    }
                }
            }
        }
    }

    // [Ảnh 9] Dialog Xác nhận đổi quyền người dùng (ADMIN only)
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
                    text = "Bạn có chắc chắn muốn chuyển tài khoản \"${targetUser.fullName.ifBlank { targetUser.email }}\" sang vai trò ${roleVietnameseLabel(nextRole)} ($nextRole)?",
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
                                    "Đã gán quyền ${roleVietnameseLabel(capturedRole)} cho ${capturedUser.fullName}!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                loadAllOpsData()
                            } catch (e: Exception) {
                                Toast.makeText(context, "Lỗi phân quyền: ${e.message}", Toast.LENGTH_LONG).show()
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

    // [Ảnh 9] Dialog Xác nhận Khóa / Mở khóa tài khoản (ADMIN only)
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
                                Toast.makeText(context, "Lỗi cập nhật tài khoản: ${e.message}", Toast.LENGTH_LONG).show()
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

    // [Ảnh 13] Bước 1: Dialog Duyệt / Từ chối Yêu cầu Đổi Trả
    if (reviewingReturnPair != null) {
        val (req, isApprove) = reviewingReturnPair!!
        var noteInput by remember(req.returnId, isApprove) {
            mutableStateOf(
                if (isApprove) {
                    if (req.type.uppercase() == "EXCHANGE") {
                        "Cửa hàng đã duyệt yêu cầu đổi sang Size ${req.requestedSize ?: ""}. Bưu tá sẽ liên hệ thu hồi đôi giày cũ."
                    } else {
                        "Cửa hàng đã duyệt yêu cầu trả hàng. Bưu tá sẽ liên hệ nhận lại sản phẩm về kho kiểm định."
                    }
                } else {
                    ""
                }
            )
        }
        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) reviewingReturnPair = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = if (isApprove) "Duyệt yêu cầu Đổi / Trả?" else "Từ chối yêu cầu Đổi / Trả?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isApprove) {
                            "Đơn hàng sẽ chuyển sang trạng thái Đã duyệt Đổi/Trả và thông báo hướng dẫn gửi hàng cho khách."
                        } else {
                            "Đơn hàng sẽ quay về mục Hoàn thành của khách kèm thông báo lý do từ chối cụ thể."
                        },
                        fontSize = 13.sp,
                        color = Color(0xFF4B5563)
                    )
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text(if (isApprove) "Ghi chú hướng dẫn khách *" else "Lý do từ chối cụ thể *") },
                        placeholder = {
                            if (!isApprove) Text("VD: Sản phẩm đã qua sử dụng ngoài trời / mất tem mác...")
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
                                    adminNote = cleanNote
                                )
                                reviewingReturnPair = null
                                Toast.makeText(
                                    context,
                                    if (isApprove) "Đã duyệt yêu cầu Đổi/Trả!" else "Đã từ chối yêu cầu Đổi/Trả!",
                                    Toast.LENGTH_SHORT
                                ).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(context, "Lỗi xử lý: ${err.message}", Toast.LENGTH_LONG).show()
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

    // [Ảnh 13] Bước 2: Dialog Xác nhận Kho đã nhận hàng hoàn (kèm tùy chọn cộng lại tồn kho)
    if (receivingWarehouseReturn != null) {
        val req = receivingWarehouseReturn!!
        var restockChecked by remember(req.returnId) { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) receivingWarehouseReturn = null },
            containerColor = Color.White,
            title = {
                Text("Xác nhận kho đã nhận hàng hoàn", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Xác nhận kho SoleSense đã nhận lại sản phẩm ${req.productName.ifBlank { "" }} từ khách hàng?",
                        fontSize = 13.5.sp,
                        color = Color(0xFF374151)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF8FAFC))
                            .clickable { restockChecked = !restockChecked }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = restockChecked,
                            onCheckedChange = { restockChecked = it }
                        )
                        Text(
                            text = "Sản phẩm còn nguyên vẹn → Cộng lại tồn kho",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF111827)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isMutatingOps = true
                            val res = orderRepository.confirmReturnItemReceivedWithTransaction(
                                returnId = req.returnId,
                                orderId = req.orderId,
                                restockToInventory = restockChecked,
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
                                    stepStatus = "ITEM_RECEIVED"
                                )
                                receivingWarehouseReturn = null
                                Toast.makeText(context, "Đã xác nhận kho nhận hàng hoàn!", Toast.LENGTH_SHORT).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(context, "Lỗi cập nhật kho: ${err.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    enabled = !isMutatingOps,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5))
                ) {
                    Text("Xác nhận đã nhận", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { receivingWarehouseReturn = null }, enabled = !isMutatingOps) {
                    Text("Đóng")
                }
            }
        )
    }

    // [Ảnh 13] Bước 3A (EXCHANGE): Dialog Xuất kho & Gửi sản phẩm đổi mới
    if (shippingExchangeReturn != null) {
        val req = shippingExchangeReturn!!
        AlertDialog(
            onDismissRequest = { if (!isMutatingOps) shippingExchangeReturn = null },
            containerColor = Color.White,
            title = {
                Text("Xuất kho & Gửi sản phẩm đổi mới?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            },
            text = {
                Text(
                    text = "Hệ thống sẽ trừ tồn kho Size ${req.requestedSize ?: "mới"} (SL: x${req.itemQuantity}), lưu lịch sử xuất kho đổi hàng và chuyển đơn sang trạng thái Đang giao hàng đổi cho khách.",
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
                                Toast.makeText(context, "Đã xuất kho & gửi sản phẩm đổi mới!", Toast.LENGTH_SHORT).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(context, "Không thể xuất kho: ${err.message}", Toast.LENGTH_LONG).show()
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

    // [Ảnh 13] Bước 4A (EXCHANGE): Dialog Xác nhận khách đã nhận hàng đổi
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
                    text = "Xác nhận khách hàng đã nhận thành công sản phẩm Size ${req.requestedSize ?: "mới"} và khép lại yêu cầu Đổi hàng này?",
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
                                Toast.makeText(context, "Đã hoàn tất quy trình Đổi size!", Toast.LENGTH_SHORT).show()
                                loadAllOpsData()
                            }.onFailure { err ->
                                Toast.makeText(context, "Lỗi cập nhật: ${err.message}", Toast.LENGTH_LONG).show()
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

    // [Ảnh 13] Bước 3B (RETURN - CHỈ ADMIN): Dialog Xác nhận đã hoàn tiền trả hàng + Upload chứng từ Cloudinary
    if (refundingReturnRequest != null && isAdmin) {
        val req = refundingReturnRequest!!
        var txRefInput by remember(req.returnId) { mutableStateOf("") }
        var proofUri by remember(req.returnId) { mutableStateOf<Uri?>(null) }
        var confirmStep by remember(req.returnId) { mutableStateOf(false) }

        val proofPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent()
        ) { uri: Uri? ->
            if (uri != null) proofUri = uri
        }

        if (confirmStep) {
            AlertDialog(
                onDismissRequest = { if (!isMutatingOps) confirmStep = false },
                containerColor = Color.White,
                title = {
                    Text("Xác nhận hoàn tất hoàn tiền trả hàng?", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Xác nhận bạn đã chuyển khoản hoàn tiền cho đơn #${req.orderCode.ifBlank { req.orderId.take(8) }} (Mã GD: ${txRefInput.trim()})?",
                            fontSize = 13.5.sp,
                            color = Color(0xFF111827),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Đơn hàng sẽ chuyển sang trạng thái Đã hoàn tiền và gửi thông báo tới khách hàng.",
                            fontSize = 12.5.sp,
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
                                var uploadedUrl: String? = null
                                if (proofUri != null) {
                                    val up = CloudinaryHelper.uploadImageUri(context, proofUri!!)
                                    if (up.isFailure) {
                                        isMutatingOps = false
                                        Toast.makeText(
                                            context,
                                            "Không thể tải ảnh biên lai lên. Vui lòng kiểm tra kết nối mạng và thử lại!",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        return@launch
                                    }
                                    uploadedUrl = up.getOrNull()
                                }
                                val res = orderRepository.completeReturnRefundWithTransaction(
                                    returnId = req.returnId,
                                    orderId = req.orderId,
                                    adminUid = adminUid,
                                    transactionRef = txRefInput.trim(),
                                    proofImageUrl = uploadedUrl
                                )
                                isMutatingOps = false
                                res.onSuccess {
                                    notificationRepository.notifyReturnStepUpdated(
                                        returnId = req.returnId,
                                        targetUserId = req.userId,
                                        orderId = req.orderId,
                                        orderCode = req.orderCode,
                                        type = "RETURN",
                                        stepStatus = "COMPLETED",
                                        refundAmount = req.refundAmount,
                                        transactionRef = txRefInput.trim()
                                    )
                                    confirmStep = false
                                    refundingReturnRequest = null
                                    Toast.makeText(context, "Đã xác nhận hoàn tiền & hoàn tất trả hàng!", Toast.LENGTH_SHORT).show()
                                    loadAllOpsData()
                                }.onFailure { err ->
                                    Toast.makeText(context, "Lỗi hoàn tiền: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        enabled = !isMutatingOps,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                    ) {
                        Text(if (isMutatingOps) "Đang lưu..." else "Đồng ý & Hoàn tất", fontWeight = FontWeight.Bold)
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
                onDismissRequest = { if (!isMutatingOps) refundingReturnRequest = null },
                containerColor = Color.White,
                title = {
                    Text("Hoàn tiền yêu cầu Trả hàng", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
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
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (req.refundAmount > 0.0) {
                                    Text(
                                        text = "Số tiền hoàn: ${numFormat.format(req.refundAmount.toLong())} ₫",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 14.sp,
                                        color = Color(0xFFC2410C)
                                    )
                                }
                                if (!req.refundAccountNumber.isNullOrBlank()) {
                                    Text("Ngân hàng: ${req.refundBankName}", fontSize = 12.5.sp)
                                    Text("Số TK: ${req.refundAccountNumber}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                    Text("Chủ TK: ${req.refundAccountHolder}", fontSize = 12.5.sp)
                                } else {
                                    Text("Khách chưa cung cấp STK ngân hàng.", fontSize = 12.sp, color = Color(0xFF9A3412))
                                }
                            }
                        }

                        OutlinedTextField(
                            value = txRefInput,
                            onValueChange = { txRefInput = it },
                            label = { Text("Mã giao dịch chuyển khoản *") },
                            placeholder = { Text("VD: FT26331001122") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (proofUri != null) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                AsyncImage(
                                    model = proofUri,
                                    contentDescription = "Biên lai hoàn tiền",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(140.dp)
                                        .clip(RoundedCornerShape(12.dp)),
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
                                    Icon(Icons.Default.Close, contentDescription = "Xóa ảnh", tint = Color.White, modifier = Modifier.size(16.dp))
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
                                Text("Đính kèm biên lai chuyển khoản (Tùy chọn)", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { confirmStep = true },
                        enabled = txRefInput.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C))
                    ) {
                        Text("Tiếp tục xác nhận", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { refundingReturnRequest = null }) {
                        Text("Đóng")
                    }
                }
            )
        }
    }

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
                            db.collection("reviews").document(targetRev.reviewId).update(
                                mapOf(
                                    "storeReply" to cleanReply,
                                    "updatedAt" to Timestamp.now()
                                )
                            ).await()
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
