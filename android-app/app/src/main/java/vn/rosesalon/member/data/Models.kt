package vn.rosesalon.member.data

import java.text.NumberFormat
import java.util.Locale

data class CustomerSession(
    val token: String,
    val username: String,
    val fullName: String,
    val role: String,
    val customerNum: Long?,
    val phone: String?
)

data class BranchInfo(
    val code: String,
    val name: String
)

data class CardState(
    val cardId: String,
    val customerId: String,
    val customerNum: Long,
    val name: String,
    val tier: Int,
    val balance: Int,
    val points: Int,
    val transaction: Long,
    val limit: Int,
    val personalized: Boolean,
    val pinLocked: Boolean,
    val revoked: Boolean,
    val reportedLost: Boolean,
    val pinTriesRemaining: Int,
    val hasPhoto: Boolean
)

data class ServiceItem(
    val id: Int,
    val name: String,
    val points: Int
)

data class SalonMenuItem(
    val id: Int,
    val name: String,
    val price: Int,
    val eligibleForPoints: Boolean
)

data class BookingRecord(
    val id: String,
    val customerNum: Long,
    val cardId: String,
    val customerName: String,
    val services: List<SalonMenuItem>,
    val totalAmount: Int,
    val eligibleAmount: Int,
    val stylist: String,
    val branchCode: String? = "RS01",
    val branchName: String? = null,
    val appointmentTime: String,
    val status: String,
    val note: String,
    val createdAt: String
)

data class SepayOrder(
    val id: String,
    val orderCode: String,
    val customerNum: Long,
    val cardId: String,
    val customerName: String,
    val amount: Int,
    val status: String,
    val sepayTxId: String?,
    val bankName: String,
    val bankAccount: String,
    val accountName: String,
    val qrUrl: String,
    val createdAt: String,
    val paidAt: String?
)

data class TxRecord(
    val id: Int,
    val time: String,
    val cardId: String,
    val type: String,
    val ins: String? = null,
    val description: String,
    val amount: Int?,
    val balanceBefore: Int,
    val balanceAfter: Int,
    val pointsBefore: Int,
    val pointsAfter: Int,
    val ok: Boolean,
    val statusWord: String? = null,
    val actorName: String? = null,
    val receiptCode: String?,
    val paymentMethod: String?,
    val note: String? = null
)

data class CustomerDashboard(
    val phone: String,
    val card: CardState,
    val redeemCatalog: List<ServiceItem>,
    val serviceMenu: List<SalonMenuItem>,
    val stylists: List<String>,
    val branches: List<BranchInfo>? = null,
    val bookings: List<BookingRecord>,
    val sepayOrders: List<SepayOrder>,
    val transactions: List<TxRecord>
)

data class SepayStatusResponse(
    val order: SepayOrder,
    val card: CardState
)

data class ApiErrorBody(val error: String?)

private val vnNumberFormat: NumberFormat = NumberFormat.getNumberInstance(Locale("vi", "VN"))

fun formatMoney(amount: Int): String = "${vnNumberFormat.format(amount)} ₫"

fun formatCardId(cardId: String): String =
    if (cardId.length == 16) {
        "${cardId.substring(0, 4)}-${cardId.substring(4, 12)}-${cardId.substring(12, 16)}"
    } else {
        cardId.chunked(4).joinToString(" ")
    }

fun tierLabel(tier: Int): String = when (tier) {
    0 -> "Hạng Bạc"
    1 -> "Hạng Vàng"
    2 -> "Hạng Kim Cương"
    else -> "Hạng $tier"
}

fun tierTargetPoints(tier: Int): Int = when (tier) {
    0 -> 20
    1 -> 50
    else -> 50
}

fun branchDisplayName(code: String?): String = when (code?.uppercase()) {
    "RS02" -> "TP.HCM — Quận 1"
    "RS03" -> "Đà Nẵng — Hải Châu"
    else -> "Hà Nội — Cơ sở 1"
}

fun estimateDurationMinutes(serviceId: Int): Int = when (serviceId) {
    1 -> 40
    2 -> 35
    3 -> 110
    4 -> 90
    5 -> 45
    else -> 30
}

fun txTypeLabel(type: String): String = when (type) {
    "CREDIT" -> "Nạp tiền vào thẻ"
    "DEBIT" -> "Thanh toán dịch vụ"
    "REDEEM" -> "Đổi điểm thưởng"
    "CHANGE_PIN" -> "Đổi mã PIN"
    "REPORT_LOST" -> "Báo mất & Khóa thẻ"
    "REISSUE_CARD" -> "Cấp lại thẻ mới"
    else -> "Giao dịch thẻ"
}
