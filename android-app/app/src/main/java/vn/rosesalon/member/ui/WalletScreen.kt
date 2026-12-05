package vn.rosesalon.member.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vn.rosesalon.member.data.*
import vn.rosesalon.member.theme.*

@Composable
fun WalletScreen(
    api: SalonApi,
    dashboard: CustomerDashboard,
    onRefresh: suspend () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var amount by remember { mutableIntStateOf(200_000) }
    var activeOrder by remember {
        mutableStateOf(dashboard.sepayOrders.firstOrNull { it.status == "PENDING" })
    }
    var busy by remember { mutableStateOf(false) }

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
            .background(RoseBg)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Ví thành viên & Nạp SePay", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = RoseText)

        // SePay Automated Top-Up Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = RoseSurface),
            border = BorderStroke(1.dp, RoseBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Nạp tiền tự động qua SePay VietQR", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = RoseText)
                Text(
                    "Quét mã QR chuyển khoản đúng nội dung, tiền sẽ tự động cộng vào thẻ sau 2–5 giây.",
                    fontSize = 12.5.sp,
                    color = RoseTextSub
                )

                val order = activeOrder
                if (order == null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(100_000, 200_000, 300_000, 500_000).forEach { preset ->
                            FilterChip(
                                selected = amount == preset,
                                onClick = { amount = preset },
                                label = { Text("${preset / 1000}k", fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    activeOrder = api.createSepayOrder(amount)
                                } catch (e: Exception) {
                                    onMessage(e.message ?: "Không tạo được mã QR")
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy && !dashboard.card.reportedLost && !dashboard.card.revoked,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Tạo mã VietQR nạp ${formatMoney(amount)}", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(RoseSoft)
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (order.status == "PAID") {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = RoseOk, modifier = Modifier.size(48.dp))
                            Text("Thanh toán thành công!", fontWeight = FontWeight.Bold, color = RoseOk, fontSize = 16.sp)
                            Text("Đã cộng ${formatMoney(order.amount)} vào thẻ của bạn.", fontSize = 13.sp, color = RoseText)
                        } else {
                            AsyncImage(
                                model = order.qrUrl,
                                contentDescription = "Mã VietQR SePay",
                                modifier = Modifier
                                    .size(210.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                            )
                            Text(
                                "${order.bankName} · ${order.bankAccount} (${order.accountName})",
                                fontSize = 12.5.sp,
                                color = RoseTextSub
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Nội dung: ${order.orderCode}",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = RosePrimary,
                                    fontSize = 15.sp
                                )
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(order.orderCode))
                                        onMessage("Đã sao chép nội dung ${order.orderCode}")
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Sao chép", tint = RosePrimary, modifier = Modifier.size(16.dp))
                                }
                            }
                            Text("Đang tự động chờ SePay xác nhận…", fontSize = 12.sp, color = RoseWarn)
                        }
                        OutlinedButton(onClick = { activeOrder = null }) {
                            Text(if (order.status == "PAID") "Nạp thêm giao dịch mới" else "Đóng mã QR")
                        }
                    }
                }
            }
        }

        // Redeemable Gifts Catalog
        Text("Ưu đãi đổi điểm tại Salon", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = RoseText)
        dashboard.redeemCatalog.forEach { gift ->
            val eligible = dashboard.card.points >= gift.points
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = RoseSurface),
                border = BorderStroke(1.dp, RoseBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(gift.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("${gift.points} điểm thưởng", fontSize = 12.sp, color = RosePrimary)
                    }
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = if (eligible) RoseOkSoft else RoseSoft
                    ) {
                        Text(
                            if (eligible) "Đủ điểm đổi tại quầy" else "Cần thêm ${gift.points - dashboard.card.points} đ",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (eligible) RoseOk else RoseTextSub
                        )
                    }
                }
            }
        }

        // Transaction History
        Text("Lịch sử giao dịch thẻ", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = RoseText)
        if (dashboard.transactions.isEmpty()) {
            Text("Chưa có giao dịch nào.", fontSize = 13.sp, color = RoseTextSub)
        } else {
            dashboard.transactions.take(15).forEach { tx ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = RoseSurface),
                    border = BorderStroke(1.dp, RoseBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tx.description, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text(tx.time, fontSize = 11.5.sp, color = RoseTextSub)
                        }
                        if (tx.amount != null) {
                            val isCredit = tx.type == "CREDIT"
                            Text(
                                (if (isCredit) "+" else "-") + formatMoney(tx.amount),
                                fontWeight = FontWeight.Bold,
                                color = if (isCredit) RoseOk else RoseText,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
