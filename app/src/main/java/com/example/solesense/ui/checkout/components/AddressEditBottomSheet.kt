package com.example.solesense.ui.checkout.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.solesense.model.user.Address
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AddressEditBottomSheet(
    isVisible: Boolean,
    currentAddress: Address?,
    onDismissRequest: () -> Unit,
    onSaveAddress: (receiverName: String, phone: String, detail: String) -> Unit
) {
    if (!isVisible) return

    var receiverName by remember(currentAddress) {
        mutableStateOf(currentAddress?.receiverName ?: "")
    }
    var phone by remember(currentAddress) {
        mutableStateOf(currentAddress?.phone ?: "")
    }
    var detail by remember(currentAddress) {
        mutableStateOf(currentAddress?.detail ?: "")
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val uiScope = rememberCoroutineScope()
    val nameBringIntoView = remember { BringIntoViewRequester() }
    val phoneBringIntoView = remember { BringIntoViewRequester() }
    val detailBringIntoView = remember { BringIntoViewRequester() }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = "Cập nhật địa chỉ nhận hàng",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = Color.Black
                )
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = receiverName,
                onValueChange = { receiverName = it },
                label = { Text("Họ và tên người nhận") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(nameBringIntoView)
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            uiScope.launch {
                                delay(180)
                                nameBringIntoView.bringIntoView()
                            }
                        }
                    }
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Số điện thoại") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(phoneBringIntoView)
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            uiScope.launch {
                                delay(180)
                                phoneBringIntoView.bringIntoView()
                            }
                        }
                    }
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = detail,
                onValueChange = { detail = it },
                label = { Text("Địa chỉ chi tiết (Số nhà, Đường, Quận/Huyện, Tỉnh/TP)") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(detailBringIntoView)
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            uiScope.launch {
                                delay(180)
                                detailBringIntoView.bringIntoView()
                            }
                        }
                    }
            )

            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = {
                    if (receiverName.isNotBlank() && phone.isNotBlank() && detail.isNotBlank()) {
                        onSaveAddress(receiverName.trim(), phone.trim(), detail.trim())
                    }
                },
                enabled = receiverName.isNotBlank() && phone.isNotBlank() && detail.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1A1A1A),
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Lưu địa chỉ",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

