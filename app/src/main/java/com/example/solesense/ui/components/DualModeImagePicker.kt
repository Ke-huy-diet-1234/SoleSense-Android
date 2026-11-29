package com.example.solesense.ui.components

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import com.example.solesense.utils.CloudinaryHelper
import kotlinx.coroutines.launch

/**
 * Hai chế độ nhập ảnh loại trừ lẫn nhau (XOR - chỉ chọn 1 trong 2):
 * - DEVICE_UPLOAD: Chọn ảnh từ thư viện máy và tải lên Cloudinary
 * - DIRECT_URL: Nhập trực tiếp đường dẫn ảnh https://...
 */
enum class ImageInputMode {
    DEVICE_UPLOAD,
    DIRECT_URL
}

/**
 * State holder bảo đảm quy tắc XOR nghiêm ngặt cho [DualModeImagePicker]:
 * - Khi chuyển sang [ImageInputMode.DEVICE_UPLOAD], URL nhập tay bị xóa trắng.
 * - Khi chuyển sang [ImageInputMode.DIRECT_URL], URI ảnh máy & URL đã upload Cloudinary bị xóa trắng.
 */
@Stable
class DualModeImageState(
    initialMode: ImageInputMode = ImageInputMode.DEVICE_UPLOAD,
    initialDirectUrl: String = ""
) {
    var mode by mutableStateOf(
        if (initialDirectUrl.isNotBlank()) ImageInputMode.DIRECT_URL else initialMode
    )
        private set

    var selectedLocalUri by mutableStateOf<Uri?>(null)
        private set

    var uploadedCloudinaryUrl by mutableStateOf<String?>(null)
        private set

    var directUrl by mutableStateOf(
        if (initialDirectUrl.isNotBlank()) initialDirectUrl.trim() else ""
    )
        private set

    var isUploading by mutableStateOf(false)
        private set

    var uploadError by mutableStateOf<String?>(null)
        private set

    /**
     * Chuyển chế độ nhập ảnh theo đúng quy tắc XOR: xóa sạch dữ liệu của nguồn còn lại.
     */
    fun switchMode(newMode: ImageInputMode) {
        if (mode == newMode) return
        uploadError = null
        if (newMode == ImageInputMode.DEVICE_UPLOAD) {
            directUrl = ""
        } else {
            selectedLocalUri = null
            uploadedCloudinaryUrl = null
        }
        mode = newMode
    }

    fun onPickLocalUri(uri: Uri?) {
        mode = ImageInputMode.DEVICE_UPLOAD
        directUrl = ""
        selectedLocalUri = uri
        uploadedCloudinaryUrl = null
        uploadError = null
    }

    fun clearLocalImage() {
        selectedLocalUri = null
        uploadedCloudinaryUrl = null
        uploadError = null
    }

    fun onDirectUrlChange(value: String) {
        mode = ImageInputMode.DIRECT_URL
        selectedLocalUri = null
        uploadedCloudinaryUrl = null
        uploadError = null
        directUrl = value
    }

    fun reset(
        newMode: ImageInputMode = ImageInputMode.DEVICE_UPLOAD,
        newDirectUrl: String = ""
    ) {
        val trimmed = newDirectUrl.trim()
        mode = if (trimmed.isNotBlank()) ImageInputMode.DIRECT_URL else newMode
        selectedLocalUri = null
        uploadedCloudinaryUrl = null
        directUrl = trimmed
        isUploading = false
        uploadError = null
    }

    fun isValidDirectUrl(): Boolean {
        val trimmed = directUrl.trim()
        if (trimmed.isBlank()) return true
        return isValidHttpImageUrl(trimmed)
    }

    fun hasActiveImage(): Boolean {
        return when (mode) {
            ImageInputMode.DEVICE_UPLOAD -> selectedLocalUri != null || !uploadedCloudinaryUrl.isNullOrBlank()
            ImageInputMode.DIRECT_URL -> directUrl.trim().isNotBlank()
        }
    }

    /**
     * Kiểm tra tính hợp lệ trước khi mở hộp thoại xác nhận lưu.
     * Trả về thông báo lỗi nếu không hợp lệ, hoặc `null` nếu hợp lệ.
     */
    fun validateBeforeConfirm(required: Boolean = false): String? {
        return when (mode) {
            ImageInputMode.DEVICE_UPLOAD -> {
                if (isUploading) {
                    "Ảnh đang được tải lên, vui lòng chờ..."
                } else if (required && selectedLocalUri == null && uploadedCloudinaryUrl.isNullOrBlank()) {
                    "Vui lòng chọn ảnh từ máy hoặc chuyển sang chế độ 'Nhập link trực tiếp'."
                } else {
                    null
                }
            }
            ImageInputMode.DIRECT_URL -> {
                val trimmed = directUrl.trim()
                when {
                    required && trimmed.isBlank() ->
                        "Vui lòng nhập link ảnh trực tiếp hoặc chuyển sang 'Tải từ máy'."
                    trimmed.isNotBlank() && !isValidHttpImageUrl(trimmed) ->
                        "Link ảnh không hợp lệ — phải bắt đầu bằng https:// hoặc http://"
                    else -> null
                }
            }
        }
    }

    /**
     * Mô tả ngắn gọn nguồn ảnh hiện tại để hiển thị trong hộp thoại xác nhận.
     */
    fun describeSourceForConfirmation(emptyFallbackText: String = "Không đính kèm ảnh"): String {
        return when (mode) {
            ImageInputMode.DEVICE_UPLOAD -> {
                when {
                    !uploadedCloudinaryUrl.isNullOrBlank() -> "Ảnh từ máy (Đã tải lên)"
                    selectedLocalUri != null -> "Ảnh từ máy (Sẽ tự động tải lên khi lưu)"
                    else -> emptyFallbackText
                }
            }
            ImageInputMode.DIRECT_URL -> {
                val trimmed = directUrl.trim()
                if (trimmed.isBlank()) {
                    emptyFallbackText
                } else {
                    val shortUrl = if (trimmed.length > 52) trimmed.take(49) + "..." else trimmed
                    "Link trực tiếp ($shortUrl)"
                }
            }
        }
    }

    /**
     * Tải ảnh thiết bị lên Cloudinary ngay lập tức (khi bấm nút tải trước hoặc khi lưu).
     */
    suspend fun uploadLocalImageNow(
        context: Context,
        filePrefix: String
    ): Result<String> {
        val uri = selectedLocalUri
            ?: return Result.failure(IllegalStateException("Chưa chọn ảnh từ thiết bị"))
        uploadedCloudinaryUrl?.takeIf { it.isNotBlank() }?.let {
            return Result.success(it)
        }
        isUploading = true
        uploadError = null
        val result = CloudinaryHelper.uploadImageUri(
            context = context,
            imageUri = uri,
            filePrefix = filePrefix
        )
        isUploading = false
        return result.fold(
            onSuccess = { url ->
                uploadedCloudinaryUrl = url
                uploadError = null
                Result.success(url)
            },
            onFailure = {
                val friendlyMsg = "Không thể tải ảnh lên. Vui lòng kiểm tra kết nối mạng và thử lại!"
                uploadError = friendlyMsg
                Result.failure(IllegalStateException(friendlyMsg))
            }
        )
    }

    /**
     * Trả về URL ảnh cuối cùng duy nhất để ghi vào Firebase Firestore (tuân thủ nghiêm ngặt XOR).
     * - Nếu đang ở [ImageInputMode.DEVICE_UPLOAD]: upload lên Cloudinary nếu đã chọn ảnh, trả về secure_url (hoặc "" nếu chưa chọn).
     * - Nếu đang ở [ImageInputMode.DIRECT_URL]: xác thực định dạng và trả về URL nhập tay (hoặc "" nếu để trống).
     */
    suspend fun resolveFinalImageUrl(
        context: Context,
        filePrefix: String
    ): Result<String> {
        return when (mode) {
            ImageInputMode.DEVICE_UPLOAD -> {
                val cached = uploadedCloudinaryUrl
                if (!cached.isNullOrBlank()) {
                    Result.success(cached)
                } else if (selectedLocalUri != null) {
                    uploadLocalImageNow(context = context, filePrefix = filePrefix)
                } else {
                    Result.success("")
                }
            }
            ImageInputMode.DIRECT_URL -> {
                val trimmed = directUrl.trim()
                if (trimmed.isBlank()) {
                    Result.success("")
                } else if (!isValidHttpImageUrl(trimmed)) {
                    Result.failure(
                        IllegalArgumentException("Link ảnh không hợp lệ (cần bắt đầu bằng https:// hoặc http://)")
                    )
                } else {
                    Result.success(trimmed)
                }
            }
        }
    }
}

