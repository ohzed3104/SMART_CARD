package vn.rosesalon.member.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import vn.rosesalon.member.R
import vn.rosesalon.member.data.*
import vn.rosesalon.member.theme.*
import java.util.Calendar

private data class FeaturedCombo(
    val title: String,
    val subtitle: String,
    val priceTag: String,
    val serviceIds: List<Int>,
    val gradient: List<Color>
)

@Composable
fun HomeScreen(
    dashboard: CustomerDashboard,
    photoUrl: String?,
    onNavigateTab: (Int) -> Unit,
    onOpenRewards: () -> Unit,
    onOpenHistory: () -> Unit,
    onQuickBookCombo: (List<Int>) -> Unit,
    onRefresh: () -> Unit
) {
    val card = dashboard.card
    var flipped by remember { mutableStateOf(false) }
    var hideBalance by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }

    val flipRotation by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "cardFlip"
    )

    val greeting = remember {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when {
            hour < 12 -> "Chào buổi sáng,"
            hour < 18 -> "Chào buổi chiều,"
            else -> "Chào buổi tối,"
        }
    }

    val cardBrush = when {
        card.revoked -> Brush.linearGradient(listOf(Color(0xFFE2E8F0), Color(0xFFCBD5E1)))
        card.reportedLost || card.pinLocked -> Brush.linearGradient(listOf(Color(0xFF991B1B), Color(0xFFDC2626)))
        card.tier == 2 -> Brush.linearGradient(listOf(Color(0xFF881337), Color(0xFFBE185D), Color(0xFFFB7185)))
        card.tier == 1 -> Brush.linearGradient(listOf(Color(0xFFFFFBEB), Color(0xFFFDE68A), Color(0xFFF59E0B)))
        else -> Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFFFE4EC), Color(0xFFFBCFE8)))
    }
    val cardTextColor = if (card.tier == 2 || card.reportedLost || card.pinLocked) Color.White else RoseText
    val upcomingBooking = dashboard.bookings.firstOrNull { it.status == "CONFIRMED" }
    val targetPts = tierTargetPoints(card.tier)

    val combos = remember(dashboard.serviceMenu) {
        fun comboPriceTag(ids: List<Int>): String {
            val items = dashboard.serviceMenu.filter { it.id in ids }
            val price = items.sumOf { it.price }
            val pts = items.filter { it.eligibleForPoints }.sumOf { it.price } / 10_000
            return "${formatMoney(price)} · +${pts}đ"
        }
        listOf(
            FeaturedCombo(
                "Combo Thư Giãn Hoàng Gia",
                "Cắt tạo kiểu + Gội dưỡng sinh thảo dược",
                comboPriceTag(listOf(1, 2)),
                listOf(1, 2),
                listOf(Color(0xFFFFE4EC), Color(0xFFFFF5F8))
            ),
            FeaturedCombo(
                "Phục Hồi Bóng Mượt Collagen",
                "Phục hồi chuyên sâu + Sấy tạo kiểu",
                comboPriceTag(listOf(4)),
                listOf(4),
                listOf(Color(0xFFFFFBEB), Color(0xFFFEF3C7))
            ),
            FeaturedCombo(
                "Uốn / Nhuộm Thời Trang",
                "Tư vấn màu tôn da + Dưỡng khóa màu",
                comboPriceTag(listOf(3)),
                listOf(3),
                listOf(Color(0xFFFCE7F3), Color(0xFFF5D0FE))
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Greeting Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (card.hasPhoto && photoUrl != null) {
                    AsyncImage(
                        model = photoUrl,
                        contentDescription = card.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .border(2.dp, Color.White, CircleShape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(RosePrimary, RoseCoral))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            card.name.trim().split(" ").lastOrNull()?.take(1)?.uppercase() ?: "R",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    }
                }
                Column {
                    Text(greeting, fontSize = 12.5.sp, color = RoseTextSub)
                    Text(card.name, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = RoseText)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = CircleShape,
                    color = RoseGlass,
                    border = BorderStroke(1.dp, RoseBorder),
                    modifier = Modifier.clickable { showQrDialog = true }
                ) {
                    Icon(
                        Icons.Rounded.QrCode2,
                        contentDescription = "Mã QR thẻ",
                        tint = RosePrimary,
                        modifier = Modifier.padding(10.dp).size(20.dp)
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = RoseGlass,
                    border = BorderStroke(1.dp, RoseBorder),
                    modifier = Modifier.clickable(onClick = onRefresh)
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = "Làm mới",
                        tint = RoseTextSub,
                        modifier = Modifier.padding(10.dp).size(20.dp)
                    )
                }
            }
        }

        // 3D Flippable Member Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(216.dp)
                .graphicsLayer {
                    rotationY = flipRotation
                    cameraDistance = 14f * density
                }
                .clip(RoundedCornerShape(24.dp))
                .background(cardBrush)
                .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(24.dp))
                .clickable { flipped = !flipped }
                .padding(20.dp)
        ) {
            if (flipRotation <= 90f) {
                // FRONT FACE
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Image(
                                painter = painterResource(id = R.drawable.salon_logo),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Text("Rosé Hair Salon", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp, color = cardTextColor)
                        }
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = Color.White.copy(alpha = if (card.tier == 2) 0.24f else 0.72f)
                        ) {
                            Text(
                                text = when {
                                    card.revoked -> "ĐÃ THU HỒI"
                                    card.reportedLost -> "BÁO MẤT"
                                    card.pinLocked -> "KHÓA PIN"
                                    else -> tierLabel(card.tier).uppercase()
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = cardTextColor
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            formatCardId(card.cardId),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.5.sp,
                            color = cardTextColor
                        )
                        Text(
                            "Chạm vào thẻ để lật xem mã QR tại quầy",
                            fontSize = 11.sp,
                            color = cardTextColor.copy(alpha = 0.72f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Số dư khả dụng", fontSize = 11.sp, color = cardTextColor.copy(alpha = 0.78f))
                                Icon(
                                    if (hideBalance) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                    contentDescription = "Ẩn hiện số dư",
                                    tint = cardTextColor.copy(alpha = 0.8f),
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { hideBalance = !hideBalance }
                                )
                            }
                            Text(
                                if (hideBalance) "•••••••• ₫" else formatMoney(card.balance),
                                fontSize = 23.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = cardTextColor
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Điểm thưởng", fontSize = 11.sp, color = cardTextColor.copy(alpha = 0.78f))
                            Text("${card.points} điểm", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = cardTextColor)
                        }
                    }
                }
            } else {
                // BACK FACE (mirrored back upright)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationY = 180f },
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("THÔNG TIN THẺ THÀNH VIÊN", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = cardTextColor)
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = cardTextColor, modifier = Modifier.size(18.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                            Text("Chi nhánh cấp:", fontSize = 11.sp, color = cardTextColor.copy(alpha = 0.75f))
                            Text(branchDisplayName(card.cardId.take(4)), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = cardTextColor)
                            Spacer(Modifier.height(2.dp))
                            Text("Bảo mật: Thẻ mã hóa an toàn", fontSize = 11.sp, color = cardTextColor.copy(alpha = 0.85f))
                            Text("Lượt PIN còn: ${card.pinTriesRemaining}/3", fontSize = 11.sp, color = cardTextColor.copy(alpha = 0.85f))
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White,
                            modifier = Modifier
                                .size(76.dp)
                                .clickable { showQrDialog = true }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(54.dp))
                            }
                        }
                    }
                    Text(
                        "Chạm lại để quay về mặt trước",
                        fontSize = 11.sp,
                        color = cardTextColor.copy(alpha = 0.72f)
                    )
                }
            }
        }

        // Quick 4 Glass Actions
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickGlassTile(Modifier.weight(1f), Icons.Rounded.CalendarMonth, "Đặt lịch") { onNavigateTab(1) }
            QuickGlassTile(Modifier.weight(1f), Icons.Rounded.AddCard, "Nạp SePay") { onNavigateTab(2) }
            QuickGlassTile(Modifier.weight(1f), Icons.Rounded.CardGiftcard, "Đổi quà") { onOpenRewards() }
            QuickGlassTile(Modifier.weight(1f), Icons.Rounded.Key, "Đổi PIN") { onNavigateTab(3) }
        }

        // Upcoming Appointment Pass
        if (upcomingBooking != null) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                containerColor = Color(0xFFFFEEF4),
                borderColor = RosePrimary.copy(alpha = 0.28f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.EventAvailable, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(16.dp))
                            Text("LỊCH HẸN SẮP TỚI", fontSize = 11.sp, color = RosePrimary, fontWeight = FontWeight.ExtraBold)
                        }
                        Text(upcomingBooking.appointmentTime, fontWeight = FontWeight.Bold, fontSize = 15.5.sp, color = RoseText)
                        Text(
                            "${upcomingBooking.services.joinToString { it.name }} · ${upcomingBooking.stylist}",
                            fontSize = 12.5.sp,
                            color = RoseTextSub
                        )
                        Text(
                            "Cơ sở: ${upcomingBooking.branchName ?: branchDisplayName(upcomingBooking.branchCode)}",
                            fontSize = 11.5.sp,
                            color = RosePrimaryDark,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    FilledTonalButton(
                        onClick = { onNavigateTab(1) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.White, contentColor = RosePrimary)
                    ) { Text("Chi tiết", fontWeight = FontWeight.Bold) }
                }
            }
        }

        // Featured Combos (30Shine / Fresha style horizontal carousel)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Combo được yêu thích", fontSize = 16.5.sp, fontWeight = FontWeight.Bold, color = RoseText)
                Text(
                    "Đặt ngay",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = RosePrimary,
                    modifier = Modifier.clickable { onNavigateTab(1) }
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                combos.forEach { combo ->
                    Surface(
                        modifier = Modifier
                            .width(235.dp)
                            .clickable { onQuickBookCombo(combo.serviceIds) },
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, RoseBorder),
                        shadowElevation = 2.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .background(Brush.linearGradient(combo.gradient))
                                .padding(15.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(combo.title, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = RoseText)
                            Text(combo.subtitle, fontSize = 12.sp, color = RoseTextSub)
                            Spacer(Modifier.height(2.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(combo.priceTag, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, color = RosePrimary)
                                Surface(shape = CircleShape, color = RosePrimary) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.padding(5.dp).size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Tier Progress Card (Starbucks Rewards style)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Tiến trình ${tierLabel(card.tier)}", fontWeight = FontWeight.Bold, color = RoseText)
                    Text("${card.points} / $targetPts điểm", fontSize = 12.5.sp, color = RosePrimary, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(
                    progress = { (card.points.toFloat() / targetPts.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(9.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = RosePrimary,
                    trackColor = RoseSoft
                )
                Text(
                    when (card.tier) {
                        0 -> "Tích thêm ${maxOf(0, 20 - card.points)} điểm để lên Hạng Vàng (ưu tiên Stylist & quà sinh nhật)."
                        1 -> "Tích thêm ${maxOf(0, 50 - card.points)} điểm để lên Hạng Kim Cương (gội dưỡng miễn phí)."
                        else -> "Bạn đang ở hạng cao nhất Kim Cương · hưởng trọn ưu tiên VIP tại toàn bộ chi nhánh."
                    },
                    fontSize = 12.sp,
                    color = RoseTextSub
                )
            }
        }

        // Recent 3 Transactions Preview
        if (dashboard.transactions.isNotEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Hoạt động gần đây", fontWeight = FontWeight.Bold, fontSize = 15.5.sp, color = RoseText)
                        Text(
                            "Xem tất cả",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = RosePrimary,
                            modifier = Modifier.clickable(onClick = onOpenHistory)
                        )
                    }
                    dashboard.transactions.take(3).forEachIndexed { idx, tx ->
                        if (idx > 0) HorizontalDivider(color = RoseBorder.copy(alpha = 0.6f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tx.description, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = RoseText)
                                Text(tx.time, fontSize = 11.sp, color = RoseTextSub)
                            }
                            if (tx.amount != null) {
                                val isCredit = tx.type == "CREDIT"
                                Text(
                                    (if (isCredit) "+" else "-") + formatMoney(tx.amount),
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCredit) RoseOk else RoseText,
                                    fontSize = 13.5.sp
                                )
                            } else {
                                Text(txTypeLabel(tx.type), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = RosePrimary)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQrDialog) {
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            containerColor = RoseSurface,
            title = { Text("Mã định danh tại quầy", fontWeight = FontWeight.Bold) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Đưa mã này cho Thu ngân để quẹt thẻ hoặc check-in lịch hẹn:", fontSize = 13.sp, color = RoseTextSub)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = RoseSoft,
                        border = BorderStroke(1.dp, RoseBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = RosePrimary, modifier = Modifier.size(120.dp))
                            Text(
                                formatCardId(card.cardId),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = RosePrimary,
                                fontSize = 15.sp
                            )
                            Text("${card.name} · ${tierLabel(card.tier)}", fontSize = 12.5.sp, color = RoseText)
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
private fun QuickGlassTile(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = modifier.clickable(onClick = onClick),
        radius = 18.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 13.dp),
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
                Icon(icon, contentDescription = label, tint = RosePrimary, modifier = Modifier.size(20.dp))
            }
            Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = RoseText)
        }
    }
}
