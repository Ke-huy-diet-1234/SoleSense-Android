package com.example.solesense.ui.product.components.variant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VariantProductPreview(
    imageUrl: String?,
    displayPrice: Double,
    displayMinPrice: Double? = null,
    displayMaxPrice: Double? = null,
    displayOriginalPrice: Double? = null,
    stockCount: Int?,
    modifier: Modifier = Modifier
) {
    val currencyFormatter = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("vi-VN"))
    fun formatVnd(amount: Double): String = currencyFormatter.format(amount).replace(' ', '\u00A0')

    val isPriceRange = displayMinPrice != null && displayMaxPrice != null
    val priceString = if (displayMinPrice != null && displayMaxPrice != null) {
        "${formatVnd(displayMinPrice)} - ${formatVnd(displayMaxPrice)}"
    } else {
        formatVnd(displayPrice)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Thumbnail sản phẩm
        Box(
            modifier = Modifier
                .size(100.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFFF7F7F7))
                .border(1.dp, Color(0xFFEEEEEE), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = imageUrl,
                contentDescription = "Ảnh biến thể",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                contentScale = ContentScale.Fit
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        // Thông tin giá và kho
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            // Cụm giá (dùng FlowRow + NBSP để ký hiệu ₫ không bao giờ bị rớt dòng tách khỏi số)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = priceString,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFE53935),
                        fontSize = if (isPriceRange) 18.sp else 20.sp
                    ),
                    maxLines = if (isPriceRange) 2 else 1,
                    softWrap = isPriceRange,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )

                if (displayOriginalPrice != null && displayOriginalPrice > displayPrice) {
                    Text(
                        text = formatVnd(displayOriginalPrice),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = Color.Gray,
                            textDecoration = TextDecoration.LineThrough
                        ),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Số lượng tồn kho (kèm cảnh báo đỏ khi hết hàng hoặc sắp hết hàng)
            val stockText = when {
                stockCount == null -> "Kho: Còn hàng"
                stockCount <= 0 -> "Kho: Hết hàng (Tạm hết phiên bản này)"
                stockCount <= 5 -> "🔥 Kho: Chỉ còn $stockCount đôi cuối!"
                else -> "Kho: $stockCount đôi"
            }
            val isOutOfStock = stockCount != null && stockCount <= 0
            val isLowStock = stockCount != null && stockCount in 1..5
            val stockColor = if (isOutOfStock || isLowStock) {
                Color(0xFFE53935)
            } else {
                Color.Gray
            }
            val stockFontWeight = when {
                isOutOfStock -> FontWeight.Bold
                isLowStock -> FontWeight.SemiBold
                else -> FontWeight.Normal
            }

            Text(
                text = stockText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = stockColor,
                    fontWeight = stockFontWeight,
                    fontSize = 14.sp
                )
            )
        }
    }
}

