package com.example.solesense.ui.admin.report

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.solesense.model.catalog.Brand
import com.example.solesense.model.catalog.Category
import com.example.solesense.model.catalog.InventoryAudit
import com.example.solesense.repository.AdminReportAnalyticsEngine
import com.example.solesense.repository.AuditSummaryPreview
import com.example.solesense.repository.StockConflictItem
import com.example.solesense.repository.StockMovementRow
import com.example.solesense.repository.StocktakeEntryInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

internal data class ActiveStocktakeSession(
    val scopeType: String,
    val scopeFilterId: String?,
    val scopeLabel: String,
    val entries: List<StocktakeEntryInput>,
    val rawInputsByKey: Map<String, String> = emptyMap(),
    val note: String = "",
    val autoBalanceStock: Boolean = true
)

internal fun stocktakeEntryKey(entry: StocktakeEntryInput): String = "${entry.productId}::${entry.variantId}"

private val QUICK_AUDIT_REASONS = listOf(
    "Thất lạc / thiếu kiểm đếm",
    "Hàng lỗi / hư hỏng",
    "Nhập sót chứng từ",
    "Nhầm size/màu khi xuất"
)

@Composable
internal fun AdminStocktakeTabContent(
    rangeLabel: String,
    movementRows: List<StockMovementRow>,
    brands: List<Brand>,
    categories: List<Category>,
    auditHistory: List<InventoryAudit>,
    isLoadingHistory: Boolean,
    activeSession: ActiveStocktakeSession?,
    isStartingSession: Boolean,
    isCommittingAudit: Boolean,
    subMode: String,
    onSubModeChange: (String) -> Unit,
    onStartSession: (scopeType: String, scopeFilterId: String?, scopeLabel: String) -> Unit,
    onUpdateSession: (ActiveStocktakeSession) -> Unit,
    onRequestCloseSession: () -> Unit,
    onRequestCommitConfirm: () -> Unit,
    onInspectAudit: (InventoryAudit) -> Unit,
    onSaveAuditCsv: (InventoryAudit) -> Unit,
    onShareAuditCsv: (InventoryAudit) -> Unit,
    isSubTabBarVisible: Boolean = true,
    isImeVisible: Boolean = false,
    bottomNavInset: Dp = 0.dp,
    onRevealTabBars: () -> Unit = {},
    onProductClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val subTabs = remember(auditHistory.size, activeSession != null) {
        listOf(
            "LEDGER" to "Nhập–Xuất–Tồn",
            "SESSION" to if (activeSession != null) "Đang kiểm kê" else "Kiểm kê mới",
            "HISTORY" to "Lịch sử (${auditHistory.size})"
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Thanh chuyển nhanh 3 mục con trong Tab 2 — tự động thu gọn mượt đồng bộ khi cuộn xuống
        AnimatedVisibility(
            visible = isSubTabBarVisible,
            enter = expandVertically(
                animationSpec = tween(durationMillis = 220),
                expandFrom = Alignment.Top
            ) + fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = 200),
                shrinkTowards = Alignment.Top
            ) + fadeOut(animationSpec = tween(durationMillis = 140))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    subTabs.forEach { (code, label) ->
                        val isSelected = subMode == code
                        val isLiveSessionTab = code == "SESSION" && activeSession != null
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = when {
                                isSelected -> ReportInkPrimary
                                isLiveSessionTab -> ReportGreenBg
                                else -> Color(0xFFF3F4F6)
                            },
                            border = if (isLiveSessionTab && !isSelected) BorderStroke(1.dp, ReportGreen) else null,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSubModeChange(code) }
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected || isLiveSessionTab) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = when {
                                    isSelected -> Color.White
                                    isLiveSessionTab -> ReportGreen
                                    else -> ReportInkSecondary
                                },
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
                HorizontalDivider(color = ReportCardBorder)
            }
        }

        when (subMode) {
            "SESSION" -> {
                StocktakeSessionSection(
                    brands = brands,
                    categories = categories,
                    activeSession = activeSession,
                    isStartingSession = isStartingSession,
                    isCommittingAudit = isCommittingAudit,
                    isImeVisible = isImeVisible,
                    bottomNavInset = bottomNavInset,
                    onRevealTabBars = onRevealTabBars,
                    onStartSession = onStartSession,
                    onUpdateSession = onUpdateSession,
                    onRequestCloseSession = onRequestCloseSession,
                    onRequestCommitConfirm = onRequestCommitConfirm
                )
            }
            "HISTORY" -> {
                AuditHistorySection(
                    auditHistory = auditHistory,
                    isLoadingHistory = isLoadingHistory,
                    bottomNavInset = bottomNavInset,
                    onRevealTabBars = onRevealTabBars,
                    onInspectAudit = onInspectAudit,
                    onSaveAuditCsv = onSaveAuditCsv,
                    onShareAuditCsv = onShareAuditCsv
                )
            }
            else -> {
                InventoryLedgerSection(
                    rangeLabel = rangeLabel,
                    movementRows = movementRows,
                    brands = brands,
                    categories = categories,
                    bottomNavInset = bottomNavInset,
                    onRevealTabBars = onRevealTabBars,
                    onProductClick = onProductClick
                )
            }
        }
    }
}