@Composable
fun rememberDualModeImageState(
    key: Any? = Unit,
    initialMode: ImageInputMode = ImageInputMode.DEVICE_UPLOAD,
    initialDirectUrl: String = ""
): DualModeImageState {
    return remember(key) {
        DualModeImageState(
            initialMode = initialMode,
            initialDirectUrl = initialDirectUrl
        )
    }
}

fun isValidHttpImageUrl(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return false
    val lower = trimmed.lowercase()
    if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
    val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
    return !uri.host.isNullOrBlank() && !trimmed.contains(" ")
}

/**
 * Component chọn ảnh 2 chế độ loại trừ nhau (XOR - chỉ chọn 1 trong 2):
 * - Chế độ A: Tải từ máy (Cloudinary)
 * - Chế độ B: Nhập link trực tiếp
 */
@Composable
fun DualModeImagePicker(
    state: DualModeImageState,
    label: String,
    filePrefix: String,
    modifier: Modifier = Modifier,
    helperText: String = "Chỉ chọn 1 trong 2 nguồn ảnh (chuyển tab sẽ tự xóa nguồn còn lại)",
    urlPlaceholder: String = "https://example.com/hinh-anh.jpg",
    enabled: Boolean = true,
    showInstantUploadButton: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            state.onPickLocalUri(uri)
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFF9FAFB),
        border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = Color(0xFF111827)
                )
                Text(
                    text = helperText,
                    fontSize = 11.5.sp,
                    color = Color(0xFF6B7280),
                    lineHeight = 15.sp
                )
            }

            // Segmented tabs độ tương phản cao (XOR: chỉ 1 chế độ hoạt động)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModeSegmentTab(
                    title = "Tải từ máy",
                    subtitle = "Thư viện ảnh",
                    selected = state.mode == ImageInputMode.DEVICE_UPLOAD,
                    enabled = enabled && !state.isUploading,
                    onClick = { state.switchMode(ImageInputMode.DEVICE_UPLOAD) },
                    modifier = Modifier.weight(1f)
                )
                ModeSegmentTab(
                    title = "Nhập link",
                    subtitle = "Link ảnh trực tiếp",
                    selected = state.mode == ImageInputMode.DIRECT_URL,
                    enabled = enabled && !state.isUploading,
                    onClick = { state.switchMode(ImageInputMode.DIRECT_URL) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.mode == ImageInputMode.DEVICE_UPLOAD) {
                // ============================================
                // MODE A: Tải từ máy (Cloudinary)
                // ============================================
                val localUri = state.selectedLocalUri
                if (localUri == null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(1.2.dp, Color(0xFFD1D5DB)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = enabled && !state.isUploading) {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp, horizontal = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF111827)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Chọn ảnh từ máy",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(
                                text = "Chọn ảnh từ máy",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                color = Color(0xFF111827)
                            )
                            Text(
                                text = "Nhấn để mở thư viện ảnh • Hỗ trợ JPG, PNG, WEBP",
                                fontSize = 11.5.sp,
                                color = Color(0xFF6B7280)
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(
                            1.dp,
                            if (!state.uploadedCloudinaryUrl.isNullOrBlank()) Color(0xFF16A34A)
                            else if (state.uploadError != null) Color(0xFFDC2626)
                            else Color(0xFFD1D5DB)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF3F4F6)),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = localUri,
                                    contentDescription = "Ảnh xem trước từ thiết bị",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                                if (state.isUploading) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(0x99000000)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = Color.White,
                                                strokeWidth = 2.5.dp,
                                                modifier = Modifier.size(28.dp)
                                            )
                                            Text(
                                                text = "Đang tải ảnh lên...",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            // Trạng thái upload
                            when {
                                !state.uploadedCloudinaryUrl.isNullOrBlank() -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = Color(0xFF16A34A),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Đã tải ảnh thành công!",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF15803D)
                                        )
                                    }
                                }
                                state.uploadError != null -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = Color(0xFFDC2626),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = state.uploadError ?: "Lỗi tải ảnh",
                                            fontSize = 11.5.sp,
                                            color = Color(0xFFDC2626),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                else -> {
                                    Text(
                                        text = "Ảnh đã sẵn sàng — sẽ tự động tải lên khi lưu.",
                                        fontSize = 11.5.sp,
                                        color = Color(0xFF4B5563)
                                    )
                                }
                            }

                            // Các nút hành động cho ảnh đã chọn
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    enabled = enabled && !state.isUploading,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Đổi ảnh", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }

                                if (showInstantUploadButton && state.uploadedCloudinaryUrl.isNullOrBlank()) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                state.uploadLocalImageNow(
                                                    context = context,
                                                    filePrefix = filePrefix
                                                )
                                            }
                                        },
                                        enabled = enabled && !state.isUploading,
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(1.1f)
                                            .height(34.dp)
                                    ) {
                                        Text(
                                            text = if (state.isUploading) "Đang tải..." else "Tải lên ngay",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = { state.clearLocalImage() },
                                    enabled = enabled && !state.isUploading,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, Color(0xFFDC2626)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Xóa ảnh",
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // ============================================
                // MODE B: Nhập link trực tiếp
                // ============================================
                val trimmedUrl = state.directUrl.trim()
                val hasSyntaxError = trimmedUrl.isNotBlank() && !isValidHttpImageUrl(trimmedUrl)
                var previewState by remember(trimmedUrl) {
                    mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
                }

                OutlinedTextField(
                    value = state.directUrl,
                    onValueChange = { state.onDirectUrlChange(it) },
                    label = { Text("Link ảnh trực tiếp (https://...)", maxLines = 1) },
                    placeholder = { Text(urlPlaceholder, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    enabled = enabled,
                    isError = hasSyntaxError,
                    trailingIcon = {
                        if (state.directUrl.isNotEmpty() && enabled) {
                            IconButton(onClick = { state.onDirectUrlChange("") }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Xóa đường dẫn",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    supportingText = if (hasSyntaxError) {
                        {
                            Text(
                                text = "Đường dẫn phải bắt đầu bằng https:// hoặc http:// và không chứa khoảng trắng",
                                color = Color(0xFFDC2626),
                                fontSize = 11.5.sp
                            )
                        }
                    } else null,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                if (trimmedUrl.isNotBlank() && !hasSyntaxError) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(
                            1.dp,
                            when (previewState) {
                                is AsyncImagePainter.State.Success -> Color(0xFF16A34A)
                                is AsyncImagePainter.State.Error -> Color(0xFFDC2626)
                                else -> Color(0xFFE5E7EB)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFFF3F4F6)),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = trimmedUrl,
                                    contentDescription = "Ảnh xem trước từ link",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit,
                                    onState = { previewState = it }
                                )

                                when (previewState) {
                                    is AsyncImagePainter.State.Loading -> {
                                        CircularProgressIndicator(
                                            color = Color(0xFF111827),
                                            strokeWidth = 2.5.dp,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                    is AsyncImagePainter.State.Error -> {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 12.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Warning,
                                                contentDescription = null,
                                                tint = Color(0xFFDC2626),
                                                modifier = Modifier.size(24.dp)
                                            )
                                            Text(
                                                text = "Không tải được ảnh xem trước",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFFDC2626)
                                            )
                                            Text(
                                                text = "Hãy kiểm tra lại đường dẫn ảnh trực tiếp",
                                                fontSize = 11.sp,
                                                color = Color(0xFF6B7280)
                                            )
                                        }
                                    }
                                    else -> Unit
                                }
                            }

                            if (previewState is AsyncImagePainter.State.Success) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = Color(0xFF16A34A),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Link ảnh hợp lệ — hiển thị xem trước thành công",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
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

@Composable
private fun ModeSegmentTab(
    title: String,
    subtitle: String,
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
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title,
                    color = if (selected) Color.White else Color(0xFF1F2937),
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = if (selected) Color(0xFFD1D5DB) else Color(0xFF6B7280),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
