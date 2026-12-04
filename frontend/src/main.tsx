import { useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import {
  AlertTriangle,
  CheckCircle2,
  CreditCard,
  FlaskConical,
  Lock,
  LogOut,
  ShieldCheck,
  Terminal,
  Wallet,
  Wifi,
} from 'lucide-react';
import { api, API_HOST, NetworkError, setAuthToken } from './api';
import { AdminPortalPage } from './pages/AdminPortalPage';
import { AuditLogPage } from './pages/AuditLogPage';
import { LoginPage } from './pages/LoginPage';
import { SecurityLabPage } from './pages/SecurityLabPage';
import { StaffPosPage } from './pages/StaffPosPage';
import { money, OverviewPayload, PortalTab, SessionInfo, ToastItem } from './types';
import { playNfcBeep } from './utils/sound';
import './style.css';

function App() {
  const [session, setSession] = useState<SessionInfo | null>(null);
  const [tab, setTab] = useState<PortalTab>('pos');
  const [overview, setOverview] = useState<OverviewPayload | null>(null);
  const [selectedCardId, setSelectedCardId] = useState<string>('');
  const [online, setOnline] = useState(true);
  const [tapping, setTapping] = useState(false);
  const [soundOn, setSoundOn] = useState(true);
  const [photoVersion, setPhotoVersion] = useState(1);
  const [selectedLogId, setSelectedLogId] = useState<number | null>(null);
  const [toasts, setToasts] = useState<ToastItem[]>([]);

  const toastSeq = useRef(1);
  const tapTimer = useRef<number | null>(null);

  const pushToast = useCallback((tone: 'ok' | 'err' | 'info', message: string) => {
    const id = toastSeq.current++;
    setToasts((prev) => [{ id, tone, message }, ...prev].slice(0, 4));
    window.setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 4500);
  }, []);

  const dismissToast = (id: number) => setToasts((prev) => prev.filter((t) => t.id !== id));

  const fetchOverview = useCallback(
    async (cardIdOverride?: string) => {
      const target = cardIdOverride ?? selectedCardId;
      const query = target ? `?cardId=${encodeURIComponent(target)}` : '';
      try {
        const data = await api<OverviewPayload>(`/api/database/overview${query}`);
        setOverview(data);
        setOnline(true);
        if (!target && data.card?.cardId) {
          setSelectedCardId(data.card.cardId);
        }
      } catch (e) {
        if (e instanceof NetworkError) setOnline(false);
        throw e;
      }
    },
    [selectedCardId]
  );

  const handleLogin = (nextSession: SessionInfo) => {
    setAuthToken(nextSession.token);
    setSession(nextSession);
    setTab(nextSession.role === 'ADMIN' ? 'admin' : 'pos');
    pushToast('ok', `Xin chào ${nextSession.fullName} (${nextSession.role})`);
  };

  const handleLogout = async () => {
    await api('/api/auth/logout', 'POST').catch(() => {});
    setAuthToken('');
    setSession(null);
    setOverview(null);
  };

  useEffect(() => {
    if (!session) return;
    fetchOverview().catch((e) => {
      pushToast('err', e instanceof Error ? e.message : 'Không tải được dữ liệu thẻ');
    });
    return () => {
      if (tapTimer.current) window.clearTimeout(tapTimer.current);
    };
  }, [session, fetchOverview, pushToast]);

  const handleSelectCard = (cardId: string) => {
    setSelectedCardId(cardId);
    void fetchOverview(cardId);
  };

  const handleTapCard = async () => {
    if (tapping) return;
    setTapping(true);
    const t0 = performance.now();
    try {
      const tapped = await api<OverviewPayload['card']>('/api/card/tap', 'POST', {
        cardId: selectedCardId || overview?.card.cardId,
      });
      playNfcBeep('ok', soundOn);
      const ms = Math.max(1, Math.round(performance.now() - t0));
      pushToast(
        'info',
        `Quẹt thẻ NFC (${ms}ms) · ${tapped.name} · Số dư ${money.format(tapped.balance)} ₫ · ${tapped.points} điểm`
      );
      await fetchOverview(tapped.cardId);
    } catch (e) {
      playNfcBeep('err', soundOn);
      if (e instanceof NetworkError) setOnline(false);
      pushToast('err', e instanceof Error ? e.message : 'Đọc thẻ NFC thất bại');
    } finally {
      if (tapTimer.current) window.clearTimeout(tapTimer.current);
      tapTimer.current = window.setTimeout(() => setTapping(false), 680);
    }
  };

  const openLogDetail = (id: number) => {
    setSelectedLogId(id);
    setTab('audit');
  };

  if (!session) {
    return (
      <>
        <ToastStack toasts={toasts} onDismiss={dismissToast} />
        <LoginPage onLogin={handleLogin} />
      </>
    );
  }

  const isAdmin = session.role === 'ADMIN';
  const activeCard = overview?.card ?? null;
  const allCards = overview?.cards ?? [];

  return (
    <div className="shell">
      <ToastStack toasts={toasts} onDismiss={dismissToast} />

      <aside>
        <div className="brand">
          <div className="logo">
            <CreditCard size={20} />
          </div>
          <div>
            <b>Salon Card</b>
            <small>Virtual Java Card Suite</small>
          </div>
        </div>

        <div className="user-chip">
          <div>
            <b>{session.fullName}</b>
            <small className="mono">
              {session.username} · {session.role}
            </small>
          </div>
          <button
            type="button"
            className="btn btn-ghost btn-sm"
            onClick={() => void handleLogout()}
            title="Đăng xuất / Đổi vai trò"
          >
            <LogOut size={14} />
          </button>
        </div>

        <nav aria-label="Phân hệ chính">
          <button
            type="button"
            className={`nav-item ${tab === 'pos' ? 'active' : ''}`}
            onClick={() => setTab('pos')}
          >
            <Wallet size={17} />
            <span>Cổng Nhân viên POS</span>
          </button>

          <button
            type="button"
            className={`nav-item ${tab === 'admin' ? 'active' : ''}`}
            disabled={!isAdmin}
            title={!isAdmin ? 'Chỉ tài khoản Quản trị viên (ADMIN) mới được truy cập' : undefined}
            onClick={() => setTab('admin')}
          >
            {isAdmin ? <ShieldCheck size={17} /> : <Lock size={17} />}
            <span>Cổng Quản trị Admin</span>
            {!isAdmin && <span className="nav-badge">ADMIN</span>}
          </button>

          <button
            type="button"
            className={`nav-item ${tab === 'lab' ? 'active' : ''}`}
            onClick={() => setTab('lab')}
          >
            <FlaskConical size={17} />
            <span>Phòng Lab Bảo mật</span>
          </button>

          <button
            type="button"
            className={`nav-item ${tab === 'audit' ? 'active' : ''}`}
            onClick={() => setTab('audit')}
          >
            <Terminal size={17} />
            <span>Sổ Audit & APDU</span>
            <span className="nav-badge">{overview?.transactions.length ?? 0}</span>
          </button>
        </nav>

        <div className="side-card">
          <div className={`side-status ${online ? '' : 'offline'}`}>
            <span className={`dot ${online ? '' : 'bad'}`} />
            {online ? 'jCardSim Online' : 'Backend Offline'}
          </div>
          <small className="mono">{API_HOST}</small>
          <small>{overview?.source || 'Đang kết nối…'}</small>
        </div>
      </aside>

      <main>
        <header className="page-header">
          <div>
            <span className="eyebrow">
              {tab === 'pos'
                ? 'PORTAL 1 · STAFF POS'
                : tab === 'admin'
                  ? 'PORTAL 2 · ADMIN MANAGEMENT'
                  : tab === 'lab'
                    ? 'PORTAL 3 · NFC & SECURITY LAB'
                    : 'PORTAL 4 · AUDIT & APDU TRACE'}
            </span>
            <h1>
              {tab === 'pos'
                ? 'Quầy giao dịch nhân viên (POS)'
                : tab === 'admin'
                  ? 'Trung tâm quản trị & đối soát Admin'
                  : tab === 'lab'
                    ? 'Phòng Lab Quẹt thẻ NFC & Tấn công Bảo mật'
                    : 'Nhật ký Audit & Trình soi APDU Hex'}
            </h1>
            <p>
              {tab === 'pos'
                ? 'Nạp tiền có mã xác nhận chống nhầm lẫn, thanh toán dịch vụ Salon tích điểm, đổi điểm và PIN Pad ảo.'
                : tab === 'admin'
                  ? 'Quản lý đa thẻ ảo, phát hành/cấp lại thẻ, upload ảnh khách hàng, mở khóa PIN và đối soát thu tiền nhân viên.'
                  : tab === 'lab'
                    ? 'Biểu diễn trực tiếp phòng thủ Replay Attack, Tamper/MITM, đứt mạng .pending và khóa PIN 3 lần sai.'
                    : 'Theo dõi toàn bộ lịch sử thao tác, mã phiếu nạp tiền và từng khung lệnh APDU truyền xuống SalonApplet.'}
            </p>
          </div>
          <div className="header-actions">
            <button type="button" className="btn btn-ghost btn-sm" onClick={() => void handleLogout()}>
              <LogOut size={14} /> Đổi vai trò ({session.role})
            </button>
          </div>
        </header>

        {tab === 'pos' && (
          <StaffPosPage
            card={activeCard}
            cards={allCards}
            services={overview?.services ?? []}
            posMenu={overview?.posMenu ?? []}
            transactions={overview?.transactions ?? []}
            tapping={tapping}
            submitting={false}
            soundOn={soundOn}
            photoVersion={photoVersion}
            onToggleSound={() => setSoundOn((s) => !s)}
            onSelectCard={handleSelectCard}
            onTap={() => void handleTapCard()}
            onRefresh={() => fetchOverview()}
            onToast={pushToast}
            onOpenLog={openLogDetail}
          />
        )}

        {tab === 'admin' && isAdmin && (
          <AdminPortalPage
            card={activeCard}
            cards={allCards}
            stats={overview?.stats ?? null}
            transactions={overview?.transactions ?? []}
            postgresConnected={Boolean(overview?.postgresConnected)}
            mirrorSource={overview?.source || 'In-Memory'}
            photoVersion={photoVersion}
            onSelectCard={handleSelectCard}
            onPhotoUpdated={() => setPhotoVersion((v) => v + 1)}
            onRefresh={() => fetchOverview()}
            onToast={pushToast}
          />
        )}

        {tab === 'lab' && (
          <SecurityLabPage
            session={session}
            card={activeCard}
            cards={allCards}
            tapping={tapping}
            photoVersion={photoVersion}
            onSelectCard={handleSelectCard}
            onTap={() => void handleTapCard()}
            onRefresh={() => fetchOverview()}
            onToast={pushToast}
          />
        )}

        {tab === 'audit' && (
          <AuditLogPage
            online={online}
            source={overview?.source || 'In-Memory'}
            transactions={overview?.transactions ?? []}
            selectedLogId={selectedLogId}
            onSelectLog={setSelectedLogId}
            onRefresh={() => {
              fetchOverview()
                .then(() => pushToast('info', 'Đã làm mới sổ Audit & APDU.'))
                .catch(() => pushToast('err', 'Không thể làm mới dữ liệu.'));
            }}
          />
        )}
      </main>
    </div>
  );
}

function ToastStack({ toasts, onDismiss }: { toasts: ToastItem[]; onDismiss: (id: number) => void }) {
  return (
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
          <button type="button" className="toast-close" onClick={() => onDismiss(t.id)} aria-label="Đóng">
            ✕
          </button>
        </div>
      ))}
    </div>
  );
}

createRoot(document.getElementById('root')!).render(<App />);
