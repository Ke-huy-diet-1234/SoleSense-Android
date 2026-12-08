package com.example.solesense.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer

/**
 * Danh sách ngân hàng phổ biến tại Việt Nam chuẩn NAPAS dùng chung cho các biểu mẫu nhập STK hoàn tiền.
 */
object VietnamBankCatalog {
    const val OTHER_OPTION = "Khác (nhập tên ngân hàng)"

    val POPULAR_BANKS = listOf(
        "MB Bank (Quân Đội)",
        "Vietcombank (VCB)",
        "Techcombank (TCB)",
        "BIDV",
        "VietinBank",
        "ACB",
        "VPBank",
        "TPBank",
        "Sacombank",
        "VIB",
        "HDBank",
        "SHB",
        "OCB",
        "MSB",
        "SeABank",
        "Eximbank",
        "Agribank",
        OTHER_OPTION
    )

    /**
     * Chuẩn hóa tên chủ tài khoản ngân hàng thành IN HOA KHÔNG DẤU đúng quy chuẩn chuyển khoản liên ngân hàng NAPAS.
     */
    fun normalizeAccountHolder(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
        val noMarks = decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
        return noMarks.uppercase().replace(Regex("\\s+"), " ")
    }

    /**
     * Kiểm tra số tài khoản ngân hàng hợp lệ (chỉ gồm chữ số, độ dài 6-20 ký tự).
     */
    fun isValidAccountNumber(raw: String): Boolean {
        val digits = raw.trim()
        return digits.length in 6..20 && digits.all { it.isDigit() }
    }
}

/**
 * Biểu mẫu nhập tài khoản ngân hàng nhận hoàn tiền chuẩn Việt Nam:
 * - Dropdown chọn nhanh ngân hàng phổ biến + tùy chọn "Khác"
 * - Số tài khoản chỉ nhận chữ số (6-20 ký tự)
 * - Tên chủ tài khoản tự động chuẩn hóa IN HOA KHÔNG DẤU khi lưu
 */
@Composable
fun VietnamBankInputSection(
    bankName: String,
    onBankNameChange: (String) -> Unit,
    accountNumber: String,
    onAccountNumberChange: (String) -> Unit,
    accountHolder: String,
    onAccountHolderChange: (String) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val isKnownBank = remember(bankName) {
        bankName.isBlank() || VietnamBankCatalog.POPULAR_BANKS.any {
            it != VietnamBankCatalog.OTHER_OPTION && it.equals(bankName.trim(), ignoreCase = true)
        }
    }
    var useCustomBank by remember { mutableStateOf(!isKnownBank && bankName.isNotBlank()) }
    var dropdownExpanded by remember { mutableStateOf(false) }

    val selectedDropdownLabel = when {
        useCustomBank -> VietnamBankCatalog.OTHER_OPTION
        bankName.isNotBlank() -> bankName
        else -> ""
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = selectedDropdownLabel,
                onValueChange = {},
                readOnly = true,
                enabled = enabled,
                label = { Text("Ngân hàng thụ hưởng *") },
                placeholder = { Text("Chọn ngân hàng (MB Bank, Vietcombank...)") },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Chọn ngân hàng"
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            // Lớp chạm trong suốt phủ toàn bộ ô để mở menu dropdown mượt trên mọi thiết bị Android
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = enabled) { dropdownExpanded = true }
            )
            DropdownMenu(
                expanded = dropdownExpanded,
                onDismissRequest = { dropdownExpanded = false },
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .heightIn(max = 300.dp)
                    .background(Color.White)
            ) {
                VietnamBankCatalog.POPULAR_BANKS.forEach { bank ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = bank,
                                fontSize = 13.5.sp,
                                fontWeight = if (bank == selectedDropdownLabel) FontWeight.Bold else FontWeight.Normal,
                                color = if (bank == VietnamBankCatalog.OTHER_OPTION) Color(0xFF1D4ED8) else Color(0xFF111827)
                            )
                        },
                        onClick = {
                            dropdownExpanded = false
                            if (bank == VietnamBankCatalog.OTHER_OPTION) {
                                useCustomBank = true
                                if (VietnamBankCatalog.POPULAR_BANKS.contains(bankName)) {
                                    onBankNameChange("")
                                }
                            } else {
                                useCustomBank = false
                                onBankNameChange(bank)
                            }
                        }
                    )
                }
            }
        }

        if (useCustomBank) {
            OutlinedTextField(
                value = bankName,
                onValueChange = onBankNameChange,
                enabled = enabled,
                label = { Text("Nhập tên ngân hàng khác *") },
                placeholder = { Text("VD: Nam A Bank, Cake, Timo...") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        val accDigitsOnly = accountNumber.trim()
        val isAccError = accDigitsOnly.isNotEmpty() && !VietnamBankCatalog.isValidAccountNumber(accDigitsOnly)

        OutlinedTextField(
            value = accountNumber,
            onValueChange = { raw ->
                val filtered = raw.filter { it.isDigit() }.take(20)
                onAccountNumberChange(filtered)
            },
            enabled = enabled,
            label = { Text("Số tài khoản nhận tiền *") },
            placeholder = { Text("Chỉ nhập chữ số (6 – 20 số)") },
            isError = isAccError,
            supportingText = if (isAccError) {
                { Text("Số tài khoản cần từ 6 đến 20 chữ số.", fontSize = 11.sp) }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = accountHolder,
            onValueChange = { raw -> onAccountHolderChange(raw.uppercase()) },
            enabled = enabled,
            label = { Text("Tên chủ tài khoản (in hoa không dấu) *") },
            placeholder = { Text("Nhập họ tên in hoa không dấu") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Bộ nút sao chép nhanh 1 chạm dành cho Admin trong hộp thoại chuyển khoản hoàn tiền:
 * [Sao chép STK] • [Sao chép số tiền] • [Sao chép nội dung CK: HOAN TIEN #OrderCode]
 */
@Composable
fun RefundQuickCopyChips(
    accountNumber: String,
    refundAmountLong: Long,
    orderCode: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val transferMemo = "HOAN TIEN ${orderCode.trim().uppercase()}"

    fun copyText(label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "Đã sao chép $label: $value", Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Sao chép nhanh sang ứng dụng ngân hàng:",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF4B5563)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (accountNumber.isNotBlank()) {
                QuickCopyChip(
                    label = "Số TK",
                    onClick = { copyText("số tài khoản", accountNumber.trim()) },
                    modifier = Modifier.weight(1f)
                )
            }
            if (refundAmountLong > 0L) {
                QuickCopyChip(
                    label = "Số tiền",
                    onClick = { copyText("số tiền hoàn", refundAmountLong.toString()) },
                    modifier = Modifier.weight(1f)
                )
            }
            QuickCopyChip(
                label = "Nội dung CK",
                onClick = { copyText("nội dung chuyển khoản", transferMemo) },
                modifier = Modifier.weight(1.25f)
            )
        }
        Text(
            text = "Nội dung gợi ý: $transferMemo",
            fontSize = 11.sp,
            color = Color(0xFF1D4ED8),
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun QuickCopyChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color(0xFFEFF6FF),
        border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "📋 $label",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1D4ED8),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
