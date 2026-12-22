import React, { useMemo, useState } from 'react';
import {
  CalendarClock,
  CheckCircle2,
  Gift,
  KeyRound,
  Minus,
  Plus,
  Receipt,
  Sparkles,
  Volume2,
  VolumeX,
  Wallet,
  Wifi,
} from 'lucide-react';
import { api } from '../api';
import { MetricCard } from '../components/MetricCard';
import { PinPad } from '../components/PinPad';
import { VirtualCard } from '../components/VirtualCard';
import {
  BookingRecord,
  CardState,
  money,
  moneyToVietnamese,
  SalonMenuItem,
  ServiceItem,
  StaffTab,
  tierLabel,
  TopupChallenge,
  TxRecord,
} from '../types';

type OpTab = 'debit' | 'topup' | 'redeem' | 'pin';

type Props = {
  activeTab: StaffTab;
  card: CardState | null;
  cards: CardState[];
  services: ServiceItem[];
  posMenu: SalonMenuItem[];
  bookings: BookingRecord[];
  shiftTransactions: TxRecord[];
  tapping: boolean;
  soundOn: boolean;
  photoVersion: number;
  onToggleSound: () => void;
  onSelectCard: (cardId: string) => void;
  onTap: () => void;
  onRefresh: () => Promise<void>;
  onToast: (tone: 'ok' | 'err' | 'info', msg: string) => void;
};

