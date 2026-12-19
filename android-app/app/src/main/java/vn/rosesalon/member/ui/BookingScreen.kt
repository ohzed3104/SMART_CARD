package vn.rosesalon.member.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import vn.rosesalon.member.data.*
import vn.rosesalon.member.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun BookingScreen(
    api: SalonApi,
    dashboard: CustomerDashboard,
    preselectedIds: List<Int>?,
    onConsumePreselected: () -> Unit,
    onRefresh: suspend () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val branches = dashboard.branches ?: listOf(
        BranchInfo("RS01", "Hà Nội — Cơ sở 1"),
        BranchInfo("RS02", "TP.HCM — Quận 1"),
        BranchInfo("RS03", "Đà Nẵng — Hải Châu")
    )

    var subTab by remember { mutableIntStateOf(0) } // 0: Đặt mới, 1: Lịch của tôi
    var selectedBranch by remember { mutableStateOf(branches.first().code) }
    var selectedIds by remember { mutableStateOf(setOf(1)) }
    var selectedStylist by remember { mutableStateOf(dashboard.stylists.firstOrNull() ?: "Stylist Linh Đan") }
    var selectedDayIndex by remember { mutableIntStateOf(1) }
    var selectedTime by remember { mutableStateOf("14:00") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(preselectedIds) {
        if (!preselectedIds.isNullOrEmpty()) {
            selectedIds = preselectedIds.toSet()
            subTab = 0
            onConsumePreselected()
        }
    }

    val next7Days = remember {
        val today = LocalDate.now()
        val dayFmt = DateTimeFormatter.ofPattern("dd/MM", Locale("vi", "VN"))
        (0..6).map { offset ->
            val d = today.plusDays(offset.toLong())
            val title = when (offset) {
                0 -> "Hôm nay"
                1 -> "Ngày mai"
                else -> when (d.dayOfWeek.value) {
                    1 -> "Thứ 2"
                    2 -> "Thứ 3"
                    3 -> "Thứ 4"
                    4 -> "Thứ 5"
                    5 -> "Thứ 6"
                    6 -> "Thứ 7"
                    else -> "CN"
                }
            }
            Triple(offset, title, d.format(dayFmt))
        }
    }
    val timeSlots = listOf("09:00", "10:30", "13:30", "15:00", "16:30", "18:00", "19:30")

    val pickedServices = dashboard.serviceMenu.filter { it.id in selectedIds }
    val totalAmount = pickedServices.sumOf { it.price }
    val totalPoints = pickedServices.filter { it.eligibleForPoints }.sumOf { it.price } / 10_000
    val totalMinutes = pickedServices.sumOf { estimateDurationMinutes(it.id) }
    val dayObj = next7Days[selectedDayIndex]
    val appointmentLabel = "${dayObj.second} (${dayObj.third}) · $selectedTime"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Đặt lịch chăm sóc tóc", fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, color = RoseText)

        // Segmented Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(RoseGlass)
                .border(1.dp, RoseBorder, RoundedCornerShape(16.dp))
                .padding(4.dp)
        ) {
            listOf(0 to "Đặt lịch mới", 1 to "Lịch của tôi (${dashboard.bookings.size})").forEach { (idx, label) ->
                val active = subTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) RosePrimary else Color.Transparent)
                        .clickable { subTab = idx }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) Color.White else RoseTextSub
                    )
                }
            }
        }

        if (subTab == 0) {
            // 1. Branch Selector
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Storefront, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(18.dp))
                        Text("1. Chọn chi nhánh Salon", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        branches.forEach { b ->
                            FilterChip(
                                selected = selectedBranch == b.code,
                                onClick = { selectedBranch = b.code },
                                label = { Text("${b.code} · ${b.name}", fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }

            // 2. Services
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2. Chọn dịch vụ", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                    dashboard.serviceMenu.forEach { item ->
                        val checked = item.id in selectedIds
                        val pts = if (item.eligibleForPoints) item.price / 10_000 else 0
                        val mins = estimateDurationMinutes(item.id)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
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
                                        Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = RoseText)
                                        Text(
                                            if (item.eligibleForPoints) "$mins phút · Tích +$pts điểm" else "$mins phút · Không tích điểm",
                                            fontSize = 11.5.sp,
                                            color = if (item.eligibleForPoints) RoseTextSub else RoseWarn
                                        )
                                    }
                                }
                                Text(formatMoney(item.price), fontWeight = FontWeight.Bold, color = RosePrimary, fontSize = 13.5.sp)
                            }
                        }
                    }
                }
            }

            // 3. Stylists (Fresha-style cards with star rating)
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("3. Chọn Stylist yêu thích", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        dashboard.stylists.forEachIndexed { idx, st ->
                            val active = selectedStylist == st
                            val rating = when (idx) {
                                0 -> "4.9"
                                1 -> "4.8"
                                2 -> "4.9"
                                else -> "5.0"
                            }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (active) RoseSoft else RoseSurface,
                                border = BorderStroke(1.5.dp, if (active) RosePrimary else RoseBorder),
                                modifier = Modifier
                                    .width(138.dp)
                                    .clickable { selectedStylist = st }
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(if (active) RosePrimary else RoseChip),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            st.split(" ").lastOrNull()?.take(1) ?: "S",
                                            color = if (active) Color.White else RosePrimary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(st, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RoseText, maxLines = 1)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Icon(Icons.Rounded.Star, contentDescription = null, tint = RoseGold, modifier = Modifier.size(13.dp))
                                        Text(rating, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = RoseTextSub)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Date Strip (7 days) + Time Slots
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("4. Chọn ngày & khung giờ", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        next7Days.forEach { (idx, dayTitle, dateStr) ->
                            val active = selectedDayIndex == idx
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (active) RosePrimary else RoseSurface,
                                border = BorderStroke(1.dp, if (active) RosePrimary else RoseBorder),
                                modifier = Modifier
                                    .width(74.dp)
                                    .clickable { selectedDayIndex = idx }
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        dayTitle,
                                        fontSize = 11.sp,
                                        color = if (active) Color.White.copy(alpha = 0.88f) else RoseTextSub
                                    )
                                    Text(
                                        dateStr,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) Color.White else RoseText
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        timeSlots.forEach { t ->
                            FilterChip(
                                selected = selectedTime == t,
                                onClick = { selectedTime = t },
                                label = { Text(t, fontWeight = FontWeight.SemiBold) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Ghi chú kiểu tóc / yêu cầu riêng (tùy chọn)") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            }

            // Checkout Summary Card
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                containerColor = Color(0xFFFFEEF4),
                borderColor = RosePrimary.copy(alpha = 0.3f)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Tổng dự kiến ($totalMinutes phút)", fontSize = 12.sp, color = RoseTextSub)
                            Text(formatMoney(totalAmount), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = RosePrimary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Điểm thưởng dự kiến", fontSize = 12.sp, color = RoseTextSub)
                            Text("+$totalPoints điểm", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = RoseOk)
                        }
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    api.createBooking(
                                        selectedIds.toList(),
                                        selectedStylist,
                                        selectedBranch,
                                        appointmentLabel,
                                        note
                                    )
                                    note = ""
                                    onRefresh()
                                    subTab = 1
                                    onMessage("Đặt lịch thành công tại $selectedBranch ($appointmentLabel)!")
                                } catch (e: Exception) {
                                    onMessage(e.message ?: "Đặt lịch thất bại")
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy && selectedIds.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Xác nhận đặt lịch · $selectedBranch", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
            }
        } else {
            // My Bookings List with 1-tap Rebook & Cancel
            if (dashboard.bookings.isEmpty()) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.EventBusy, contentDescription = null, tint = RoseTextSub, modifier = Modifier.size(40.dp))
                        Text("Bạn chưa có lịch hẹn nào", fontWeight = FontWeight.Bold, color = RoseText)
                        Button(onClick = { subTab = 0 }, shape = RoundedCornerShape(12.dp)) { Text("Đặt lịch ngay") }
                    }
                }
            } else {
                dashboard.bookings.forEach { b ->
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(b.appointmentTime, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                                Surface(
                                    shape = RoundedCornerShape(99.dp),
                                    color = when (b.status) {
                                        "COMPLETED" -> RoseOkSoft
                                        "CANCELLED" -> RoseDangerSoft
                                        else -> RoseSoft
                                    }
                                ) {
                                    Text(
                                        when (b.status) {
                                            "COMPLETED" -> "Hoàn thành"
                                            "CANCELLED" -> "Đã hủy"
                                            else -> "Đã xác nhận"
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when (b.status) {
                                            "COMPLETED" -> RoseOk
                                            "CANCELLED" -> RoseDanger
                                            else -> RosePrimary
                                        }
                                    )
                                }
                            }
                            Text(
                                "${b.branchCode ?: "RS01"} · ${b.branchName ?: branchDisplayName(b.branchCode)}",
                                fontSize = 12.sp,
                                color = RosePrimaryDark,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("${b.services.joinToString { it.name }} · ${b.stylist}", fontSize = 13.sp, color = RoseTextSub)
                            HorizontalDivider(color = RoseBorder.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(formatMoney(b.totalAmount), fontWeight = FontWeight.ExtraBold, color = RosePrimary, fontSize = 15.sp)
                                if (b.status == "CONFIRMED") {
                                    TextButton(onClick = {
                                        scope.launch {
                                            runCatching { api.cancelBooking(b.id) }
                                            onRefresh()
                                            onMessage("Đã hủy lịch hẹn ${b.id}")
                                        }
                                    }) { Text("Hủy lịch", color = RoseDanger) }
                                } else {
                                    FilledTonalButton(
                                        onClick = {
                                            selectedIds = b.services.map { it.id }.toSet()
                                            selectedStylist = b.stylist
                                            selectedBranch = b.branchCode ?: "RS01"
                                            subTab = 0
                                        },
                                        shape = RoundedCornerShape(10.dp)
                                    ) { Text("Đặt lại 1 chạm", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
