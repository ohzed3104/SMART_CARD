import { useMemo, useState } from 'react';
import { CheckCircle2, Download, QrCode, User } from 'lucide-react';
import { api } from '../api';
import { DashboardStats, money, SepayOrder, TxRecord } from '../types';

type Props = {
  stats: DashboardStats | null;
  transactions: TxRecord[];
  sepayOrders: SepayOrder[];
  onRefresh: () => Promise<void>;
  onToast: (tone: 'ok' | 'err' | 'info', msg: string) => void;
};

export function AdminReconcilePage({ stats, transactions, sepayOrders, onRefresh, onToast }: Props) {
  const [subTab, setSubTab] = useState<'staff' | 'sepay'>('staff');
  const [staffFilter, setStaffFilter] = useState('all');
  const [busy, setBusy] = useState(false);

  const staffTopupRows = useMemo(() => {
    return transactions.filter((t) => {
      if (t.type !== 'CREDIT' || t.paymentMethod === 'SEPAY') return false;
      if (staffFilter !== 'all' && (t.actorId || 'system') !== staffFilter) return false;
      return true;
    });
  }, [transactions, staffFilter]);

  const exportCsv = () => {
    const header = 'ThoiGian,ThuNgan,MaPhieu,HinhThuc,KhachHang,SoTien,SoDuTruoc,SoDuSau,TrangThai';
    const rows = staffTopupRows.map((r) =>
      [
        r.time,
        r.actorName || r.actorId || '',
        r.receiptCode || '',
        r.paymentMethod === 'TRANSFER' ? 'Chuyen khoan' : 'Tien mat',
        r.customerName,
        r.amount ?? 0,
        r.balanceBefore,
        r.balanceAfter,
        r.ok ? 'Thanh cong' : 'That bai',
      ].join(',')
    );
    const blob = new Blob(['\uFEFF' + [header, ...rows].join('\n')], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `doi-soat-thu-ngan-${Date.now()}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const simulateSepayPaid = async (order: SepayOrder) => {
    setBusy(true);
    try {
      await api('/api/admin/sepay/simulate', 'POST', { orderCode: order.orderCode, amount: order.amount });
      onToast('ok', `Đã xác nhận SePay cho đơn ${order.orderCode} (+${money.format(order.amount)} ₫).`);
      await onRefresh();
    } catch (e) {
      onToast('err', e instanceof Error ? e.message : 'Xác nhận SePay thất bại');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="stack">
      <div className="sub-tabs">
        <button
          type="button"
          className={`sub-tab ${subTab === 'staff' ? 'active' : ''}`}
          onClick={() => setSubTab('staff')}
        >
          Đối soát nạp tiền tại quầy
        </button>
        <button
          type="button"
          className={`sub-tab ${subTab === 'sepay' ? 'active' : ''}`}
          onClick={() => setSubTab('sepay')}
        >
          Đơn nạp tự động SePay ({sepayOrders.length})
        </button>
      </div>

      {subTab === 'staff' && (
        <div className="stack">
          {(stats?.staffTopups.length ?? 0) > 0 && (
            <div className="metrics-3">
              {stats!.staffTopups.map((st) => (
                <div key={st.staffId} className="metric purple">
                  <div className="metric-icon">
                    <User size={18} />
                  </div>
                  <div className="metric-body">
                    <small>
                      {st.staffName} ({st.count} phiếu)
                    </small>
                    <strong>{money.format(st.grandTotal)} ₫</strong>
                    <span className="metric-sub">
                      Tiền mặt {money.format(st.cashTotal)}₫ · CK {money.format(st.transferTotal)}₫
                    </span>
                  </div>
                </div>
              ))}
            </div>
          )}

          <section className="panel">
            <div className="panel-head">
              <div>
                <h3>Chi tiết phiếu nạp tiền tại quầy</h3>
                <p className="panel-sub">Đối chiếu từng mã phiếu thu chống nhầm lẫn theo từng thu ngân.</p>
              </div>
              <div style={{ display: 'flex', gap: 8 }}>
                <select
                  className="filter-select"
                  value={staffFilter}
                  onChange={(e) => setStaffFilter(e.target.value)}
                >
                  <option value="all">Tất cả thu ngân</option>
                  {(stats?.staffTopups || []).map((s) => (
                    <option key={s.staffId} value={s.staffId}>
                      {s.staffName}
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  className="btn btn-soft btn-sm"
                  onClick={exportCsv}
                  disabled={!staffTopupRows.length}
                >
                  <Download size={14} /> Xuất CSV
                </button>
              </div>
            </div>

            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Thời gian</th>
                    <th>Thu ngân</th>
                    <th>Mã phiếu</th>
                    <th>Hình thức</th>
                    <th>Khách hàng</th>
                    <th>Số tiền</th>
                    <th>Số dư sau nạp</th>
                  </tr>
                </thead>
                <tbody>
                  {staffTopupRows.length === 0 ? (
                    <tr>
                      <td colSpan={7} className="empty-cell">
                        Chưa có phiếu nạp nào tại quầy.
                      </td>
                    </tr>
                  ) : (
                    staffTopupRows.map((r) => (
                      <tr key={r.id}>
                        <td className="mono">{r.time}</td>
                        <td>
                          <b>{r.actorName || r.actorId}</b>
                        </td>
                        <td className="mono" style={{ color: '#d6336c', fontWeight: 700 }}>
                          {r.receiptCode || '—'}
                        </td>
                        <td>
                          <span className={`tag ${r.paymentMethod === 'TRANSFER' ? 'blue' : 'amber'}`}>
                            {r.paymentMethod === 'TRANSFER' ? 'Chuyển khoản' : 'Tiền mặt'}
                          </span>
                        </td>
                        <td>{r.customerName}</td>
                        <td className="mono" style={{ fontWeight: 700, color: '#0f9d58' }}>
                          +{money.format(r.amount ?? 0)} ₫
                        </td>
                        <td className="mono">{money.format(r.balanceAfter)} ₫</td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </section>
        </div>
      )}

      {subTab === 'sepay' && (
        <section className="panel">
          <div className="panel-head">
            <div>
              <h3 style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <QrCode size={18} color="#d6336c" /> Lịch sử nạp tự động SePay (từ App Khách hàng)
              </h3>
              <p className="panel-sub">
                Khi khách chuyển khoản đúng mã QR, hệ thống SePay tự động xác nhận và cộng tiền vào thẻ.
              </p>
            </div>
          </div>

          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Thời gian</th>
                  <th>Mã chuyển khoản</th>
                  <th>Khách hàng</th>
                  <th>Số tiền</th>
                  <th>Trạng thái</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {sepayOrders.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="empty-cell">
                      Chưa có đơn nạp SePay nào từ App Khách hàng.
                    </td>
                  </tr>
                ) : (
                  sepayOrders.map((o) => (
                    <tr key={o.id}>
                      <td className="mono">{o.createdAt}</td>
                      <td className="mono" style={{ fontWeight: 700, color: '#d6336c' }}>
                        {o.orderCode}
                      </td>
                      <td>
                        <b>{o.customerName}</b>
                      </td>
                      <td className="mono" style={{ fontWeight: 700 }}>
                        {money.format(o.amount)} ₫
                      </td>
                      <td>
                        <span className={`tag ${o.status === 'PAID' ? 'ok' : 'amber'}`}>
                          {o.status === 'PAID' ? 'Đã tự động cộng thẻ' : 'Chờ chuyển khoản'}
                        </span>
                      </td>
                      <td>
                        {o.status === 'PENDING' ? (
                          <button
                            type="button"
                            className="btn btn-soft btn-sm"
                            disabled={busy}
                            onClick={() => void simulateSepayPaid(o)}
                          >
                            <CheckCircle2 size={14} /> Xác nhận đã nhận tiền
                          </button>
                        ) : (
                          <span className="mono" style={{ fontSize: 12, color: '#988696' }}>
                            {o.sepayTxId || '—'}
                          </span>
                        )}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </div>
  );
}
