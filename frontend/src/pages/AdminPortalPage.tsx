import React, { useEffect, useMemo, useState } from 'react';
import {
  CreditCard,
  Database,
  Download,
  Gift,
  Lock,
  PlusCircle,
  RefreshCw,
  ShieldCheck,
  Unlock,
  Upload,
  User,
  Wallet,
} from 'lucide-react';
import { api, cardPhotoUrl } from '../api';
import { MetricCard } from '../components/MetricCard';
import { CardState, DashboardStats, money, tierLabel, TxRecord } from '../types';

type Props = {
  card: CardState | null;
  cards: CardState[];
  stats: DashboardStats | null;
  transactions: TxRecord[];
  postgresConnected: boolean;
  mirrorSource: string;
  photoVersion: number;
  onSelectCard: (cardId: string) => void;
  onPhotoUpdated: () => void;
  onRefresh: () => Promise<void>;
  onToast: (tone: 'ok' | 'err' | 'info', msg: string) => void;
};

export function AdminPortalPage({
  card,
  cards,
  stats,
  transactions,
  postgresConnected,
  mirrorSource,
  photoVersion,
  onSelectCard,
  onPhotoUpdated,
  onRefresh,
  onToast,
}: Props) {
  const [busy, setBusy] = useState(false);

  // Edit profile state
  const [editName, setEditName] = useState('');
  const [editTier, setEditTier] = useState(0);

  // Issue new card state
  const [newName, setNewName] = useState('');
  const [newTier, setNewTier] = useState(0);
  const [newLimit, setNewLimit] = useState('1000000');
  const [newPin, setNewPin] = useState('654321');

  // Top-up audit filter
  const [staffFilter, setStaffFilter] = useState('all');

  useEffect(() => {
    if (card) {
      setEditName(card.name);
      setEditTier(card.tier);
    }
  }, [card]);

  const topupRecords = useMemo(() => {
    return transactions.filter((t) => {
      if (t.type !== 'CREDIT') return false;
      if (staffFilter !== 'all' && (t.actorId || 'system') !== staffFilter) return false;
      return true;
    });
  }, [transactions, staffFilter]);

  const runAdmin = async (fn: () => Promise<unknown>, okMsg: string) => {
    setBusy(true);
    try {
      await fn();
      onToast('ok', okMsg);
      await onRefresh();
    } catch (e) {
      onToast('err', e instanceof Error ? e.message : 'Thao tác quản trị thất bại');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  const handlePhotoFile = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file || !card) return;
    if (file.size > 2 * 1024 * 1024) {
      onToast('err', 'Ảnh tối đa 2MB (JPEG/PNG).');
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      const dataUrl = typeof reader.result === 'string' ? reader.result : '';
      void runAdmin(async () => {
        await api('/api/admin/photo', 'POST', { cardId: card.cardId, dataUrl });
        onPhotoUpdated();
      }, 'Đã cập nhật ảnh hồ sơ khách hàng vào salon-data/photos!');
    };
    reader.readAsDataURL(file);
    e.target.value = '';
  };

  const exportTopupCsv = () => {
    const header = 'ThoiGian,NhanVien,MaXacNhan,PhuongThuc,KhachHang,CardID,SoTien,SoDuTruoc,SoDuSau,TrangThai,GhiChu';
    const rows = topupRecords.map((r) =>
      [
        r.time,
        r.actorName || r.actorId || '',
        r.receiptCode || '',
        r.paymentMethod || '',
        r.customerName,
        r.cardId,
        r.amount ?? 0,
        r.balanceBefore,
        r.balanceAfter,
        r.statusWord,
        (r.note || '').replace(/,/g, ';'),
      ].join(',')
    );
    const blob = new Blob(['\uFEFF' + [header, ...rows].join('\n')], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `salon-topup-audit-${Date.now()}.csv`;
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="stack">
      {/* Executive KPI Dashboard */}
      <section className="metrics-4">
        <MetricCard
          label="Tổng số dư lưu hành"
          value={`${money.format(stats?.totalBalance ?? 0)} ₫`}
          sub={`${stats?.activeCards ?? 0} thẻ hoạt động · ${stats?.revokedCards ?? 0} thu hồi`}
          icon={<Wallet size={18} />}
          tone="green"
        />
        <MetricCard
          label="Tổng nạp (Tiền mặt / CK)"
          value={`${money.format((stats?.cashTopupTotal ?? 0) + (stats?.transferTopupTotal ?? 0))} ₫`}
          sub={`TM ${money.format(stats?.cashTopupTotal ?? 0)} · CK ${money.format(stats?.transferTopupTotal ?? 0)}`}
          icon={<PlusCircle size={18} />}
          tone="blue"
        />
        <MetricCard
          label="Doanh thu thanh toán"
          value={`${money.format(stats?.debitTotal ?? 0)} ₫`}
          sub={`Tổng điểm lưu hành: ${stats?.totalPoints ?? 0} điểm`}
          icon={<Gift size={18} />}
          tone="purple"
        />
        <MetricCard
          label="CSDL Mirror & Bảo mật"
          value={postgresConnected ? 'PostgreSQL OK' : 'In-Memory'}
          sub={`${stats?.lockedCards ?? 0} thẻ đang khóa PIN`}
          icon={<Database size={18} />}
          tone={postgresConnected ? 'green' : 'amber'}
        />
      </section>

      {/* Multi-Card Fleet Table */}
      <section className="panel">
        <div className="panel-head">
          <div>
            <span className="eyebrow">MULTI-CARD FLEET ({cards.length} THẺ ẢO JCARDSIM)</span>
            <h3>Danh sách thẻ khách hàng (bấm để chọn quản trị)</h3>
          </div>
          <button
            type="button"
            className="btn btn-ghost btn-sm"
            disabled={busy}
            onClick={() =>
              void runAdmin(() => api('/api/admin/postgres/probe', 'POST'), 'Đã kiểm tra lại kết nối PostgreSQL Mirror.')
            }
          >
            <Database size={14} /> Kiểm tra PostgreSQL ({mirrorSource})
          </button>
        </div>

        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Khách hàng</th>
                <th>Card ID</th>
                <th>Hạng (Đặc tả)</th>
                <th>Số dư</th>
                <th>Điểm</th>
                <th>PIN & Trạng thái</th>
              </tr>
            </thead>
            <tbody>
              {cards.map((c) => (
                <tr
                  key={c.cardId}
                  className={`clickable ${card?.cardId === c.cardId ? 'selected' : ''}`}
                  onClick={() => onSelectCard(c.cardId)}
                >
                  <td>
                    <div style={{ display: 'flex', alignItems: 'center', gap: 9 }}>
                      {c.hasPhoto ? (
                        <img src={cardPhotoUrl(c.cardId, photoVersion)} alt={c.name} className="card-avatar" />
                      ) : (
                        <div className="card-avatar-placeholder">
                          <User size={15} />
                        </div>
                      )}
                      <div>
                        <b>{c.name}</b>
                        <div className="mono" style={{ fontSize: 11, color: '#94a3b8' }}>
                          CID {c.customerId}
                        </div>
                      </div>
                    </div>
                  </td>
                  <td className="mono">{c.cardId.slice(0, 14)}…</td>
                  <td>
                    <span className={`tag ${c.tier === 2 ? 'purple' : c.tier === 1 ? 'amber' : 'role'}`}>
                      {tierLabel(c.tier)} ({c.tier})
                    </span>
                  </td>
                  <td className="mono" style={{ fontWeight: 700, color: '#6ee7b7' }}>
                    {money.format(c.balance)} ₫
                  </td>
                  <td className="mono">{c.points} đ</td>
                  <td>
                    {c.revoked ? (
                      <span className="tag bad">Đã thu hồi</span>
                    ) : c.pinLocked ? (
                      <span className="tag bad">Khóa PIN (0/3)</span>
                    ) : (
                      <span className="tag ok">Hoạt động ({c.pinTriesRemaining}/3)</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {/* Selected Card Management + Issue New Card */}
      <div className="two-col">
        <section className="panel">
          <div className="panel-head">
            <div>
              <span className="eyebrow">QUẢN TRỊ THẺ ĐANG CHỌN (INS 0x22 / 0x14)</span>
              <h3>{card ? `${card.name} — ${money.format(card.balance)} ₫` : 'Chưa chọn thẻ'}</h3>
            </div>
            {card && !card.revoked && (
              <label className="btn btn-ghost btn-sm" style={{ cursor: 'pointer' }}>
                <Upload size={14} /> Upload ảnh
                <input type="file" accept="image/jpeg,image/png" hidden onChange={handlePhotoFile} />
              </label>
            )}
          </div>

          {card && (
            <div className="stack" style={{ gap: 14 }}>
              <form
                className="form-grid"
                onSubmit={(e) => {
                  e.preventDefault();
                  void runAdmin(
                    () => api('/api/admin/profile', 'POST', { cardId: card.cardId, name: editName, tier: editTier }),
                    `Đã cập nhật hồ sơ lên chip: ${editName} (${tierLabel(editTier)})`
                  );
                }}
              >
                <div className="field">
                  <label htmlFor="adm-name">Họ tên trên chip (UTF-8, tối đa 64 byte)</label>
                  <input
                    id="adm-name"
                    value={editName}
                    onChange={(e) => setEditName(e.target.value)}
                    disabled={card.revoked}
                  />
                </div>
                <div className="field">
                  <label htmlFor="adm-tier">Hạng thành viên (theo DAC_TA_JAVA_CARD.md)</label>
                  <select
                    id="adm-tier"
                    value={editTier}
                    onChange={(e) => setEditTier(Number(e.target.value))}
                    disabled={card.revoked}
                  >
                    <option value={0}>0 — Hạng Bạc</option>
                    <option value={1}>1 — Hạng Vàng</option>
                    <option value={2}>2 — Hạng Kim Cương</option>
                  </select>
                </div>
                <button
                  type="submit"
                  className="btn btn-primary"
                  disabled={busy || card.revoked || card.pinLocked}
                >
                  <ShieldCheck size={15} /> Ghi hồ sơ xuống thẻ (INS 0x22)
                </button>
              </form>

              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, borderTop: '1px solid #22334f', paddingTop: 12 }}>
                {card.pinLocked ? (
                  <button
                    type="button"
                    className="btn btn-primary btn-sm"
                    disabled={busy || card.revoked}
                    onClick={() =>
                      void runAdmin(
                        () => api('/api/admin/unblock-pin', 'POST', { cardId: card.cardId }),
                        'Đã mở khóa PIN bằng lệnh Admin 0x14 (giữ nguyên số dư & điểm)!'
                      )
                    }
                  >
                    <Unlock size={14} /> Mở khóa PIN (0x14)
                  </button>
                ) : (
                  <button
                    type="button"
                    className="btn btn-danger btn-sm"
                    disabled={busy || card.revoked}
                    onClick={() =>
                      void runAdmin(
                        () => api('/api/admin/lock-pin', 'POST', { cardId: card.cardId }),
                        'Đã giả lập nhập sai PIN 3 lần — khóa thẻ SW 6983.'
                      )
                    }
                  >
                    <Lock size={14} /> Khóa thử PIN (3 lần sai)
                  </button>
                )}

                <button
                  type="button"
                  className="btn btn-amber btn-sm"
                  disabled={busy || card.revoked}
                  onClick={() =>
                    void runAdmin(async () => {
                      const created = await api<CardState>('/api/admin/cards/reissue', 'POST', { cardId: card.cardId });
                      onSelectCard(created.cardId);
                    }, 'Đã thu hồi thẻ cũ và cấp lại chip mới giữ nguyên Customer ID, ảnh & số dư!')
                  }
                >
                  <CreditCard size={14} /> Cấp lại thẻ (mất thẻ)
                </button>

                <button
                  type="button"
                  className="btn btn-ghost btn-sm"
                  disabled={busy}
                  onClick={() =>
                    void runAdmin(
                      () => api('/api/card/reset', 'POST', { cardId: card.cardId }),
                      'Đã reset thẻ ảo về trạng thái ban đầu.'
                    )
                  }
                >
                  <RefreshCw size={14} /> Reset thẻ này
                </button>
              </div>
            </div>
          )}
        </section>

        {/* Issue New Virtual Card */}
        <section className="panel">
          <div className="panel-head">
            <div>
              <span className="eyebrow">PHÁT HÀNH THẺ ẢO MỚI (0x1F + 0x20 + 0x13)</span>
              <h3>Cấp thẻ thành viên mới trên jCardSim</h3>
            </div>
          </div>
          <form
            className="form-grid"
            onSubmit={(e) => {
              e.preventDefault();
              void runAdmin(async () => {
                const created = await api<CardState>('/api/admin/cards/issue', 'POST', {
                  name: newName,
                  tier: newTier,
                  limit: Number(newLimit),
                  pin: newPin,
                });
                setNewName('');
                onSelectCard(created.cardId);
              }, `Đã phát hành thẻ mới cho ${newName}!`);
            }}
          >
            <div className="field">
              <label htmlFor="new-name">Họ tên khách hàng mới</label>
              <input
                id="new-name"
                placeholder="VD: Lê Hoàng Nam"
                value={newName}
                onChange={(e) => setNewName(e.target.value)}
                required
              />
            </div>
            <div className="two-col" style={{ gap: 12 }}>
              <div className="field">
                <label htmlFor="new-tier">Hạng khởi đầu</label>
                <select id="new-tier" value={newTier} onChange={(e) => setNewTier(Number(e.target.value))}>
                  <option value={0}>0 — Hạng Bạc</option>
                  <option value={1}>1 — Hạng Vàng</option>
                  <option value={2}>2 — Hạng Kim Cương</option>
                </select>
              </div>
              <div className="field">
                <label htmlFor="new-limit">Hạn mức ví (VND)</label>
                <input
                  id="new-limit"
                  inputMode="numeric"
                  value={newLimit}
                  onChange={(e) => setNewLimit(e.target.value)}
                />
              </div>
            </div>
            <div className="field">
              <label htmlFor="new-pin">PIN ban đầu sau kích hoạt (6 số)</label>
              <input
                id="new-pin"
                className="mono"
                maxLength={6}
                value={newPin}
                onChange={(e) => setNewPin(e.target.value)}
              />
            </div>
            <button type="submit" className="btn btn-blue" disabled={busy || !newName.trim()}>
              <PlusCircle size={15} /> Khởi tạo & Cá thể hóa thẻ mới
            </button>
          </form>
        </section>
      </div>

      {/* Staff Cash Reconciliation & Top-Up Audit */}
      <section className="panel">
        <div className="panel-head">
          <div>
            <span className="eyebrow">STAFF CASH RECONCILIATION</span>
            <h3>Sổ kiểm soát nạp tiền theo từng nhân viên</h3>
          </div>
          <div style={{ display: 'flex', gap: 8 }}>
            <select
              className="filter-select"
              value={staffFilter}
              onChange={(e) => setStaffFilter(e.target.value)}
            >
              <option value="all">Tất cả nhân viên</option>
              {(stats?.staffTopups || []).map((s) => (
                <option key={s.staffId} value={s.staffId}>
                  {s.staffName} ({s.count} lệnh)
                </option>
              ))}
            </select>
            <button type="button" className="btn btn-ghost btn-sm" onClick={exportTopupCsv} disabled={!topupRecords.length}>
              <Download size={14} /> Xuất CSV
            </button>
          </div>
        </div>

        {(stats?.staffTopups?.length ?? 0) > 0 && (
          <div className="metrics-3" style={{ marginBottom: 14 }}>
            {stats!.staffTopups.map((st) => (
              <div key={st.staffId} className="metric blue">
                <div className="metric-icon">
                  <User size={17} />
                </div>
                <div className="metric-body">
                  <small>
                    {st.staffName} ({st.count} lần nạp)
                  </small>
                  <strong>{money.format(st.grandTotal)} ₫</strong>
                  <span className="metric-sub">
                    Tiền mặt: {money.format(st.cashTotal)}₫ · CK: {money.format(st.transferTotal)}₫
                  </span>
                </div>
              </div>
            ))}
          </div>
        )}

        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Thời gian</th>
                <th>Nhân viên</th>
                <th>Mã xác nhận</th>
                <th>Phương thức</th>
                <th>Khách hàng</th>
                <th>Số tiền nạp</th>
                <th>Biến động số dư</th>
                <th>SW</th>
              </tr>
            </thead>
            <tbody>
              {topupRecords.length === 0 ? (
                <tr>
                  <td colSpan={8} className="empty-cell">
                    Chưa có giao dịch nạp tiền nào. Hãy sang Cổng Nhân viên POS để thực hiện nạp tiền có mã xác nhận.
                  </td>
                </tr>
              ) : (
                topupRecords.map((r) => (
                  <tr key={r.id}>
                    <td className="mono">{r.time}</td>
                    <td>
                      <b>{r.actorName || r.actorId || '—'}</b>
                    </td>
                    <td className="mono" style={{ color: '#6ee7b7', fontWeight: 600 }}>
                      {r.receiptCode || '—'}
                    </td>
                    <td>
                      <span className={`tag ${r.paymentMethod === 'TRANSFER' ? 'role' : 'amber'}`}>
                        {r.paymentMethod === 'TRANSFER' ? 'Chuyển khoản' : 'Tiền mặt'}
                      </span>
                    </td>
                    <td>{r.customerName}</td>
                    <td className="mono" style={{ fontWeight: 700 }}>
                      +{money.format(r.amount ?? 0)} ₫
                    </td>
                    <td className="mono">
                      {money.format(r.balanceBefore)} → {money.format(r.balanceAfter)} ₫
                    </td>
                    <td>
                      <span className={`tag ${r.ok ? 'ok' : 'bad'}`}>{r.statusWord}</span>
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
