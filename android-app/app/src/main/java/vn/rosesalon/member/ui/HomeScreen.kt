package vn.rosesalon.member.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import vn.rosesalon.member.data.*
import vn.rosesalon.member.theme.*

@Composable
fun HomeScreen(
    dashboard: CustomerDashboard,
    photoUrl: String?,
    onNavigateTab: (Int) -> Unit,
    onRefresh: () -> Unit
) {
    val card = dashboard.card
    var showCardNumber by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }

    val cardBrush = when {
        card.revoked -> Brush.linearGradient(listOf(Color(0xFFE2E8F0), Color(0xFFCBD5E1)))
        card.reportedLost || card.pinLocked -> Brush.linearGradient(listOf(Color(0xFF991B1B), Color(0xFFDC2626)))
        card.tier == 2 -> Brush.linearGradient(listOf(Color(0xFF831843), Color(0xFFBE185D), Color(0xFFEC4899)))
        card.tier == 1 -> Brush.linearGradient(listOf(Color(0xFFFFFBEB), Color(0xFFFDE68A), Color(0xFFF59E0B)))
        else -> Brush.linearGradient(listOf(Color(0xFFF8FAFC), Color(0xFFFCE7F3), Color(0xFFF5D0E6)))
    }
    val cardTextColor = if (card.tier == 2 || card.reportedLost || card.pinLocked) Color.White else RoseText
    val upcomingBooking = dashboard.bookings.firstOrNull { it.status == "CONFIRMED" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RoseBg)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Greeting Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Xin chào,", fontSize = 13.sp, color = RoseTextSub)
                Text(card.name, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = RoseText)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = { showQrDialog = true }) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = "Mã QR thẻ", tint = RosePrimary)
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Làm mới", tint = RoseTextSub)
                }
            }
        }

        // Member Card Visual (White + Pink / Gold / Diamond)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(cardBrush)
                .border(1.dp, RoseBorder, RoundedCornerShape(22.dp))
                .padding(20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Rosé Hair Salon", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = cardTextColor)
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = Color.White.copy(alpha = if (card.tier == 2) 0.22f else 0.65f)
                    ) {
                        Text(
                            text = when {
                                card.revoked -> "ĐÃ THU HỒI"
                                card.reportedLost -> "BÁO MẤT"
                                card.pinLocked -> "KHÓA PIN"
                                else -> tierLabel(card.tier).uppercase()
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = cardTextColor
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (card.hasPhoto && photoUrl != null) {
                        AsyncImage(
                            model = photoUrl,
                            contentDescription = card.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .border(2.dp, Color.White, CircleShape)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val displayId = if (showCardNumber) {
                            card.cardId.chunked(4).joinToString(" ")
                        } else {
                            "${card.cardId.take(4)} •••• •••• ${card.cardId.takeLast(4)}"
                        }
                        Text(
                            displayId,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = cardTextColor
                        )
                        IconButton(onClick = { showCardNumber = !showCardNumber }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                if (showCardNumber) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = cardTextColor.copy(alpha = 0.75f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text("Số dư khả dụng", fontSize = 11.sp, color = cardTextColor.copy(alpha = 0.78f))
                        Text(formatMoney(card.balance), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = cardTextColor)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Điểm thưởng", fontSize = 11.sp, color = cardTextColor.copy(alpha = 0.78f))
                        Text("${card.points} điểm", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = cardTextColor)
                    }
                }
            }
        }

        // Quick 4 Action Buttons
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickTile(Modifier.weight(1f), Icons.Rounded.CalendarMonth, "Đặt lịch") { onNavigateTab(1) }
            QuickTile(Modifier.weight(1f), Icons.Rounded.AddCard, "Nạp tiền") { onNavigateTab(2) }
            QuickTile(Modifier.weight(1f), Icons.Rounded.CardGiftcard, "Đổi quà") { onNavigateTab(2) }
            QuickTile(Modifier.weight(1f), Icons.Rounded.Lock, "Bảo mật") { onNavigateTab(3) }
        }

        // Tier Progress Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = RoseSurface),
            border = androidx.compose.foundation.BorderStroke(1.dp, RoseBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Quyền lợi ${tierLabel(card.tier)}", fontWeight = FontWeight.Bold, color = RoseText)
                    Text("${card.points} / 50 điểm", fontSize = 12.sp, color = RosePrimary, fontWeight = FontWeight.SemiBold)
                }
                LinearProgressIndicator(
                    progress = { (card.points / 50f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = RosePrimary,
                    trackColor = RoseSoft
                )
                Text(
                    "Mỗi 10.000 ₫ chi tiêu dịch vụ được tích 1 điểm thưởng đổi quà chăm sóc tóc miễn phí.",
                    fontSize = 12.sp,
                    color = RoseTextSub
                )
            }
        }

        // Upcoming Booking Banner
        if (upcomingBooking != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = RoseSoft),
                border = androidx.compose.foundation.BorderStroke(1.dp, RoseBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Lịch hẹn sắp tới", fontSize = 12.sp, color = RosePrimary, fontWeight = FontWeight.Bold)
                        Text(upcomingBooking.appointmentTime, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                        Text(
                            "${upcomingBooking.services.joinToString { it.name }} · ${upcomingBooking.stylist}",
                            fontSize = 12.5.sp,
                            color = RoseTextSub
                        )
                    }
                    TextButton(onClick = { onNavigateTab(1) }) { Text("Chi tiết") }
                }
            }
        }
    }

    if (showQrDialog) {
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            containerColor = RoseSurface,
            title = { Text("Mã thẻ thành viên", fontWeight = FontWeight.Bold) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Đưa mã này cho Thu ngân tại quầy để định danh nhanh:", fontSize = 13.sp, color = RoseTextSub)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = RoseSoft,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(110.dp), tint = RosePrimary)
                            Spacer(Modifier.height(8.dp))
                            Text(card.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(card.cardId, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = RoseTextSub)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showQrDialog = false }) { Text("Đóng") }
            }
        )
    }
}

@Composable
private fun QuickTile(modifier: Modifier, icon: ImageVector, label: String, onClick: () -> Unit) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = RoseSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, RoseBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(RoseSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(20.dp))
            }
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = RoseText)
        }
    }
}