export function StaffPosPage({
  activeTab,
  card,
  cards,
  services,
  posMenu,
  bookings,
  shiftTransactions,
  tapping,
  soundOn,
  photoVersion,
  onToggleSound,
  onSelectCard,
  onTap,
  onRefresh,
  onToast,
}: Props) {
  const [opTab, setOpTab] = useState<OpTab>('debit');
  const [busy, setBusy] = useState(false);

  // Checkout states
  const [selectedMenuIds, setSelectedMenuIds] = useState<number[]>([1]);
  const [activeBookingId, setActiveBookingId] = useState<string | null>(null);
  const [branchFilter, setBranchFilter] = useState<string>('ALL');
  const [customDebitMode, setCustomDebitMode] = useState(false);
  const [debitInput, setDebitInput] = useState('120000');
  const [eligibleInput, setEligibleInput] = useState('120000');
  const [debitNote, setDebitNote] = useState('');
  const [debitPreviewOpen, setDebitPreviewOpen] = useState(false);

  // Top-up states (2-step anti-mistake)
  const [topupAmount, setTopupAmount] = useState('200000');
  const [paymentMethod, setPaymentMethod] = useState<'CASH' | 'TRANSFER'>('CASH');
  const [topupNote, setTopupNote] = useState('');
  const [challenge, setChallenge] = useState<TopupChallenge | null>(null);
  const [confirmInput, setConfirmInput] = useState('');

  // Customer PIN Pad
  const [usePinPad, setUsePinPad] = useState(false);
  const [pinPadValue, setPinPadValue] = useState('');

  // Change PIN
  const [oldPin, setOldPin] = useState('');
  const [newPin, setNewPin] = useState('');
  const [formErr, setFormErr] = useState('');

  const activeBookings = useMemo(() => bookings.filter((b) => b.status === 'CONFIRMED'), [bookings]);
  const filteredBookings = useMemo(
    () =>
      branchFilter === 'ALL'
        ? activeBookings
        : activeBookings.filter((b) => (b.branchCode || 'RS01') === branchFilter),
    [activeBookings, branchFilter]
  );
  const isCardBlocked = !card || card.pinLocked || card.revoked || card.reportedLost;
  const isDisabled = busy || isCardBlocked;

  const menuTotals = useMemo(() => {
    const picked = posMenu.filter((m) => selectedMenuIds.includes(m.id));
    const total = picked.reduce((s, m) => s + m.price, 0);
    const eligible = picked.reduce((s, m) => s + (m.eligibleForPoints ? m.price : 0), 0);
    const note = picked.map((m) => m.name).join(' + ');
    return { total, eligible, note };
  }, [posMenu, selectedMenuIds]);

  const effectiveDebit = customDebitMode
    ? /^\d+$/.test(debitInput.trim())
      ? Number(debitInput.trim())
      : 0
    : menuTotals.total;
  const effectiveEligible = customDebitMode
    ? /^\d+$/.test(eligibleInput.trim())
      ? Math.min(Number(eligibleInput.trim()), effectiveDebit)
      : 0
    : menuTotals.eligible;

  const readPinParam = (): string | undefined => {
    if (!usePinPad) return undefined;
    if (!/^\d{6}$/.test(pinPadValue)) {
      setFormErr('Khách hàng vui lòng nhập đủ 6 chữ số PIN trên bàn phím.');
      return '__INVALID__';
    }
    return pinPadValue;
  };

  const applyBookingToPos = (b: BookingRecord) => {
    onSelectCard(b.cardId);
    setSelectedMenuIds(b.services.map((s) => s.id));
    setCustomDebitMode(false);
    setActiveBookingId(b.id);
    setOpTab('debit');
    setFormErr('');
    onToast('info', `Đã nạp lịch hẹn của ${b.customerName} (${money.format(b.totalAmount)} ₫) vào hóa đơn.`);
  };

  const executeDebit = async () => {
    if (!card) return;
    setFormErr('');
    if (effectiveDebit < 1) {
      setFormErr('Vui lòng chọn ít nhất 1 dịch vụ cần thanh toán.');
      return;
    }
    const pin = readPinParam();
    if (pin === '__INVALID__') return;
    setBusy(true);
    try {
      const note = customDebitMode ? debitNote.trim() : menuTotals.note;
      const next = await api<CardState>('/api/card/debit', 'POST', {
        cardId: card.cardId,
        amount: effectiveDebit,
        eligibleAmount: effectiveEligible,
        note,
        pin,
        bookingId: activeBookingId,
      });
      onToast(
        'ok',
        `Thanh toán ${money.format(effectiveDebit)} ₫ thành công. Số dư còn ${money.format(next.balance)} ₫ (${next.points} điểm).`
      );
      setPinPadValue('');
      setActiveBookingId(null);
      setDebitPreviewOpen(false);
      await onRefresh();
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Thanh toán không thành công');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  const handleDebit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!card || effectiveDebit < 1) {
      setFormErr('Vui lòng chọn ít nhất 1 dịch vụ cần thanh toán.');
      return;
    }
    setFormErr('');
    setDebitPreviewOpen(true);
  };

  const handleCreateChallenge = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!card) return;
    setFormErr('');
    if (!/^\d+$/.test(topupAmount.trim())) {
      setFormErr('Số tiền nạp phải là số nguyên dương.');
      return;
    }
    const amt = Number(topupAmount.trim());
    setBusy(true);
    try {
      const ch = await api<TopupChallenge>('/api/staff/topup/challenge', 'POST', {
        cardId: card.cardId,
        amount: amt,
        paymentMethod,
        note: topupNote,
      });
      setChallenge(ch);
      setConfirmInput('');
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Không thể tạo phiếu nạp tiền');
    } finally {
      setBusy(false);
    }
  };

  const handleConfirmTopup = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!card || !challenge) return;
    setFormErr('');
    const pin = readPinParam();
    if (pin === '__INVALID__') return;
    setBusy(true);
    try {
      const next = await api<CardState>('/api/staff/topup/confirm', 'POST', {
        challengeId: challenge.challengeId,
        confirmCode: confirmInput.trim(),
        cardId: challenge.cardId,
        amount: challenge.amount,
        pin,
      });
      onToast(
        'ok',
        `Đã nạp ${money.format(challenge.amount)} ₫ cho ${challenge.customerName} (Phiếu ${challenge.code}). Số dư mới: ${money.format(next.balance)} ₫.`
      );
      setChallenge(null);
      setConfirmInput('');
      setTopupNote('');
      setPinPadValue('');
      await onRefresh();
    } catch (err) {
      setFormErr(err instanceof Error ? err.message : 'Mã xác nhận chưa chính xác');
    } finally {
      setBusy(false);
    }
  };

  const handleRedeem = async (service: ServiceItem) => {
    if (!card) return;
    setFormErr('');
    const pin = readPinParam();
    if (pin === '__INVALID__') return;
    setBusy(true);
    try {
      const next = await api<CardState>('/api/card/redeem', 'POST', {
        cardId: card.cardId,
        serviceId: service.id,
        pin,
      });
      onToast('ok', `Đã đổi quà "${service.name}" (-${service.points} điểm). Còn lại ${next.points} điểm.`);
      setPinPadValue('');
      await onRefresh();
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Đổi điểm không thành công');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  const handleChangePin = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!card) return;
    setFormErr('');
    if (!/^\d{6}$/.test(oldPin.trim()) || !/^\d{6}$/.test(newPin.trim())) {
      setFormErr('Mã PIN hiện tại và mã PIN mới phải gồm đúng 6 chữ số.');
      return;
    }
    setBusy(true);
    try {
      await api<CardState>('/api/card/change-pin', 'POST', {
        cardId: card.cardId,
        currentPin: oldPin.trim(),
        newPin: newPin.trim(),
      });
      onToast('ok', 'Đã cập nhật mã PIN mới cho thẻ khách hàng.');
      setOldPin('');
      setNewPin('');
      await onRefresh();
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Không thể đổi mã PIN');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  /* ==================== TAB 2: LỊCH SỬ CA LÀM VIỆC ==================== */
  if (activeTab === 'shift') {
    const shiftTopup = shiftTransactions
      .filter((t) => t.ok && t.type === 'CREDIT')
      .reduce((s, t) => s + (t.amount ?? 0), 0);
    const shiftDebit = shiftTransactions
      .filter((t) => t.ok && t.type === 'DEBIT')
      .reduce((s, t) => s + (t.amount ?? 0), 0);

    return (
      <div className="stack">
        <section className="metrics-3">
          <MetricCard
            label="Số giao dịch trong ca"
            value={String(shiftTransactions.length)}
            icon={<Receipt size={18} />}
            tone="purple"
          />
          <MetricCard
            label="Tổng tiền đã thu nạp"
            value={`${money.format(shiftTopup)} ₫`}
            icon={<Plus size={18} />}
            tone="green"
          />
          <MetricCard
            label="Tổng thanh toán hóa đơn"
            value={`${money.format(shiftDebit)} ₫`}
            icon={<Wallet size={18} />}
            tone="blue"
          />
        </section>

        <section className="panel">
          <div className="panel-head">
            <div>
              <h3>Lịch sử giao dịch ca làm việc của tôi</h3>
              <p className="panel-sub">Chỉ hiển thị các hóa đơn và phiếu nạp do bạn thực hiện trong ca này.</p>
            </div>
          </div>
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Thời gian</th>
                  <th>Khách hàng</th>
                  <th>Nghiệp vụ</th>
                  <th>Mã phiếu</th>
                  <th>Số tiền</th>
                  <th>Trạng thái</th>
                </tr>
              </thead>
              <tbody>
                {shiftTransactions.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="empty-cell">
                      Chưa có giao dịch nào trong ca làm việc của bạn.
                    </td>
                  </tr>
                ) : (
                  shiftTransactions.map((t) => (
                    <tr key={t.id}>
                      <td className="mono">{t.time}</td>
                      <td>
                        <b>{t.customerName}</b>
                      </td>
                      <td>{t.description}</td>
                      <td className="mono">{t.receiptCode || '—'}</td>
                      <td className="mono" style={{ fontWeight: 600 }}>
                        {t.amount !== null ? `${money.format(t.amount)} ₫` : '—'}
                      </td>
                      <td>
                        <span className={`tag ${t.ok ? 'ok' : 'bad'}`}>
                          {t.ok ? 'Thành công' : 'Không thành công'}
                        </span>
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

  /* ==================== TAB 1: QUẦY THU NGÂN ==================== */
  return (
    <div className="stack">
      {/* Chọn thẻ khách hàng đang tại quầy */}
      <section className="panel" style={{ padding: '14px 18px' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
          <span style={{ fontSize: 13, fontWeight: 600, color: '#6b5869' }}>
            Chọn thẻ khách hàng tại quầy ({cards.filter((c) => !c.revoked).length} thẻ đang hoạt động)
          </span>
          <button type="button" className="btn btn-ghost btn-sm" onClick={onToggleSound}>
            {soundOn ? <Volume2 size={14} /> : <VolumeX size={14} />}
            {soundOn ? 'Âm thanh: Bật' : 'Âm thanh: Tắt'}
          </button>
        </div>
        <div className="card-deck">
          {cards
            .filter((c) => !c.revoked)
            .map((c) => (
              <button
                key={c.cardId}
                type="button"
                className={`deck-chip ${card?.cardId === c.cardId ? 'active' : ''}`}
                onClick={() => {
                  setChallenge(null);
                  setActiveBookingId(null);
                  onSelectCard(c.cardId);
                }}
              >
                <span className={`dot ${c.pinLocked || c.reportedLost ? 'bad' : ''}`} />
                <span>{c.name}</span>
                <span className="mono" style={{ opacity: 0.78 }}>
                  {money.format(c.balance)}₫
                </span>
              </button>
            ))}
        </div>
      </section>

      {/* Lịch hẹn khách đặt từ App Android */}
      {activeBookings.length > 0 && (
        <section className="panel" style={{ padding: '16px 18px' }}>
          <div className="panel-head" style={{ marginBottom: 12 }}>
            <div>
              <h3 style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <CalendarClock size={17} color="#d6336c" /> Khách đã đặt lịch ({filteredBookings.length}/{activeBookings.length})
              </h3>
              <p className="panel-sub">Chọn lịch hẹn để tự động điền dịch vụ vào hóa đơn thanh toán.</p>
            </div>
            <select
              className="filter-select"
              style={{ maxWidth: 190 }}
              value={branchFilter}
              onChange={(e) => setBranchFilter(e.target.value)}
            >
              <option value="ALL">Tất cả chi nhánh</option>
              <option value="RS01">RS01 · Hà Nội</option>
              <option value="RS02">RS02 · TP.HCM</option>
              <option value="RS03">RS03 · Đà Nẵng</option>
            </select>
          </div>
          <div className="form-grid" style={{ gap: 10 }}>
            {filteredBookings.map((b) => (
              <div key={b.id} className="booking-card">
                <div>
                  <b>{b.customerName}</b> · <span className="tag rose">{b.appointmentTime}</span>{' '}
                  <span className="tag blue">{b.stylist}</span>{' '}
                  <span className="tag amber">{b.branchCode || 'RS01'}</span>
                  <div style={{ fontSize: 12.5, color: '#6b5869', marginTop: 4 }}>
                    {b.services.map((s) => s.name).join(', ')} — <strong>{money.format(b.totalAmount)} ₫</strong>
                  </div>
                </div>
                <button type="button" className="btn btn-soft btn-sm" onClick={() => applyBookingToPos(b)}>
                  Thanh toán lịch hẹn
                </button>
              </div>
            ))}
          </div>
        </section>
      )}

      {card?.reportedLost && !card.revoked && (
        <section
          className="panel"
          style={{
            padding: '14px 18px',
            borderColor: 'rgba(220, 38, 38, 0.32)',
            background: 'rgba(254, 242, 242, 0.85)',
          }}
        >
          <strong style={{ color: '#b91c1c', fontSize: 14 }}>
            Cảnh báo: Thẻ của {card.name} đang bị khách báo mất trên ứng dụng!
          </strong>
          <p style={{ margin: '4px 0 0', fontSize: 12.5, color: '#7f1d1d' }}>
            Hệ thống đã khóa mọi giao dịch tại quầy để bảo vệ số dư ({money.format(card.balance)} ₫). Vui lòng hướng dẫn khách gặp Quản trị viên để cấp lại thẻ mới.
          </p>
        </section>
      )}

      <div className="pos-grid">
        {/* CỘT TRÁI: Thẻ thành viên + Thông số + Bàn phím PIN */}
        <div className="stack">
          <section className="card-stage">
            <VirtualCard card={card} tapping={tapping} photoVersion={photoVersion} onTap={onTap} />
            <div className="reader-pad">
              <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <span className={`dot ${!card ? 'warn' : isCardBlocked ? 'bad' : ''}`} />
                <span>
                  {tapping
                    ? 'Đang đọc thẻ…'
                    : !card
                      ? 'Chưa đặt thẻ'
                      : card.reportedLost
                        ? 'Thẻ đang bị báo mất'
                        : card.pinLocked
                          ? 'Thẻ đang bị khóa PIN'
                          : `${tierLabel(card.tier)} · Sẵn sàng`}
                </span>
              </div>
              <button type="button" className="btn btn-primary btn-sm" onClick={onTap}>
                <Wifi size={14} /> Quẹt thẻ
              </button>
            </div>
          </section>

          <section className="metrics-3">
            <MetricCard
              label="Số dư thẻ"
              value={`${money.format(card?.balance ?? 0)} ₫`}
              icon={<Wallet size={17} />}
              tone="green"
            />
            <MetricCard
              label="Điểm thưởng"
              value={`${money.format(card?.points ?? 0)} điểm`}
              icon={<Sparkles size={17} />}
              tone="purple"
            />
            <MetricCard
              label="Hạng thẻ"
              value={card ? tierLabel(card.tier).replace('Hạng ', '') : '—'}
              icon={<Gift size={17} />}
              tone="amber"
            />
          </section>

          <section className="panel" style={{ padding: '16px 18px' }}>
            <label style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13.5, fontWeight: 600, cursor: 'pointer' }}>
              <input
                type="checkbox"
                checked={usePinPad}
                onChange={(e) => {
                  setUsePinPad(e.target.checked);
                  setPinPadValue('');
                  setFormErr('');
                }}
              />
              Yêu cầu khách nhập PIN trên bàn phím
            </label>
            {usePinPad && (
              <div style={{ marginTop: 12 }}>
                <PinPad value={pinPadValue} onChange={setPinPadValue} disabled={isDisabled} />
              </div>
            )}
          </section>
        </div>

        {/* CỘT PHẢI: Nghiệp vụ quầy */}
        <section className="panel">
          <div className="panel-head">
            <div>
              <h3>Nghiệp vụ tại quầy</h3>
              <p className="panel-sub">
                {activeBookingId
                  ? `Đang xử lý hóa đơn cho lịch hẹn ${activeBookingId}`
                  : 'Chọn nghiệp vụ cần thực hiện cho khách hàng.'}
              </p>
            </div>
          </div>

          <div className="op-tabs">
            <button
              type="button"
              className={`op-tab ${opTab === 'debit' ? 'active' : ''}`}
              onClick={() => {
                setOpTab('debit');
                setFormErr('');
              }}
            >
              <Minus size={15} /> Thanh toán
            </button>
            <button
              type="button"
              className={`op-tab ${opTab === 'topup' ? 'active' : ''}`}
              onClick={() => {
                setOpTab('topup');
                setFormErr('');
              }}
            >
              <Plus size={15} /> Nạp tiền
            </button>
            <button
              type="button"
              className={`op-tab ${opTab === 'redeem' ? 'active' : ''}`}
              onClick={() => {
                setOpTab('redeem');
                setFormErr('');
              }}
            >
              <Gift size={15} /> Đổi điểm
            </button>
            <button
              type="button"
              className={`op-tab ${opTab === 'pin' ? 'active' : ''}`}
              onClick={() => {
                setOpTab('pin');
                setFormErr('');
              }}
            >
              <KeyRound size={15} /> Đổi PIN
            </button>
          </div>

          {/* 1. THANH TOÁN DỊCH VỤ */}
          {opTab === 'debit' && (
            <form className="form-grid" onSubmit={(e) => void handleDebit(e)}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <span style={{ fontSize: 13, color: '#6b5869', fontWeight: 500 }}>Bảng giá dịch vụ Salon:</span>
                <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 12.5, cursor: 'pointer' }}>
                  <input
                    type="checkbox"
                    checked={customDebitMode}
                    onChange={(e) => {
                      setCustomDebitMode(e.target.checked);
                      setActiveBookingId(null);
                    }}
                  />
                  Nhập số tiền tùy chỉnh
                </label>
              </div>

              {!customDebitMode ? (
                <div className="menu-list">
                  {posMenu.map((item) => {
                    const checked = selectedMenuIds.includes(item.id);
                    return (
                      <label key={item.id} className={`menu-item ${checked ? 'checked' : ''}`}>
                        <span style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                          <input
                            type="checkbox"
                            checked={checked}
                            onChange={() =>
                              setSelectedMenuIds((prev) =>
                                prev.includes(item.id) ? prev.filter((x) => x !== item.id) : [...prev, item.id]
                              )
                            }
                          />
                          <span>
                            <b>{item.name}</b>
                            {!item.eligibleForPoints && (
                              <span className="tag amber" style={{ marginLeft: 8 }}>
                                Không tích điểm
                              </span>
                            )}
                          </span>
                        </span>
                        <strong className="mono">{money.format(item.price)} ₫</strong>
                      </label>
                    );
                  })}
                </div>
              ) : (
                <div className="two-col" style={{ gap: 12 }}>
                  <div className="field">
                    <label htmlFor="pos-debit-total">Tổng tiền hóa đơn (VND)</label>
                    <input
                      id="pos-debit-total"
                      inputMode="numeric"
                      value={debitInput}
                      onChange={(e) => setDebitInput(e.target.value)}
                    />
                  </div>
                  <div className="field">
                    <label htmlFor="pos-debit-elig">Số tiền tính điểm thưởng</label>
                    <input
                      id="pos-debit-elig"
                      inputMode="numeric"
                      value={eligibleInput}
                      onChange={(e) => setEligibleInput(e.target.value)}
                    />
                  </div>
                  <div className="field" style={{ gridColumn: '1 / -1' }}>
                    <label htmlFor="pos-debit-note">Ghi chú dịch vụ</label>
                    <input
                      id="pos-debit-note"
                      placeholder="VD: Cắt tóc + gội dưỡng sinh"
                      value={debitNote}
                      onChange={(e) => setDebitNote(e.target.value)}
                    />
                  </div>
                </div>
              )}

              <div className="preview-box">
                <span>
                  Tổng thanh toán: <strong>{money.format(effectiveDebit)} ₫</strong>
                </span>
                <span>
                  Tích lũy thêm: <strong>+{Math.floor(effectiveEligible / 10000)} điểm</strong>
                </span>
              </div>
              {formErr && <div className="inline-err">{formErr}</div>}
              <button type="submit" className="btn btn-primary" disabled={isDisabled}>
                <CheckCircle2 size={16} /> Thanh toán hóa đơn
              </button>
              {debitPreviewOpen && (
                <div className="receipt-modal" role="dialog" aria-modal="true" aria-label="Xác nhận hóa đơn">
                  <div className="receipt-modal-card">
                    <div className="receipt-modal-head">
                      <div><Receipt size={18} /> Xem trước hóa đơn</div>
                      <button type="button" className="icon-btn" onClick={() => setDebitPreviewOpen(false)} aria-label="Đóng">×</button>
                    </div>
                    <div className="receipt-rows">
                      {!customDebitMode && posMenu.filter((m) => selectedMenuIds.includes(m.id)).map((item) => (
                        <div className="receipt-row" key={item.id}><span>{item.name}</span><strong>{money.format(item.price)} ₫</strong></div>
                      ))}
                      {customDebitMode && <div className="receipt-row"><span>{debitNote || 'Thanh toán tùy chỉnh'}</span><strong>{money.format(effectiveDebit)} ₫</strong></div>}
                      <div className="receipt-row receipt-total"><span>Tổng cộng</span><strong>{money.format(effectiveDebit)} ₫</strong></div>
                      <div className="receipt-row"><span>Dự kiến tích điểm</span><strong>+{Math.floor(effectiveEligible / 10000)} điểm</strong></div>
                    </div>
                    <p className="receipt-warning">Số dư hiện tại: {money.format(card?.balance ?? 0)} ₫. Chỉ trừ tiền sau khi bạn xác nhận.</p>
                    <div className="receipt-actions">
                      <button type="button" className="btn btn-secondary" onClick={() => setDebitPreviewOpen(false)}>Quay lại sửa</button>
                      <button type="button" className="btn btn-primary" disabled={busy} onClick={() => void executeDebit()}><CheckCircle2 size={16} /> Xác nhận trừ tiền</button>
                    </div>
                  </div>
                </div>
              )}
            </form>
          )}

          {/* 2. NẠP TIỀN 2 BƯỚC CHỐNG NHẦM */}
          {opTab === 'topup' && (
            <div className="form-grid">
              {!challenge ? (
                <form className="form-grid" onSubmit={(e) => void handleCreateChallenge(e)}>
                  <div className="field">
                    <label htmlFor="pos-topup-amt">
                      <span>Số tiền khách nộp (VND)</span>
                      <span className="mono">Tối đa {money.format(card?.limit ?? 1_000_000)} ₫</span>
                    </label>
                    <input
                      id="pos-topup-amt"
                      inputMode="numeric"
                      value={topupAmount}
                      onChange={(e) => {
                        setTopupAmount(e.target.value);
                        setFormErr('');
                      }}
                    />
                  </div>
                  <div className="presets">
                    {[100000, 200000, 300000, 500000].map((v) => (
                      <button
                        key={v}
                        type="button"
                        className="preset-btn"
                        onClick={() => {
                          setTopupAmount(String(v));
                          setFormErr('');
                        }}
                      >
                        +{money.format(v)} ₫
                      </button>
                    ))}
                  </div>
                  <div className="two-col" style={{ gap: 12 }}>
                    <div className="field">
                      <label htmlFor="pos-topup-method">Hình thức thu tiền</label>
                      <select
                        id="pos-topup-method"
                        value={paymentMethod}
                        onChange={(e) => setPaymentMethod(e.target.value as 'CASH' | 'TRANSFER')}
                      >
                        <option value="CASH">Tiền mặt tại quầy</option>
                        <option value="TRANSFER">Chuyển khoản ngân hàng</option>
                      </select>
                    </div>
                    <div className="field">
                      <label htmlFor="pos-topup-note">Ghi chú phiếu thu</label>
                      <input
                        id="pos-topup-note"
                        placeholder="VD: Khách nạp gói chăm sóc"
                        value={topupNote}
                        onChange={(e) => setTopupNote(e.target.value)}
                      />
                    </div>
                  </div>
                  {/^\d+$/.test(topupAmount.trim()) && Number(topupAmount.trim()) > 0 && (
                    <div className="preview-box">
                      <span>Bằng chữ: {moneyToVietnamese(Number(topupAmount.trim()))}</span>
                      <strong>Số dư sau nạp: {money.format((card?.balance ?? 0) + Number(topupAmount.trim()))} ₫</strong>
                    </div>
                  )}
                  {formErr && <div className="inline-err">{formErr}</div>}
                  <button type="submit" className="btn btn-primary" disabled={isDisabled}>
                    Tạo phiếu xác nhận nạp tiền
                  </button>
                </form>
              ) : (
                <form className="confirm-receipt" onSubmit={(e) => void handleConfirmTopup(e)}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                    <b style={{ color: '#b82358' }}>Phiếu xác nhận thu tiền</b>
                    <span className="tag amber">Hiệu lực 2 phút</span>
                  </div>
                  <div className="receipt-rows">
                    <div className="receipt-row">
                      <span>Khách hàng</span>
                      <strong>{challenge.customerName}</strong>
                    </div>
                    <div className="receipt-row">
                      <span>Số tiền nạp</span>
                      <strong style={{ color: '#d6336c', fontSize: 16 }}>+{money.format(challenge.amount)} ₫</strong>
                    </div>
                    <div className="receipt-row">
                      <span>Bằng chữ</span>
                      <strong>{moneyToVietnamese(challenge.amount)}</strong>
                    </div>
                    <div className="receipt-row">
                      <span>Hình thức</span>
                      <strong>{challenge.paymentMethod === 'TRANSFER' ? 'Chuyển khoản' : 'Tiền mặt'}</strong>
                    </div>
                  </div>

                  <div className="confirm-code-box">
                    <div>
                      <small style={{ color: '#6b5869', display: 'block', fontSize: 11.5 }}>
                        Nhập lại mã này để xác nhận không bấm nhầm
                      </small>
                      <div className="confirm-code">{challenge.code}</div>
                    </div>
                  </div>

                  <div className="field">
                    <label htmlFor="pos-confirm-code">Nhập mã xác nhận phiếu thu</label>
                    <input
                      id="pos-confirm-code"
                      className="mono"
                      autoFocus
                      placeholder="VD: NAP-4821"
                      value={confirmInput}
                      onChange={(e) => {
                        setConfirmInput(e.target.value.toUpperCase());
                        setFormErr('');
                      }}
                    />
                  </div>
                  {formErr && <div className="inline-err">{formErr}</div>}
                  <div style={{ display: 'flex', gap: 10 }}>
                    <button
                      type="button"
                      className="btn btn-ghost"
                      onClick={() => {
                        setChallenge(null);
                        setFormErr('');
                      }}
                    >
                      Quay lại
                    </button>
                    <button type="submit" className="btn btn-primary" style={{ flex: 1 }} disabled={isDisabled}>
                      <CheckCircle2 size={16} /> Hoàn tất nạp tiền
                    </button>
                  </div>
                </form>
              )}
            </div>
          )}

          {/* 3. ĐỔI ĐIỂM THƯỞNG */}
          {opTab === 'redeem' && (
            <div className="form-grid">
              {services.map((s) => {
                const enough = (card?.points ?? 0) >= s.points;
                return (
                  <div key={s.id} className="service-card">
                    <div>
                      <b>{s.name}</b>
                      <div style={{ fontSize: 12.5, color: '#6b5869', marginTop: 3 }}>
                        Cần <strong style={{ color: '#d6336c' }}>{s.points} điểm</strong> · Khách đang có{' '}
                        {card?.points ?? 0} điểm
                      </div>
                    </div>
                    <button
                      type="button"
                      className="btn btn-primary btn-sm"
                      disabled={isDisabled || !enough}
                      onClick={() => void handleRedeem(s)}
                    >
                      <Gift size={14} /> Đổi quà
                    </button>
                  </div>
                );
              })}
              {formErr && <div className="inline-err">{formErr}</div>}
            </div>
          )}

          {/* 4. ĐỔI MÃ PIN */}
          {opTab === 'pin' && (
            <form className="form-grid" onSubmit={(e) => void handleChangePin(e)}>
              <div className="field">
                <label htmlFor="pos-old-pin">Mã PIN hiện tại (6 chữ số)</label>
                <input
                  id="pos-old-pin"
                  type="password"
                  maxLength={6}
                  inputMode="numeric"
                  placeholder="Nhập mã PIN hiện tại"
                  value={oldPin}
                  onChange={(e) => setOldPin(e.target.value)}
                />
              </div>
              <div className="field">
                <label htmlFor="pos-new-pin">Mã PIN mới (6 chữ số)</label>
                <input
                  id="pos-new-pin"
                  type="password"
                  maxLength={6}
                  inputMode="numeric"
                  placeholder="Nhập 6 chữ số mới"
                  value={newPin}
                  onChange={(e) => setNewPin(e.target.value)}
                />
              </div>
              {formErr && <div className="inline-err">{formErr}</div>}
              <button type="submit" className="btn btn-primary" disabled={isDisabled}>
                <KeyRound size={15} /> Cập nhật mã PIN
              </button>
            </form>
          )}
        </section>
      </div>
    </div>
  );
}
