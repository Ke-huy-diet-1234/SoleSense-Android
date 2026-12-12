package com.example.solesense.ui.admin.report

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import com.example.solesense.model.catalog.InventoryAudit
import com.example.solesense.repository.AdminReportAnalyticsEngine
import com.example.solesense.repository.AdminReportBundle
import com.example.solesense.repository.AdminReportRepository
import com.example.solesense.repository.AuditConcurrencyConflictException
import com.example.solesense.repository.BusinessReportSummary
import com.example.solesense.repository.OrderFlowRules
import com.example.solesense.repository.RealTopProductSummary
import com.example.solesense.repository.ReportTimeRange
import com.example.solesense.repository.StockConflictItem
import com.example.solesense.repository.StockMovementRow
import com.example.solesense.utils.CsvExportHelper
import com.example.solesense.utils.UserSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminInventoryReportScreen(
    adminUid: String,
    adminName: String,
    currentUserRole: String = "ADMIN",
    onBackClick: () -> Unit,
    onOpenProduct: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reportRepository = remember { AdminReportRepository() }

    // Kiểm soát RBAC phòng thủ nhiều lớp — chỉ ADMIN mới được truy cập Module 6
    val sessionUser by UserSessionManager.currentUser.collectAsState()
    val effectiveRole = remember(currentUserRole, sessionUser?.role) {
        val sessionRole = sessionUser?.role?.trim()?.uppercase(Locale.ROOT)
        val paramRole = currentUserRole.trim().uppercase(Locale.ROOT)
        when {
            sessionRole != null && sessionRole != "ADMIN" -> sessionRole
            paramRole != "ADMIN" -> paramRole
            else -> "ADMIN"
        }
    }
    val isAdmin = OrderFlowRules.canManageUsers(effectiveRole)

    if (!isAdmin) {
        BackHandler(onBack = onBackClick)
        Scaffold(
            containerColor = ReportBgColor,
            topBar = {
                Surface(color = Color.White, shadowElevation = 1.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBackClick, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Kiểm kê kho & Báo cáo",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReportInkPrimary
                        )
                    }
                }
            }
        ) { pad ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, ReportCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = ReportRed,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "Không có quyền truy cập",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReportInkPrimary
                        )
                        Text(
                            text = "Module Kiểm kê kho & Báo cáo dữ liệu thực chỉ dành riêng cho tài khoản Quản trị viên (ADMIN).",
                            fontSize = 13.sp,
                            color = ReportInkSecondary,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onBackClick,
                            colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Quay lại", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        return
    }

    // Trạng thái điều hướng 3 tab chính & bộ lọc thời gian (Mặc định ALL để khớp 100% với Dashboard ngoài)
    var activeTab by rememberSaveable { mutableStateOf("ANALYTICS") } // ANALYTICS, STOCKTAKE, EXPORT
    var stocktakeSubMode by rememberSaveable { mutableStateOf("LEDGER") } // LEDGER, SESSION, HISTORY
    var selectedRangeName by rememberSaveable { mutableStateOf(ReportTimeRange.ALL.name) }
    val selectedRange = remember(selectedRangeName) {
        runCatching { ReportTimeRange.valueOf(selectedRangeName) }.getOrDefault(ReportTimeRange.ALL)
    }
    var customStartMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    var customEndMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    var showCustomDateDialog by remember { mutableStateOf(false) }

    // Dữ liệu gốc tải từ Firestore (tính toán lại 100% trên RAM khi đổi bộ lọc -> 0 lượt đọc phát sinh)
    var reportBundle by remember { mutableStateOf<AdminReportBundle?>(null) }
    var isLoadingBundle by remember { mutableStateOf(true) }
    var loadErrorMessage by remember { mutableStateOf<String?>(null) }

    var auditHistory by remember { mutableStateOf<List<InventoryAudit>>(emptyList()) }
    var isLoadingHistory by remember { mutableStateOf(true) }

    // Trạng thái phiên kiểm kê (Tab 2)
    var activeSession by remember { mutableStateOf<ActiveStocktakeSession?>(null) }
    var isStartingSession by remember { mutableStateOf(false) }
    var isCommittingAudit by remember { mutableStateOf(false) }
    var showCommitConfirmDialog by remember { mutableStateOf(false) }
    var showDiscardSessionDialog by remember { mutableStateOf(false) }
    var concurrencyConflicts by remember { mutableStateOf<List<StockConflictItem>?>(null) }
    var committedAuditSuccess by remember { mutableStateOf<InventoryAudit?>(null) }
    var inspectingAudit by remember { mutableStateOf<InventoryAudit?>(null) }

    // Trạng thái SAF CreateDocument cho API 26–28 (hoặc lưu thư mục tùy chọn)
    var pendingSafCsv by remember { mutableStateOf<Pair<String, String>?>(null) }
    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(CsvExportHelper.CSV_MIME_TYPE)
    ) { uri ->
        val payload = pendingSafCsv
        pendingSafCsv = null
        if (uri != null && payload != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    CsvExportHelper.writeCsvToUri(context, uri, payload.first, payload.second)
                }
                res.onSuccess { saved ->
                    Toast.makeText(context, "Đã lưu file ${saved.fileName}!", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(context, "Lỗi lưu file CSV: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun triggerSaveCsv(fileName: String, csvContent: String) {
        if (CsvExportHelper.canSaveDirectlyToDownloads()) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    CsvExportHelper.saveCsvToDownloads(context, fileName, csvContent)
                }
                res.onSuccess { saved ->
                    Toast.makeText(context, "Đã lưu: ${saved.displayLocation}", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(context, "Không thể lưu CSV: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        } else {
            val safeName = CsvExportHelper.sanitizeFileName(fileName)
            pendingSafCsv = safeName to csvContent
            createDocumentLauncher.launch(safeName)
        }
    }

    fun triggerShareCsv(fileName: String, csvContent: String) {
        scope.launch {
            val res = CsvExportHelper.shareCsv(context, fileName, csvContent)
            res.onFailure { err ->
                Toast.makeText(context, "Không thể chia sẻ CSV: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun refreshAllData(forceRefresh: Boolean) {
        scope.launch {
            isLoadingBundle = true
            isLoadingHistory = true
            loadErrorMessage = null

            val bundleRes = reportRepository.loadFullReportBundle(forceRefresh = forceRefresh)
            bundleRes.onSuccess { bundle ->
                reportBundle = bundle
            }.onFailure { err ->
                loadErrorMessage = err.message ?: "Không thể tải dữ liệu báo cáo lúc này."
            }
            isLoadingBundle = false

            reportRepository.fetchAuditHistory().onSuccess { list ->
                auditHistory = list
            }
            isLoadingHistory = false
        }
    }

    LaunchedEffect(Unit) {
        refreshAllData(forceRefresh = false)
    }

    // Tính toán kỳ lọc & báo cáo tức thì trên RAM (0 Firestore Reads khi chuyển chip)
    val shortDateFmt = remember { SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN")) }
    val activeDateRange = remember(selectedRange, customStartMillis, customEndMillis, reportBundle?.loadedAtMillis) {
        AdminReportAnalyticsEngine.resolveDateRange(
            range = selectedRange,
            nowMillis = System.currentTimeMillis(),
            customStartMillis = customStartMillis,
            customEndMillis = customEndMillis
        )
    }
    val activeRangeLabel = remember(selectedRange, customStartMillis, customEndMillis) {
        if (selectedRange == ReportTimeRange.CUSTOM && (customStartMillis != null || customEndMillis != null)) {
            val s = customStartMillis?.let { shortDateFmt.format(Date(it)) } ?: "..."
            val e = customEndMillis?.let { shortDateFmt.format(Date(it)) } ?: "..."
            "$s - $e"
        } else {
            selectedRange.label
        }
    }

    val businessReport = remember(reportBundle, activeDateRange) {
        reportBundle?.let { bundle ->
            AdminReportAnalyticsEngine.computeBusinessReport(bundle, activeDateRange)
        }
    }
    val stockMovementRows = remember(reportBundle, activeDateRange) {
        reportBundle?.let { bundle ->
            AdminReportAnalyticsEngine.computeStockMovementSummary(bundle, activeDateRange)
        }.orEmpty()
    }

    fun hasUnsavedSessionChanges(session: ActiveStocktakeSession): Boolean {
        return session.entries.any { it.variance != 0 || it.reason.isNotBlank() } || session.note.isNotBlank()
    }

    fun requestCloseActiveSession() {
        val sess = activeSession ?: return
        if (hasUnsavedSessionChanges(sess)) {
            showDiscardSessionDialog = true
        } else {
            activeSession = null
        }
    }

    fun executeCommitStocktake(allowOverwriteConcurrent: Boolean) {
        val sess = activeSession ?: return
        if (isCommittingAudit) return
        scope.launch {
            isCommittingAudit = true
            val res = reportRepository.commitStocktakeAudit(
                scopeType = sess.scopeType,
                scopeLabel = sess.scopeLabel,
                adminUid = adminUid,
                adminName = adminName,
                note = sess.note,
                entries = sess.entries,
                scopeFilterId = sess.scopeFilterId,
                autoBalanceStock = sess.autoBalanceStock,
                allowOverwriteConcurrentChange = allowOverwriteConcurrent
            )
            res.onSuccess { createdAudit ->
                showCommitConfirmDialog = false
                concurrencyConflicts = null
                activeSession = null
                committedAuditSuccess = createdAudit
                stocktakeSubMode = "HISTORY"
                auditHistory = listOf(createdAudit) + auditHistory.filterNot { it.auditId == createdAudit.auditId }
                // Làm mới nền để KPI tồn kho & bảng Nhập-Xuất-Tồn đồng bộ ngay
                launch {
                    reportRepository.loadFullReportBundle(forceRefresh = true).onSuccess { refreshed ->
                        reportBundle = refreshed
                    }
                    reportRepository.fetchAuditHistory().onSuccess { refreshedHistory ->
                        auditHistory = refreshedHistory
                    }
                }
            }.onFailure { err ->
                showCommitConfirmDialog = false
                if (err is AuditConcurrencyConflictException) {
                    concurrencyConflicts = err.conflicts
                } else {
                    Toast.makeText(
                        context,
                        err.message ?: "Không thể chốt phiếu kiểm kê lúc này!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            isCommittingAudit = false
        }
    }

    // Thứ tự ưu tiên nút Back hệ thống
    BackHandler {
        when {
            isCommittingAudit || isStartingSession -> Unit
            concurrencyConflicts != null -> concurrencyConflicts = null
            showCommitConfirmDialog -> showCommitConfirmDialog = false
            committedAuditSuccess != null -> committedAuditSuccess = null
            inspectingAudit != null -> inspectingAudit = null
            showCustomDateDialog -> showCustomDateDialog = false
            showDiscardSessionDialog -> showDiscardSessionDialog = false
            activeSession != null && activeTab == "STOCKTAKE" && stocktakeSubMode == "SESSION" -> {
                requestCloseActiveSession()
            }
            else -> onBackClick()
        }
    }

    val mainTabs = listOf(
        "ANALYTICS" to "Báo cáo thực tế",
        "STOCKTAKE" to "Kiểm kê kho",
        "EXPORT" to "Xuất CSV"
    )

    // Trạng thái tự động ẩn/hiện đồng bộ cả thanh tab chính & tab phụ khi cuộn xuống/lên
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val bottomNavInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var tabBarsVisible by remember { mutableStateOf(true) }
    val hideBarsForSessionIme = isImeVisible &&
        activeTab == "STOCKTAKE" &&
        stocktakeSubMode == "SESSION" &&
        activeSession != null
    val effectiveTabBarsVisible = tabBarsVisible && !hideBarsForSessionIme

    LaunchedEffect(activeTab, stocktakeSubMode, activeSession != null) {
        tabBarsVisible = true
    }

    val scrollThresholdPx = remember(density) {
        with(density) { 8.dp.toPx().coerceIn(16f, 24f) }
    }
    val tabBarsNestedScroll = remember(scrollThresholdPx, activeTab, stocktakeSubMode) {
        var accumulatedY = 0f
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val verticalConsumed = consumed.y
                val verticalTotal = consumed.y + available.y
                val horizontalTotal = consumed.x + available.x
                // Bỏ qua các thao tác vuốt ngang (chip lọc thời gian, biểu đồ ngang, chip lý do)
                if (abs(verticalTotal) <= abs(horizontalTotal)) {
                    return Offset.Zero
                }

                if (verticalConsumed < -0.5f) {
                    // Cuộn xuống nội dung bên dưới -> ẩn mượt thanh tab để tối ưu không gian hiển thị
                    if (accumulatedY > 0f) accumulatedY = 0f
                    accumulatedY += verticalConsumed
                    if (accumulatedY <= -scrollThresholdPx) {
                        if (tabBarsVisible) tabBarsVisible = false
                        accumulatedY = 0f
                    }
                } else if (verticalTotal > 0.5f) {
                    // Cuộn ngược lên hoặc kéo xuống tại đỉnh danh sách -> hiện lại mượt thanh tab
                    if (accumulatedY < 0f) accumulatedY = 0f
                    accumulatedY += verticalTotal
                    if (accumulatedY >= scrollThresholdPx) {
                        if (!tabBarsVisible) tabBarsVisible = true
                        accumulatedY = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }

    Scaffold(
        containerColor = ReportBgColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(color = Color.White, shadowElevation = 1.dp) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 6.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    if (activeSession != null && hasUnsavedSessionChanges(activeSession!!)) {
                                        showDiscardSessionDialog = true
                                    } else {
                                        onBackClick()
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Kiểm kê kho & Báo cáo",
                                    fontSize = 16.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ReportInkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "100% chứng từ giao dịch thực • ADMIN",
                                    fontSize = 11.sp,
                                    color = ReportInkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = { refreshAllData(forceRefresh = true) },
                            enabled = !isLoadingBundle && !isCommittingAudit
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Làm mới dữ liệu",
                                tint = ReportInkPrimary
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = effectiveTabBarsVisible,
                        enter = expandVertically(
                            animationSpec = tween(durationMillis = 220),
                            expandFrom = Alignment.Top
                        ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                        exit = shrinkVertically(
                            animationSpec = tween(durationMillis = 200),
                            shrinkTowards = Alignment.Top
                        ) + fadeOut(animationSpec = tween(durationMillis = 140))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            mainTabs.forEach { (code, label) ->
                                val isSel = activeTab == code
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isSel) ReportInkPrimary else Color(0xFFF3F4F6),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { activeTab = code }
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        color = if (isSel) Color.White else ReportInkSecondary,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
                .nestedScroll(tabBarsNestedScroll)
        ) {
            when {
                isLoadingBundle && reportBundle == null -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = ReportInkPrimary)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Đang tổng hợp dữ liệu thực từ chứng từ...",
                            fontSize = 13.sp,
                            color = ReportInkMuted
                        )
                    }
                }
                loadErrorMessage != null && reportBundle == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = ReportRed,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = loadErrorMessage ?: "Lỗi tải dữ liệu",
                            fontSize = 13.5.sp,
                            color = ReportInkSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { refreshAllData(forceRefresh = true) },
                            colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Thử lại", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                else -> {
                    val safeBundle = reportBundle
                    val safeReport = businessReport
                    when (activeTab) {
                        "STOCKTAKE" -> {
                            AdminStocktakeTabContent(
                                rangeLabel = activeRangeLabel,
                                movementRows = stockMovementRows,
                                brands = safeBundle?.brands.orEmpty(),
                                categories = safeBundle?.categories.orEmpty(),
                                auditHistory = auditHistory,
                                isLoadingHistory = isLoadingHistory,
                                activeSession = activeSession,
                                isStartingSession = isStartingSession,
                                isCommittingAudit = isCommittingAudit,
                                subMode = stocktakeSubMode,
                                onSubModeChange = { stocktakeSubMode = it },
                                onStartSession = { sType, sFilterId, sLabel ->
                                    if (isStartingSession) return@AdminStocktakeTabContent
                                    scope.launch {
                                        isStartingSession = true
                                        reportRepository.fetchLiveCatalogVariants(sType, sFilterId)
                                            .onSuccess { liveEntries ->
                                                if (liveEntries.isEmpty()) {
                                                    Toast.makeText(
                                                        context,
                                                        "Không tìm thấy biến thể nào trong phạm vi \"$sLabel\".",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                } else {
                                                    activeSession = ActiveStocktakeSession(
                                                        scopeType = sType,
                                                        scopeFilterId = sFilterId,
                                                        scopeLabel = sLabel,
                                                        entries = liveEntries,
                                                        autoBalanceStock = true
                                                    )
                                                }
                                            }
                                            .onFailure { err ->
                                                Toast.makeText(
                                                    context,
                                                    err.message ?: "Không thể chụp tồn kho lúc này.",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        isStartingSession = false
                                    }
                                },
                                onUpdateSession = { activeSession = it },
                                onRequestCloseSession = { requestCloseActiveSession() },
                                onRequestCommitConfirm = { showCommitConfirmDialog = true },
                                onInspectAudit = { inspectingAudit = it },
                                onSaveAuditCsv = { audit ->
                                    val csv = AdminReportAnalyticsEngine.generateAuditCsv(audit)
                                    triggerSaveCsv(CsvExportHelper.buildAuditFileName(audit.auditCode), csv)
                                },
                                onShareAuditCsv = { audit ->
                                    val csv = AdminReportAnalyticsEngine.generateAuditCsv(audit)
                                    triggerShareCsv(CsvExportHelper.buildAuditFileName(audit.auditCode), csv)
                                },
                                isSubTabBarVisible = effectiveTabBarsVisible,
                                isImeVisible = isImeVisible,
                                bottomNavInset = bottomNavInset,
                                onRevealTabBars = { tabBarsVisible = true },
                                onProductClick = onOpenProduct
                            )
                        }
                        "EXPORT" -> {
                            if (safeReport != null) {
                                ExportCenterTabContent(
                                    selectedRange = selectedRange,
                                    activeRangeLabel = activeRangeLabel,
                                    report = safeReport,
                                    movementRows = stockMovementRows,
                                    auditHistory = auditHistory,
                                    bottomNavInset = bottomNavInset,
                                    onRevealTabBars = { tabBarsVisible = true },
                                    onSelectRange = { range ->
                                        if (range == ReportTimeRange.CUSTOM) {
                                            showCustomDateDialog = true
                                        } else {
                                            selectedRangeName = range.name
                                        }
                                    },
                                    onSaveRevenueCsv = {
                                        val csv = AdminReportAnalyticsEngine.generateRevenueCsv(safeReport, activeRangeLabel)
                                        triggerSaveCsv(CsvExportHelper.buildDailyFileName("SoleSense_DoanhThu"), csv)
                                    },
                                    onShareRevenueCsv = {
                                        val csv = AdminReportAnalyticsEngine.generateRevenueCsv(safeReport, activeRangeLabel)
                                        triggerShareCsv(CsvExportHelper.buildDailyFileName("SoleSense_DoanhThu"), csv)
                                    },
                                    onSaveInventoryCsv = {
                                        val csv = AdminReportAnalyticsEngine.generateInventoryCsv(stockMovementRows, activeRangeLabel)
                                        triggerSaveCsv(CsvExportHelper.buildDailyFileName("SoleSense_NhapXuatTon"), csv)
                                    },
                                    onShareInventoryCsv = {
                                        val csv = AdminReportAnalyticsEngine.generateInventoryCsv(stockMovementRows, activeRangeLabel)
                                        triggerShareCsv(CsvExportHelper.buildDailyFileName("SoleSense_NhapXuatTon"), csv)
                                    },
                                    onSaveAuditCsv = { audit ->
                                        val csv = AdminReportAnalyticsEngine.generateAuditCsv(audit)
                                        triggerSaveCsv(CsvExportHelper.buildAuditFileName(audit.auditCode), csv)
                                    },
                                    onShareAuditCsv = { audit ->
                                        val csv = AdminReportAnalyticsEngine.generateAuditCsv(audit)
                                        triggerShareCsv(CsvExportHelper.buildAuditFileName(audit.auditCode), csv)
                                    },
                                    onOpenNewStocktake = {
                                        activeTab = "STOCKTAKE"
                                        stocktakeSubMode = "SESSION"
                                    }
                                )
                            }
                        }
                        else -> {
                            if (safeReport != null) {
                                AnalyticsTabContent(
                                    selectedRange = selectedRange,
                                    activeRangeLabel = activeRangeLabel,
                                    report = safeReport,
                                    bottomNavInset = bottomNavInset,
                                    onRevealTabBars = { tabBarsVisible = true },
                                    onProductClick = onOpenProduct,
                                    onSelectRange = { range ->
                                        if (range == ReportTimeRange.CUSTOM) {
                                            showCustomDateDialog = true
                                        } else {
                                            selectedRangeName = range.name
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // HỘP THOẠI CHỌN KHOẢNG NGÀY TÙY CHỈNH
    // =========================================================================
    if (showCustomDateDialog) {
        CustomDateRangeDialog(
            initialStartMillis = customStartMillis,
            initialEndMillis = customEndMillis,
            onDismiss = { showCustomDateDialog = false },
            onApply = { startMs, endMs ->
                customStartMillis = startMs
                customEndMillis = endMs
                selectedRangeName = ReportTimeRange.CUSTOM.name
                showCustomDateDialog = false
            }
        )
    }

    // =========================================================================
    // HỘP THOẠI XÁC NHẬN CHỐT PHIẾU KIỂM KÊ (BẮT BUỘC TRƯỚC KHI CÂN BẰNG KHO)
    // =========================================================================
    val sessionForConfirm = activeSession
    if (showCommitConfirmDialog && sessionForConfirm != null) {
        val summaryPreview = remember(sessionForConfirm.entries) {
            AdminReportAnalyticsEngine.calculateAuditSummary(sessionForConfirm.entries)
        }
        ConfirmCommitAuditDialog(
            session = sessionForConfirm,
            summary = summaryPreview,
            adminName = adminName,
            isCommitting = isCommittingAudit,
            onDismiss = { showCommitConfirmDialog = false },
            onConfirm = { executeCommitStocktake(allowOverwriteConcurrent = false) }
        )
    }

    // =========================================================================
    // HỘP THOẠI XỬ LÝ XUNG ĐỘT TỒN KHO ĐỒNG THỜI (TOCTOU)
    // =========================================================================
    val activeConflicts = concurrencyConflicts
    if (activeConflicts != null && activeSession != null) {
        AuditConcurrencyConflictDialog(
            conflicts = activeConflicts,
            isCommitting = isCommittingAudit,
            onRefreshWithLiveStock = {
                val liveMap = activeConflicts.associateBy({ "${it.productId}::${it.variantId}" }, { it.liveSystemStock })
                val currentSess = activeSession
                if (currentSess != null) {
                    val refreshedEntries = currentSess.entries.map { entry ->
                        val live = liveMap[stocktakeEntryKey(entry)]
                        if (live != null) entry.copy(systemStock = live) else entry
                    }
                    activeSession = currentSess.copy(entries = refreshedEntries)
                }
                concurrencyConflicts = null
                Toast.makeText(
                    context,
                    "Đã cập nhật tồn hệ thống mới nhất cho ${activeConflicts.size} SKU — vui lòng kiểm lại trước khi chốt!",
                    Toast.LENGTH_LONG
                ).show()
            },
            onForceOverwrite = {
                executeCommitStocktake(allowOverwriteConcurrent = true)
            },
            onDismiss = { concurrencyConflicts = null }
        )
    }

    // =========================================================================
    // HỘP THOẠI THÀNH CÔNG SAU KHI CHỐT BIÊN BẢN (XUẤT CSV NGAY)
    // =========================================================================
    committedAuditSuccess?.let { created ->
        AuditCommittedSuccessDialog(
            audit = created,
            onSaveCsv = {
                val csv = AdminReportAnalyticsEngine.generateAuditCsv(created)
                triggerSaveCsv(CsvExportHelper.buildAuditFileName(created.auditCode), csv)
            },
            onShareCsv = {
                val csv = AdminReportAnalyticsEngine.generateAuditCsv(created)
                triggerShareCsv(CsvExportHelper.buildAuditFileName(created.auditCode), csv)
            },
            onDismiss = { committedAuditSuccess = null }
        )
    }

    // =========================================================================
    // HỘP THOẠI XEM CHI TIẾT BIÊN BẢN LỊCH SỬ
    // =========================================================================
    inspectingAudit?.let { audit ->
        AuditDetailDialog(
            audit = audit,
            onSaveCsv = {
                val csv = AdminReportAnalyticsEngine.generateAuditCsv(audit)
                triggerSaveCsv(CsvExportHelper.buildAuditFileName(audit.auditCode), csv)
            },
            onShareCsv = {
                val csv = AdminReportAnalyticsEngine.generateAuditCsv(audit)
                triggerShareCsv(CsvExportHelper.buildAuditFileName(audit.auditCode), csv)
            },
            onDismiss = { inspectingAudit = null }
        )
    }

    // =========================================================================
    // HỘP THOẠI XÁC NHẬN THOÁT PHIÊN KIỂM KÊ CHƯA LƯU
    // =========================================================================
    if (showDiscardSessionDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardSessionDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Hủy phiên kiểm kê đang nhập?",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.5.sp
                )
            },
            text = {
                Text(
                    text = "Các số lượng đếm thực tế và ghi chú bạn vừa nhập chưa được chốt sẽ bị xóa. Tồn kho hệ thống không bị ảnh hưởng.",
                    fontSize = 13.sp,
                    color = ReportInkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        activeSession = null
                        showDiscardSessionDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ReportRed)
                ) {
                    Text("Hủy phiên", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardSessionDialog = false }) {
                    Text("Tiếp tục kiểm kê", color = ReportInkPrimary)
                }
            }
        )
    }
}

// =============================================================================
// TAB 1: BÁO CÁO KINH DOANH & ĐÁNH GIÁ THẬT (`ANALYTICS`)
// =============================================================================
@Composable
private fun AnalyticsTabContent(
    selectedRange: ReportTimeRange,
    activeRangeLabel: String,
    report: BusinessReportSummary,
    bottomNavInset: Dp,
    onRevealTabBars: () -> Unit,
    onProductClick: (String) -> Unit,
    onSelectRange: (ReportTimeRange) -> Unit
) {
    val listState = rememberLazyListState()
    val isNearTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 12
        }
    }
    LaunchedEffect(isNearTop) {
        if (isNearTop) onRevealTabBars()
    }

    val barData = remember(report.revenueBuckets) {
        report.revenueBuckets.map { b ->
            ReportBarDatum(
                label = b.label,
                detailLabel = b.fullDateLabel,
                value = b.netRevenue,
                secondaryValue = b.grossRevenue,
                orderCount = b.orderCount
            )
        }
    }

    val paymentSegments = remember(report.paymentBreakdown) {
        val pb = report.paymentBreakdown
        listOf(
            SplitSegmentDatum(
                label = "Tiền mặt (COD)",
                count = pb.codOrders,
                valueLabel = formatVnd(pb.codRevenue),
                weight = pb.codOrders.toFloat(),
                color = Color(0xFFF59E0B)
            ),
            SplitSegmentDatum(
                label = "Chuyển khoản VietQR",
                count = pb.qrOrders,
                valueLabel = formatVnd(pb.qrRevenue),
                weight = pb.qrOrders.toFloat(),
                color = ReportBlue
            )
        )
    }

    val statusSegments = remember(report.orderStatusBreakdown) {
        val sb = report.orderStatusBreakdown
        listOf(
            SplitSegmentDatum("Hoàn tất", sb.completedCount, "${sb.completedCount} đơn", sb.completedCount.toFloat(), ReportGreen),
            SplitSegmentDatum("Đang xử lý", sb.processingCount, "${sb.processingCount} đơn", sb.processingCount.toFloat(), ReportBlue),
            SplitSegmentDatum("Đổi / Trả hàng", sb.returnExchangeCount, "${sb.returnExchangeCount} đơn", sb.returnExchangeCount.toFloat(), ReportPurple),
            SplitSegmentDatum("Đã hủy", sb.cancelledCount, "${sb.cancelledCount} đơn", sb.cancelledCount.toFloat(), ReportRed)
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp + bottomNavInset),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Bộ lọc thời gian
        item(key = "analytics_time_filter") {
            TimeRangeFilterStrip(
                selectedRange = selectedRange,
                activeRangeLabel = activeRangeLabel,
                onSelectRange = onSelectRange
            )
        }

        // Nhãn cam kết 100% dữ liệu thực
        item(key = "analytics_real_badge") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFF0FDF4),
                border = BorderStroke(1.dp, Color(0xFFBBF7D0)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = ReportGreen, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Kỳ lọc: $activeRangeLabel • Tổng hợp 100% từ chứng từ thực (bỏ qua số liệu mẫu sản phẩm).",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF166534)
                    )
                }
            }
        }

        // Khối 1: Thẻ Phễu Dòng Tiền (Doanh thu thuần Hero + 3 hàng ngang Tổng đặt → Tiền đã thu → Tiền đã hoàn)
        item(key = "analytics_financial_funnel") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, ReportCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Đỉnh thẻ: Doanh thu thuần (NET)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "DOANH THU THUẦN",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ReportInkSecondary
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (report.netRevenue < 0.0) ReportRedBg else ReportGreenBg
                            ) {
                                Text(
                                    text = "NET",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (report.netRevenue < 0.0) ReportRed else ReportGreen,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = formatVnd(report.netRevenue),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (report.netRevenue < 0.0) ReportRed else ReportGreen
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "= Tiền đã thu − Tiền đã hoàn (tiền thực sự giữ lại)",
                            fontSize = 11.5.sp,
                            color = ReportInkMuted
                        )
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                    // Hàng 1: Tổng đặt hàng (GMV)
                    FinancialFunnelRow(
                        title = "Tổng đặt hàng (GMV)",
                        subtitle = "${report.validGmvOrdersCount}/${report.totalOrdersCount} đơn hợp lệ (gồm đơn đang giao)",
                        value = formatVnd(report.gmv),
                        valueColor = ReportBlue
                    )

                    HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                    // Hàng 2: Tiền đã thu
                    FinancialFunnelRow(
                        title = "Tiền đã thu",
                        subtitle = "${report.collectedOrdersCount} đơn VietQR đã duyệt & COD đã giao",
                        value = formatVnd(report.grossCollected),
                        valueColor = ReportInkPrimary
                    )

                    HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                    // Hàng 3: Tiền đã hoàn
                    FinancialFunnelRow(
                        title = "Tiền đã hoàn",
                        subtitle = "${report.refundedCasesCount} hồ sơ đã hoàn tất",
                        secondarySubtitle = if (report.pendingRefundCasesCount > 0) {
                            "Đang chờ hoàn: ${report.pendingRefundCasesCount} hồ sơ"
                        } else null,
                        secondarySubtitleColor = ReportAmber,
                        value = if (report.refundedAmount > 0.0) "−${formatVnd(report.refundedAmount)}" else formatVnd(0.0),
                        valueColor = ReportRed
                    )
                }
            }
        }

        // Khối 2: 2 Hàng ngang Kho hàng & Đánh giá thật (toàn chiều rộng, tách dòng thẩm mỹ)
        item(key = "analytics_inventory_review_card") {
            val lowThreshold = AdminReportAnalyticsEngine.LOW_STOCK_SKU_THRESHOLD
            val hasStockAlerts = (report.lowStockVariantsCount + report.outOfStockVariantsCount) > 0
            val pairFmt = remember { java.text.NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")) }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, ReportCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    FinancialFunnelRow(
                        title = "Giá trị tồn kho thực tế",
                        subtitle = "${pairFmt.format(report.totalStockPairs)} đôi • ${report.totalVariantsCount} SKU",
                        secondarySubtitle = "Sắp hết (≤$lowThreshold): ${report.lowStockVariantsCount} SKU • Hết hàng: ${report.outOfStockVariantsCount} SKU",
                        secondarySubtitleColor = if (hasStockAlerts) ReportAmber else ReportInkMuted,
                        value = formatCompactVnd(report.inventoryValuation),
                        valueColor = ReportPurple
                    )

                    HorizontalDivider(color = Color(0xFFF1F5F9), thickness = 1.dp)

                    FinancialFunnelRow(
                        title = "Đánh giá khách hàng thật",
                        subtitle = "Tổng hợp từ ${report.reviewSummary.totalReviews} lượt đánh giá đã duyệt",
                        value = if (report.reviewSummary.totalReviews > 0) {
                            "${String.format(Locale.US, "%.1f", report.reviewSummary.averageRating)} ★"
                        } else {
                            "0.0 ★"
                        },
                        valueColor = Color(0xFFD97706)
                    )
                }
            }
        }

        // Biểu đồ cột doanh thu thuần (Canvas thuần)
        item(key = "analytics_revenue_chart") {
            RevenueBarChartCard(
                title = "Biểu đồ doanh thu thuần theo kỳ",
                subtitle = "Chạm vào từng cột để xem doanh thu thực nhận, doanh thu thuần & số đơn",
                bars = barData,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Thanh tỷ trọng COD vs VietQR
        item(key = "analytics_payment_split") {
            HorizontalSplitBarCard(
                title = "Tỷ trọng phương thức thanh toán",
                subtitle = "Phân bổ giữa COD và Chuyển khoản VietQR trên các đơn hợp lệ",
                segments = paymentSegments,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Thanh tỷ trọng Trạng thái đơn
        item(key = "analytics_status_split") {
            HorizontalSplitBarCard(
                title = "Tỷ lệ trạng thái đơn hàng",
                subtitle = "Hoàn tất / Đang xử lý / Đổi-Trả / Đã hủy trong kỳ lọc",
                segments = statusSegments,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Bảng Top sản phẩm bán chạy THẬT (từ orders/{oid}/items)
        item(key = "analytics_top_products") {
            RealTopSellingProductsCard(
                topProducts = report.topSellingProducts,
                onProductClick = onProductClick,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Đối soát Voucher, Đổi/Trả & Hàng lỗi cách ly
        item(key = "analytics_ops_reconcile") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, ReportCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Đối soát Voucher, Đổi/Trả & Hàng lỗi",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ReportInkPrimary
                    )
                    ReconcileMetricRow(
                        label = "Tổng trợ giá Voucher thực tế",
                        value = "${formatVnd(report.voucherDiscountTotal)} (${report.voucherOrderCount} đơn)",
                        valueColor = ReportPurple
                    )
                    ReconcileMetricRow(
                        label = "Khoản đang chờ hoàn / đối soát",
                        value = "${formatVnd(report.pendingRefundAmount)} (${report.pendingRefundCasesCount} hồ sơ)",
                        valueColor = if (report.pendingRefundCasesCount > 0) ReportAmber else ReportInkSecondary
                    )
                    ReconcileMetricRow(
                        label = "Yêu cầu Trả hàng / Đổi hàng trong kỳ",
                        value = "${report.returnRequestsCount} trả • ${report.exchangeRequestsCount} đổi",
                        valueColor = ReportBlue
                    )
                    ReconcileMetricRow(
                        label = "Hàng lỗi cách ly (RETURN_DEFECTIVE)",
                        value = "${report.defectiveIsolatedPairs} đôi",
                        valueColor = if (report.defectiveIsolatedPairs > 0) ReportRed else ReportGreen
                    )
                    ReconcileMetricRow(
                        label = "Giá trị tồn kho đang mở bán",
                        value = "${formatVnd(report.sellableInventoryValuation)} (Hết hàng: ${report.outOfStockVariantsCount} SKU)",
                        valueColor = ReportInkPrimary
                    )
                }
            }
        }

        // Thẻ phân bổ đánh giá thật 1★–5★
        item(key = "analytics_reviews_card") {
            RatingDistributionCard(
                totalReviews = report.reviewSummary.totalReviews,
                averageRating = report.reviewSummary.averageRating,
                ratingCounts = report.reviewSummary.ratingCounts,
                negativeCount = report.reviewSummary.negativeReviewCount,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun RealTopSellingProductsCard(
    topProducts: List<RealTopProductSummary>,
    onProductClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, ReportCardBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Top sản phẩm bán chạy thực tế",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ReportInkPrimary
                    )
                    Text(
                        text = "Chạm sản phẩm để xem chi tiết • Dữ liệu thực từ đơn hàng (đã trừ hoàn trả)",
                        fontSize = 11.sp,
                        color = ReportInkMuted
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(ReportGreenBg)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "100% THỰC",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ReportGreen,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (topProducts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF9FAFB))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Chưa có sản phẩm phát sinh doanh số thực tế trong kỳ lọc.",
                        fontSize = 12.sp,
                        color = ReportInkMuted,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                topProducts.forEachIndexed { idx, item ->
                    val shareFraction = (item.revenueSharePercent.toFloat() / 100f).coerceIn(0f, 1f)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = item.productId.isNotBlank()) {
                                onProductClick(item.productId)
                            }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (idx == 0) ReportInkPrimary else Color(0xFFF3F4F6)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (idx == 0) Color.White else ReportInkPrimary
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.productName,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ReportInkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Bán thực: ${item.soldPairs} đôi • Tồn kho: ${item.currentStock} đôi",
                                        fontSize = 11.sp,
                                        color = ReportInkMuted
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = formatCompactVnd(item.revenue),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = ReportGreen,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f%%", item.revenueSharePercent),
                                        fontSize = 10.5.sp,
                                        color = ReportInkMuted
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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(0xFFF3F4F6))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(shareFraction.coerceAtLeast(0.03f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (idx == 0) ReportGreen else Color(0xFF60A5FA))
                            )
                        }
                    }
                    if (idx < topProducts.lastIndex) {
                        HorizontalDivider(color = Color(0xFFF3F4F6))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReconcileMetricRow(
    label: String,
    value: String,
    valueColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = ReportInkSecondary,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            textAlign = TextAlign.End
        )
    }
}

// =============================================================================
// TAB 3: TRUNG TÂM XUẤT CSV UTF-8 BOM & CHIA SẺ (`EXPORT`)
// =============================================================================
@Composable
private fun ExportCenterTabContent(
    selectedRange: ReportTimeRange,
    activeRangeLabel: String,
    report: BusinessReportSummary,
    movementRows: List<StockMovementRow>,
    auditHistory: List<InventoryAudit>,
    bottomNavInset: Dp,
    onRevealTabBars: () -> Unit,
    onSelectRange: (ReportTimeRange) -> Unit,
    onSaveRevenueCsv: () -> Unit,
    onShareRevenueCsv: () -> Unit,
    onSaveInventoryCsv: () -> Unit,
    onShareInventoryCsv: () -> Unit,
    onSaveAuditCsv: (InventoryAudit) -> Unit,
    onShareAuditCsv: (InventoryAudit) -> Unit,
    onOpenNewStocktake: () -> Unit
) {
    val listState = rememberLazyListState()
    val isNearTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset <= 12
        }
    }
    LaunchedEffect(isNearTop) {
        if (isNearTop) onRevealTabBars()
    }

    var selectedAuditId by remember(auditHistory) {
        mutableStateOf(auditHistory.firstOrNull()?.auditId.orEmpty())
    }
    val selectedAudit = remember(auditHistory, selectedAuditId) {
        auditHistory.find { it.auditId == selectedAuditId } ?: auditHistory.firstOrNull()
    }
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("vi-VN")) }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp + bottomNavInset),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "export_time_filter") {
            TimeRangeFilterStrip(
                selectedRange = selectedRange,
                activeRangeLabel = activeRangeLabel,
                onSelectRange = onSelectRange
            )
        }

        item(key = "export_bom_notice") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFFEFF6FF),
                border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = ReportBlue, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Chuẩn CSV UTF-8 BOM + chống lỗi công thức Excel: mở trực tiếp trên Microsoft Excel & Google Sheets hiển thị tiếng Việt hoàn hảo không lỗi font, không cần xin quyền bộ nhớ cũ.",
                        fontSize = 11.5.sp,
                        lineHeight = 16.5.sp,
                        color = Color(0xFF1E3A8A)
                    )
                }
            }
        }

        // Mẫu 1: Doanh thu & Vận hành thực tế
        item(key = "export_card_revenue") {
            CsvExportOptionCard(
                title = "1. Báo cáo Doanh thu & Vận hành thực tế",
                fileName = CsvExportHelper.buildDailyFileName("SoleSense_DoanhThu"),
                description = "Gồm bảng tổng hợp KPI thực tế, Top sản phẩm bán chạy đã trừ hàng trả và chi tiết từng đơn đối soát trong kỳ \"$activeRangeLabel\".",
                metaSummary = "${report.orderRows.size} dòng đơn hàng • Doanh thu thuần: ${formatVnd(report.netRevenue)}",
                accentBg = ReportGreenBg,
                accentFg = ReportGreen,
                onSaveClick = onSaveRevenueCsv,
                onShareClick = onShareRevenueCsv,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Mẫu 2: Bảng Nhập – Xuất – Tồn
        item(key = "export_card_inventory") {
            CsvExportOptionCard(
                title = "2. Bảng Cân đối Nhập – Xuất – Tồn kho",
                fileName = CsvExportHelper.buildDailyFileName("SoleSense_NhapXuatTon"),
                description = "Chi tiết từng biến thể SKU (tồn hiện tại, giá trị tồn, nhập kho, xuất bán, hoàn hủy/trả, hàng lỗi, điều chỉnh kiểm kê) trong kỳ \"$activeRangeLabel\".",
                metaSummary = "${movementRows.size} biến thể SKU • Tổng tồn: ${report.totalStockPairs} đôi (${formatCompactVnd(report.inventoryValuation)})",
                accentBg = ReportPurpleBg,
                accentFg = ReportPurple,
                onSaveClick = onSaveInventoryCsv,
                onShareClick = onShareInventoryCsv,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Mẫu 3: Biên bản Kiểm kê kho bất biến
        item(key = "export_card_audit") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, ReportCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "3. Biên bản Kiểm kê kho bất biến",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReportInkPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(ReportBlueBg)
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "CSV UTF-8",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ReportBlue
                            )
                        }
                    }

                    if (selectedAudit == null) {
                        Text(
                            text = "Chưa có biên bản kiểm kê nào được chốt. Hãy mở phiên kiểm kê ở Tab \"Kiểm kê kho\" để tạo biên bản đầu tiên.",
                            fontSize = 12.sp,
                            color = ReportInkMuted,
                            lineHeight = 17.sp
                        )
                        OutlinedButton(
                            onClick = onOpenNewStocktake,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Mở phiên kiểm kê mới", fontWeight = FontWeight.Bold, color = ReportInkPrimary)
                        }
                    } else {
                        Text(
                            text = "Chọn biên bản kiểm kê đã chốt để lưu hoặc chia sẻ:",
                            fontSize = 12.sp,
                            color = ReportInkSecondary
                        )

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(auditHistory, key = { it.auditId.ifBlank { it.auditCode } }) { audit ->
                                val isSel = audit.auditId == selectedAudit.auditId
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSel) ReportInkPrimary else Color(0xFFF3F4F6),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { selectedAuditId = audit.auditId }
                                ) {
                                    Text(
                                        text = audit.auditCode,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSel) Color.White else ReportInkPrimary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFF9FAFB),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "Tên tệp: ${CsvExportHelper.buildAuditFileName(selectedAudit.auditCode)}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ReportInkPrimary
                                )
                                Text(
                                    text = "${dateFmt.format(selectedAudit.createdAt.toDate())} • ${selectedAudit.scopeLabel} • Lệch ${selectedAudit.discrepancyCount}/${selectedAudit.totalCheckedVariants} SKU (${formatSignedVnd(selectedAudit.totalVarianceValue)})",
                                    fontSize = 11.sp,
                                    color = ReportInkMuted
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onSaveAuditCsv(selectedAudit) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Text(
                                    text = if (CsvExportHelper.canSaveDirectlyToDownloads()) "Lưu Downloads" else "Lưu về máy",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1
                                )
                            }
                            Button(
                                onClick = { onShareAuditCsv(selectedAudit) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Chia sẻ", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CsvExportOptionCard(
    title: String,
    fileName: String,
    description: String,
    metaSummary: String,
    accentBg: Color,
    accentFg: Color,
    onSaveClick: () -> Unit,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, ReportCardBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ReportInkPrimary,
                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(accentBg)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "CSV UTF-8",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = accentFg,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Text(
                text = description,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = ReportInkSecondary
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFFF9FAFB),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Tên tệp: $fileName",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = ReportInkPrimary
                    )
                    Text(
                        text = metaSummary,
                        fontSize = 11.sp,
                        color = ReportInkMuted
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSaveClick,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Text(
                        text = if (CsvExportHelper.canSaveDirectlyToDownloads()) "Lưu Downloads" else "Lưu về máy",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        maxLines = 1
                    )
                }
                Button(
                    onClick = onShareClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Chia sẻ", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                }
            }
        }
    }
}

