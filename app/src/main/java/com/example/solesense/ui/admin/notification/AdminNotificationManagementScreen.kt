package com.example.solesense.ui.admin.notification

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.solesense.model.support.Notification
import com.example.solesense.model.support.NotificationCampaign
import com.example.solesense.repository.NotificationRepository
import com.example.solesense.ui.components.DualModeImagePicker
import com.example.solesense.ui.components.ImageInputMode
import com.example.solesense.ui.components.rememberDualModeImageState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminNotificationManagementScreen(
    adminUid: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notificationRepository = remember { NotificationRepository() }

    var selectedTab by remember { mutableStateOf("AUTO") } // AUTO (Thông báo sự kiện), CAMPAIGNS (Chiến dịch gửi thủ công)
    var adminNotifications by remember { mutableStateOf<List<Notification>>(emptyList()) }
    var campaigns by remember { mutableStateOf<List<NotificationCampaign>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isCreateCampaignOpen by remember { mutableStateOf(false) }
    var pendingDeleteCampaign by remember { mutableStateOf<NotificationCampaign?>(null) }
    var isDeletingCampaign by remember { mutableStateOf(false) }

    fun refreshData() {
        scope.launch {
            isLoading = true
            notificationRepository.getAdminNotifications().onSuccess { adminNotifications = it }
            notificationRepository.getAllCampaigns().onSuccess { campaigns = it }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        refreshData()
    }

    // Đảm bảo nút Back hệ thống đóng hộp thoại xóa/tạo chiến dịch trước, sau đó quay về Bảng điều khiển Admin
    BackHandler {
        when {
            pendingDeleteCampaign != null -> {
                if (!isDeletingCampaign) pendingDeleteCampaign = null
            }
            isCreateCampaignOpen -> isCreateCampaignOpen = false
            else -> onBackClick()
        }
    }

    Scaffold(
        containerColor = Color(0xFFF6F7FB),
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
                                    text = "Quản lý thông báo",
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
                                    text = "Sự kiện tự động & chiến dịch thủ công",
                                    fontSize = 11.5.sp,
                                    color = Color(0xFF6B7280),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Button(
                            onClick = { isCreateCampaignOpen = true },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.height(36.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Gửi mới",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        val isAuto = selectedTab == "AUTO"
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTab = "AUTO" }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Sự kiện tự động (${adminNotifications.size})",
                                fontWeight = if (isAuto) FontWeight.Bold else FontWeight.Medium,
                                color = if (isAuto) Color(0xFF111827) else Color.Gray,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .background(if (isAuto) Color(0xFF111827) else Color.Transparent)
                            )
                        }

                        val isCamp = selectedTab == "CAMPAIGNS"
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedTab = "CAMPAIGNS" }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Chiến dịch đã gửi (${campaigns.size})",
                                fontWeight = if (isCamp) FontWeight.Bold else FontWeight.Medium,
                                color = if (isCamp) Color(0xFF111827) else Color.Gray,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .background(if (isCamp) Color(0xFF111827) else Color.Transparent)
                            )
                        }
                    }
                }
            }
        },
        modifier = modifier
    ) { paddingValues ->
        val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy • HH:mm", Locale.getDefault()) }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Color(0xFF111827))
            }
        } else if (selectedTab == "AUTO") {
            if (adminNotifications.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Chưa có thông báo sự kiện đơn hàng mới", color = Color.Gray)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(adminNotifications, key = { it.notificationId }) { notif ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = notif.title,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                    color = Color(0xFF111827)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = notif.displayContent(),
                                    fontSize = 13.sp,
                                    color = Color(0xFF4B5563)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = dateFormat.format(notif.createdAt.toDate()),
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (campaigns.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Chưa có chiến dịch thông báo nào được gửi", color = Color.Gray)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(campaigns, key = { it.campaignId }) { camp ->
                        val typeLabel = if (camp.type.equals("PROMOTION", ignoreCase = true)) {
                            "🎁 Khuyến mãi"
                        } else {
                            "⚙️ Hệ thống"
                        }
                        val targetLabel = if (camp.targetType.equals("NEW_CUSTOMER", ignoreCase = true)) {
                            "Khách mới"
                        } else {
                            "Tất cả khách"
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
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
                                        text = camp.title,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.5.sp,
                                        color = Color(0xFF111827),
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFFDCFCE7))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "$typeLabel • ${camp.status}",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF15803D),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = camp.content,
                                    fontSize = 13.sp,
                                    color = Color(0xFF4B5563)
                                )
                                if (!camp.imageUrl.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    AsyncImage(
                                        model = camp.imageUrl,
                                        contentDescription = camp.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFFF3F4F6))
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Đối tượng: $targetLabel • ${dateFormat.format(camp.createdAt.toDate())}",
                                        fontSize = 11.5.sp,
                                        color = Color.Gray,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    )
                                    TextButton(
                                        onClick = { pendingDeleteCampaign = camp },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFDC2626)),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Xóa chiến dịch",
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "Xóa",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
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

    // Dialog xác nhận xóa chiến dịch đã gửi
    pendingDeleteCampaign?.let { targetCamp ->
        AlertDialog(
            onDismissRequest = { if (!isDeletingCampaign) pendingDeleteCampaign = null },
            containerColor = Color.White,
            icon = {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = Color(0xFFDC2626)
                )
            },
            title = {
                Text(
                    text = "Xóa chiến dịch thông báo?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Chiến dịch “${targetCamp.title}” sẽ bị xóa khỏi danh sách phát hành.",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = Color(0xFF111827)
                    )
                    Text(
                        text = "Khách hàng mới và các tài khoản đang dùng ứng dụng sẽ không còn nhận hay thấy chiến dịch này trong trung tâm thông báo nữa (các tin đẩy đã gửi ra khay thông báo trước đó không thể tự thu hồi).",
                        fontSize = 12.5.sp,
                        color = Color(0xFF4B5563)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isDeletingCampaign = true
                            notificationRepository.deleteCampaign(targetCamp.campaignId)
                                .onSuccess { deletedInboxCount ->
                                    campaigns = campaigns.filterNot { it.campaignId == targetCamp.campaignId }
                                    pendingDeleteCampaign = null
                                    val note = if (deletedInboxCount > 0) {
                                        "Đã xóa chiến dịch & thu hồi $deletedInboxCount hộp thư khách!"
                                    } else {
                                        "Đã xóa chiến dịch thông báo!"
                                    }
                                    Toast.makeText(context, note, Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { e ->
                                    Toast.makeText(
                                        context,
                                        "Lỗi xóa chiến dịch: ${e.message ?: "Không xác định"}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            isDeletingCampaign = false
                        }
                    },
                    enabled = !isDeletingCampaign,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text(
                        text = if (isDeletingCampaign) "Đang xóa..." else "Xóa chiến dịch",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { if (!isDeletingCampaign) pendingDeleteCampaign = null },
                    enabled = !isDeletingCampaign
                ) {
                    Text("Hủy", color = Color(0xFF4B5563))
                }
            }
        )
    }

    // =========================================================================
    // ẢNH 7: Dialog Gửi thông báo thủ công (rộng rãi + nút chọn tương phản cao + Confirm)
    // =========================================================================
    if (isCreateCampaignOpen) {
        CreateCampaignDialog(
            adminUid = adminUid,
            notificationRepository = notificationRepository,
            onDismiss = { isCreateCampaignOpen = false },
            onSentSuccess = {
                isCreateCampaignOpen = false
                selectedTab = "CAMPAIGNS"
                refreshData()
                Toast.makeText(context, "Đã phát hành chiến dịch thông báo thành công!", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun CreateCampaignDialog(
    adminUid: String,
    notificationRepository: NotificationRepository,
    onDismiss: () -> Unit,
    onSentSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("PROMOTION") } // PROMOTION, SYSTEM
    var targetType by remember { mutableStateOf("ALL") } // ALL, NEW_CUSTOMER
    val imageState = rememberDualModeImageState(
        key = "notification_campaign_image",
        initialMode = ImageInputMode.DIRECT_URL
    )
    var showConfirmBroadcast by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }

    val typeDisplayLabel = if (type == "PROMOTION") "🎁 Khuyến mãi" else "⚙️ Hệ thống"
    val targetDisplayLabel = if (targetType == "ALL") "Tất cả khách" else "Khách mới"

    Dialog(
        onDismissRequest = { if (!isSending) onDismiss() },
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
                            text = "Gửi thông báo thủ công",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            color = Color(0xFF111827)
                        )
                        Text(
                            text = "Soạn nội dung và chọn nhóm khách hàng nhận",
                            fontSize = 12.sp,
                            color = Color(0xFF6B7280)
                        )
                    }
                    IconButton(
                        onClick = { if (!isSending) onDismiss() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                HorizontalDivider(color = Color(0xFFF3F4F6))

                // Body cuộn mượt
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Tiêu đề thông báo *", maxLines = 1) },
                        placeholder = { Text("VD: Flash sale cuối tuần giảm 20%") },
                        singleLine = true,
                        enabled = !isSending,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("Nội dung chi tiết *", maxLines = 1) },
                        placeholder = { Text("Nhập thông điệp gửi tới khách hàng...") },
                        minLines = 3,
                        maxLines = 5,
                        enabled = !isSending,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Loại thông báo — nút chọn độ tương phản cao, KHÔNG bị cắt chữ "Khuyến mã"
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Loại thông báo:",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF374151)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HighContrastOptionButton(
                                label = "🎁 Khuyến mãi",
                                selected = type == "PROMOTION",
                                enabled = !isSending,
                                onClick = { type = "PROMOTION" },
                                modifier = Modifier.weight(1f)
                            )
                            HighContrastOptionButton(
                                label = "⚙️ Hệ thống",
                                selected = type == "SYSTEM",
                                enabled = !isSending,
                                onClick = { type = "SYSTEM" },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Đối tượng nhận — nút chọn độ tương phản cao
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Đối tượng nhận:",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF374151)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HighContrastOptionButton(
                                label = "Tất cả khách",
                                selected = targetType == "ALL",
                                enabled = !isSending,
                                onClick = { targetType = "ALL" },
                                modifier = Modifier.weight(1f)
                            )
                            HighContrastOptionButton(
                                label = "Khách mới",
                                selected = targetType == "NEW_CUSTOMER",
                                enabled = !isSending,
                                onClick = { targetType = "NEW_CUSTOMER" },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Ảnh minh họa tùy chọn (Cloudinary XOR Link trực tiếp)
                    DualModeImagePicker(
                        state = imageState,
                        label = "Ảnh banner minh họa (không bắt buộc)",
                        filePrefix = "notification",
                        helperText = "Có thể bỏ trống hoặc chọn 1 trong 2: tải ảnh từ máy hay nhập đường dẫn ảnh trực tiếp.",
                        enabled = !isSending
                    )
                }

                HorizontalDivider(color = Color(0xFFF3F4F6))

                // Footer buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (!isSending) onDismiss() },
                        enabled = !isSending,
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
                            color = Color(0xFF4B5563),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Button(
                        onClick = {
                            if (title.trim().isBlank() || content.trim().isBlank()) {
                                Toast.makeText(context, "Vui lòng nhập tiêu đề và nội dung", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val imgErr = imageState.validateBeforeConfirm(required = false)
                            if (imgErr != null) {
                                Toast.makeText(context, imgErr, Toast.LENGTH_LONG).show()
                                return@Button
                            }
                            showConfirmBroadcast = true
                        },
                        enabled = !isSending && !imageState.isUploading,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1.6f)
                            .heightIn(min = 46.dp)
                    ) {
                        Text(
                            text = if (isSending) "Đang gửi..." else "Phát hành ngay",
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

    // =========================================================================
    // Hộp thoại xác nhận bắt buộc trước khi phát hành thông báo
    // =========================================================================
    if (showConfirmBroadcast) {
        AlertDialog(
            onDismissRequest = { if (!isSending) showConfirmBroadcast = false },
            containerColor = Color.White,
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color(0xFFD97706)
                )
            },
            title = {
                Text(
                    text = "Xác nhận phát hành thông báo?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFFEF3C7),
                        border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Thông báo đẩy sẽ gửi ngay tới thiết bị khách hàng (bạn có thể xóa chiến dịch sau để ngừng hiển thị trong ứng dụng).",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF92400E),
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    BroadcastPreviewRow("Tiêu đề", title.trim())
                    BroadcastPreviewRow("Loại thông báo", typeDisplayLabel)
                    BroadcastPreviewRow("Đối tượng nhận", targetDisplayLabel)
                    BroadcastPreviewRow(
                        "Ảnh minh họa",
                        imageState.describeSourceForConfirmation("Không đính kèm")
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Nội dung:",
                            fontSize = 12.sp,
                            color = Color(0xFF6B7280)
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFF9FAFB),
                            border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = content.trim(),
                                fontSize = 12.5.sp,
                                color = Color(0xFF111827),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isSending = true
                            val imgRes = imageState.resolveFinalImageUrl(
                                context = context,
                                filePrefix = "notification"
                            )
                            val resolvedImg = imgRes.getOrElse { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Lỗi tải ảnh thông báo",
                                    Toast.LENGTH_LONG
                                ).show()
                                isSending = false
                                showConfirmBroadcast = false
                                return@launch
                            }

                            notificationRepository.createAndSendCampaign(
                                title = title.trim(),
                                content = content.trim(),
                                imageUrl = resolvedImg.ifBlank { null },
                                type = type,
                                targetType = targetType,
                                adminUid = adminUid
                            ).onSuccess {
                                showConfirmBroadcast = false
                                onSentSuccess()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    "Lỗi phát hành thông báo: ${err.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                                showConfirmBroadcast = false
                            }
                            isSending = false
                        }
                    },
                    enabled = !isSending,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Text(
                        text = if (isSending) "Đang phát hành..." else "Xác nhận phát hành",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmBroadcast = false },
                    enabled = !isSending
                ) {
                    Text("Quay lại", color = Color(0xFF6B7280))
                }
            }
        )
    }
}

@Composable
private fun HighContrastOptionButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFF111827) else Color.White,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) Color(0xFF111827) else Color(0xFFD1D5DB)
        ),
        modifier = modifier.clickable(enabled = enabled, onClick = onClick)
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
private fun BroadcastPreviewRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$label:",
            fontSize = 12.sp,
            color = Color(0xFF6B7280),
            modifier = Modifier.widthIn(min = 98.dp)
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
