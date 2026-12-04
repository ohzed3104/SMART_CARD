import React, { useMemo, useState } from 'react';
import {
  CheckCircle2,
  Fingerprint,
  Gift,
  KeyRound,
  Minus,
  Plus,
  ShieldCheck,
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
  CardState,
  money,
  moneyToVietnamese,
  SalonMenuItem,
  ServiceItem,
  tierLabel,
  TopupChallenge,
  TxRecord,
} from '../types';

type OpTab = 'topup' | 'debit' | 'redeem' | 'pin';

type Props = {
  card: CardState | null;
  cards: CardState[];
  services: ServiceItem[];
  posMenu: SalonMenuItem[];
  transactions: TxRecord[];
  tapping: boolean;
  submitting: boolean;
  soundOn: boolean;
  photoVersion: number;
  onToggleSound: () => void;
  onSelectCard: (cardId: string) => void;
  onTap: () => void;
  onRefresh: () => Promise<void>;
  onToast: (tone: 'ok' | 'err' | 'info', msg: string) => void;
  onOpenLog: (id: number) => void;
};

export function StaffPosPage({
  card,
  cards,
  services,
  posMenu,
  transactions,
  tapping,
  submitting,
  soundOn,
  photoVersion,
  onToggleSound,
  onSelectCard,
  onTap,
  onRefresh,
  onToast,
  onOpenLog,
}: Props) {
  const [opTab, setOpTab] = useState<OpTab>('topup');
  const [busy, setBusy] = useState(false);

  // Anti-mistake Top-up states
  const [topupAmount, setTopupAmount] = useState('100000');
  const [paymentMethod, setPaymentMethod] = useState<'CASH' | 'TRANSFER'>('CASH');
  const [topupNote, setTopupNote] = useState('');
  const [challenge, setChallenge] = useState<TopupChallenge | null>(null);
  const [confirmInput, setConfirmInput] = useState('');

  // POS Debit states
  const [selectedMenuIds, setSelectedMenuIds] = useState<number[]>([1]);
  const [customDebitMode, setCustomDebitMode] = useState(false);
  const [debitInput, setDebitInput] = useState('120000');
  const [eligibleInput, setEligibleInput] = useState('120000');
  const [debitNote, setDebitNote] = useState('');

  // Manual PIN pad toggle
  const [manualPinMode, setManualPinMode] = useState(false);
  const [pinPadValue, setPinPadValue] = useState('');

  // Change PIN states
  const [oldPin, setOldPin] = useState('');
  const [newPin, setNewPin] = useState('');
  const [formErr, setFormErr] = useState('');

  const isDisabled = submitting || busy || !card || card.pinLocked || card.revoked;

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

  const activePinParam = (): string | undefined => {
    if (!manualPinMode) return undefined;
    if (!/^\d{6}$/.test(pinPadValue)) {
      setFormErr('Vui lòng nhập đủ 6 chữ số PIN trên bàn phím ảo.');
      return '__INVALID__';
    }
    return pinPadValue;
  };

  const handleRequestChallenge = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!card) return;
    setFormErr('');
    if (!/^\d+$/.test(topupAmount.trim())) {
      setFormErr('Số tiền nạp phải là số nguyên dương.');
      return;
    }
    const amt = Number(topupAmount.trim());
    if (amt < 1 || amt > card.limit) {
      setFormErr(`Số tiền nạp phải từ 1 đến ${money.format(card.limit)} ₫.`);
      return;
    }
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
      onToast('info', `Đã tạo phiếu xác nhận ${ch.code}. Nhập lại mã để ký lệnh nạp tiền.`);
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Không thể tạo mã xác nhận');
    } finally {
      setBusy(false);
    }
  };

  const handleConfirmTopup = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!card || !challenge) return;
    setFormErr('');
    const pin = activePinParam();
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
        `Nạp thành công ${money.format(challenge.amount)} ₫ (Mã ${challenge.code}) · Số dư mới: ${money.format(next.balance)} ₫`
      );
      setChallenge(null);
      setConfirmInput('');
      setTopupNote('');
      setPinPadValue('');
      await onRefresh();
    } catch (err) {
      setFormErr(err instanceof Error ? err.message : 'Xác nhận nạp tiền thất bại');
    } finally {
      setBusy(false);
    }
  };

  const handleDebit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!card) return;
    setFormErr('');
    if (effectiveDebit < 1) {
      setFormErr('Vui lòng chọn ít nhất 1 dịch vụ hoặc nhập số tiền > 0.');
      return;
    }
    const pin = activePinParam();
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
      });
      onToast(
        'ok',
        `Thanh toán ${money.format(effectiveDebit)} ₫ thành công · Còn ${money.format(next.balance)} ₫ (${next.points} điểm)`
      );
      setPinPadValue('');
      await onRefresh();
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Thanh toán thất bại');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  const handleRedeem = async (service: ServiceItem) => {
    if (!card) return;
    setFormErr('');
    const pin = activePinParam();
    if (pin === '__INVALID__') return;
    setBusy(true);
    try {
      const next = await api<CardState>('/api/card/redeem', 'POST', {
        cardId: card.cardId,
        serviceId: service.id,
        pin,
      });
      onToast('ok', `Đã đổi "${service.name}" (-${service.points} điểm) · Còn ${next.points} điểm`);
      setPinPadValue('');
      await onRefresh();
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Đổi điểm thất bại');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  const handleVerifyPin = async () => {
    if (!card) return;
    if (!/^\d{6}$/.test(pinPadValue)) {
      setFormErr('Nhập đủ 6 số trên PIN Pad để kiểm tra.');
      return;
    }
    setFormErr('');
    setBusy(true);
    try {
      await api<CardState>('/api/card/verify-pin', 'POST', { cardId: card.cardId, pin: pinPadValue });
      onToast('ok', 'Xác thực PIN thành công (SW 9000)!');
      setPinPadValue('');
      await onRefresh();
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Sai mã PIN');
      setPinPadValue('');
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
      setFormErr('PIN cũ và PIN mới phải gồm đúng 6 chữ số.');
      return;
    }
    setBusy(true);
    try {
      await api<CardState>('/api/card/change-pin', 'POST', {
        cardId: card.cardId,
        currentPin: oldPin.trim(),
        newPin: newPin.trim(),
      });
      onToast('ok', `Đổi PIN thành công (${newPin.trim()})!`);
      setOldPin('');
      setNewPin('');
      await onRefresh();
    } catch (err) {
      onToast('err', err instanceof Error ? err.message : 'Đổi PIN thất bại');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="stack">
      {/* Virtual Card Deck Selector */}
      <section className="panel" style={{ padding: '14px 16px' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
          <span className="eyebrow">KHAY THẺ ẢO ({cards.length} THẺ) — CHỌN THẺ KHÁCH ĐANG CẦM</span>
          <button type="button" className="btn btn-ghost btn-sm" onClick={onToggleSound}>
            {soundOn ? <Volume2 size={14} /> : <VolumeX size={14} />}
            {soundOn ? 'Âm thanh NFC: Bật' : 'Âm thanh NFC: Tắt'}
          </button>
        </div>
        <div className="card-deck">
          {cards.map((c) => (
            <button
              key={c.cardId}
              type="button"
              className={`deck-chip ${card?.cardId === c.cardId ? 'active' : ''} ${c.revoked ? 'revoked' : ''}`}
              onClick={() => {
                setChallenge(null);
                onSelectCard(c.cardId);
              }}
            >
              <span className={`dot ${c.revoked || c.pinLocked ? 'bad' : ''}`} />
              <span>{c.name}</span>
              <span className="mono" style={{ opacity: 0.75 }}>
                {money.format(c.balance)}₫
              </span>
            </button>
          ))}
        </div>
      </section>

      <div className="pos-grid">
        {/* LEFT: NFC Reader Stage + KPIs + PIN Pad */}
        <div className="stack">
          <section className="card-stage">
            <VirtualCard card={card} tapping={tapping} photoVersion={photoVersion} onTap={onTap} />

            <div className="reader-pad">
              <div className="reader-led">
                <span
                  className={`dot ${
                    !card ? 'warn' : card.revoked || card.pinLocked ? 'bad' : tapping ? 'warn' : ''
                  }`}
                />
                <span>
                  {tapping
                    ? 'Đang đọc sóng NFC…'
                    : !card
                      ? 'Chưa đặt thẻ'
                      : card.revoked
                        ? 'Thẻ đã bị thu hồi'
                        : card.pinLocked
                          ? 'Thẻ bị khóa PIN (0/3)'
                          : `${tierLabel(card.tier)} · PIN ${card.pinTriesRemaining}/3`}
                </span>
              </div>
              <button type="button" className="btn btn-primary btn-sm" onClick={onTap}>
                <Wifi size={14} /> Quẹt thẻ NFC
              </button>
            </div>
          </section>

          <section className="metrics-3">
            <MetricCard
              label="Số dư"
              value={`${money.format(card?.balance ?? 0)} ₫`}
              icon={<Wallet size={17} />}
              tone="green"
            />
            <MetricCard
              label="Điểm thưởng"
              value={`${money.format(card?.points ?? 0)} đ`}
              icon={<Gift size={17} />}
              tone="purple"
            />
            <MetricCard
              label="Mã GD cuối"
              value={`#${card?.transaction ?? 0}`}
              icon={<Fingerprint size={17} />}
              tone="blue"
            />
          </section>

          <section className="panel">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
              <label style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13, cursor: 'pointer' }}>
                <input
                  type="checkbox"
                  checked={manualPinMode}
                  onChange={(e) => {
                    setManualPinMode(e.target.checked);
                    setPinPadValue('');
                    setFormErr('');
                  }}
                />
                <strong>Bật PIN Pad nhập tay</strong>
              </label>
              <span className="mono" style={{ fontSize: 12, color: '#94a3b8' }}>
                PIN demo: {card?.demoPinHint || '654321'}
              </span>
            </div>
            {manualPinMode ? (
              <PinPad value={pinPadValue} onChange={setPinPadValue} disabled={isDisabled} />
            ) : (
              <p style={{ fontSize: 12.5, color: '#94a3b8' }}>
                Đang dùng chế độ tự động điền PIN demo khi giao dịch. Bật ô trên nếu muốn cho khách bấm bàn phím số
                (hoặc test nhập sai 3 lần để khóa thẻ).
              </p>
            )}
          </section>
        </div>

        {/* RIGHT: Staff Operations */}
        <div className="stack">
          <section className="panel">
            <div className="panel-head">
              <div>
                <span className="eyebrow">STAFF POS · ROLE TERMINAL (0x01)</span>
                <h3>Thao tác thu ngân</h3>
              </div>
              <span className="tag role">
                <ShieldCheck size={13} /> AES-128 CBC + CMAC
              </span>
            </div>

            <div className="op-tabs">
              <button
                type="button"
                className={`op-tab green ${opTab === 'topup' ? 'active' : ''}`}
                onClick={() => {
                  setOpTab('topup');
                  setFormErr('');
                }}
              >
                <Plus size={15} /> Nạp tiền
              </button>
              <button
                type="button"
                className={`op-tab blue ${opTab === 'debit' ? 'active' : ''}`}
                onClick={() => {
                  setOpTab('debit');
                  setFormErr('');
                }}
              >
                <Minus size={15} /> Thanh toán
              </button>
              <button
                type="button"
                className={`op-tab purple ${opTab === 'redeem' ? 'active' : ''}`}
                onClick={() => {
                  setOpTab('redeem');
                  setFormErr('');
                }}
              >
                <Gift size={15} /> Đổi điểm
              </button>
              <button
                type="button"
                className={`op-tab amber ${opTab === 'pin' ? 'active' : ''}`}
                onClick={() => {
                  setOpTab('pin');
                  setFormErr('');
                }}
              >
                <KeyRound size={15} /> Mã PIN
              </button>
            </div>

            {/* TAB 1: ANTI-MISTAKE TOP-UP */}
            {opTab === 'topup' && (
              <div className="form-grid">
                {!challenge ? (
                  <form className="form-grid" onSubmit={(e) => void handleRequestChallenge(e)}>
                    <div className="field">
                      <label htmlFor="topup-amt">
                        <span>Số tiền khách nộp (VND)</span>
                        <span className="mono">Hạn mức: {money.format(card?.limit ?? 1_000_000)} ₫</span>
                      </label>
                      <input
                        id="topup-amt"
                        inputMode="numeric"
                        value={topupAmount}
                        onChange={(e) => {
                          setTopupAmount(e.target.value);
                          setFormErr('');
                        }}
                      />
                    </div>
                    <div className="presets">
                      {[50000, 100000, 200000, 300000, 500000].map((v) => (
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
                        <label htmlFor="topup-method">Phương thức thu tiền</label>
                        <select
                          id="topup-method"
                          value={paymentMethod}
                          onChange={(e) => setPaymentMethod(e.target.value as 'CASH' | 'TRANSFER')}
                        >
                          <option value="CASH">Tiền mặt tại quầy</option>
                          <option value="TRANSFER">Chuyển khoản QR</option>
                        </select>
                      </div>
                      <div className="field">
                        <label htmlFor="topup-note">Ghi chú phiếu thu (tùy chọn)</label>
                        <input
                          id="topup-note"
                          placeholder="VD: Khách nạp gói tháng"
                          value={topupNote}
                          onChange={(e) => setTopupNote(e.target.value)}
                        />
                      </div>
                    </div>
                    {/^\d+$/.test(topupAmount.trim()) && Number(topupAmount.trim()) > 0 && (
                      <div className="preview-box">
                        <span>Bằng chữ: {moneyToVietnamese(Number(topupAmount.trim()))}</span>
                        <strong>
                          Sau nạp: {money.format((card?.balance ?? 0) + Number(topupAmount.trim()))} ₫
                        </strong>
                      </div>
                    )}
                    {formErr && <div className="inline-err">{formErr}</div>}
                    <button type="submit" className="btn btn-primary" disabled={isDisabled}>
                      <ShieldCheck size={16} /> Bước 1: Tạo mã xác nhận nạp tiền
                    </button>
                  </form>
                ) : (
                  <form className="confirm-receipt" onSubmit={(e) => void handleConfirmTopup(e)}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                      <span className="eyebrow">BƯỚC 2 · XÁC NHẬN CHỐNG NHẦM LẪN</span>
                      <span className="tag amber">Hiệu lực 2 phút · Dùng 1 lần</span>
                    </div>

                    <div className="receipt-rows">
                      <div className="receipt-row">
                        <span>Chủ thẻ</span>
                        <strong>{challenge.customerName}</strong>
                      </div>
                      <div className="receipt-row">
                        <span>Số tiền nạp</span>
                        <strong style={{ color: '#6ee7b7', fontSize: 16 }}>
                          +{money.format(challenge.amount)} ₫
                        </strong>
                      </div>
                      <div className="receipt-row">
                        <span>Bằng chữ</span>
                        <strong>{moneyToVietnamese(challenge.amount)}</strong>
                      </div>
                      <div className="receipt-row">
                        <span>Phương thức & Thu ngân</span>
                        <strong>
                          {challenge.paymentMethod === 'TRANSFER' ? 'Chuyển khoản QR' : 'Tiền mặt'} ·{' '}
                          {challenge.staffName}
                        </strong>
                      </div>
                    </div>

                    <div className="confirm-code-box">
                      <div>
                        <small style={{ color: '#94a3b8', display: 'block', fontSize: 11 }}>
                          Gõ lại chính xác mã này để ký APDU 0x31
                        </small>
                        <div className="confirm-code">{challenge.code}</div>
                      </div>
                      <button
                        type="button"
                        className="btn btn-ghost btn-sm"
                        onClick={() => setConfirmInput(challenge.code)}
                        title="Điền nhanh mã khi thuyết trình"
                      >
                        Điền nhanh
                      </button>
                    </div>

                    <div className="field">
                      <label htmlFor="confirm-code-in">Nhập mã xác nhận nạp tiền</label>
                      <input
                        id="confirm-code-in"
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
                        Hủy phiếu
                      </button>
                      <button type="submit" className="btn btn-primary" style={{ flex: 1 }} disabled={isDisabled}>
                        <CheckCircle2 size={16} /> Ký & Nạp tiền vào thẻ (0x31)
                      </button>
                    </div>
                  </form>
                )}
              </div>
            )}

            {/* TAB 2: POS CHECKOUT DEBIT */}
            {opTab === 'debit' && (
              <form className="form-grid" onSubmit={(e) => void handleDebit(e)}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <span style={{ fontSize: 13, color: '#94a3b8' }}>Chọn dịch vụ Salon (tự tách tiền tích điểm):</span>
                  <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 12.5, cursor: 'pointer' }}>
                    <input
                      type="checkbox"
                      checked={customDebitMode}
                      onChange={(e) => setCustomDebitMode(e.target.checked)}
                    />
                    Nhập tay số tiền
                  </label>
                </div>

                {!customDebitMode ? (
                  <div className="menu-list">
                    {posMenu.map((item) => {
                      const checked = selectedMenuIds.includes(item.id);
                      return (
                        <label key={item.id} className={`menu-item ${checked ? 'checked' : ''}`}>
                          <span style={{ display: 'flex', alignItems: 'center', gap: 9 }}>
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
                      <label htmlFor="debit-total">Tổng tiền thanh toán (VND)</label>
                      <input
                        id="debit-total"
                        inputMode="numeric"
                        value={debitInput}
                        onChange={(e) => setDebitInput(e.target.value)}
                      />
                    </div>
                    <div className="field">
                      <label htmlFor="debit-elig">Tiền đủ điều kiện tích điểm</label>
                      <input
                        id="debit-elig"
                        inputMode="numeric"
                        value={eligibleInput}
                        onChange={(e) => setEligibleInput(e.target.value)}
                      />
                    </div>
                    <div className="field" style={{ gridColumn: '1 / -1' }}>
                      <label htmlFor="debit-note">Mô tả hóa đơn</label>
                      <input
                        id="debit-note"
                        placeholder="VD: Cắt tóc + gội đầu"
                        value={debitNote}
                        onChange={(e) => setDebitNote(e.target.value)}
                      />
                    </div>
                  </div>
                )}

                <div className="preview-box">
                  <span>
                    Tổng trừ: <strong>{money.format(effectiveDebit)} ₫</strong> (tích điểm trên{' '}
                    {money.format(effectiveEligible)} ₫)
                  </span>
                  <strong style={{ color: '#c4b5fd' }}>+{Math.floor(effectiveEligible / 10000)} điểm</strong>
                </div>
                {formErr && <div className="inline-err">{formErr}</div>}
                <button type="submit" className="btn btn-blue" disabled={isDisabled}>
                  <Minus size={16} /> Thanh toán qua thẻ (INS 0x32)
                </button>
              </form>
            )}

            {/* TAB 3: REDEEM POINTS */}
            {opTab === 'redeem' && (
              <div className="form-grid">
                {services.map((s) => {
                  const enough = (card?.points ?? 0) >= s.points;
                  return (
                    <div key={s.id} className="service-card">
                      <div>
                        <b>
                          #{s.id} · {s.name}
                        </b>
                        <small style={{ display: 'block', color: '#94a3b8', marginTop: 2 }}>
                          Cần <strong style={{ color: '#c4b5fd' }}>{s.points} điểm</strong> · Thẻ hiện có{' '}
                          {card?.points ?? 0} điểm
                        </small>
                      </div>
                      <button
                        type="button"
                        className="btn btn-purple btn-sm"
                        disabled={isDisabled || !enough}
                        onClick={() => void handleRedeem(s)}
                      >
                        <Gift size={14} /> Đổi điểm (0x33)
                      </button>
                    </div>
                  );
                })}
                {formErr && <div className="inline-err">{formErr}</div>}
              </div>
            )}

            {/* TAB 4: PIN CHECK & CHANGE */}
            {opTab === 'pin' && (
              <div className="two-col" style={{ gap: 16 }}>
                <div className="form-grid">
                  <b style={{ fontSize: 13.5 }}>Kiểm tra PIN trực tiếp (INS 0x12)</b>
                  <PinPad value={pinPadValue} onChange={setPinPadValue} disabled={isDisabled} />
                  <button type="button" className="btn btn-ghost" disabled={isDisabled} onClick={() => void handleVerifyPin()}>
                    Xác thực PIN ngay
                  </button>
                </div>

                <form className="form-grid" onSubmit={(e) => void handleChangePin(e)}>
                  <b style={{ fontSize: 13.5 }}>Đổi mã PIN khách hàng (INS 0x13)</b>
                  <div className="field">
                    <label htmlFor="pin-old">PIN hiện tại (6 số)</label>
                    <input
                      id="pin-old"
                      type="password"
                      maxLength={6}
                      inputMode="numeric"
                      placeholder={`Mặc định ${card?.demoPinHint || '654321'}`}
                      value={oldPin}
                      onChange={(e) => setOldPin(e.target.value)}
                    />
                  </div>
                  <div className="field">
                    <label htmlFor="pin-new">PIN mới (6 số)</label>
                    <input
                      id="pin-new"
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
                    <KeyRound size={15} /> Lưu mã PIN mới
                  </button>
                </form>
              </div>
            )}
          </section>

          {/* Mini Recent Feed */}
          <section className="panel" style={{ padding: '16px 18px' }}>
            <div className="panel-head" style={{ marginBottom: 10 }}>
              <div>
                <span className="eyebrow">NHẬT KÝ QUẦY GẦN NHẤT</span>
                <h3>5 giao dịch mới nhất</h3>
              </div>
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                onClick={() => onOpenLog(transactions[0]?.id ?? -1)}
              >
                Soi toàn bộ APDU
              </button>
            </div>
            <div className="form-grid" style={{ gap: 7 }}>
              {transactions.slice(0, 5).map((tx) => (
                <div
                  key={tx.id}
                  onClick={() => onOpenLog(tx.id)}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: 10,
                    padding: '9px 11px',
                    borderRadius: 9,
                    background: '#0a1222',
                    border: '1px solid #22334f',
                    fontSize: 12.5,
                    cursor: 'pointer',
                  }}
                >
                  <span className={`dot ${tx.ok ? '' : 'bad'}`} />
                  <span className="mono" style={{ color: '#7dd3fc' }}>
                    {tx.ins}
                  </span>
                  <span style={{ fontWeight: 500 }}>{tx.description}</span>
                  <span className="tag ok" style={{ marginLeft: 'auto' }}>
                    {tx.statusWord}
                  </span>
                </div>
              ))}
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
