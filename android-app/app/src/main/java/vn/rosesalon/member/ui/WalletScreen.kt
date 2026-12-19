package vn.rosesalon.member.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.rosesalon.member.data.*
import vn.rosesalon.member.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    api: SalonApi,
    dashboard: CustomerDashboard,
    initialSubTab: Int = 0,
    onRefresh: suspend () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var subTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
    var amountText by remember { mutableStateOf("200000") }
    var activeOrder by remember {
        mutableStateOf(dashboard.sepayOrders.firstOrNull { it.status == "PENDING" })
    }
    var busy by remember { mutableStateOf(false) }
    var txFilter by remember { mutableStateOf("ALL") }
    var selectedTx by remember { mutableStateOf<TxRecord?>(null) }

    val parsedAmount = amountText.filter { it.isDigit() }.toIntOrNull() ?: 0

    // Auto-poll SePay status every 3s while an order is PENDING
    LaunchedEffect(activeOrder?.orderCode, activeOrder?.status) {
        val current = activeOrder ?: return@LaunchedEffect
        if (current.status == "PAID") return@LaunchedEffect
        while (true) {
            delay(3000)
            val res = runCatching { api.checkSepayStatus(current.orderCode) }.getOrNull()
            if (res != null && res.order.status == "PAID") {
                activeOrder = res.order
                onRefresh()
                onMessage("SePay đã nhận tiền! Số dư mới: ${formatMoney(res.card.balance)}")
                break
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
        // Header + Compact Balance Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Ví & Ưu đãi", fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, color = RoseText)
                Text("Số dư: ${formatMoney(dashboard.card.balance)} · ${dashboard.card.points} điểm", fontSize = 12.5.sp, color = RoseTextSub)
            }
            Surface(shape = RoundedCornerShape(99.dp), color = RoseSoft, border = BorderStroke(1.dp, RoseBorder)) {
                Text(
                    tierLabel(dashboard.card.tier),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = RosePrimary
                )
            }
        }

        // 3 Segmented Glass Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(RoseGlass)
                .border(1.dp, RoseBorder, RoundedCornerShape(16.dp))
                .padding(4.dp)
        ) {
            listOf(0 to "Nạp SePay", 1 to "Đổi điểm", 2 to "Lịch sử").forEach { (idx, label) ->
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

        when (subTab) {
            // TAB 0: NẠP SEPAY VIETQR
            0 -> {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Nạp tiền tự động qua SePay VietQR", fontWeight = FontWeight.Bold, fontSize = 15.5.sp, color = RoseText)
                        Text(
                            "Quét mã QR chuyển khoản đúng nội dung, tiền sẽ tự động cộng thẳng vào chip thẻ trong 2–5 giây.",
                            fontSize = 12.5.sp,
                            color = RoseTextSub
                        )

                        val order = activeOrder
                        if (order == null) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(100_000, 200_000, 300_000, 500_000).forEach { preset ->
                                    FilterChip(
                                        selected = parsedAmount == preset,
                                        onClick = { amountText = preset.toString() },
                                        label = { Text("${preset / 1000}k", fontSize = 12.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = amountText,
                                onValueChange = { amountText = it.filter { ch -> ch.isDigit() }.take(7) },
                                label = { Text("Hoặc nhập số tiền nạp (VNĐ)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                supportingText = {
                                    Text("Tối thiểu 10.000 ₫ · Hạn mức ví: ${formatMoney(dashboard.card.limit)}")
                                }
                            )

                            Button(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        try {
                                            activeOrder = api.createSepayOrder(parsedAmount)
                                        } catch (e: Exception) {
                                            onMessage(e.message ?: "Không tạo được mã QR")
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                enabled = !busy && parsedAmount >= 10_000 && !dashboard.card.reportedLost && !dashboard.card.revoked,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    "Tạo mã VietQR · ${formatMoney(parsedAmount)}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(RoseSoft)
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (order.status == "PAID") {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = RoseOk, modifier = Modifier.size(52.dp))
                                    Text("Thanh toán thành công!", fontWeight = FontWeight.ExtraBold, color = RoseOk, fontSize = 17.sp)
                                    Text("Đã cộng ${formatMoney(order.amount)} vào thẻ của bạn.", fontSize = 13.sp, color = RoseText)
                                } else {
                                    AsyncImage(
                                        model = order.qrUrl,
                                        contentDescription = "Mã VietQR SePay",
                                        modifier = Modifier
                                            .size(216.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color.White)
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("${order.bankName} · ${order.bankAccount}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = RoseText)
                                        IconButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(order.bankAccount))
                                                onMessage("Đã sao chép STK ${order.bankAccount}")
                                            },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Text(order.accountName, fontSize = 12.sp, color = RoseTextSub)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            "Nội dung: ${order.orderCode}",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = RosePrimary,
                                            fontSize = 15.sp
                                        )
                                        IconButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(order.orderCode))
                                                onMessage("Đã sao chép nội dung ${order.orderCode}")
                                            },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Text("Đang tự động chờ SePay xác nhận mỗi 3 giây…", fontSize = 12.sp, color = RoseWarn, fontWeight = FontWeight.Medium)
                                }
                                OutlinedButton(onClick = { activeOrder = null }, shape = RoundedCornerShape(12.dp)) {
                                    Text(if (order.status == "PAID") "Nạp thêm giao dịch mới" else "Đóng mã QR")
                                }
                            }
                        }
                    }
                }
            }

            // TAB 1: ĐỔI ĐIỂM & QUYỀN LỢI HẠNG
            1 -> {
                GlassCard(modifier = Modifier.fillMaxWidth(), containerColor = RoseGoldSoft, borderColor = RoseGold.copy(alpha = 0.4f)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Quyền lợi thành viên Rosé", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                        Text("• Hạng Bạc (<20đ): Tích 1 điểm / 10.000 ₫ chi tiêu dịch vụ.", fontSize = 12.5.sp, color = RoseTextSub)
                        Text("• Hạng Vàng (20–49đ): Ưu tiên đặt Stylist & quà sinh nhật.", fontSize = 12.5.sp, color = RoseTextSub)
                        Text("• Hạng Kim Cương (≥50đ): Miễn phí gội dưỡng & phòng VIP.", fontSize = 12.5.sp, color = RoseTextSub)
                    }
                }

                dashboard.redeemCatalog.forEach { gift ->
                    val eligible = dashboard.card.points >= gift.points
                    val ratio = (dashboard.card.points.toFloat() / gift.points.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(gift.name, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = RoseText)
                                    Text("Yêu cầu ${gift.points} điểm thưởng", fontSize = 12.sp, color = RosePrimary)
                                }
                                Surface(
                                    shape = RoundedCornerShape(99.dp),
                                    color = if (eligible) RoseOkSoft else RoseSoft
                                ) {
                                    Text(
                                        if (eligible) "Đủ điểm đổi tại quầy" else "Thiếu ${gift.points - dashboard.card.points}đ",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (eligible) RoseOk else RoseTextSub
                                    )
                                }
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)),
                                color = if (eligible) RoseOk else RosePrimary,
                                trackColor = RoseSoft
                            )
                        }
                    }
                }
            }

            // TAB 2: LỊCH SỬ GIAO DỊCH + BỘ LỌC + HÓA ĐƠN CHI TIẾT
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "Tất cả",
                        "CREDIT" to "Tiền vào",
                        "DEBIT" to "Chi tiêu",
                        "REDEEM" to "Đổi điểm",
                        "SECURITY" to "Bảo mật"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = txFilter == key,
                            onClick = { txFilter = key },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }

                val filtered = dashboard.transactions.filter { tx ->
                    when (txFilter) {
                        "CREDIT" -> tx.type == "CREDIT"
                        "DEBIT" -> tx.type == "DEBIT"
                        "REDEEM" -> tx.type == "REDEEM"
                        "SECURITY" -> tx.type in listOf("CHANGE_PIN", "REPORT_LOST", "REISSUE_CARD")
                        else -> true
                    }
                }

                if (filtered.isEmpty()) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Chưa có giao dịch nào trong mục này.",
                            fontSize = 13.sp,
                            color = RoseTextSub,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                } else {
                    filtered.take(25).forEach { tx ->
                        GlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedTx = tx },
                            radius = 16.dp
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(tx.description, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = RoseText)
                                    Text(
                                        "${tx.time} · Nhấn xem hóa đơn",
                                        fontSize = 11.5.sp,
                                        color = RoseTextSub
                                    )
                                }
                                if (tx.amount != null) {
                                    val isCredit = tx.type == "CREDIT"
                                    Text(
                                        (if (isCredit) "+" else "-") + formatMoney(tx.amount),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isCredit) RoseOk else RoseText,
                                        fontSize = 14.sp
                                    )
                                } else {
                                    Text(
                                        tx.type,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = RosePrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Digital Receipt ModalBottomSheet
    val receipt = selectedTx
    if (receipt != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedTx = null },
            containerColor = RoseSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 12.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        if (receipt.ok) Icons.Rounded.Verified else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = if (receipt.ok) RoseOk else RoseDanger
                    )
                    Text("Biên lai điện tử Java Card", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = RoseText)
                }
                if (receipt.amount != null) {
                    val isCredit = receipt.type == "CREDIT"
                    Text(
                        (if (isCredit) "+" else "-") + formatMoney(receipt.amount),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isCredit) RoseOk else RosePrimary
                    )
                }
                HorizontalDivider(color = RoseBorder)
                ReceiptRow("Nội dung", receipt.description)
                ReceiptRow("Thời gian", receipt.time)
                ReceiptRow("Loại / APDU", "${receipt.type} (${receipt.ins ?: "—"})")
                ReceiptRow("Số dư trước → sau", "${formatMoney(receipt.balanceBefore)} → ${formatMoney(receipt.balanceAfter)}")
                ReceiptRow("Điểm trước → sau", "${receipt.pointsBefore}đ → ${receipt.pointsAfter}đ")
                if (!receipt.receiptCode.isNullOrBlank()) ReceiptRow("Mã phiếu", receipt.receiptCode)
                if (!receipt.paymentMethod.isNullOrBlank()) ReceiptRow("Hình thức", receipt.paymentMethod)
                if (!receipt.actorName.isNullOrBlank()) ReceiptRow("Thực hiện bởi", receipt.actorName)
                ReceiptRow("Trạng thái chip", receipt.statusWord ?: if (receipt.ok) "SW 9000" else "Lỗi")
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = { selectedTx = null },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Đóng biên lai") }
            }
        }
    }
}

@Composable
private fun ReceiptRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.5.sp, color = RoseTextSub)
        Spacer(Modifier.width(12.dp))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = RoseText)
    }
}
