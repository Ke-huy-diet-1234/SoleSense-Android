package com.example.solesense.ui.admin.report

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

internal val ReportBgColor = Color(0xFFF6F7FB)
internal val ReportCardBorder = Color(0xFFE5E7EB)
internal val ReportInkPrimary = Color(0xFF111827)
internal val ReportInkSecondary = Color(0xFF4B5563)
internal val ReportInkMuted = Color(0xFF6B7280)
internal val ReportGreen = Color(0xFF15803D)
internal val ReportGreenBg = Color(0xFFDCFCE7)
internal val ReportRed = Color(0xFFDC2626)
internal val ReportRedBg = Color(0xFFFEE2E2)
internal val ReportBlue = Color(0xFF1D4ED8)
internal val ReportBlueBg = Color(0xFFDBEAFE)
internal val ReportAmber = Color(0xFFD97706)
internal val ReportAmberBg = Color(0xFFFEF3C7)
internal val ReportPurple = Color(0xFF6D28D9)
internal val ReportPurpleBg = Color(0xFFEDE9FE)

private val viNumberFormat: NumberFormat
    get() = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))

internal fun formatVnd(amount: Double): String {
    val rounded = amount.roundToLong()
    return "${viNumberFormat.format(rounded)}\u00A0₫"
}

internal fun formatSignedVnd(amount: Double): String {
    val rounded = amount.roundToLong()
    return when {
        rounded > 0L -> "+${viNumberFormat.format(rounded)}\u00A0₫"
        rounded < 0L -> "${viNumberFormat.format(rounded)}\u00A0₫"
        else -> "0\u00A0₫"
    }
}

internal fun formatCompactVnd(amount: Double): String {
    val absVal = abs(amount)
    val sign = if (amount < -0.5) "-" else ""
    return when {
        absVal >= 1_000_000_000.0 -> String.format(Locale.US, "%s%.1ftỷ", sign, absVal / 1_000_000_000.0)
        absVal >= 1_000_000.0 -> {
            val m = absVal / 1_000_000.0
            if (m >= 10.0) String.format(Locale.US, "%s%.0ftr", sign, m)
            else String.format(Locale.US, "%s%.1ftr", sign, m)
        }
        absVal >= 1_000.0 -> String.format(Locale.US, "%s%.0fk", sign, absVal / 1_000.0)
        else -> String.format(Locale.US, "%s%.0fđ", sign, absVal)
    }
}

internal data class ReportBarDatum(
    val label: String,
    val detailLabel: String,
    val value: Double,
    val secondaryValue: Double = 0.0,
    val orderCount: Int = 0
)

internal data class SplitSegmentDatum(
    val label: String,
    val count: Int,
    val valueLabel: String,
    val weight: Float,
    val color: Color
)

