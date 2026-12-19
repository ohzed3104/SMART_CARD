import { CalendarClock, CreditCard, PlusCircle, Sparkles, User, Wallet } from 'lucide-react';
import { MetricCard } from '../components/MetricCard';
import { BookingRecord, DashboardStats, money, TxRecord } from '../types';

type Props = {
  stats: DashboardStats | null;
  bookings: BookingRecord[];
  transactions: TxRecord[];
  onGoCustomers: () => void;
  onGoReconcile: () => void;
};

export function AdminDashboardPage({ stats, bookings, transactions, onGoCustomers, onGoReconcile }: Props) {
  const totalTopup =
    (stats?.cashTopupTotal ?? 0) + (stats?.transferTopupTotal ?? 0) + (stats?.sepayTopupTotal ?? 0);
  const recentBusinessTx = transactions
    .filter((t) => ['CREDIT', 'DEBIT', 'REDEEM', 'CHANGE_PIN', 'ISSUE_CARD', 'REISSUE_CARD', 'REPORT_LOST'].includes(t.type))
    .slice(0, 6);
  const pendingBookings = bookings.filter((b) => b.status === 'CONFIRMED');

  return (
    <div className="stack">
      <section className="metrics-4">
        <MetricCard
          label="Tổng số dư lưu hành"
          value={`${money.format(stats?.totalBalance ?? 0)} ₫`}
          sub={`${stats?.activeCards ?? 0} thẻ hoạt động`}
          icon={<Wallet size={19} />}
          tone="purple"
        />
        <MetricCard
          label="Tổng tiền nạp thẻ"
          value={`${money.format(totalTopup)} ₫`}
          sub={`Quầy ${money.format((stats?.cashTopupTotal ?? 0) + (stats?.transferTopupTotal ?? 0))}₫ · SePay ${money.format(stats?.sepayTopupTotal ?? 0)}₫`}
          icon={<PlusCircle size={19} />}
          tone="green"
        />
        <MetricCard
          label="Doanh thu dịch vụ"
          value={`${money.format(stats?.debitTotal ?? 0)} ₫`}
          sub={`Tổng điểm thưởng: ${stats?.totalPoints ?? 0} điểm`}
          icon={<Sparkles size={19} />}
          tone="blue"
        />
        <MetricCard
          label="Lịch hẹn chờ phục vụ"
          value={String(pendingBookings.length)}
          sub={`${stats?.lockedCards ?? 0} thẻ đang khóa PIN`}
          icon={<CalendarClock size={19} />}
          tone="amber"
        />
      </section>

      <div className="two-col">
        <section className="panel">
          <div className="panel-head">
            <div>
              <h3>Doanh thu nạp theo thu ngân</h3>
              <p className="panel-sub">Tổng tiền nạp tại quầy cần đối soát cuối ca.</p>
            </div>
            <button type="button" className="btn btn-soft btn-sm" onClick={onGoReconcile}>
              Xem chi tiết
            </button>
          </div>
          {!stats?.staffTopups.length ? (
            <p style={{ color: '#988696', fontSize: 13 }}>Chưa phát sinh giao dịch nạp tại quầy.</p>
          ) : (
            <div className="form-grid" style={{ gap: 10 }}>
              {stats.staffTopups.map((st) => (
                <div key={st.staffId} className="service-card">
                  <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                    <div className="card-avatar-placeholder">
                      <User size={16} />
                    </div>
                    <div>
                      <b>{st.staffName}</b>
                      <div style={{ fontSize: 12, color: '#6b5869' }}>
                        {st.count} phiếu nạp · Tiền mặt {money.format(st.cashTotal)}₫ · CK {money.format(st.transferTotal)}₫
                      </div>
                    </div>
                  </div>
                  <strong className="mono" style={{ color: '#d6336c' }}>
                    {money.format(st.grandTotal)} ₫
                  </strong>
                </div>
              ))}
            </div>
          )}
        </section>

        <section className="panel">
          <div className="panel-head">
            <div>
              <h3>Lịch hẹn khách đặt từ ứng dụng</h3>
              <p className="panel-sub">Tự động đồng bộ sang Quầy thu ngân.</p>
            </div>
            <button type="button" className="btn btn-ghost btn-sm" onClick={onGoCustomers}>
              <CreditCard size={14} /> QL Khách hàng
            </button>
          </div>
          {bookings.length === 0 ? (
            <p style={{ color: '#988696', fontSize: 13 }}>Chưa có lịch hẹn nào từ ứng dụng khách hàng.</p>
          ) : (
            <div className="form-grid" style={{ gap: 10 }}>
              {bookings.slice(0, 5).map((b) => (
                <div key={b.id} className="booking-card">
                  <div>
                    <b>{b.customerName}</b> · <span style={{ fontSize: 12.5, color: '#6b5869' }}>{b.appointmentTime}</span>{' '}
                    <span className="tag amber" style={{ marginLeft: 4 }}>{b.branchCode || 'RS01'}</span>
                    <div style={{ fontSize: 12, color: '#6b5869', marginTop: 2 }}>
                      {b.services.map((s) => s.name).join(', ')} ({b.stylist})
                    </div>
                  </div>
                  <span
                    className={`tag ${b.status === 'COMPLETED' ? 'ok' : b.status === 'CANCELLED' ? 'bad' : 'rose'}`}
                  >
                    {b.status === 'COMPLETED' ? 'Hoàn thành' : b.status === 'CANCELLED' ? 'Đã hủy' : 'Chờ phục vụ'}
                  </span>
                </div>
              ))}
            </div>
          )}
        </section>
      </div>

      <section className="panel">
        <div className="panel-head">
          <div>
            <h3>Hoạt động kinh doanh gần đây</h3>
            <p className="panel-sub">Các giao dịch nạp tiền, thanh toán, đổi quà và phát hành thẻ mới nhất.</p>
          </div>
        </div>
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Thời gian</th>
                <th>Khách hàng</th>
                <th>Người thực hiện</th>
                <th>Nội dung</th>
                <th>Biến động số dư</th>
                <th>Trạng thái</th>
              </tr>
            </thead>
            <tbody>
              {recentBusinessTx.length === 0 ? (
                <tr>
                  <td colSpan={6} className="empty-cell">
                    Chưa có giao dịch nào.
                  </td>
                </tr>
              ) : (
                recentBusinessTx.map((t) => (
                  <tr key={t.id}>
                    <td className="mono">{t.time}</td>
                    <td>
                      <b>{t.customerName}</b>
                    </td>
                    <td>{t.actorName || 'Hệ thống'}</td>
                    <td>{t.description}</td>
                    <td className="mono">
                      {t.balanceBefore !== t.balanceAfter
                        ? `${money.format(t.balanceBefore)} → ${money.format(t.balanceAfter)} ₫`
                        : '—'}
                    </td>
                    <td>
                      <span className={`tag ${t.ok ? 'ok' : 'bad'}`}>{t.ok ? 'Hoàn tất' : 'Thất bại'}</span>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