// =============================================================================
// Ô TÌM KIẾM GỌN CHUYÊN DỤNG (42dp — THAY THẾ OUTLINEDTEXTFIELD 56dp CỒNG KỀNH)
// =============================================================================
@Composable
private fun CompactSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(11.dp),
        color = Color.White,
        border = BorderStroke(
            width = if (isFocused) 1.5.dp else 1.dp,
            color = if (isFocused) ReportInkPrimary else ReportCardBorder
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = if (isFocused) ReportInkPrimary else ReportInkMuted,
                modifier = Modifier.size(17.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 12.5.sp,
                        color = ReportInkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        color = ReportInkPrimary,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(ReportInkPrimary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                )
            }
            if (value.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onValueChange("") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Xóa tìm kiếm",
                        tint = ReportInkMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

// =============================================================================
// PHẦN A: BẢNG CÂN ĐỐI NHẬP – XUẤT – TỒN THEO KỲ (TỪ `inventory_logs`)
// =============================================================================
@Composable
private fun InventoryLedgerSection(
    rangeLabel: String,
    movementRows: List<StockMovementRow>,
    brands: List<Brand>,
    categories: List<Category>,
    bottomNavInset: Dp,
    onRevealTabBars: () -> Unit,
    onProductClick: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var filterCode by remember { mutableStateOf("ALL") } // ALL, LOW_STOCK, OUT_OF_STOCK, MOVED, DEFECTIVE
    val listState = rememberLazyListState()
    val isNearTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 12
        }
    }
    LaunchedEffect(isNearTop) {
        if (isNearTop) onRevealTabBars()
    }

    val brandMap = remember(brands) { brands.associateBy { it.brandId.lowercase() } }
    val categoryMap = remember(categories) { categories.associateBy { it.categoryId.lowercase() } }

    val lowThreshold = AdminReportAnalyticsEngine.LOW_STOCK_SKU_THRESHOLD
    val lowCount = remember(movementRows) {
        movementRows.count { it.variantStatus.uppercase() != "DISABLED" && it.currentStock in 1..lowThreshold }
    }
    val outCount = remember(movementRows) {
        movementRows.count { it.variantStatus.uppercase() != "DISABLED" && it.currentStock <= 0 }
    }
    val movedCount = remember(movementRows) { movementRows.count { it.hasMovement } }
    val defectiveCount = remember(movementRows) { movementRows.count { it.defectiveQty > 0 } }

    val filterTabs = remember(movementRows.size, lowCount, outCount, movedCount, defectiveCount) {
        buildList {
            add("ALL" to "Tất cả (${movementRows.size})")
            add("LOW_STOCK" to "Sắp hết ≤$lowThreshold ($lowCount)")
            add("OUT_OF_STOCK" to "Hết hàng ($outCount)")
            add("MOVED" to "Có biến động ($movedCount)")
            if (defectiveCount > 0) {
                add("DEFECTIVE" to "Hàng lỗi ($defectiveCount)")
            }
        }
    }

    val filteredRows = remember(movementRows, searchQuery, filterCode, brandMap, categoryMap) {
        val q = searchQuery.trim().lowercase()
        movementRows.filter { r ->
            val brandName = brandMap[r.brandId.lowercase()]?.name.orEmpty().lowercase()
            val catName = categoryMap[r.categoryId.lowercase()]?.name.orEmpty().lowercase()
            val matchQuery = q.isEmpty() ||
                r.productName.lowercase().contains(q) ||
                r.sku.lowercase().contains(q) ||
                r.color.lowercase().contains(q) ||
                r.size.lowercase().contains(q) ||
                brandName.contains(q) ||
                catName.contains(q)
            val isDisabled = r.variantStatus.uppercase() == "DISABLED"
            val matchFilter = when (filterCode) {
                "LOW_STOCK" -> !isDisabled && r.currentStock in 1..lowThreshold
                "OUT_OF_STOCK" -> !isDisabled && r.currentStock <= 0
                "MOVED" -> r.hasMovement
                "DEFECTIVE" -> r.defectiveQty > 0
                else -> true
            }
            matchQuery && matchFilter
        }
    }

    val filteredPairs = remember(filteredRows) { filteredRows.sumOf { it.currentStock.coerceAtLeast(0) } }
    val filteredValuation = remember(filteredRows) { filteredRows.sumOf { it.stockValuation } }

    Column(modifier = Modifier.fillMaxSize()) {
        CompactSearchField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "Tìm tên giày, SKU, màu sắc, size...",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 7.dp)
        ) {
            items(filterTabs) { (code, label) ->
                val isSel = filterCode == code
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (isSel) ReportInkPrimary else Color.White,
                    border = BorderStroke(1.dp, if (isSel) ReportInkPrimary else ReportCardBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { filterCode = code }
                ) {
                    Text(
                        text = label,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Color.White else ReportInkSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Dải tóm tắt nhanh danh sách lọc
        Surface(
            color = Color(0xFFF1F5F9),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kỳ: $rangeLabel • ${filteredRows.size} SKU",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ReportInkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$filteredPairs đôi • ${formatCompactVnd(filteredValuation)}",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ReportInkPrimary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (filteredRows.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Không có biến thể kho nào khớp bộ lọc.",
                    fontSize = 13.sp,
                    color = ReportInkMuted
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp + bottomNavInset),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(filteredRows, key = { "${it.productId}::${it.variantId}" }) { row ->
                    val isDisabled = row.variantStatus.uppercase() == "DISABLED"
                    val (stockLabel, stockBg, stockFg) = when {
                        isDisabled -> Triple("ĐÃ ẨN (${row.currentStock})", Color(0xFFF3F4F6), ReportInkMuted)
                        row.currentStock <= 0 -> Triple("HẾT HÀNG (0)", ReportRedBg, ReportRed)
                        row.currentStock <= lowThreshold -> Triple("SẮP HẾT (${row.currentStock})", ReportAmberBg, ReportAmber)
                        else -> Triple("TỒN: ${row.currentStock}", ReportGreenBg, ReportGreen)
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, ReportCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = row.productId.isNotBlank()) {
                                onProductClick(row.productId)
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = row.productName,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = ReportInkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "SKU: ${row.sku.ifBlank { row.variantId }} • ${row.color} • Size ${row.size}",
                                        fontSize = 11.5.sp,
                                        color = ReportInkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(stockBg)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = stockLabel,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = stockFg,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Xem sản phẩm",
                                        tint = ReportInkMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            // Lưới biến động Nhập – Xuất – Hoàn – Lỗi – Kiểm kê
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MovementMiniCell("Nhập (+)", "+${row.importedQty}", ReportGreen, Modifier.weight(1f))
                                MovementMiniCell("Xuất bán (-)", "-${row.soldQty}", ReportRed, Modifier.weight(1f))
                                MovementMiniCell("Hoàn hủy/trả", "+${row.totalRestockQty}", ReportBlue, Modifier.weight(1f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MovementMiniCell(
                                    "Hàng lỗi",
                                    row.defectiveQty.toString(),
                                    if (row.defectiveQty > 0) ReportAmber else ReportInkMuted,
                                    Modifier.weight(1f)
                                )
                                val adjText = when {
                                    row.adjustmentQty > 0 -> "+${row.adjustmentQty}"
                                    else -> row.adjustmentQty.toString()
                                }
                                MovementMiniCell(
                                    "Điều chỉnh/KK",
                                    adjText,
                                    if (row.adjustmentQty != 0) ReportPurple else ReportInkMuted,
                                    Modifier.weight(1f)
                                )
                                MovementMiniCell(
                                    "Giá trị tồn",
                                    formatCompactVnd(row.stockValuation),
                                    ReportInkPrimary,
                                    Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MovementMiniCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFFF9FAFB))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontSize = 9.5.sp,
            color = ReportInkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =============================================================================
// PHẦN B: PHIÊN KIỂM KÊ THỰC TẾ (WAY A — TỰ ĐỘNG CÂN BẰNG KHO + XÁC NHẬN)
// =============================================================================
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StocktakeSessionSection(
    brands: List<Brand>,
    categories: List<Category>,
    activeSession: ActiveStocktakeSession?,
    isStartingSession: Boolean,
    isCommittingAudit: Boolean,
    isImeVisible: Boolean,
    bottomNavInset: Dp,
    onRevealTabBars: () -> Unit,
    onStartSession: (scopeType: String, scopeFilterId: String?, scopeLabel: String) -> Unit,
    onUpdateSession: (ActiveStocktakeSession) -> Unit,
    onRequestCloseSession: () -> Unit,
    onRequestCommitConfirm: () -> Unit
) {
    if (activeSession == null) {
        StartStocktakeSetupCard(
            brands = brands,
            categories = categories,
            isStartingSession = isStartingSession,
            bottomNavInset = bottomNavInset,
            onRevealTabBars = onRevealTabBars,
            onStartSession = onStartSession
        )
        return
    }

    var searchQuery by remember { mutableStateOf("") }
    var rowFilter by remember { mutableStateOf("ALL") } // ALL, DISCREPANT, MATCHED
    var focusedEntryKey by remember { mutableStateOf<String?>(null) }
    var isNoteFocused by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val isNearTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 12
        }
    }
    LaunchedEffect(isNearTop) {
        if (isNearTop) onRevealTabBars()
    }

    // Khi người dùng hạ bàn phím ảo (nút Back / mũi tên ẩn IME) -> giải phóng focus gọn gàng
    var wasImeVisible by remember { mutableStateOf(false) }
    LaunchedEffect(isImeVisible) {
        if (wasImeVisible && !isImeVisible) {
            focusManager.clearFocus(force = true)
            focusedEntryKey = null
            isNoteFocused = false
        }
        wasImeVisible = isImeVisible
    }

    val summary = remember(activeSession.entries) {
        AdminReportAnalyticsEngine.calculateAuditSummary(activeSession.entries)
    }

    val filteredEntries = remember(activeSession.entries, searchQuery, rowFilter) {
        val q = searchQuery.trim().lowercase()
        activeSession.entries.filter { entry ->
            val matchQ = q.isEmpty() ||
                entry.productName.lowercase().contains(q) ||
                entry.sku.lowercase().contains(q) ||
                entry.color.lowercase().contains(q) ||
                entry.size.lowercase().contains(q)
            val matchF = when (rowFilter) {
                "DISCREPANT" -> entry.variance != 0
                "MATCHED" -> entry.variance == 0
                else -> true
            }
            matchQ && matchF
        }
    }

    // Tự động cuộn thẻ SKU đang nhập (bao gồm ô số, ô lý do & chip lý do nhanh) lên rõ ràng phía trên bàn phím
    val focusedIndexInList = remember(focusedEntryKey, filteredEntries) {
        val k = focusedEntryKey ?: return@remember -1
        val idx = filteredEntries.indexOfFirst { stocktakeEntryKey(it) == k }
        if (idx >= 0) idx + 1 else -1 // +1 do item 0 là session_search_filter
    }
    val focusedEntryHasVariance = remember(focusedEntryKey, filteredEntries) {
        val k = focusedEntryKey ?: return@remember false
        (filteredEntries.firstOrNull { stocktakeEntryKey(it) == k }?.variance ?: 0) != 0
    }
    LaunchedEffect(focusedEntryKey, isImeVisible, focusedEntryHasVariance) {
        if (focusedEntryKey != null && focusedIndexInList >= 0 && isImeVisible) {
            delay(180)
            val layoutInfo = listState.layoutInfo
            val targetItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == focusedIndexInList }
            val viewportEnd = layoutInfo.viewportEndOffset
            val needsScroll = targetItem == null ||
                (targetItem.offset + targetItem.size > viewportEnd - 12) ||
                targetItem.offset < 0
            if (needsScroll) {
                listState.animateScrollToItem(
                    index = focusedIndexInList,
                    scrollOffset = 0
                )
            }
        }
    }

    val noteItemIndex = remember(filteredEntries.size) {
        if (filteredEntries.isEmpty()) 2 else filteredEntries.size + 1
    }
    LaunchedEffect(isNoteFocused, isImeVisible) {
        if (isNoteFocused && isImeVisible) {
            delay(180)
            listState.animateScrollToItem(index = noteItemIndex, scrollOffset = 0)
        }
    }

    fun updateEntry(key: String, transform: (StocktakeEntryInput) -> StocktakeEntryInput, rawTextOverride: String? = null, clearRawOverride: Boolean = false) {
        val nextEntries = activeSession.entries.map { e ->
            if (stocktakeEntryKey(e) == key) transform(e) else e
        }
        val nextRawMap = activeSession.rawInputsByKey.toMutableMap().apply {
            if (clearRawOverride) remove(key)
            else if (rawTextOverride != null) put(key, rawTextOverride)
        }
        onUpdateSession(activeSession.copy(entries = nextEntries, rawInputsByKey = nextRawMap))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Bảng tóm tắt trực tiếp (Gọn gàng, tiết kiệm tối đa chiều dọc màn hình)
        Surface(
            color = Color.White,
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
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
                            text = "Phiên kiểm kê: ${activeSession.scopeLabel}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReportInkPrimary,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Chênh lệch ròng: ${formatSignedPairs(summary.totalVarianceQty)} (${formatSignedVnd(summary.totalVarianceValue)})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 14.sp,
                            color = when {
                                summary.totalVarianceQty < 0 -> ReportRed
                                summary.totalVarianceQty > 0 -> ReportBlue
                                else -> ReportGreen
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ReportRedBg,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isCommittingAudit) { onRequestCloseSession() }
                    ) {
                        Text(
                            text = "Hủy phiên",
                            fontSize = 11.5.sp,
                            color = ReportRed,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AuditStatPill("Tổng SKU", "${summary.totalChecked}", Color(0xFFF3F4F6), ReportInkPrimary, Modifier.weight(1f))
                    AuditStatPill("Khớp", "${summary.matchedCount}", ReportGreenBg, ReportGreen, Modifier.weight(1f))
                    AuditStatPill("Thiếu", "${summary.shortageCount} (-${summary.shortagePairs})", ReportRedBg, ReportRed, Modifier.weight(1f))
                    AuditStatPill("Thừa", "${summary.surplusCount} (+${summary.surplusPairs})", ReportBlueBg, ReportBlue, Modifier.weight(1f))
                }
            }
        }
        HorizontalDivider(color = ReportCardBorder)

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = 8.dp,
                bottom = if (isImeVisible) 28.dp else 10.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "session_search_filter") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "Tìm nhanh SKU, tên giày, màu, size..."
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        val chips = listOf(
                            "ALL" to "Tất cả (${activeSession.entries.size})",
                            "DISCREPANT" to "Đang lệch (${summary.discrepancyCount})",
                            "MATCHED" to "Khớp (${summary.matchedCount})"
                        )
                        chips.forEach { (code, label) ->
                            val isSel = rowFilter == code
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSel) ReportInkPrimary else Color.White,
                                border = BorderStroke(1.dp, if (isSel) ReportInkPrimary else ReportCardBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { rowFilter = code }
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSel) Color.White else ReportInkSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (filteredEntries.isEmpty()) {
                item(key = "session_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Không có biến thể nào trong bộ lọc này.", color = ReportInkMuted, fontSize = 13.sp)
                    }
                }
            } else {
                itemsIndexed(filteredEntries, key = { _, e -> stocktakeEntryKey(e) }) { _, entry ->
                    val entryKey = stocktakeEntryKey(entry)
                    val displayInput = activeSession.rawInputsByKey[entryKey] ?: entry.actualStock.toString()
                    StocktakeEntryCard(
                        entry = entry,
                        displayInput = displayInput,
                        isCommittingAudit = isCommittingAudit,
                        onFocusChangedForCard = { focused ->
                            if (focused) {
                                focusedEntryKey = entryKey
                                isNoteFocused = false
                            } else if (focusedEntryKey == entryKey) {
                                focusedEntryKey = null
                            }
                        },
                        onDecrement = {
                            val nextVal = (entry.actualStock - 1).coerceAtLeast(0)
                            updateEntry(
                                key = entryKey,
                                transform = { it.copy(actualStock = nextVal) },
                                clearRawOverride = true
                            )
                        },
                        onIncrement = {
                            val nextVal = (entry.actualStock + 1).coerceAtMost(99999)
                            updateEntry(
                                key = entryKey,
                                transform = { it.copy(actualStock = nextVal) },
                                clearRawOverride = true
                            )
                        },
                        onRawInputChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(5)
                            val parsed = digits.toIntOrNull() ?: 0
                            updateEntry(
                                key = entryKey,
                                transform = { it.copy(actualStock = parsed) },
                                rawTextOverride = digits
                            )
                        },
                        onMatchQuick = {
                            updateEntry(
                                key = entryKey,
                                transform = { it.copy(actualStock = it.systemStock, reason = "") },
                                clearRawOverride = true
                            )
                        },
                        onReasonChange = { reasonText ->
                            updateEntry(
                                key = entryKey,
                                transform = { it.copy(reason = reasonText) }
                            )
                        }
                    )
                }
            }

            // Ô ghi chú chung của phiếu kiểm kê (hỗ trợ BringIntoView khi mở bàn phím)
            item(key = "session_note_box") {
                val noteBringIntoView = remember { BringIntoViewRequester() }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isNoteFocused) Color(0xFFF8FAFF) else Color.White,
                    border = BorderStroke(
                        width = if (isNoteFocused) 2.dp else 1.dp,
                        color = if (isNoteFocused) ReportBlue else ReportCardBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(noteBringIntoView)
                ) {
                    Column(
                        modifier = Modifier.padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = activeSession.note,
                            onValueChange = { onUpdateSession(activeSession.copy(note = it)) },
                            label = { Text("Ghi chú biên bản kiểm kê (tùy chọn)", fontSize = 12.sp) },
                            placeholder = { Text("VD: Kiểm kê định kỳ cuối tuần khu vực kệ A...", fontSize = 12.sp) },
                            singleLine = false,
                            maxLines = 3,
                            enabled = !isCommittingAudit,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { state ->
                                    isNoteFocused = state.isFocused
                                    if (state.isFocused) {
                                        focusedEntryKey = null
                                        scope.launch {
                                            delay(150)
                                            noteBringIntoView.bringIntoView()
                                            delay(220)
                                            noteBringIntoView.bringIntoView()
                                        }
                                    }
                                }
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isCommittingAudit) {
                                    onUpdateSession(activeSession.copy(autoBalanceStock = !activeSession.autoBalanceStock))
                                }
                                .padding(vertical = 2.dp)
                        ) {
                            Checkbox(
                                checked = activeSession.autoBalanceStock,
                                onCheckedChange = { checked ->
                                    onUpdateSession(activeSession.copy(autoBalanceStock = checked))
                                },
                                enabled = !isCommittingAudit
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Tự động cân bằng tồn kho thực tế (Khuyến nghị)",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ReportInkPrimary
                                )
                                Text(
                                    text = "Đồng bộ variants.stock, products.totalStockQuantity & ghi sổ cái AUDIT_ADJUSTMENT.",
                                    fontSize = 11.sp,
                                    color = ReportInkMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        // Thanh hành động chốt phiếu gọn ở đáy — tự động ẩn mượt khi mở bàn phím để nhường trọn màn hình cho ô nhập
        AnimatedVisibility(
            visible = !isImeVisible,
            enter = expandVertically(
                animationSpec = tween(durationMillis = 180),
                expandFrom = Alignment.Bottom
            ) + fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = 160),
                shrinkTowards = Alignment.Bottom
            ) + fadeOut(animationSpec = tween(durationMillis = 120))
        ) {
            Surface(
                color = Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Button(
                        onClick = onRequestCommitConfirm,
                        enabled = !isCommittingAudit && activeSession.entries.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (activeSession.autoBalanceStock) ReportGreen else ReportInkPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        if (isCommittingAudit) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Đang chốt phiếu...", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        } else {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (activeSession.autoBalanceStock) {
                                    "Chốt & Cân bằng kho (${summary.discrepancyCount} lệch)"
                                } else {
                                    "Chốt biên bản (${summary.discrepancyCount} lệch)"
                                },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StocktakeEntryCard(
    entry: StocktakeEntryInput,
    displayInput: String,
    isCommittingAudit: Boolean,
    onFocusChangedForCard: (Boolean) -> Unit,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onRawInputChange: (String) -> Unit,
    onMatchQuick: () -> Unit,
    onReasonChange: (String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    var isStockFocused by remember { mutableStateOf(false) }
    var isReasonFocused by remember { mutableStateOf(false) }
    val isCardFocused = isStockFocused || isReasonFocused

    LaunchedEffect(isCardFocused) {
        onFocusChangedForCard(isCardFocused)
    }

    fun requestCardIntoView() {
        scope.launch {
            delay(130)
            bringIntoViewRequester.bringIntoView()
            delay(220)
            bringIntoViewRequester.bringIntoView()
        }
    }

    val v = entry.variance
    val (badgeText, badgeBg, badgeFg) = when {
        v == 0 -> Triple("Khớp tồn", ReportGreenBg, ReportGreen)
        v < 0 -> Triple("Thiếu $v (${formatSignedVnd(entry.varianceValue)})", ReportRedBg, ReportRed)
        else -> Triple("Thừa +$v (${formatSignedVnd(entry.varianceValue)})", ReportBlueBg, ReportBlue)
    }

    Surface(
        shape = RoundedCornerShape(13.dp),
        color = if (isCardFocused) Color(0xFFF8FAFF) else Color.White,
        border = BorderStroke(
            width = if (isCardFocused) 2.dp else if (v != 0) 1.5.dp else 1.dp,
            color = when {
                isCardFocused -> ReportBlue
                v < 0 -> Color(0xFFFCA5A5)
                v > 0 -> Color(0xFF93C5FD)
                else -> ReportCardBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoViewRequester)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = entry.productName,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ReportInkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "SKU: ${entry.sku.ifBlank { entry.variantId }} • ${entry.color} • Size ${entry.size}",
                        fontSize = 11.sp,
                        color = ReportInkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Tồn hệ thống: ${entry.systemStock} đôi • Đơn giá: ${formatVnd(entry.unitPrice)}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ReportInkSecondary
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = badgeFg,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Bộ nhập số lượng đếm thực tế đồng đều chiều cao 38dp (- / Input số / + / Khớp nhanh)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = "Thực tế:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = ReportInkSecondary
                )

                FilledTonalButton(
                    onClick = onDecrement,
                    enabled = !isCommittingAudit && entry.actualStock > 0,
                    shape = RoundedCornerShape(9.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = Color(0xFFF3F4F6),
                        contentColor = ReportInkPrimary
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(38.dp)
                ) {
                    Text("−", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }

                // Ô nhập số gọn 38dp khớp tuyệt đối chiều cao với nút - và +
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = Color.White,
                    border = BorderStroke(
                        width = if (isStockFocused) 1.5.dp else 1.dp,
                        color = if (isStockFocused) ReportBlue else Color(0xFFD1D5DB)
                    ),
                    modifier = Modifier
                        .width(76.dp)
                        .height(38.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicTextField(
                            value = displayInput,
                            onValueChange = onRawInputChange,
                            singleLine = true,
                            enabled = !isCommittingAudit,
                            textStyle = TextStyle(
                                textAlign = TextAlign.Center,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = ReportInkPrimary
                            ),
                            cursorBrush = SolidColor(ReportBlue),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { focusManager.clearFocus() }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { state ->
                                    isStockFocused = state.isFocused
                                    if (state.isFocused) {
                                        requestCardIntoView()
                                    }
                                }
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onIncrement,
                    enabled = !isCommittingAudit,
                    shape = RoundedCornerShape(9.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = Color(0xFFF3F4F6),
                        contentColor = ReportInkPrimary
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(38.dp)
                ) {
                    Text("+", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                }

                Spacer(modifier = Modifier.weight(1f))

                if (v != 0) {
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = Color(0xFFF3F4F6),
                        border = BorderStroke(1.dp, Color(0xFFD1D5DB)),
                        modifier = Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable(enabled = !isCommittingAudit, onClick = onMatchQuick)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Khớp",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = ReportInkPrimary
                            )
                        }
                    }
                }
            }

            // Nếu có chênh lệch -> ô nhập lý do gọn 38dp + dải chip lý do nhanh
            if (v != 0) {
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = Color.White,
                    border = BorderStroke(
                        width = if (isReasonFocused) 1.5.dp else 1.dp,
                        color = if (isReasonFocused) ReportBlue else Color(0xFFD1D5DB)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (entry.reason.isEmpty()) {
                            Text(
                                text = "Ghi chú lý do lệch tồn...",
                                fontSize = 12.sp,
                                color = ReportInkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = entry.reason,
                            onValueChange = onReasonChange,
                            singleLine = true,
                            enabled = !isCommittingAudit,
                            textStyle = TextStyle(
                                fontSize = 12.5.sp,
                                color = ReportInkPrimary,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(ReportBlue),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = { focusManager.clearFocus() }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { state ->
                                    isReasonFocused = state.isFocused
                                    if (state.isFocused) {
                                        requestCardIntoView()
                                    }
                                }
                        )
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(QUICK_AUDIT_REASONS) { reasonChip ->
                        val isSelReason = entry.reason.trim() == reasonChip
                        Surface(
                            shape = RoundedCornerShape(13.dp),
                            color = if (isSelReason) ReportInkPrimary else Color(0xFFF9FAFB),
                            border = BorderStroke(
                                1.dp,
                                if (isSelReason) ReportInkPrimary else ReportCardBorder
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(13.dp))
                                .clickable(enabled = !isCommittingAudit) {
                                    onReasonChange(reasonChip)
                                }
                        ) {
                            Text(
                                text = reasonChip,
                                fontSize = 10.5.sp,
                                fontWeight = if (isSelReason) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelReason) Color.White else ReportInkSecondary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StartStocktakeSetupCard(
    brands: List<Brand>,
    categories: List<Category>,
    isStartingSession: Boolean,
    bottomNavInset: Dp,
    onRevealTabBars: () -> Unit,
    onStartSession: (scopeType: String, scopeFilterId: String?, scopeLabel: String) -> Unit
) {
    val scrollState = rememberScrollState()
    val isNearTop by remember { derivedStateOf { scrollState.value <= 12 } }
    LaunchedEffect(isNearTop) {
        if (isNearTop) onRevealTabBars()
    }
    var selectedScopeType by remember { mutableStateOf("ALL") } // ALL, BRAND, CATEGORY, LOW_STOCK
    var selectedBrandId by remember(brands) { mutableStateOf(brands.firstOrNull()?.brandId ?: "") }
    var selectedCategoryId by remember(categories) { mutableStateOf(categories.firstOrNull()?.categoryId ?: "") }

    val lowThreshold = AdminReportAnalyticsEngine.LOW_STOCK_SKU_THRESHOLD
    val scopeOptions = listOf(
        "ALL" to "Toàn kho",
        "BRAND" to "Theo Hãng",
        "CATEGORY" to "Theo Danh mục",
        "LOW_STOCK" to "Hàng sắp hết (≤$lowThreshold)"
    )

    val resolvedFilterId = when (selectedScopeType) {
        "BRAND" -> selectedBrandId.ifBlank { null }
        "CATEGORY" -> selectedCategoryId.ifBlank { null }
        else -> null
    }
    val resolvedScopeLabel = when (selectedScopeType) {
        "BRAND" -> {
            val bName = brands.find { it.brandId == selectedBrandId }?.name ?: selectedBrandId.uppercase()
            "Hãng $bName"
        }
        "CATEGORY" -> {
            val cName = categories.find { it.categoryId == selectedCategoryId }?.name ?: selectedCategoryId
            "Danh mục $cName"
        }
        "LOW_STOCK" -> "Hàng sắp hết (≤$lowThreshold đôi)"
        else -> "Toàn kho"
    }

    val canStart = when (selectedScopeType) {
        "BRAND" -> selectedBrandId.isNotBlank()
        "CATEGORY" -> selectedCategoryId.isNotBlank()
        else -> true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + bottomNavInset),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            border = BorderStroke(1.dp, ReportCardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Tạo phiên kiểm kê kho thực tế",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ReportInkPrimary
                )
                Text(
                    text = "Chọn phạm vi kiểm đếm. Hệ thống sẽ chụp cứng tồn kho trực tiếp từ Server tại thời điểm mở phiên để đảm bảo đối chiếu chính xác tuyệt đối.",
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = ReportInkSecondary
                )

                Text(
                    text = "PHẠM VI KIỂM KÊ",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ReportInkMuted
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    scopeOptions.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { (code, label) ->
                                val isSel = selectedScopeType == code
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSel) ReportInkPrimary else Color(0xFFF9FAFB),
                                    border = BorderStroke(1.dp, if (isSel) ReportInkPrimary else ReportCardBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = !isStartingSession) { selectedScopeType = code }
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isSel) Color.White else ReportInkPrimary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = 11.dp, horizontal = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedScopeType == "BRAND") {
                    Text(
                        text = "CHỌN THƯƠNG HIỆU",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ReportInkMuted
                    )
                    if (brands.isEmpty()) {
                        Text("Chưa có dữ liệu thương hiệu.", fontSize = 12.sp, color = ReportRed)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(brands, key = { it.brandId }) { b ->
                                val isSel = selectedBrandId == b.brandId
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (isSel) ReportBlue else Color.White,
                                    border = BorderStroke(1.dp, if (isSel) ReportBlue else ReportCardBorder),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable(enabled = !isStartingSession) { selectedBrandId = b.brandId }
                                ) {
                                    Text(
                                        text = b.name,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSel) Color.White else ReportInkPrimary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedScopeType == "CATEGORY") {
                    Text(
                        text = "CHỌN DANH MỤC",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ReportInkMuted
                    )
                    if (categories.isEmpty()) {
                        Text("Chưa có dữ liệu danh mục.", fontSize = 12.sp, color = ReportRed)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(categories, key = { it.categoryId }) { c ->
                                val isSel = selectedCategoryId == c.categoryId
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (isSel) ReportBlue else Color.White,
                                    border = BorderStroke(1.dp, if (isSel) ReportBlue else ReportCardBorder),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable(enabled = !isStartingSession) { selectedCategoryId = c.categoryId }
                                ) {
                                    Text(
                                        text = c.name,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSel) Color.White else ReportInkPrimary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF0FDF4),
                    border = BorderStroke(1.dp, Color(0xFFBBF7D0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = ReportGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Quy trình an toàn kế toán: Trước khi chốt phiếu, hệ thống luôn hiển thị danh sách SKU chênh lệch để Admin xác nhận, tự phát hiện nếu tồn kho vừa thay đổi bởi đơn hàng mới, và khóa bất biến biên bản kiểm kê.",
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = Color(0xFF166534)
                        )
                    }
                }

                Button(
                    onClick = { onStartSession(selectedScopeType, resolvedFilterId, resolvedScopeLabel) },
                    enabled = !isStartingSession && canStart,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    if (isStartingSession) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Đang chụp tồn kho Server...", fontWeight = FontWeight.Bold)
                    } else {
                        Text(
                            text = "Bắt đầu phiên kiểm kê ($resolvedScopeLabel)",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditStatPill(
    label: String,
    value: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            color = fg.copy(alpha = 0.85f),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            fontSize = 11.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =============================================================================
// PHẦN C: LỊCH SỬ PHIẾU KIỂM KÊ ĐÃ CHỐT (`inventoryAudits`)
// =============================================================================
@Composable
private fun AuditHistorySection(
    auditHistory: List<InventoryAudit>,
    isLoadingHistory: Boolean,
    bottomNavInset: Dp,
    onRevealTabBars: () -> Unit,
    onInspectAudit: (InventoryAudit) -> Unit,
    onSaveAuditCsv: (InventoryAudit) -> Unit,
    onShareAuditCsv: (InventoryAudit) -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("vi-VN")) }
    val listState = rememberLazyListState()
    val isNearTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 12
        }
    }
    LaunchedEffect(isNearTop) {
        if (isNearTop) onRevealTabBars()
    }

    when {
        isLoadingHistory -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ReportInkPrimary)
            }
        }
        auditHistory.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Chưa có biên bản kiểm kê nào được chốt.\nHãy chuyển sang mục \"Kiểm kê mới\" để thực hiện phiên kiểm kê đầu tiên.",
                    fontSize = 13.sp,
                    color = ReportInkMuted,
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp
                )
            }
        }
        else -> {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp + bottomNavInset),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(auditHistory, key = { it.auditId.ifBlank { it.auditCode } }) { audit ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, ReportCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onInspectAudit(audit) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = audit.auditCode,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ReportInkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (audit.autoBalanced) ReportGreenBg else ReportBlueBg)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (audit.autoBalanced) "Đã cân bằng kho" else "Đối chiếu",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (audit.autoBalanced) ReportGreen else ReportBlue,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Text(
                                text = "${dateFmt.format(audit.createdAt.toDate())} • ${audit.createdByName} • Phạm vi: ${audit.scopeLabel}",
                                fontSize = 11.5.sp,
                                color = ReportInkMuted
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AuditStatPill(
                                    "Khớp / Kiểm",
                                    "${audit.matchedCount}/${audit.totalCheckedVariants}",
                                    Color(0xFFF3F4F6),
                                    ReportInkPrimary,
                                    Modifier.weight(1f)
                                )
                                AuditStatPill(
                                    "SKU lệch",
                                    "${audit.discrepancyCount}",
                                    if (audit.discrepancyCount > 0) ReportAmberBg else ReportGreenBg,
                                    if (audit.discrepancyCount > 0) ReportAmber else ReportGreen,
                                    Modifier.weight(1f)
                                )
                                AuditStatPill(
                                    "Chênh lệch",
                                    "${formatSignedPairs(audit.totalVarianceQty)} (${formatCompactVnd(audit.totalVarianceValue)})",
                                    when {
                                        audit.totalVarianceQty < 0 -> ReportRedBg
                                        audit.totalVarianceQty > 0 -> ReportBlueBg
                                        else -> ReportGreenBg
                                    },
                                    when {
                                        audit.totalVarianceQty < 0 -> ReportRed
                                        audit.totalVarianceQty > 0 -> ReportBlue
                                        else -> ReportGreen
                                    },
                                    Modifier.weight(1.4f)
                                )
                            }

                            if (!audit.note.isNullOrBlank()) {
                                Text(
                                    text = "Ghi chú: ${audit.note}",
                                    fontSize = 11.5.sp,
                                    color = ReportInkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            HorizontalDivider(color = Color(0xFFF3F4F6))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onInspectAudit(audit) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                ) {
                                    Text("Xem chi tiết", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { onSaveAuditCsv(audit) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                ) {
                                    Text("Lưu CSV", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                Button(
                                    onClick = { onShareAuditCsv(audit) },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(13.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Chia sẻ", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// CÁC HỘP THOẠI NGHIỆP VỤ KIỂM KÊ (XÁC NHẬN CHỐT / XUNG ĐỘT / CHI TIẾT / THÀNH CÔNG)
// =============================================================================
@Composable
internal fun ConfirmCommitAuditDialog(
    session: ActiveStocktakeSession,
    summary: AuditSummaryPreview,
    adminName: String,
    isCommitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isCommitting) onDismiss() },
        containerColor = Color.White,
        icon = {
            Icon(
                imageVector = if (summary.discrepancyCount > 0 && session.autoBalanceStock) {
                    Icons.Default.Warning
                } else {
                    Icons.Outlined.CheckCircle
                },
                contentDescription = null,
                tint = if (summary.discrepancyCount > 0 && session.autoBalanceStock) ReportAmber else ReportGreen
            )
        },
        title = {
            Text(
                text = if (session.autoBalanceStock) {
                    "Xác nhận chốt phiếu & cân bằng kho?"
                } else {
                    "Xác nhận lưu biên bản kiểm kê?"
                },
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.5.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 390.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DialogKvRow("Phạm vi", session.scopeLabel)
                DialogKvRow("Người kiểm", adminName)
                DialogKvRow(
                    "Chế độ",
                    if (session.autoBalanceStock) "Tự động cân bằng kho" else "Chỉ lập biên bản đối chiếu"
                )
                DialogKvRow("Kết quả", "Khớp ${summary.matchedCount}/${summary.totalChecked} • Lệch ${summary.discrepancyCount} SKU")
                DialogKvRow(
                    "Tổng chênh lệch",
                    "${formatSignedPairs(summary.totalVarianceQty)} (${formatSignedVnd(summary.totalVarianceValue)})"
                )

                if (summary.discrepantItems.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ReportGreenBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "100% biến thể trong phạm vi khớp hoàn toàn với tồn hệ thống. Biên bản sẽ được lưu bất biến làm chứng từ xác nhận.",
                            fontSize = 12.sp,
                            color = ReportGreen,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else {
                    HorizontalDivider(color = ReportCardBorder)
                    Text(
                        text = "DANH SÁCH SKU CHÊNH LỆCH (${summary.discrepantItems.size})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ReportInkMuted
                    )
                    summary.discrepantItems.forEach { item ->
                        val isShort = item.variance < 0
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isShort) Color(0xFFFEF2F2) else Color(0xFFEFF6FF),
                            border = BorderStroke(1.dp, if (isShort) Color(0xFFFECACA) else Color(0xFFBFDBFE)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(9.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "${item.productName} (${item.color} • Size ${item.size})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ReportInkPrimary
                                )
                                Text(
                                    text = "SKU: ${item.sku.ifBlank { item.variantId }} | HT: ${item.systemStock} → TT: ${item.actualStock} (${formatSignedPairs(item.variance)} • ${formatSignedVnd(item.varianceValue)})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isShort) ReportRed else ReportBlue
                                )
                                if (!item.reason.isNullOrBlank()) {
                                    Text(
                                        text = "Lý do: ${item.reason}",
                                        fontSize = 11.sp,
                                        color = ReportInkSecondary
                                    )
                                }
                            }
                        }
                    }

                    if (session.autoBalanceStock) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ReportAmberBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Lưu ý: Tồn kho các SKU lệch sẽ được cập nhật ngay về số đếm thực tế, tổng kho sản phẩm được đồng bộ lại, ghi sổ cái AUDIT_ADJUSTMENT và khóa bất biến biên bản.",
                                fontSize = 11.5.sp,
                                color = Color(0xFF92400E),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isCommitting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (session.autoBalanceStock) ReportGreen else ReportInkPrimary
                )
            ) {
                Text(
                    text = if (isCommitting) "Đang xử lý..." else "Xác nhận chốt phiếu",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isCommitting) {
                Text("Kiểm tra lại", color = ReportInkMuted)
            }
        }
    )
}

@Composable
internal fun AuditConcurrencyConflictDialog(
    conflicts: List<StockConflictItem>,
    isCommitting: Boolean,
    onRefreshWithLiveStock: () -> Unit,
    onForceOverwrite: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isCommitting) onDismiss() },
        containerColor = Color.White,
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = ReportRed) },
        title = {
            Text(
                text = "Phát hiện thay đổi tồn kho đồng thời!",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.5.sp,
                color = ReportRed
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Trong lúc bạn đang đếm kho, có ${conflicts.size} SKU vừa phát sinh giao dịch mới trên hệ thống (đơn đặt/hủy/nhập kho):",
                    fontSize = 12.5.sp,
                    color = ReportInkSecondary
                )
                conflicts.forEach { c ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ReportRedBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${c.productName} (${c.color} • Size ${c.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = ReportInkPrimary
                            )
                            Text(
                                text = "Chụp lúc mở: ${c.snapshotSystemStock} → Tồn Server mới: ${c.liveSystemStock} | Bạn nhập: ${c.enteredActualStock}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ReportRed
                            )
                        }
                    }
                }
                Text(
                    text = "Khuyến nghị bấm \"Cập nhật tồn mới để kiểm lại\" để tránh ghi đè nhầm đơn khách vừa đặt.",
                    fontSize = 11.5.sp,
                    color = ReportInkMuted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onRefreshWithLiveStock,
                enabled = !isCommitting,
                colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary)
            ) {
                Text("Cập nhật tồn mới", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onForceOverwrite, enabled = !isCommitting) {
                Text("Vẫn ghi đè thực tế", color = ReportRed, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
internal fun AuditCommittedSuccessDialog(
    audit: InventoryAudit,
    onSaveCsv: () -> Unit,
    onShareCsv: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        icon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ReportGreen) },
        title = {
            Text(
                text = "Đã chốt biên bản ${audit.auditCode}!",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.5.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (audit.autoBalanced) {
                        "Tồn kho thực tế và sổ cái AUDIT_ADJUSTMENT đã được đồng bộ thành công."
                    } else {
                        "Biên bản đối chiếu đã được lưu bất biến thành công."
                    },
                    fontSize = 12.5.sp,
                    color = ReportInkSecondary
                )
                DialogKvRow("Phạm vi", audit.scopeLabel)
                DialogKvRow("Khớp / Kiểm", "${audit.matchedCount}/${audit.totalCheckedVariants} SKU")
                DialogKvRow("Lệch tồn", "${audit.discrepancyCount} SKU (${formatSignedPairs(audit.totalVarianceQty)})")
                DialogKvRow("Giá trị lệch", formatSignedVnd(audit.totalVarianceValue))
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSaveCsv) {
                    Text("Lưu CSV", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onShareCsv,
                    colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary)
                ) {
                    Text("Chia sẻ CSV", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng", color = ReportInkMuted)
            }
        }
    )
}

@Composable
internal fun AuditDetailDialog(
    audit: InventoryAudit,
    onSaveCsv: () -> Unit,
    onShareCsv: () -> Unit,
    onDismiss: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.forLanguageTag("vi-VN")) }
    var onlyDiscrepant by remember(audit.auditId) { mutableStateOf(audit.discrepancyCount > 0) }
    val visibleItems = remember(audit.items, onlyDiscrepant) {
        if (onlyDiscrepant) audit.items.filter { it.variance != 0 } else audit.items
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.86f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Biên bản ${audit.auditCode}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReportInkPrimary
                        )
                        Text(
                            text = "${dateFmt.format(audit.createdAt.toDate())} • ${audit.createdByName}",
                            fontSize = 11.5.sp,
                            color = ReportInkMuted
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng")
                    }
                }
                HorizontalDivider(color = ReportCardBorder)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF9FAFB))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    DialogKvRow("Phạm vi", audit.scopeLabel)
                    DialogKvRow(
                        "Chế độ",
                        if (audit.autoBalanced) "Đã tự động cân bằng kho" else "Chỉ lập biên bản đối chiếu"
                    )
                    DialogKvRow("Thống kê", "Khớp ${audit.matchedCount}/${audit.totalCheckedVariants} • Lệch ${audit.discrepancyCount}")
                    DialogKvRow(
                        "Tổng lệch",
                        "${formatSignedPairs(audit.totalVarianceQty)} (${formatSignedVnd(audit.totalVarianceValue)})"
                    )
                    if (!audit.note.isNullOrBlank()) {
                        DialogKvRow("Ghi chú", audit.note)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val f1 = onlyDiscrepant
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (f1) ReportInkPrimary else Color(0xFFF3F4F6),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onlyDiscrepant = true }
                    ) {
                        Text(
                            text = "Chỉ SKU lệch (${audit.discrepancyCount})",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (f1) Color.White else ReportInkSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (!f1) ReportInkPrimary else Color(0xFFF3F4F6),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onlyDiscrepant = false }
                    ) {
                        Text(
                            text = "Toàn bộ (${audit.items.size})",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (!f1) Color.White else ReportInkSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (visibleItems.isEmpty()) {
                        item {
                            Text(
                                text = "Không có dòng SKU nào trong chế độ lọc này.",
                                fontSize = 12.5.sp,
                                color = ReportInkMuted,
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        }
                    } else {
                        items(visibleItems, key = { "${it.productId}::${it.variantId}" }) { item ->
                            val v = item.variance
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFFF9FAFB),
                                border = BorderStroke(1.dp, ReportCardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = "${item.productName} (${item.color} • Size ${item.size})",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ReportInkPrimary
                                    )
                                    Text(
                                        text = "SKU: ${item.sku.ifBlank { item.variantId }} | HT: ${item.systemStock} → TT: ${item.actualStock}",
                                        fontSize = 11.5.sp,
                                        color = ReportInkSecondary
                                    )
                                    Text(
                                        text = when {
                                            v == 0 -> "Kết luận: Khớp tồn"
                                            v < 0 -> "Thiếu ${formatSignedPairs(v)} (${formatSignedVnd(item.varianceValue)})"
                                            else -> "Thừa ${formatSignedPairs(v)} (${formatSignedVnd(item.varianceValue)})"
                                        },
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = when {
                                            v < 0 -> ReportRed
                                            v > 0 -> ReportBlue
                                            else -> ReportGreen
                                        }
                                    )
                                    if (!item.reason.isNullOrBlank()) {
                                        Text(
                                            text = "Lý do: ${item.reason}",
                                            fontSize = 11.sp,
                                            color = ReportInkMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = ReportCardBorder)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onSaveCsv,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Text("Lưu CSV", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Button(
                        onClick = onShareCsv,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Chia sẻ CSV", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DialogKvRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$label:",
            fontSize = 12.sp,
            color = ReportInkMuted,
            modifier = Modifier.widthIn(min = 96.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = ReportInkPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

internal fun formatSignedPairs(qty: Int): String = when {
    qty > 0 -> "+$qty đôi"
    qty < 0 -> "$qty đôi"
    else -> "0 đôi"
}