// =============================================================================
// BỘ LỌC KỲ BÁO CÁO & HỘP THOẠI CHỌN NGÀY TÙY CHỈNH
// =============================================================================
@Composable
private fun TimeRangeFilterStrip(
    selectedRange: ReportTimeRange,
    activeRangeLabel: String,
    onSelectRange: (ReportTimeRange) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(ReportTimeRange.entries) { range ->
            val isSel = selectedRange == range
            val chipLabel = if (range == ReportTimeRange.CUSTOM && isSel) {
                activeRangeLabel
            } else {
                range.label
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (isSel) ReportInkPrimary else Color.White,
                border = BorderStroke(1.dp, if (isSel) ReportInkPrimary else ReportCardBorder),
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onSelectRange(range) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    if (range == ReportTimeRange.CUSTOM) {
                        Icon(
                            imageVector = Icons.Default.DateRange,
                            contentDescription = null,
                            tint = if (isSel) Color.White else ReportInkSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = chipLabel,
                        fontSize = 12.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Color.White else ReportInkSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomDateRangeDialog(
    initialStartMillis: Long?,
    initialEndMillis: Long?,
    onDismiss: () -> Unit,
    onApply: (startMillis: Long, endMillis: Long) -> Unit
) {
    val now = remember { System.currentTimeMillis() }
    val defaultStart = initialStartMillis ?: (now - 6L * 24L * 3600_000L)
    val defaultEnd = initialEndMillis ?: now

    var startMillis by remember { mutableLongStateOf(defaultStart) }
    var endMillis by remember { mutableLongStateOf(defaultEnd) }
    var pickingField by remember { mutableStateOf<String?>(null) } // "START" | "END"
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN")) }

    if (pickingField != null) {
        val initialSelection = if (pickingField == "START") startMillis else endMillis
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialSelection)
        DatePickerDialog(
            onDismissRequest = { pickingField = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { chosen ->
                            if (pickingField == "START") startMillis = chosen else endMillis = chosen
                        }
                        pickingField = null
                    }
                ) {
                    Text("Chọn", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingField = null }) {
                    Text("Hủy")
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text(
                text = "Chọn khoảng ngày báo cáo",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.5.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Chạm để chọn ngày bắt đầu và ngày kết thúc (bao gồm trọn ngày):",
                    fontSize = 12.5.sp,
                    color = ReportInkSecondary
                )
                OutlinedButton(
                    onClick = { pickingField = "START" },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Từ ngày: ${fmt.format(Date(startMillis))}", fontWeight = FontWeight.Bold, color = ReportInkPrimary)
                }
                OutlinedButton(
                    onClick = { pickingField = "END" },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Đến ngày: ${fmt.format(Date(endMillis))}", fontWeight = FontWeight.Bold, color = ReportInkPrimary)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val s = minOf(startMillis, endMillis)
                    val e = maxOf(startMillis, endMillis)
                    onApply(s, e)
                },
                colors = ButtonDefaults.buttonColors(containerColor = ReportInkPrimary)
            ) {
                Text("Áp dụng", fontWeight = FontWeight.Bold)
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
private fun FinancialFunnelRow(
    title: String,
    subtitle: String,
    value: String,
    valueColor: Color,
    secondarySubtitle: String? = null,
    secondarySubtitleColor: Color = ReportAmber
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = ReportInkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = ReportInkMuted,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!secondarySubtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = secondarySubtitle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = secondarySubtitleColor,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = value,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = valueColor,
            maxLines = 1,
            softWrap = false
        )
    }
}
