package vn.rosesalon.member.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.rosesalon.member.data.CustomerDashboard
import vn.rosesalon.member.data.SalonApi
import vn.rosesalon.member.data.tierLabel
import vn.rosesalon.member.theme.*

@Composable
fun ProfileScreen(
    api: SalonApi,
    dashboard: CustomerDashboard,
    onRefresh: suspend () -> Unit,
    onLogout: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val card = dashboard.card
    var confirmLostDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RoseBg)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Tài khoản & Bảo mật thẻ", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = RoseText)

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = RoseSurface),
            border = BorderStroke(1.dp, RoseBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InfoRow("Họ và tên", card.name)
                HorizontalDivider(color = RoseBorder)
                InfoRow("Số điện thoại", dashboard.phone)
                HorizontalDivider(color = RoseBorder)
                InfoRow("Hạng thành viên", tierLabel(card.tier))
                HorizontalDivider(color = RoseBorder)
                InfoRow(
                    "Trạng thái thẻ",
                    when {
                        card.revoked -> "Đã thu hồi"
                        card.reportedLost -> "Đang tạm khóa (đã báo mất)"
                        card.pinLocked -> "Đang khóa PIN (liên hệ Salon mở khóa)"
                        else -> "Đang hoạt động bình thường"
                    }
                )
            }
        }

        // Emergency Lost Card Lock
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = RoseDangerSoft),
            border = BorderStroke(1.dp, Color(0xFFFECACA))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Bảo vệ số dư khẩn cấp", fontWeight = FontWeight.Bold, color = RoseDanger, fontSize = 15.sp)
                Text(
                    "Nếu bạn làm rơi hoặc thất lạc thẻ thành viên, hãy khóa tạm thời ngay lập tức để ngăn người khác sử dụng. Toàn bộ số dư trong thẻ sẽ được bảo toàn để cấp lại thẻ mới tại Salon.",
                    fontSize = 13.sp,
                    color = Color(0xFF7F1D1D)
                )
                Button(
                    onClick = { confirmLostDialog = true },
                    enabled = !card.reportedLost && !card.revoked,
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Warning, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (card.reportedLost) "Đã gửi yêu cầu khóa & cấp lại thẻ" else "Báo mất & Khóa thẻ ngay")
                }
            }
        }

        OutlinedButton(
            onClick = onLogout,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Đăng xuất")
        }
    }

    if (confirmLostDialog) {
        AlertDialog(
            onDismissRequest = { confirmLostDialog = false },
            containerColor = RoseSurface,
            title = { Text("Xác nhận báo mất thẻ?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Thẻ hiện tại sẽ bị khóa giao dịch ngay lập tức và gửi yêu cầu cấp lại thẻ mới tới Quản trị viên Salon.")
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
        Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = RoseText)
    }
}
