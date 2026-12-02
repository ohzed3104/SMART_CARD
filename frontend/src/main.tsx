import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  CreditCard,
  Database,
  Fingerprint,
  Gift,
  KeyRound,
  Lock,
  Minus,
  Plus,
  RefreshCw,
  Repeat,
  Server,
  ShieldCheck,
  Terminal,
  Unlock,
  User,
  Wallet,
  Wifi,
} from 'lucide-react';
import './style.css';

type Tab = 'counter' | 'admin' | 'logs';
type OpTab = 'credit' | 'debit' | 'redeem' | 'pin';

type ServiceItem = {
  id: number;
  name: string;
  points: number;
};

type ApduStep = {
  ins: string;
  name: string;
  txBytes: number;
  rxBytes: number;
  sw: string;
  durationMs: number;
};

type CardState = {
  cardId: string;
  customerId: string;
  name: string;
  tier: number;
  balance: number;
  points: number;
  transaction: number;
  limit: number;
  personalized: boolean;
  pinLocked: boolean;
  pinTriesRemaining: number;
  demoPinHint: string;
};

type TxRecord = {
  id: number;
  time: string;
  cardId: string;
  type: string;
  role: string;
  ins: string;
  description: string;
  amount: number | null;
  eligibleAmount: number | null;
  balanceBefore: number;
  balanceAfter: number;
  pointsBefore: number;
  pointsAfter: number;
  ok: boolean;
  statusWord: string;
  durationMs: number;
  apdus: ApduStep[];
};

type Overview = {
  connected: boolean;
  source: string;
  card: CardState;
  services: ServiceItem[];
  transactions: TxRecord[];
};

type ToastItem = {
  id: number;
  tone: 'ok' | 'err' | 'info';
  message: string;
};

const BASE = import.meta.env.VITE_API_URL || 'http://localhost:8081';
const API_HOST = BASE.replace(/^https?:\/\//, '');
const money = new Intl.NumberFormat('vi-VN');
const TIER_LABELS = ['Phổ thông (0)', 'Hạng Bạc (1)', 'Hạng Vàng (2)'];

class NetworkError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'NetworkError';
  }
}

