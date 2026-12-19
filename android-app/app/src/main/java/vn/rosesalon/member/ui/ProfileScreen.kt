package vn.rosesalon.member.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.rosesalon.member.data.*
import vn.rosesalon.member.theme.*
import java.io.ByteArrayOutputStream

@Composable
fun ProfileScreen(
    api: SalonApi,
    dashboard: CustomerDashboard,
    photoUrl: String?,
    onPhotoUpdated: () -> Unit,
    onRefresh: suspend () -> Unit,
    onLogout: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val card = dashboard.card
    var confirmLostDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var pinErr by remember { mutableStateOf<String?>(null) }
    var pinBusy by remember { mutableStateOf(false) }
    var uploadingPhoto by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploadingPhoto = true
            try {
                val dataUrl = withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Không đọc được tệp ảnh đã chọn")
                    val original = stream.use { BitmapFactory.decodeStream(it) }
                        ?: throw IllegalStateException("Ảnh không hợp lệ")
                    val maxDim = 512
                    val ratio = minOf(maxDim.toFloat() / original.width, maxDim.toFloat() / original.height, 1f)
                    val scaled = if (ratio < 1f) {
                        Bitmap.createScaledBitmap(
                            original,
                            (original.width * ratio).toInt().coerceAtLeast(1),
                            (original.height * ratio).toInt().coerceAtLeast(1),
                            true
                        )
                    } else original
                    val baos = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                    val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                    "data:image/jpeg;base64,$b64"
                }
                api.uploadPhoto(dataUrl)
                onPhotoUpdated()
                onRefresh()
                onMessage("Đã cập nhật ảnh đại diện! Ảnh mới đã đồng bộ lên quầy POS và Admin.")
            } catch (e: Exception) {
                onMessage(e.message ?: "Không thể tải ảnh đại diện lên")
            } finally {
                uploadingPhoto = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Tài khoản & Bảo mật thẻ", fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, color = RoseText)

        // Member Identity Header Card + Editable Avatar
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .clickable(enabled = !uploadingPhoto) { imagePicker.launch("image/*") },
                    contentAlignment = Alignment.Center
                ) {
                    if (card.hasPhoto && photoUrl != null) {
                        AsyncImage(
                            model = photoUrl,
                            contentDescription = card.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .border(2.dp, RosePrimary, CircleShape)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(RosePrimary, RoseCoral))),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                card.name.trim().split(" ").lastOrNull()?.take(1)?.uppercase() ?: "R",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.sp
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = RosePrimary,
                        border = BorderStroke(1.5.dp, Color.White),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (uploadingPhoto) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(12.dp))
                            } else {
                                Icon(Icons.Rounded.CameraAlt, contentDescription = "Đổi ảnh đại diện", tint = Color.White, modifier = Modifier.size(13.dp))
                            }
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(card.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = RoseText)
                    Text(dashboard.phone, fontSize = 13.sp, color = RoseTextSub)
                    Text(
                        formatCardId(card.cardId),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RosePrimary
                    )
                    Text(
                        if (uploadingPhoto) "Đang tải ảnh lên…" else "Chạm vào ảnh để đổi ảnh đại diện",
                        fontSize = 11.sp,
                        color = RoseTextSub
                    )
                }
            }
        }

        // Card Security Center (Java Card Highlight)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(20.dp))
                    Text("Trung tâm bảo mật chip Java Card", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                }
                InfoRow("Hạng thành viên", tierLabel(card.tier))
                HorizontalDivider(color = RoseBorder.copy(alpha = 0.65f))
                InfoRow("Chi nhánh phát hành", branchDisplayName(card.cardId.take(4)))
                HorizontalDivider(color = RoseBorder.copy(alpha = 0.65f))
                InfoRow("Bảo vệ khóa chip", "AES-128-CBC + Dual Key Wrapping")
                HorizontalDivider(color = RoseBorder.copy(alpha = 0.65f))
                InfoRow("Số lượt thử PIN còn lại", "${card.pinTriesRemaining} / 3 lần")
                HorizontalDivider(color = RoseBorder.copy(alpha = 0.65f))
                InfoRow(
                    "Trạng thái thẻ",
                    when {
                        card.revoked -> "Đã thu hồi"
                        card.reportedLost -> "Đang tạm khóa (đã báo mất)"
                        card.pinLocked -> "Đang khóa PIN (gặp Admin mở khóa)"
                        else -> "Đang hoạt động bình thường"
                    }
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        oldPin = ""
                        newPin = ""
                        confirmPin = ""
                        pinErr = null
                        showChangePinDialog = true
                    },
                    enabled = !card.revoked && !card.reportedLost && !card.pinLocked,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Đổi mã PIN thẻ (APDU 0x13)", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Emergency Lost Card Lock
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = RoseDangerSoft,
            borderColor = Color(0xFFFECACA)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Bảo vệ số dư khẩn cấp", fontWeight = FontWeight.Bold, color = RoseDanger, fontSize = 15.sp)
                Text(
                    "Nếu làm rơi hoặc thất lạc thẻ, hãy khóa ngay lập tức. Toàn bộ số dư (${formatMoney(card.balance)}) và điểm thưởng được bảo toàn để Admin cấp lại thẻ mới.",
                    fontSize = 13.sp,
                    color = Color(0xFF7F1D1D)
                )
                Button(
                    onClick = { confirmLostDialog = true },
                    enabled = !card.reportedLost && !card.revoked,
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Warning, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (card.reportedLost) "Đã gửi yêu cầu khóa & cấp lại thẻ" else "Báo mất & Khóa thẻ ngay")
                }
            }
        }

        OutlinedButton(
            onClick = onLogout,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, RoseBorder)
        ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Đăng xuất tài khoản")
        }
    }

    if (showChangePinDialog) {
        AlertDialog(
            onDismissRequest = { if (!pinBusy) showChangePinDialog = false },
            containerColor = RoseSurface,
            title = { Text("Đổi mã PIN thẻ (0x13)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Chip sẽ xác thực PIN cũ, sinh pinSalt mới và bọc lại Master Key bằng KDF(PIN mới). Dữ liệu hồ sơ và số dư được giữ nguyên.",
                        fontSize = 12.5.sp,
                        color = RoseTextSub
                    )
                    OutlinedTextField(
                        value = oldPin,
                        onValueChange = { oldPin = it.filter(Char::isDigit).take(6) },
                        label = { Text("Mã PIN hiện tại (6 chữ số)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(6) },
                        label = { Text("Mã PIN mới (6 chữ số)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { confirmPin = it.filter(Char::isDigit).take(6) },
                        label = { Text("Nhập lại mã PIN mới") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                    if (pinErr != null) {
                        Text(pinErr!!, color = RoseDanger, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !pinBusy,
                    onClick = {
                        if (oldPin.length != 6 || newPin.length != 6) {
                            pinErr = "Mã PIN phải gồm đúng 6 chữ số."
                            return@Button
                        }
                        if (newPin != confirmPin) {
                            pinErr = "Mã PIN mới nhập lại chưa khớp."
                            return@Button
                        }
                        if (newPin == oldPin) {
                            pinErr = "Mã PIN mới phải khác PIN hiện tại."
                            return@Button
                        }
                        scope.launch {
                            pinBusy = true
                            pinErr = null
                            try {
                                api.changePin(oldPin, newPin)
                                showChangePinDialog = false
                                onRefresh()
                                onMessage("Đổi mã PIN thành công! Chip đã bọc lại Master Key bằng PIN mới.")
                            } catch (e: Exception) {
                                pinErr = e.message ?: "Đổi PIN thất bại"
                                onRefresh()
                            } finally {
                                pinBusy = false
                            }
                        }
                    }
                ) { Text(if (pinBusy) "Đang xử lý…" else "Cập nhật PIN") }
            },
            dismissButton = {
                TextButton(enabled = !pinBusy, onClick = { showChangePinDialog = false }) { Text("Hủy") }
            }
        )
    }

    if (confirmLostDialog) {
        AlertDialog(
            onDismissRequest = { confirmLostDialog = false },
            containerColor = RoseSurface,
            title = { Text("Xác nhận báo mất thẻ?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Thẻ hiện tại sẽ bị khóa giao dịch ngay lập tức và gửi cảnh báo cấp lại thẻ mới tới Quản trị viên Salon.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmLostDialog = false
                        scope.launch {
                            try {
                                api.reportCardLost()
                                onRefresh()
                                onMessage("Đã khóa thẻ khẩn cấp! Hãy liên hệ Salon để nhận thẻ mới.")
                            } catch (e: Exception) {
                                onMessage(e.message ?: "Không thể khóa thẻ")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger)
                ) { Text("Khóa thẻ ngay") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLostDialog = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 13.sp, color = RoseTextSub)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = RoseText)
    }
}
