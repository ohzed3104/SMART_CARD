import { useMemo, useState } from 'react';
import { CheckCircle2, Database, RefreshCw, Server, Terminal } from 'lucide-react';
import { MetricCard } from '../components/MetricCard';
import { money, TxRecord } from '../types';

type Props = {
  online: boolean;
  source: string;
  transactions: TxRecord[];
  selectedLogId: number | null;
  onSelectLog: (id: number | null) => void;
  onRefresh: () => void;
};

export function AuditLogPage({
  online,
  source,
  transactions,
  selectedLogId,
  onSelectLog,
  onRefresh,
}: Props) {
  const [query, setQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState<'all' | 'ok' | 'bad'>('all');
  const [typeFilter, setTypeFilter] = useState('all');

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return transactions.filter((tx) => {
      if (statusFilter === 'ok' && !tx.ok) return false;
      if (statusFilter === 'bad' && tx.ok) return false;
      if (typeFilter !== 'all' && tx.type !== typeFilter) return false;
      if (!q) return true;
      return (
        tx.description.toLowerCase().includes(q) ||
        tx.customerName.toLowerCase().includes(q) ||
        tx.ins.toLowerCase().includes(q) ||
        tx.statusWord.toLowerCase().includes(q) ||
        (tx.receiptCode || '').toLowerCase().includes(q) ||
        (tx.actorName || '').toLowerCase().includes(q)
      );
    });
  }, [transactions, query, statusFilter, typeFilter]);

  const activeTx = useMemo(() => {
    if (!filtered.length) return null;
    return filtered.find((t) => t.id === selectedLogId) || filtered[0];
  }, [filtered, selectedLogId]);

  const totalApdus = useMemo(() => transactions.reduce((s, t) => s + t.apdus.length, 0), [transactions]);
  const okCount = useMemo(() => transactions.filter((t) => t.ok).length, [transactions]);

  return (
    <div className="stack">
      <section className="metrics-4">
        <MetricCard
          label="CSDL Mirror"
          value={online ? (source.includes('PostgreSQL Connected') ? 'PostgreSQL' : 'In-Memory') : 'Offline'}
          sub={source}
          icon={<Database size={18} />}
          tone={online ? 'green' : 'red'}
        />
        <MetricCard label="Tổng bản ghi Audit" value={String(transactions.length)} icon={<Server size={18} />} tone="blue" />
        <MetricCard
          label="Thành công / Lỗi"
          value={`${okCount} / ${transactions.length - okCount}`}
          icon={<CheckCircle2 size={18} />}
          tone="purple"
        />
        <MetricCard label="Khung APDU đã truyền" value={String(totalApdus)} icon={<Terminal size={18} />} tone="amber" />
      </section>

      <section className="panel">
        <div className="panel-head">
          <div>
            <span className="eyebrow">UNIFIED AUDIT & APDU HEX INSPECTOR</span>
            <h3>Nhật ký chi tiết toàn hệ thống (bấm vào dòng để soi từng khung APDU)</h3>
          </div>
          <button type="button" className="btn btn-ghost btn-sm" onClick={onRefresh}>
            <RefreshCw size={14} /> Làm mới
          </button>
        </div>

        <div className="filter-bar">
          <input
            className="search-input"
            placeholder="Tìm theo khách hàng, nhân viên, mã xác nhận (NAP-...), lệnh (0x31), SW..."
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
          <select
            className="filter-select"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value as 'all' | 'ok' | 'bad')}
          >
            <option value="all">Mọi trạng thái</option>
            <option value="ok">Chỉ thành công</option>
            <option value="bad">Chỉ thất bại / chặn</option>
          </select>
          <select className="filter-select" value={typeFilter} onChange={(e) => setTypeFilter(e.target.value)}>
            <option value="all">Mọi loại thao tác</option>
            <option value="CREDIT">Nạp tiền (CREDIT)</option>
            <option value="DEBIT">Thanh toán (DEBIT)</option>
            <option value="REDEEM">Đổi điểm (REDEEM)</option>
            <option value="TAP">Quẹt thẻ NFC</option>
            <option value="ISSUE_CARD">Phát hành thẻ mới</option>
            <option value="REISSUE_CARD">Cấp lại thẻ</option>
            <option value="UPDATE_PROFILE">Cập nhật hồ sơ</option>
            <option value="ATTACK_REPLAY">Lab: Replay Attack</option>
            <option value="ATTACK_TAMPER">Lab: Tamper Attack</option>
            <option value="NET_DROP">Lab: Đứt mạng (.pending)</option>
            <option value="RETRY_PENDING">Lab: Retry</option>
            <option value="RECONCILE_PENDING">Lab: Admin Reconcile</option>
            <option value="LOCK_PIN">Khóa PIN</option>
            <option value="UNBLOCK_PIN">Mở khóa PIN</option>
          </select>
        </div>

        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Thời gian</th>
                <th>Nhân viên / Vai trò</th>
                <th>Khách hàng</th>
                <th>Lệnh</th>
                <th>Mô tả</th>
                <th>Biến động</th>
                <th>SW</th>
              </tr>
            </thead>
            <tbody>
              {filtered.length === 0 ? (
                <tr>
                  <td colSpan={7} className="empty-cell">
                    Không có bản ghi phù hợp với bộ lọc hiện tại.
                  </td>
                </tr>
              ) : (
                filtered.map((tx) => (
                  <tr
                    key={tx.id}
                    className={`clickable ${activeTx?.id === tx.id ? 'selected' : ''}`}
                    onClick={() => onSelectLog(tx.id)}
                  >
                    <td className="mono">{tx.time}</td>
                    <td>
                      <div style={{ fontWeight: 600, fontSize: 12.5 }}>{tx.actorName || tx.actorId || '—'}</div>
                      <span className="tag role" style={{ marginTop: 2 }}>
                        {tx.role}
                      </span>
                    </td>
                    <td>{tx.customerName}</td>
                    <td className="mono" style={{ color: '#7dd3fc' }}>
                      {tx.ins}
                    </td>
                    <td>
                      <div>{tx.description}</div>
                      {tx.receiptCode && (
                        <small className="mono" style={{ color: '#6ee7b7' }}>
                          Phiếu: {tx.receiptCode}
                        </small>
                      )}
                    </td>
                    <td className="mono">
                      {tx.balanceBefore !== tx.balanceAfter
                        ? `${money.format(tx.balanceBefore)} → ${money.format(tx.balanceAfter)} ₫`
                        : tx.pointsBefore !== tx.pointsAfter
                          ? `${tx.pointsBefore} → ${tx.pointsAfter} đ`
                          : '—'}
                    </td>
                    <td>
                      <span className={`tag ${tx.ok ? 'ok' : 'bad'}`}>{tx.statusWord}</span>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>

        {activeTx && (
          <div className="trace-detail">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
              <div>
                <span className="eyebrow">CHI TIẾT AUDIT #{activeTx.id} · {activeTx.type}</span>
                <h4 style={{ color: '#fff', marginTop: 4 }}>{activeTx.description}</h4>
              </div>
              <span className={`tag ${activeTx.ok ? 'ok' : 'bad'}`}>
                {activeTx.statusWord} · {activeTx.apdus.length} khung APDU · {activeTx.durationMs}ms
              </span>
            </div>

            <div className="trace-meta">
              <div>
                <small>Số dư (Trước → Sau)</small>
                <b className="mono">
                  {money.format(activeTx.balanceBefore)} → {money.format(activeTx.balanceAfter)} ₫
                </b>
              </div>
              <div>
                <small>Điểm (Trước → Sau)</small>
                <b className="mono">
                  {activeTx.pointsBefore} → {activeTx.pointsAfter} điểm
                </b>
              </div>
              <div>
                <small>Người thực hiện & Mã phiếu</small>
                <b>
                  {activeTx.actorName || '—'} {activeTx.receiptCode ? `(${activeTx.receiptCode})` : ''}
                </b>
              </div>
              <div>
                <small>Card ID</small>
                <b className="mono">{activeTx.cardId.slice(0, 16)}…</b>
              </div>
            </div>

            <div>
              <small style={{ color: '#94a3b8', display: 'block', marginBottom: 8, fontWeight: 600 }}>
                Chuỗi khung APDU thực tế (Command Hex → Response Hex) trao đổi với SalonApplet:
              </small>
              <div className="apdu-steps">
                {activeTx.apdus.map((step, idx) => (
                  <div key={`${activeTx.id}-apdu-${idx}`} className="apdu-step mono">
                    <div className="apdu-step-top">
                      <span style={{ color: '#64748b' }}>#{idx + 1}</span>
                      <span style={{ color: '#7dd3fc', fontWeight: 700 }}>{step.ins}</span>
                      <span style={{ color: '#f1f5f9', fontWeight: 600 }}>{step.name}</span>
                      <span style={{ color: '#94a3b8' }}>
                        TX {step.txBytes}B → RX {step.rxBytes}B
                      </span>
                      <span style={{ color: step.sw === '9000' ? '#6ee7b7' : '#fda4af', fontWeight: 700, marginLeft: 'auto' }}>
                        SW {step.sw} · {step.durationMs}ms
                      </span>
                    </div>
                    <div className="apdu-hex">
                      C-APDU: {step.cmdHex || '—'} &nbsp;|&nbsp; R-APDU: {step.resHex || '—'}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          </div>
        )}
      </section>
    </div>
  );
}