async function api<T>(path: string, method: 'GET' | 'POST' = 'GET', body?: unknown): Promise<T> {
  let response: Response;
  try {
    response = await fetch(BASE + path, {
      method,
      headers: body !== undefined ? { 'Content-Type': 'application/json' } : undefined,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new NetworkError('Không kết nối được tới backend (' + API_HOST + ')');
  }

  const contentType = response.headers.get('content-type') || '';
  let data: unknown = null;
  if (contentType.includes('application/json')) {
    try {
      data = await response.json();
    } catch {
      data = null;
    }
  }

  if (!response.ok) {
    const msg =
      data && typeof data === 'object' && 'error' in data && typeof (data as { error: unknown }).error === 'string'
        ? (data as { error: string }).error
        : 'Lỗi máy chủ (HTTP ' + response.status + ')';
    throw new Error(msg);
  }
  if (data === null) throw new Error('Phản hồi từ backend không đúng định dạng JSON');
  return data as T;
}

function App() {
  const [tab, setTab] = useState<Tab>('counter');
  const [state, setState] = useState<CardState | null>(null);
  const [services, setServices] = useState<ServiceItem[]>([]);
  const [transactions, setTransactions] = useState<TxRecord[]>([]);
  const [source, setSource] = useState('jCardSim mirror');
  const [online, setOnline] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [tapping, setTapping] = useState(false);
  const [selectedLogId, setSelectedLogId] = useState<number | null>(null);
  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const toastSeq = useRef(1);
  const tapTimer = useRef<number | null>(null);

  const pushToast = useCallback((tone: 'ok' | 'err' | 'info', message: string) => {
    const id = toastSeq.current++;
    setToasts((prev) => [{ id, tone, message }, ...prev].slice(0, 4));
    window.setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 4200);
  }, []);

  const dismissToast = (id: number) => setToasts((prev) => prev.filter((t) => t.id !== id));

  const syncOverview = useCallback(async () => {
    try {
      const overview = await api<Overview>('/api/database/overview');
      setState(overview.card);
      setServices(overview.services || []);
      setTransactions(overview.transactions || []);
      setSource(overview.source || 'jCardSim mirror');
      setOnline(true);
      return overview;
    } catch (e) {
      if (e instanceof NetworkError) setOnline(false);
      throw e;
    }
  }, []);

  useEffect(() => {
    syncOverview().catch((e) => {
      pushToast('err', e instanceof Error ? e.message : 'Không kết nối được backend');
    });
    return () => {
      if (tapTimer.current) window.clearTimeout(tapTimer.current);
    };
  }, [syncOverview, pushToast]);

  const handleTapCard = async () => {
    if (tapping) return;
    setTapping(true);
    const t0 = performance.now();
    try {
      const card = await api<CardState>('/api/card/tap', 'POST');
      setState(card);
      setOnline(true);
      const ms = Math.max(1, Math.round(performance.now() - t0));
      pushToast(
        'info',
        `Đã quẹt thẻ ảo (${ms}ms) · Số dư ${money.format(card.balance)} ₫ · ${card.points} điểm`
      );
      void syncOverview();
    } catch (e) {
      if (e instanceof NetworkError) setOnline(false);
      pushToast('err', e instanceof Error ? e.message : 'Không đọc được thẻ ảo');
    } finally {
      if (tapTimer.current) window.clearTimeout(tapTimer.current);
      tapTimer.current = window.setTimeout(() => setTapping(false), 680);
    }
  };

  const runMutation = async (path: string, body: unknown | undefined, successMsg: (c: CardState) => string) => {
    setSubmitting(true);
    try {
      const next = await api<CardState>(path, 'POST', body);
      setState(next);
      setOnline(true);
      pushToast('ok', successMsg(next));
      await syncOverview();
      return next;
    } catch (e) {
      if (e instanceof NetworkError) setOnline(false);
      else setOnline(true);
      pushToast('err', e instanceof Error ? e.message : 'Thao tác thất bại');
      await syncOverview().catch(() => {});
      return null;
    } finally {
      setSubmitting(false);
    }
  };

  const openLogDetail = (id: number) => {
    setSelectedLogId(id);
    setTab('logs');
  };

  return (
    <div className="shell">
      <div className="toast-stack" aria-live="polite">
        {toasts.map((t) => (
          <div key={t.id} className={`toast ${t.tone}`}>
            {t.tone === 'ok' ? (
              <CheckCircle2 size={17} />
            ) : t.tone === 'err' ? (
              <AlertTriangle size={17} />
            ) : (
              <Wifi size={17} />
            )}
            <span>{t.message}</span>
            <button type="button" className="toast-close" onClick={() => dismissToast(t.id)} aria-label="Đóng">
              ✕
            </button>
          </div>
        ))}
      </div>

      <aside>
        <div className="brand">
          <div className="logo">
            <CreditCard size={20} />
          </div>
          <div>
            <b>Salon Card</b>
            <small>Java Card Control Center</small>
          </div>
        </div>

        <nav aria-label="Điều hướng chính">
          <button
            type="button"
            className={`nav-item ${tab === 'counter' ? 'active' : ''}`}
            onClick={() => setTab('counter')}
          >
            <Wallet size={18} />
            <span>Quầy giao dịch</span>
          </button>
          <button
            type="button"
            className={`nav-item ${tab === 'admin' ? 'active' : ''}`}
            onClick={() => setTab('admin')}
          >
            <ShieldCheck size={18} />
            <span>Quản trị Admin</span>
            {state?.pinLocked && <span className="nav-badge">Khóa</span>}
          </button>
          <button
            type="button"
            className={`nav-item ${tab === 'logs' ? 'active' : ''}`}
            onClick={() => setTab('logs')}
          >
            <Terminal size={18} />
            <span>Log & APDU</span>
            <span className="nav-badge">{transactions.length}</span>
          </button>
        </nav>

        <div className="side-card">
          <div className={`side-status ${online ? '' : 'offline'}`}>
            <span className={`dot ${online ? '' : 'bad'}`} />
            {online ? 'jCardSim Online' : 'Backend Offline'}
          </div>
          <small className="mono">{API_HOST}</small>
          {state && (
            <small>
              PIN demo: <strong className="mono" style={{ color: '#e2e8f0' }}>{state.demoPinHint}</strong>
            </small>
          )}
        </div>
      </aside>

      <main>
        <header className="page-header">
          <div>
            <span className="eyebrow">SALON SMART CARD / {tab.toUpperCase()}</span>
            <h1>
              {tab === 'counter'
                ? 'Quầy giao dịch POS'
                : tab === 'admin'
                  ? 'Bàn quản trị thẻ & hồ sơ'
                  : 'Nhật ký giao dịch & Kiểm tra APDU'}
            </h1>
            <p>
              {tab === 'counter'
                ? 'Quẹt thẻ ảo, nạp tiền, thanh toán tích điểm, đổi dịch vụ và kiểm thử PIN qua SalonApplet.'
                : tab === 'admin'
                  ? 'Xem toàn bộ trạng thái ví, cập nhật hồ sơ khách hàng (0x22) và quản lý khóa/mở khóa PIN (0x14).'
                  : 'Theo dõi chi tiết từng gói tin APDU, mã phản hồi SW, độ trễ và biến động số dư.'}
            </p>
          </div>
          <div className="header-actions">
            <button
              type="button"
              className="btn btn-ghost"
              onClick={() =>
                void runMutation('/api/card/reset', undefined, () => 'Đã reset và cá thể hóa lại thẻ ảo mới.')
              }
              disabled={submitting}
            >
              <RefreshCw size={15} /> Reset thẻ ảo
            </button>
          </div>
        </header>

        {tab === 'counter' && (
          <CounterView
            state={state}
            services={services}
            transactions={transactions}
            tapping={tapping}
            submitting={submitting}
            onTap={handleTapCard}
            onCredit={(amount, pin) =>
              void runMutation('/api/card/credit', { amount, pin }, (c) => `Đã nạp ${money.format(amount)} ₫ · Số dư mới: ${money.format(c.balance)} ₫`)
            }
            onDebit={(amount, eligibleAmount, pin) =>
              void runMutation(
                '/api/card/debit',
                { amount, eligibleAmount, pin },
                (c) => `Thanh toán ${money.format(amount)} ₫ · Còn ${money.format(c.balance)} ₫ (${c.points} điểm)`
              )
            }
            onRedeem={(service, pin) =>
              void runMutation(
                '/api/card/redeem',
                { serviceId: service.id, pin },
                (c) => `Đã đổi "${service.name}" (-${service.points} điểm) · Còn ${c.points} điểm`
              )
            }
            onVerifyPin={(pin) =>
              void runMutation('/api/card/verify-pin', { pin }, () => 'Xác thực mã PIN thành công (SW 9000).')
            }
            onChangePin={(currentPin, newPin) =>
              void runMutation('/api/card/change-pin', { currentPin, newPin }, () => `Đã đổi PIN mới thành công (${newPin}).`)
            }
            onIdempotencyDemo={() =>
              void runMutation(
                '/api/card/idempotency-demo',
                { amount: 10000 },
                (c) => `Gửi trùng 2 lần lệnh 0x32 (10.000 ₫) — thẻ chỉ trừ 1 lần! Số dư: ${money.format(c.balance)} ₫`
              )
            }
            onOpenLog={openLogDetail}
          />
        )}

        {tab === 'admin' && (
          <AdminView
            state={state}
            submitting={submitting}
            onUpdateProfile={(name, tier) =>
              void runMutation(
                '/api/admin/profile',
                { name, tier },
                (c) => `Đã ghi hồ sơ xuống thẻ: ${c.name} · ${TIER_LABELS[c.tier] || 'Hạng ' + c.tier}`
              )
            }
            onLockPin={() =>
              void runMutation('/api/admin/lock-pin', undefined, () => 'Đã giả lập nhập sai PIN 3 lần — thẻ bị khóa (SW 6983).')
            }
            onUnblockPin={() =>
              void runMutation(
                '/api/admin/unblock-pin',
                undefined,
                () => 'Đã mở khóa PIN bằng lệnh Admin 0x14 và khôi phục PIN mặc định (654321).'
              )
            }
            onReset={() =>
              void runMutation('/api/card/reset', undefined, () => 'Đã reset và cá thể hóa lại thẻ ảo mới.')
            }
          />
        )}

        {tab === 'logs' && (
          <LogInspectorView
            online={online}
            source={source}
            transactions={transactions}
            selectedLogId={selectedLogId}
            onSelectLog={setSelectedLogId}
            onRefresh={() => {
              syncOverview()
                .then(() => pushToast('info', 'Đã làm mới nhật ký giao dịch.'))
                .catch(() => pushToast('err', 'Không thể làm mới nhật ký.'));
            }}
          />
        )}
      </main>
    </div>
  );
}

/* ==================== COUNTER VIEW ==================== */
type CounterViewProps = {
  state: CardState | null;
  services: ServiceItem[];
  transactions: TxRecord[];
  tapping: boolean;
  submitting: boolean;
  onTap: () => void;
  onCredit: (amount: number, pin?: string) => void;
  onDebit: (amount: number, eligibleAmount: number, pin?: string) => void;
  onRedeem: (service: ServiceItem, pin?: string) => void;
  onVerifyPin: (pin: string) => void;
  onChangePin: (currentPin: string, newPin: string) => void;
  onIdempotencyDemo: () => void;
  onOpenLog: (id: number) => void;
};

function CounterView({
  state,
  services,
  transactions,
  tapping,
  submitting,
  onTap,
  onCredit,
  onDebit,
  onRedeem,
  onVerifyPin,
  onChangePin,
  onIdempotencyDemo,
  onOpenLog,
}: CounterViewProps) {
  const [opTab, setOpTab] = useState<OpTab>('credit');
  const [creditInput, setCreditInput] = useState('50000');
  const [debitInput, setDebitInput] = useState('25000');
  const [eligibleInput, setEligibleInput] = useState('25000');
  const [customEligible, setCustomEligible] = useState(false);
  const [manualPinMode, setManualPinMode] = useState(false);
  const [manualPin, setManualPin] = useState('');
  const [testPin, setTestPin] = useState('');
  const [oldPin, setOldPin] = useState('');
  const [newPin, setNewPin] = useState('');
  const [formErr, setFormErr] = useState('');

  const activePin = manualPinMode ? manualPin.trim() : undefined;
  const isLocked = Boolean(state?.pinLocked);

  const parsePositiveInt = (raw: string, max: number, label: string): number | null => {
    const trimmed = raw.trim();
    if (!/^\d+$/.test(trimmed)) {
      setFormErr(`${label} phải là số nguyên dương.`);
      return null;
    }
    const n = Number(trimmed);
    if (n < 1 || n > max) {
      setFormErr(`${label} phải từ 1 đến ${money.format(max)} ₫.`);
      return null;
    }
    return n;
  };

  const handleCreditSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    setFormErr('');
    const amt = parsePositiveInt(creditInput, 1_000_000, 'Số tiền nạp');
    if (amt === null) return;
    if (manualPinMode && !/^\d{6}$/.test(manualPin.trim())) {
      setFormErr('Chế độ nhập PIN tay yêu cầu đúng 6 chữ số.');
      return;
    }
    onCredit(amt, activePin);
  };

  const handleDebitSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    setFormErr('');
    const amt = parsePositiveInt(debitInput, 1_000_000, 'Tổng tiền thanh toán');
    if (amt === null) return;
    let elig = amt;
    if (customEligible) {
      const trimmed = eligibleInput.trim();
      if (!/^\d+$/.test(trimmed) || Number(trimmed) > amt) {
        setFormErr(`Tiền đủ điều kiện tích điểm phải từ 0 đến ${money.format(amt)} ₫.`);
        return;
      }
      elig = Number(trimmed);
    }
    if (manualPinMode && !/^\d{6}$/.test(manualPin.trim())) {
      setFormErr('Chế độ nhập PIN tay yêu cầu đúng 6 chữ số.');
      return;
    }
    onDebit(amt, elig, activePin);
  };

  const handleChangePinSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    setFormErr('');
    if (!/^\d{6}$/.test(oldPin.trim()) || !/^\d{6}$/.test(newPin.trim())) {
      setFormErr('PIN cũ và PIN mới phải gồm đúng 6 chữ số.');
      return;
    }
    onChangePin(oldPin.trim(), newPin.trim());
    setOldPin('');
    setNewPin('');
  };

  const debitNum = /^\d+$/.test(debitInput.trim()) ? Number(debitInput.trim()) : 0;
  const eligNum = customEligible
    ? /^\d+$/.test(eligibleInput.trim())
      ? Math.min(Number(eligibleInput.trim()), debitNum)
      : 0
    : debitNum;
  const estimatedPoints = Math.floor(eligNum / 10000);

  return (
    <div className="stack">
      <div className="pos-grid">
        {/* LEFT COLUMN: Virtual Card + Metrics */}
        <div className="stack">
          <section className="card-stage">
            <div className="card-visual-wrap">
              <div
                className={`card-visual ${isLocked ? 'locked' : ''} ${tapping ? 'tapping' : ''}`}
                onClick={onTap}
                role="button"
                tabIndex={0}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    onTap();
                  }
                }}
                title="Bấm trực tiếp vào thẻ để quẹt NFC"
              >
                <div className="card-scan-beam" />
                <div className="nfc-rings" />
                <div className="card-top">
                  <div className="card-brand">
                    SALON<span>CARD</span>
                  </div>
                  <span className="card-tier">
                    {isLocked ? 'PIN LOCKED' : TIER_LABELS[state?.tier ?? 0] || 'VIRTUAL'}
                  </span>
                </div>
                <div className="card-mid">
                  <div className="chip" />
                  <Wifi size={22} className="nfc-icon" />
                </div>
                <div className="card-number">
                  {state?.cardId?.match(/.{1,4}/g)?.join(' ') || '---- ---- ---- ----'}
                </div>
                <div className="card-bottom">
                  <div>
                    <small>Chủ thẻ</small>
                    <b>{state?.name || 'Đang chờ thẻ'}</b>
                  </div>
                  <div style={{ textAlign: 'right' }}>
                    <small>Số dư ví</small>
                    <b>{money.format(state?.balance ?? 0)} ₫</b>
                  </div>
                </div>
              </div>
            </div>

            <div className="tap-bar">
              <span className={`pill ${!state ? 'warn' : isLocked ? 'bad' : ''}`}>
                <span className={`dot ${!state ? 'warn' : isLocked ? 'bad' : ''}`} />
                {tapping
                  ? 'Đang đọc sóng NFC…'
                  : !state
                    ? 'Chưa kết nối thẻ'
                    : isLocked
                      ? 'Thẻ đang khóa PIN (0/3)'
                      : `Sẵn sàng · PIN còn ${state.pinTriesRemaining}/3`}
              </span>
              <button type="button" className="btn btn-primary btn-sm" onClick={onTap}>
                <Wifi size={15} /> Quẹt thẻ ảo
              </button>
            </div>
          </section>

          <section className="metrics-3">
            <Metric label="Số dư" value={`${money.format(state?.balance ?? 0)} ₫`} icon={<Wallet size={18} />} tone="green" />
            <Metric label="Điểm thưởng" value={`${money.format(state?.points ?? 0)} đ`} icon={<Gift size={18} />} tone="purple" />
            <Metric label="Giao dịch #" value={String(state?.transaction ?? 0)} icon={<Fingerprint size={18} />} tone="blue" />
          </section>

          <section className="panel">
            <div className="panel-head" style={{ marginBottom: 12 }}>
              <div>
                <span className="eyebrow">SECURITY & RELIABILITY</span>
                <h3>Chế độ PIN & Chống trừ trùng</h3>
              </div>
            </div>
            <div className="pin-bar">
              <label>
                <input
                  type="checkbox"
                  checked={manualPinMode}
                  onChange={(e) => {
                    setManualPinMode(e.target.checked);
                    setFormErr('');
                  }}
                />
                Nhập PIN thủ công khi giao dịch
              </label>
              <small className="mono" style={{ color: '#94a3b8' }}>
                PIN hiện tại: {state?.demoPinHint || '654321'}
              </small>
            </div>
            {manualPinMode && (
              <div className="pin-inline">
                <input
                  type="password"
                  maxLength={6}
                  inputMode="numeric"
                  placeholder="6 số PIN"
                  value={manualPin}
                  onChange={(e) => setManualPin(e.target.value)}
                />
                <small style={{ color: '#94a3b8', alignSelf: 'center', fontSize: 12 }}>
                  Thử nhập sai 3 lần để test khóa thẻ (SW 6983)
                </small>
              </div>
            )}

            <div style={{ marginTop: 14, display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12 }}>
              <div>
                <b style={{ fontSize: 13, display: 'block' }}>Kiểm thử chống trừ tiền 2 lần (Idempotency)</b>
                <small style={{ color: '#94a3b8', fontSize: 12 }}>
                  Gửi 2 lần liên tiếp cùng 1 mã giao dịch thanh toán 10.000 ₫
                </small>
              </div>
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                onClick={onIdempotencyDemo}
                disabled={submitting || isLocked}
              >
                <Repeat size={14} /> Chạy thử
              </button>
            </div>
          </section>
        </div>

        {/* RIGHT COLUMN: Direct POS Operations */}
        <div className="stack">
          <section className="panel">
            <div className="panel-head">
              <div>
                <span className="eyebrow">APDU OPERATIONS</span>
                <h3>Thao tác tại quầy</h3>
              </div>
              <span className="tag role">
                <ShieldCheck size={13} /> AES-128 CBC + CMAC
              </span>
            </div>

            <div className="op-tabs" role="tablist">
              <button
                type="button"
                role="tab"
                aria-selected={opTab === 'credit'}
                className={`op-tab green ${opTab === 'credit' ? 'active' : ''}`}
                onClick={() => {
                  setOpTab('credit');
                  setFormErr('');
                }}
              >
                <Plus size={15} /> Nạp tiền
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={opTab === 'debit'}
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
                role="tab"
                aria-selected={opTab === 'redeem'}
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
                role="tab"
                aria-selected={opTab === 'pin'}
                className={`op-tab amber ${opTab === 'pin' ? 'active' : ''}`}
                onClick={() => {
                  setOpTab('pin');
                  setFormErr('');
                }}
              >
                <KeyRound size={15} /> Mã PIN
              </button>
            </div>

            {opTab === 'credit' && (
              <form className="form-grid" onSubmit={handleCreditSubmit}>
                <div className="field">
                  <label htmlFor="credit-amt">
                    <span>Số tiền nạp (VND)</span>
                    <span className="mono">Hạn mức ví: {money.format(state?.limit ?? 1_000_000)} ₫</span>
                  </label>
                  <input
                    id="credit-amt"
                    type="text"
                    inputMode="numeric"
                    value={creditInput}
                    onChange={(e) => {
                      setCreditInput(e.target.value);
                      setFormErr('');
                    }}
                  />
                </div>
                <div className="presets">
                  {[20000, 50000, 100000, 200000, 500000].map((v) => (
                    <button
                      key={v}
                      type="button"
                      className="preset-btn"
                      onClick={() => {
                        setCreditInput(String(v));
                        setFormErr('');
                      }}
                    >
                      +{money.format(v)} ₫
                    </button>
                  ))}
                </div>
                <div className="preview-box">
                  <span>Số dư dự kiến sau nạp</span>
                  <strong>
                    {money.format((state?.balance ?? 0) + (/^\d+$/.test(creditInput.trim()) ? Number(creditInput.trim()) : 0))} ₫
                  </strong>
                </div>
                {formErr && <div className="inline-err">{formErr}</div>}
                <button type="submit" className="btn btn-primary" disabled={submitting || isLocked}>
                  <Plus size={16} /> Xác nhận nạp tiền (INS 0x31)
                </button>
              </form>
            )}

            {opTab === 'debit' && (
              <form className="form-grid" onSubmit={handleDebitSubmit}>
                <div className="field">
                  <label htmlFor="debit-amt">
                    <span>Tổng tiền thanh toán (VND)</span>
                    <span className="mono">Số dư: {money.format(state?.balance ?? 0)} ₫</span>
                  </label>
                  <input
                    id="debit-amt"
                    type="text"
                    inputMode="numeric"
                    value={debitInput}
                    onChange={(e) => {
                      setDebitInput(e.target.value);
                      if (!customEligible) setEligibleInput(e.target.value);
                      setFormErr('');
                    }}
                  />
                </div>
                <div className="presets">
                  {[15000, 25000, 50000, 100000].map((v) => (
                    <button
                      key={v}
                      type="button"
                      className="preset-btn"
                      onClick={() => {
                        setDebitInput(String(v));
                        if (!customEligible) setEligibleInput(String(v));
                        setFormErr('');
                      }}
                    >
                      {money.format(v)} ₫
                    </button>
                  ))}
                </div>
                <label style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 13, color: '#94a3b8', cursor: 'pointer' }}>
                  <input
                    type="checkbox"
                    checked={customEligible}
                    onChange={(e) => {
                      setCustomEligible(e.target.checked);
                      if (!e.target.checked) setEligibleInput(debitInput);
                    }}
                  />
                  Tách riêng số tiền đủ điều kiện tích điểm (10.000 ₫ = 1 điểm)
                </label>
                {customEligible && (
                  <div className="field">
                    <label htmlFor="elig-amt">Số tiền được tính điểm (≤ tổng tiền)</label>
                    <input
                      id="elig-amt"
                      type="text"
                      inputMode="numeric"
                      value={eligibleInput}
                      onChange={(e) => {
                        setEligibleInput(e.target.value);
                        setFormErr('');
                      }}
                    />
                  </div>
                )}
                <div className="preview-box">
                  <span>Điểm cộng dự kiến</span>
                  <strong style={{ color: '#c4b5fd' }}>+{estimatedPoints} điểm</strong>
                </div>
                {formErr && <div className="inline-err">{formErr}</div>}
                <button type="submit" className="btn btn-blue" disabled={submitting || isLocked}>
                  <Minus size={16} /> Xác nhận thanh toán (INS 0x32)
                </button>
              </form>
            )}

            {opTab === 'redeem' && (
              <div className="service-list">
                {services.map((s) => {
                  const enough = (state?.points ?? 0) >= s.points;
                  return (
                    <div key={s.id} className="service-card">
                      <div>
                        <b>
                          #{s.id} · {s.name}
                        </b>
                        <small>
                          Yêu cầu <strong style={{ color: '#c4b5fd' }}>{s.points} điểm</strong> · Bạn hiện có{' '}
                          {state?.points ?? 0} điểm
                        </small>
                      </div>
                      <button
                        type="button"
                        className="btn btn-purple btn-sm"
                        disabled={submitting || isLocked || !enough}
                        onClick={() => onRedeem(s, activePin)}
                      >
                        <Gift size={14} /> Đổi ngay
                      </button>
                    </div>
                  );
                })}
              </div>
            )}

            {opTab === 'pin' && (
              <div className="stack" style={{ gap: 16 }}>
                <div className="form-grid">
                  <div className="field">
                    <label htmlFor="verify-pin">
                      <span>Kiểm tra PIN trực tiếp (INS 0x12)</span>
                      <span className="mono">Còn {state?.pinTriesRemaining ?? 0}/3 lần thử</span>
                    </label>
                    <div style={{ display: 'flex', gap: 8 }}>
                      <input
                        id="verify-pin"
                        type="password"
                        maxLength={6}
                        inputMode="numeric"
                        placeholder="Nhập 6 chữ số PIN"
                        value={testPin}
                        onChange={(e) => setTestPin(e.target.value)}
                      />
                      <button
                        type="button"
                        className="btn btn-ghost"
                        disabled={submitting || isLocked}
                        onClick={() => {
                          if (!/^\d{6}$/.test(testPin.trim())) {
                            setFormErr('PIN kiểm tra phải gồm 6 chữ số.');
                            return;
                          }
                          setFormErr('');
                          onVerifyPin(testPin.trim());
                        }}
                      >
                        Kiểm tra
                      </button>
                    </div>
                  </div>
                </div>

                <form className="form-grid" onSubmit={handleChangePinSubmit} style={{ borderTop: '1px solid #22334f', paddingTop: 14 }}>
                  <div className="field">
                    <label htmlFor="old-pin">Đổi mã PIN khách hàng (INS 0x13)</label>
                    <input
                      id="old-pin"
                      type="password"
                      maxLength={6}
                      inputMode="numeric"
                      placeholder={`PIN hiện tại (mặc định ${state?.demoPinHint || '654321'})`}
                      value={oldPin}
                      onChange={(e) => setOldPin(e.target.value)}
                    />
                  </div>
                  <div className="field">
                    <input
                      type="password"
                      maxLength={6}
                      inputMode="numeric"
                      placeholder="PIN mới (6 chữ số)"
                      value={newPin}
                      onChange={(e) => setNewPin(e.target.value)}
                    />
                  </div>
                  {formErr && <div className="inline-err">{formErr}</div>}
                  <button type="submit" className="btn btn-primary" disabled={submitting || isLocked}>
                    <KeyRound size={15} /> Cập nhật mã PIN mới
                  </button>
                </form>
              </div>
            )}
          </section>

          {/* Mini APDU Live Feed */}
          <section className="panel">
            <div className="panel-head" style={{ marginBottom: 12 }}>
              <div>
                <span className="eyebrow">LIVE APDU FEED</span>
                <h3>Hoạt động gần nhất</h3>
              </div>
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                onClick={() => onOpenLog(transactions[0]?.id ?? -1)}
              >
                <Activity size={14} /> Xem log chi tiết
              </button>
            </div>
            {transactions.length === 0 ? (
              <p style={{ color: '#94a3b8', fontSize: 13 }}>Chưa có lệnh APDU nào trong phiên.</p>
            ) : (
              <div className="mini-log-list">
                {transactions.slice(0, 5).map((tx) => (
                  <div key={tx.id} className="mini-log-row" onClick={() => onOpenLog(tx.id)}>
                    <span className={`dot ${tx.ok ? '' : 'bad'}`} />
                    <span className="mono" style={{ color: '#7dd3fc', fontSize: 12 }}>
                      {tx.ins}
                    </span>
                    <span style={{ fontWeight: 500 }}>{tx.description}</span>
                    <div className="mini-log-right">
                      <span className={`tag ${tx.ok ? 'ok' : 'bad'}`}>{tx.statusWord}</span>
                      <span className="mono">{tx.durationMs}ms</span>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </section>
        </div>
      </div>
    </div>
  );
}

/* ==================== ADMIN VIEW ==================== */
type AdminViewProps = {
  state: CardState | null;
  submitting: boolean;
  onUpdateProfile: (name: string, tier: number) => void;
  onLockPin: () => void;
  onUnblockPin: () => void;
  onReset: () => void;
};

function AdminView({ state, submitting, onUpdateProfile, onLockPin, onUnblockPin, onReset }: AdminViewProps) {
  const [nameInput, setNameInput] = useState(state?.name || '');
  const [tierInput, setTierInput] = useState<number>(state?.tier ?? 0);

  useEffect(() => {
    if (state) {
      setNameInput(state.name);
      setTierInput(state.tier);
    }
  }, [state]);

  const isLocked = Boolean(state?.pinLocked);

  return (
    <div className="stack">
      <section className="metrics-4">
        <Metric label="Số dư trên thẻ" value={`${money.format(state?.balance ?? 0)} ₫`} icon={<Wallet size={18} />} tone="green" />
        <Metric label="Điểm thưởng" value={`${money.format(state?.points ?? 0)} điểm`} icon={<Gift size={18} />} tone="purple" />
        <Metric
          label="Trạng thái PIN"
          value={isLocked ? 'Đang khóa (0/3)' : `Hoạt động (${state?.pinTriesRemaining ?? 3}/3)`}
          icon={isLocked ? <Lock size={18} /> : <CheckCircle2 size={18} />}
          tone={isLocked ? 'red' : 'blue'}
        />
        <Metric
          label="Hạng & Mã GD"
          value={`${TIER_LABELS[state?.tier ?? 0]?.split(' ')[0] || 'Hạng'} · TX #${state?.transaction ?? 0}`}
          icon={<User size={18} />}
          tone="amber"
        />
      </section>

      <div className="admin-grid">
        <section className="panel">
          <div className="panel-head">
            <div>
              <span className="eyebrow">INS 0x22 · UPDATE PROFILE</span>
              <h3>Cập nhật hồ sơ trực tiếp lên thẻ</h3>
            </div>
          </div>
          <form
            className="form-grid"
            onSubmit={(e) => {
              e.preventDefault();
              onUpdateProfile(nameInput, tierInput);
            }}
          >
            <div className="field">
              <label htmlFor="admin-cust">Mã khách hàng (Customer ID)</label>
              <input id="admin-cust" className="mono" value={state?.customerId || '—'} disabled />
            </div>
            <div className="field">
              <label htmlFor="admin-name">Họ tên chủ thẻ (UTF-8, tối đa 64 byte)</label>
              <input
                id="admin-name"
                value={nameInput}
                onChange={(e) => setNameInput(e.target.value)}
                placeholder="Nhập họ tên khách hàng"
              />
            </div>
            <div className="field">
              <label htmlFor="admin-tier">Hạng thành viên</label>
              <select id="admin-tier" value={tierInput} onChange={(e) => setTierInput(Number(e.target.value))}>
                <option value={0}>0 — Phổ thông</option>
                <option value={1}>1 — Hạng Bạc</option>
                <option value={2}>2 — Hạng Vàng</option>
              </select>
            </div>
            <button type="submit" className="btn btn-primary" disabled={submitting || isLocked}>
              <ShieldCheck size={16} /> Ghi hồ sơ xuống thẻ (INS 0x22)
            </button>
          </form>
        </section>

        <section className="panel">
          <div className="panel-head">
            <div>
              <span className="eyebrow">ADMIN SECURITY</span>
              <h3>Điều khiển bảo mật & vòng đời thẻ</h3>
            </div>
          </div>
          <div className="action-stack">
            <div className="admin-action-card">
              <div>
                <b>{isLocked ? 'Mở khóa PIN bằng quyền Admin (INS 0x14)' : 'Giả lập khóa PIN (nhập sai 3 lần)'}</b>
                <small>
                  {isLocked
                    ? 'Đặt lại bộ đếm thử PIN và khôi phục PIN mặc định 654321, giữ nguyên số dư & điểm.'
                    : 'Kiểm thử kịch bản thẻ bị khóa SW 6983 và mở khóa mà không mất dữ liệu ví.'}
                </small>
              </div>
              {isLocked ? (
                <button type="button" className="btn btn-primary btn-sm" onClick={onUnblockPin} disabled={submitting}>
                  <Unlock size={15} /> Mở khóa
                </button>
              ) : (
                <button type="button" className="btn btn-danger btn-sm" onClick={onLockPin} disabled={submitting}>
                  <Lock size={15} /> Khóa thử
                </button>
              )}
            </div>

            <div className="admin-action-card">
              <div>
                <b>Reset & cá thể hóa lại thẻ ảo (0x1F + 0x20)</b>
                <small>Khởi tạo lại jCardSim, sinh khóa phiên mới, đặt số dư về 0 ₫ và xóa lịch sử phiên.</small>
              </div>
              <button type="button" className="btn btn-ghost btn-sm" onClick={onReset} disabled={submitting}>
                <RefreshCw size={15} /> Reset thẻ
              </button>
            </div>

            <div className="admin-action-card">
              <div>
                <b>Thông số kỹ thuật thẻ ảo</b>
                <small className="mono">
                  Card ID: {state?.cardId || '—'} · Limit: {money.format(state?.limit ?? 1_000_000)} ₫
                </small>
              </div>
            </div>
          </div>
        </section>
      </div>
    </div>
  );
}

/* ==================== LOG & APDU INSPECTOR VIEW ==================== */
type LogInspectorViewProps = {
  online: boolean;
  source: string;
  transactions: TxRecord[];
  selectedLogId: number | null;
  onSelectLog: (id: number | null) => void;
  onRefresh: () => void;
};

function LogInspectorView({
  online,
  source,
  transactions,
  selectedLogId,
  onSelectLog,
  onRefresh,
}: LogInspectorViewProps) {
  const [query, setQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState<'all' | 'ok' | 'bad'>('all');
  const [typeFilter, setTypeFilter] = useState<string>('all');

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return transactions.filter((tx) => {
      if (statusFilter === 'ok' && !tx.ok) return false;
      if (statusFilter === 'bad' && tx.ok) return false;
      if (typeFilter !== 'all' && tx.type !== typeFilter) return false;
      if (!q) return true;
      return (
        tx.description.toLowerCase().includes(q) ||
        tx.ins.toLowerCase().includes(q) ||
        tx.statusWord.toLowerCase().includes(q) ||
        tx.type.toLowerCase().includes(q)
      );
    });
  }, [transactions, query, statusFilter, typeFilter]);

  const activeTx = useMemo(() => {
    if (!filtered.length) return null;
    return filtered.find((t) => t.id === selectedLogId) || filtered[0];
  }, [filtered, selectedLogId]);

  const totalApdus = useMemo(() => transactions.reduce((sum, t) => sum + t.apdus.length, 0), [transactions]);
  const okCount = useMemo(() => transactions.filter((t) => t.ok).length, [transactions]);

  return (
    <div className="stack">
      <section className="metrics-4">
        <Metric label="Nguồn dữ liệu" value={online ? source : 'Offline'} icon={<Database size={18} />} tone={online ? 'green' : 'red'} />
        <Metric label="Tổng thao tác" value={String(transactions.length)} icon={<Server size={18} />} tone="blue" />
        <Metric label="Thành công / Lỗi" value={`${okCount} / ${transactions.length - okCount}`} icon={<CheckCircle2 size={18} />} tone="purple" />
        <Metric label="Khung APDU đã gửi" value={String(totalApdus)} icon={<Terminal size={18} />} tone="amber" />
      </section>

      <section className="panel">
        <div className="panel-head">
          <div>
            <span className="eyebrow">APDU TRACE INSPECTOR</span>
            <h3>Nhật ký chi tiết (bấm vào từng dòng để soi APDU)</h3>
          </div>
          <button type="button" className="btn btn-ghost btn-sm" onClick={onRefresh}>
            <RefreshCw size={14} /> Làm mới
          </button>
        </div>

        <div className="filter-bar">
          <input
            className="search-input"
            placeholder="Tìm theo mô tả, mã lệnh (0x31), SW (6F10)..."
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
            <option value="bad">Chỉ thất bại</option>
          </select>
          <select className="filter-select" value={typeFilter} onChange={(e) => setTypeFilter(e.target.value)}>
            <option value="all">Mọi loại lệnh</option>
            <option value="TAP">Quẹt thẻ (TAP)</option>
            <option value="CREDIT">Nạp tiền (CREDIT)</option>
            <option value="DEBIT">Thanh toán (DEBIT)</option>
            <option value="REDEEM">Đổi điểm (REDEEM)</option>
            <option value="RETRY_DEMO">Chống trừ trùng</option>
            <option value="UPDATE_PROFILE">Cập nhật hồ sơ</option>
            <option value="VERIFY_PIN">Kiểm tra PIN</option>
            <option value="CHANGE_PIN">Đổi PIN</option>
            <option value="LOCK_PIN">Khóa PIN</option>
            <option value="UNBLOCK_PIN">Mở khóa PIN</option>
            <option value="RESET">Reset thẻ</option>
          </select>
        </div>

        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Thời gian</th>
                <th>Lệnh</th>
                <th>Vai trò</th>
                <th>Mô tả</th>
                <th>Biến động số dư</th>
                <th>SW</th>
                <th>Độ trễ</th>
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
                    className={activeTx?.id === tx.id ? 'selected' : ''}
                    onClick={() => onSelectLog(tx.id)}
                  >
                    <td className="mono">{tx.time}</td>
                    <td className="mono" style={{ color: '#7dd3fc' }}>
                      {tx.ins}
                    </td>
                    <td>
                      <span className="tag role">{tx.role}</span>
                    </td>
                    <td>{tx.description}</td>
                    <td className="mono">
                      {tx.balanceBefore !== tx.balanceAfter
                        ? `${money.format(tx.balanceBefore)} → ${money.format(tx.balanceAfter)} ₫`
                        : tx.pointsBefore !== tx.pointsAfter
                          ? `${tx.pointsBefore} → ${tx.pointsAfter} điểm`
                          : '—'}
                    </td>
                    <td>
                      <span className={`tag ${tx.ok ? 'ok' : 'bad'}`}>{tx.statusWord}</span>
                    </td>
                    <td className="mono">{tx.durationMs}ms</td>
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
                <span className="eyebrow">CHI TIẾT LOG #{activeTx.id}</span>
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
                <small>Điểm thưởng (Trước → Sau)</small>
                <b className="mono">
                  {activeTx.pointsBefore} → {activeTx.pointsAfter} điểm
                </b>
              </div>
              <div>
                <small>Vai trò & Lệnh chính</small>
                <b className="mono">
                  {activeTx.role} · {activeTx.ins}
                </b>
              </div>
              <div>
                <small>Card ID</small>
                <b className="mono">{activeTx.cardId.slice(0, 16)}…</b>
              </div>
            </div>

            <div>
              <small style={{ color: '#94a3b8', display: 'block', marginBottom: 8, fontWeight: 600 }}>
                Chuỗi khung APDU thực tế đã trao đổi với SalonApplet:
              </small>
              <div className="apdu-steps">
                {activeTx.apdus.map((step, idx) => (
                  <div key={`${activeTx.id}-step-${idx}`} className="apdu-step mono">
                    <span style={{ color: '#64748b' }}>#{idx + 1}</span>
                    <span style={{ color: '#7dd3fc', fontWeight: 600 }}>{step.ins}</span>
                    <span style={{ color: '#f1f5f9' }}>{step.name}</span>
                    <span className="hide-sm" style={{ color: '#94a3b8' }}>
                      TX {step.txBytes}B → RX {step.rxBytes}B
                    </span>
                    <span style={{ color: step.sw === '9000' ? '#6ee7b7' : '#fda4af', fontWeight: 600 }}>
                      SW {step.sw}
                    </span>
                    <span className="hide-sm" style={{ color: '#94a3b8', textAlign: 'right' }}>
                      {step.durationMs}ms
                    </span>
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

/* ==================== SHARED COMPONENTS ==================== */
type MetricProps = {
  label: string;
  value: string;
  icon: React.ReactNode;
  tone: 'green' | 'purple' | 'blue' | 'amber' | 'red';
};

function Metric({ label, value, icon, tone }: MetricProps) {
  return (
    <div className={`metric ${tone}`}>
      <div className="metric-icon">{icon}</div>
      <div className="metric-body">
        <small>{label}</small>
        <strong title={value}>{value}</strong>
      </div>
    </div>
  );
}

createRoot(document.getElementById('root')!).render(<App />);
