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
    val description: String,
    val amount: Int?,
    val balanceBefore: Int,
    val balanceAfter: Int,
    val pointsBefore: Int,
    val pointsAfter: Int,
    val ok: Boolean,
    val receiptCode: String?,
    val paymentMethod: String?
)

data class CustomerDashboard(
    val phone: String,
    val card: CardState,
    val redeemCatalog: List<ServiceItem>,
    val serviceMenu: List<SalonMenuItem>,
    val stylists: List<String>,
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

fun tierLabel(tier: Int): String = when (tier) {
    0 -> "Hạng Bạc"
    1 -> "Hạng Vàng"
    2 -> "Hạng Kim Cương"
    else -> "Hạng $tier"
}
