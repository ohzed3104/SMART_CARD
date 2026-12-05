package vn.rosesalon.member.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.rosesalon.member.data.CustomerDashboard
import vn.rosesalon.member.data.SalonApi
import vn.rosesalon.member.data.formatMoney
import vn.rosesalon.member.theme.*

@Composable
fun BookingScreen(
    api: SalonApi,
    dashboard: CustomerDashboard,
    onRefresh: suspend () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedIds by remember { mutableStateOf(setOf(1)) }
    var selectedStylist by remember { mutableStateOf(dashboard.stylists.firstOrNull() ?: "Stylist Linh Đan") }
    var selectedSlot by remember { mutableStateOf("Ngày mai · 14:00") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val timeSlots = listOf("Hôm nay · 16:00", "Hôm nay · 18:00", "Ngày mai · 09:30", "Ngày mai · 14:00", "Ngày mai · 16:30")
    val totalAmount = dashboard.serviceMenu.filter { it.id in selectedIds }.sumOf { it.price }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RoseBg)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Đặt lịch chăm sóc tóc", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = RoseText)
        Text("Lịch hẹn sẽ đồng bộ trực tiếp tới quầy thu ngân khi bạn đến tiệm.", fontSize = 13.sp, color = RoseTextSub)

        // 1. Choose services
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = RoseSurface),
            border = BorderStroke(1.dp, RoseBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. Chọn dịch vụ", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                dashboard.serviceMenu.forEach { item ->
                    val checked = item.id in selectedIds
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (checked) RoseSoft else RoseSurface,
                        border = BorderStroke(1.dp, if (checked) RosePrimary else RoseBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                    if (!item.eligibleForPoints) {
                                        Text("Không tích điểm", fontSize = 11.sp, color = RoseWarn)
                                    }
                                }
                            }
                            Text(formatMoney(item.price), fontWeight = FontWeight.Bold, color = RosePrimary, fontSize = 13.5.sp)
                        }
                    }
                }
            }
        }

        // 2. Choose Stylist & Time
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = RoseSurface),
            border = BorderStroke(1.dp, RoseBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("2. Chọn Stylist & Khung giờ", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    dashboard.stylists.chunked(2).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { st ->
                                FilterChip(
                                    selected = selectedStylist == st,
                                    onClick = { selectedStylist = st },
                                    label = { Text(st, fontSize = 12.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    timeSlots.chunked(2).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { slot ->
                                FilterChip(
                                    selected = selectedSlot == slot,
                                    onClick = { selectedSlot = slot },
                                    label = { Text(slot, fontSize = 12.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Ghi chú kiểu tóc (tùy chọn)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            try {
                                api.createBooking(selectedIds.toList(), selectedStylist, selectedSlot, note)
                                note = ""
                                onRefresh()
                                onMessage("Đặt lịch thành công ($selectedSlot)!")
                            } catch (e: Exception) {
                                onMessage(e.message ?: "Đặt lịch thất bại")
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy && selectedIds.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Xác nhận đặt lịch · ${formatMoney(totalAmount)}", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 3. My Bookings
        if (dashboard.bookings.isNotEmpty()) {
            Text("Lịch hẹn của tôi", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = RoseText)
            dashboard.bookings.forEach { b ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = RoseSurface),
                    border = BorderStroke(1.dp, RoseBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(b.appointmentTime, fontWeight = FontWeight.Bold, color = RoseText)
                            Text(
                                when (b.status) {
                                    "COMPLETED" -> "Hoàn thành"
                                    "CANCELLED" -> "Đã hủy"
                                    else -> "Đã xác nhận"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = when (b.status) {
                                    "COMPLETED" -> RoseOk
                                    "CANCELLED" -> RoseDanger
                                    else -> RosePrimary
                                }
                            )
                        }
                        Text("${b.services.joinToString { it.name }} · ${b.stylist}", fontSize = 13.sp, color = RoseTextSub)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(formatMoney(b.totalAmount), fontWeight = FontWeight.Bold, color = RosePrimary)
                            if (b.status == "CONFIRMED") {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching { api.cancelBooking(b.id) }
                                            onRefresh()
                                            onMessage("Đã hủy lịch hẹn ${b.id}")
                                        }
                                    }
                                ) {
                                    Text("Hủy lịch", color = RoseDanger)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