@Composable
internal fun ReportKpiCard(
    title: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    badgeText: String? = null,
    badgeBg: Color = Color(0xFFF3F4F6),
    badgeFg: Color = ReportInkSecondary,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, ReportCardBorder)
    ) {
        Column(
            modifier = Modifier.padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ReportInkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!badgeText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = badgeFg,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            Text(
                text = value,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 14.5.sp,
                color = ReportInkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Biểu đồ cột doanh thu thuần (Compose Canvas thuần — 0 thư viện ngoài).
 * Hỗ trợ đầy đủ cả cột dương (xanh lá) và cột âm (đỏ — khi kỳ có hoàn tiền lớn hơn thu mới),
 * kèm chạm vào cột để xem chi tiết ngày/kỳ.
 */
@Composable
internal fun RevenueBarChartCard(
    title: String,
    subtitle: String,
    bars: List<ReportBarDatum>,
    modifier: Modifier = Modifier
) {
    val hasAnyActivity = remember(bars) {
        bars.any { abs(it.value) > 0.5 || abs(it.secondaryValue) > 0.5 || it.orderCount > 0 }
    }
    var selectedIndex by remember(bars) {
        val defaultIdx = bars.indexOfLast { abs(it.value) > 0.5 || it.orderCount > 0 }
            .takeIf { it >= 0 } ?: (bars.lastIndex.coerceAtLeast(0))
        mutableIntStateOf(defaultIdx)
    }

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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ReportInkPrimary
                )
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = ReportInkMuted
                )
            }

            if (bars.isEmpty() || !hasAnyActivity) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF9FAFB)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Chưa phát sinh doanh thu thực tế trong kỳ lọc này.",
                        fontSize = 12.5.sp,
                        color = ReportInkMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            } else {
                val safeSelected = selectedIndex.coerceIn(0, bars.lastIndex)
                val activeBar = bars[safeSelected]

                // Dải tooltip hiển thị cột đang chọn
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeBar.detailLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ReportInkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${activeBar.orderCount} đơn • Đã thu: ${formatVnd(activeBar.secondaryValue)}",
                                fontSize = 11.sp,
                                color = ReportInkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Thuần",
                                fontSize = 10.sp,
                                color = ReportInkMuted
                            )
                            Text(
                                text = formatVnd(activeBar.value),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (activeBar.value < 0.0) ReportRed else ReportGreen,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                val maxPos = remember(bars) { max(0.0, bars.maxOf { it.value }) }
                val minNeg = remember(bars) { min(0.0, bars.minOf { it.value }) }
                val valueSpan = remember(maxPos, minNeg) {
                    val span = maxPos - minNeg
                    if (span <= 0.0) 1.0 else span
                }

                val isScrollable = bars.size > 7
                val slotDp = 46.dp
                val scrollState = rememberScrollState()
                LaunchedEffect(bars, isScrollable) {
                    if (isScrollable) {
                        scrollState.scrollTo(scrollState.maxValue)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    // Cột nhãn trục Y cố định bên trái (căn khớp đúng chiều cao 156.dp của Canvas)
                    Column(
                        modifier = Modifier
                            .width(48.dp)
                            .height(156.dp)
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = formatCompactVnd(maxPos),
                            fontSize = 10.sp,
                            color = ReportInkMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = formatCompactVnd((maxPos + minNeg) / 2.0),
                            fontSize = 10.sp,
                            color = ReportInkMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = formatCompactVnd(minNeg),
                            fontSize = 10.sp,
                            color = ReportInkMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    // Khu vực cột + nhãn ngày X: tự giãn đều khi <= 7 cột, dàn ngang vuốt mượt khi > 7 cột
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (isScrollable) Modifier.horizontalScroll(scrollState) else Modifier
                            )
                    ) {
                        val contentModifier = if (isScrollable) {
                            Modifier.width(slotDp * bars.size)
                        } else {
                            Modifier.fillMaxWidth()
                        }

                        Column(modifier = contentModifier) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(156.dp)
                                    .pointerInput(bars) {
                                        detectTapGestures { offset ->
                                            if (bars.isNotEmpty() && size.width > 0) {
                                                val slotW = size.width.toFloat() / bars.size
                                                val tapped = (offset.x / slotW).toInt().coerceIn(0, bars.lastIndex)
                                                selectedIndex = tapped
                                            }
                                        }
                                    }
                            ) {
                                val chartTop = 8.dp.toPx()
                                val chartBottom = size.height - 8.dp.toPx()
                                val chartH = (chartBottom - chartTop).coerceAtLeast(1f)
                                val zeroFraction = (maxPos / valueSpan).toFloat().coerceIn(0f, 1f)
                                val zeroY = chartTop + chartH * zeroFraction

                                val gridColor = Color(0xFFE5E7EB)
                                val baselineColor = Color(0xFF9CA3AF)

                                // Lưới ngang top / mid / bottom
                                drawLine(gridColor, Offset(0f, chartTop), Offset(size.width, chartTop), strokeWidth = 1.dp.toPx())
                                drawLine(
                                    gridColor,
                                    Offset(0f, chartTop + chartH / 2f),
                                    Offset(size.width, chartTop + chartH / 2f),
                                    strokeWidth = 1.dp.toPx()
                                )
                                drawLine(gridColor, Offset(0f, chartBottom), Offset(size.width, chartBottom), strokeWidth = 1.dp.toPx())

                                // Trục 0đ
                                drawLine(baselineColor, Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1.2.dp.toPx())

                                val slotWidth = size.width / bars.size.coerceAtLeast(1)
                                val barWidth = (slotWidth * 0.52f).coerceIn(10.dp.toPx(), 26.dp.toPx())
                                val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())

                                bars.forEachIndexed { idx, datum ->
                                    val centerX = slotWidth * idx + slotWidth / 2f
                                    val left = centerX - barWidth / 2f
                                    val isSelected = idx == safeSelected

                                    if (isSelected) {
                                        drawRoundRect(
                                            color = Color(0xFFF1F5F9),
                                            topLeft = Offset(slotWidth * idx + 2.dp.toPx(), chartTop),
                                            size = Size((slotWidth - 4.dp.toPx()).coerceAtLeast(4f), chartH),
                                            cornerRadius = corner
                                        )
                                    }

                                    val ratio = (abs(datum.value) / valueSpan).toFloat().coerceIn(0f, 1f)
                                    val rawH = chartH * ratio
                                    val barH = if (abs(datum.value) > 0.5) rawH.coerceAtLeast(3.dp.toPx()) else 0f

                                    if (barH > 0f) {
                                        val topY = if (datum.value >= 0.0) (zeroY - barH) else zeroY
                                        val barColor = when {
                                            datum.value < 0.0 && isSelected -> Color(0xFFB91C1C)
                                            datum.value < 0.0 -> Color(0xFFF87171)
                                            isSelected -> ReportInkPrimary
                                            else -> Color(0xFF22C55E)
                                        }
                                        drawRoundRect(
                                            color = barColor,
                                            topLeft = Offset(left, topY),
                                            size = Size(barWidth, barH),
                                            cornerRadius = corner
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            // Nhãn ngày trục X: hiển thị đầy đủ 100% không cắt chữ!
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                bars.forEachIndexed { idx, datum ->
                                    val labelModifier = if (isScrollable) {
                                        Modifier.width(slotDp)
                                    } else {
                                        Modifier.weight(1f)
                                    }
                                    Text(
                                        text = datum.label,
                                        fontSize = 10.sp,
                                        fontWeight = if (idx == safeSelected) FontWeight.ExtraBold else FontWeight.Medium,
                                        color = if (idx == safeSelected) ReportInkPrimary else ReportInkMuted,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = labelModifier
                                    )
                                }
                            }
                        }
                    }
                }

                if (isScrollable) {
                    Text(
                        text = "← Vuốt ngang biểu đồ để xem các ngày trước →",
                        fontSize = 10.5.sp,
                        color = ReportInkMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * Thanh tỷ trọng ngang phân đoạn bằng Compose Canvas thuần (dùng cho COD vs VietQR & Trạng thái đơn).
 */
@Composable
internal fun HorizontalSplitBarCard(
    title: String,
    subtitle: String,
    segments: List<SplitSegmentDatum>,
    emptyMessage: String = "Chưa có dữ liệu trong kỳ lọc này.",
    modifier: Modifier = Modifier
) {
    val totalWeight = remember(segments) { segments.sumOf { it.weight.coerceAtLeast(0f).toDouble() }.toFloat() }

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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = ReportInkPrimary
                )
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = ReportInkMuted
                )
            }

            if (totalWeight <= 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF9FAFB))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = emptyMessage, fontSize = 12.sp, color = ReportInkMuted)
                }
            } else {
                val activeSegments = segments.filter { it.weight > 0f }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0xFFF3F4F6))
                ) {
                    val gapPx = if (activeSegments.size > 1) 2.dp.toPx() else 0f
                    val usableW = (size.width - gapPx * (activeSegments.size - 1)).coerceAtLeast(1f)
                    var cursorX = 0f
                    activeSegments.forEachIndexed { idx, seg ->
                        val segW = if (idx == activeSegments.lastIndex) {
                            (size.width - cursorX).coerceAtLeast(0f)
                        } else {
                            usableW * (seg.weight / totalWeight)
                        }
                        if (segW > 0f) {
                            drawRect(
                                color = seg.color,
                                topLeft = Offset(cursorX, 0f),
                                size = Size(segW, size.height)
                            )
                            cursorX += segW + gapPx
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    segments.forEach { seg ->
                        val pct = if (totalWeight > 0f) ((seg.weight / totalWeight) * 100f) else 0f
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(seg.color)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${seg.label} (${seg.count})",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ReportInkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${String.format(Locale.US, "%.0f%%", pct)} • ${seg.valueLabel}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = ReportInkSecondary,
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

/**
 * Thẻ phân bổ đánh giá thật 1★–5★ từ collection `reviews` (0 dữ liệu mẫu từ Product.rating).
 */
@Composable
internal fun RatingDistributionCard(
    totalReviews: Int,
    averageRating: Double,
    ratingCounts: Map<Int, Int>,
    negativeCount: Int = 0,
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
                        text = "Phân bổ đánh giá thật (reviews)",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ReportInkPrimary
                    )
                    Text(
                        text = "100% đánh giá khách đã gửi & duyệt — bỏ qua điểm mẫu sản phẩm",
                        fontSize = 11.sp,
                        color = ReportInkMuted
                    )
                }
                if (negativeCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ReportRedBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "≤2★: $negativeCount",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReportRed,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (totalReviews <= 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFF9FAFB))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Chưa có lượt đánh giá thật nào phát sinh trong kỳ lọc.",
                        fontSize = 12.sp,
                        color = ReportInkMuted
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(82.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f", averageRating),
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = ReportInkPrimary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                            val filledStars = averageRating.roundToLong().toInt().coerceIn(0, 5)
                            for (s in 1..5) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = if (s <= filledStars) Color(0xFFF59E0B) else Color(0xFFE5E7EB),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "$totalReviews lượt",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ReportInkMuted
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        for (star in 5 downTo 1) {
                            val cnt = ratingCounts[star] ?: 0
                            val fraction = (cnt.toFloat() / totalReviews.toFloat()).coerceIn(0f, 1f)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${star}★",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ReportInkSecondary,
                                    modifier = Modifier.width(24.dp)
                                )
                                Canvas(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(8.dp)
                                ) {
                                    val r = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                    drawRoundRect(
                                        color = Color(0xFFF3F4F6),
                                        size = size,
                                        cornerRadius = r
                                    )
                                    if (fraction > 0f) {
                                        drawRoundRect(
                                            color = if (star <= 2) Color(0xFFEF4444) else Color(0xFFF59E0B),
                                            size = Size((size.width * fraction).coerceAtLeast(4.dp.toPx()), size.height),
                                            cornerRadius = r
                                        )
                                    }
                                }
                                Text(
                                    text = cnt.toString(),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ReportInkMuted,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
