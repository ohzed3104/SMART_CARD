import { useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import {
  AlertTriangle,
  CheckCircle2,
  CreditCard,
  LayoutDashboard,
  LogOut,
  Receipt,
  ShieldCheck,
  Users,
  Wallet,
  Wifi,
} from 'lucide-react';
import { api, NetworkError, setAuthToken } from './api';
import { AdminCustomersPage } from './pages/AdminCustomersPage';
import { AdminDashboardPage } from './pages/AdminDashboardPage';
import { AdminReconcilePage } from './pages/AdminReconcilePage';
import { AdminTechnicalPage } from './pages/AdminTechnicalPage';
import { LoginPage } from './pages/LoginPage';
import { StaffPosPage } from './pages/StaffPosPage';
import {
  AdminOverviewPayload,
  AdminTab,
  money,
  SessionInfo,
  StaffOverviewPayload,
  StaffTab,
  ToastItem,
} from './types';
import { playNfcBeep } from './utils/sound';
import './style.css';

function App() {
  const [session, setSession] = useState<SessionInfo | null>(null);
  const [staffTab, setStaffTab] = useState<StaffTab>('pos');
  const [adminTab, setAdminTab] = useState<AdminTab>('dashboard');
  const [staffData, setStaffData] = useState<StaffOverviewPayload | null>(null);
  const [adminData, setAdminData] = useState<AdminOverviewPayload | null>(null);
  const [selectedCardId, setSelectedCardId] = useState('');
  const [online, setOnline] = useState(true);
  const [tapping, setTapping] = useState(false);
  const [soundOn, setSoundOn] = useState(true);
  const [photoVersion, setPhotoVersion] = useState(1);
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

  const fetchData = useCallback(
    async (cardIdOverride?: string, activeSession?: SessionInfo | null) => {
      const s = activeSession ?? session;
      if (!s) return;
      const target = cardIdOverride ?? selectedCardId;
      const q = target ? `?cardId=${encodeURIComponent(target)}` : '';
      try {
        if (s.role === 'ADMIN') {
          const data = await api<AdminOverviewPayload>(`/api/admin/overview${q}`);
          setAdminData(data);
          setOnline(true);
          if (!target && data.card?.cardId) setSelectedCardId(data.card.cardId);
        } else {
          const data = await api<StaffOverviewPayload>(`/api/staff/overview${q}`);
          setStaffData(data);
          setOnline(true);
          if (!target && data.card?.cardId) setSelectedCardId(data.card.cardId);
        }
      } catch (e) {
        if (e instanceof NetworkError) setOnline(false);
        throw e;
      }
    },
    [session, selectedCardId]
  );

  const handleLogin = (nextSession: SessionInfo) => {
    setAuthToken(nextSession.token);
    setSession(nextSession);
    setStaffData(null);
    setAdminData(null);
    setStaffTab('pos');
    setAdminTab('dashboard');
    pushToast('ok', `Xin chào ${nextSession.fullName}!`);
  };

  const handleLogout = async () => {
    await api('/api/auth/logout', 'POST').catch(() => {});
    setAuthToken('');
    setSession(null);
    setStaffData(null);
    setAdminData(null);
  };

  useEffect(() => {
    if (!session) return;
    fetchData(undefined, session).catch((e) => {
      pushToast('err', e instanceof Error ? e.message : 'Không tải được dữ liệu');
    });
    const syncTimer = window.setInterval(() => {
      void fetchData(undefined, session).catch(() => {});
    }, 5000);
    return () => {
      window.clearInterval(syncTimer);
      if (tapTimer.current) window.clearTimeout(tapTimer.current);
    };
  }, [session, fetchData, pushToast]);

  const handleSelectCard = (cardId: string) => {
    setSelectedCardId(cardId);
    void fetchData(cardId);
  };

  const handleTapCard = async () => {
    if (tapping) return;
    setTapping(true);
    try {
      const tapped = await api<StaffOverviewPayload['card']>('/api/card/tap', 'POST', {
        cardId: selectedCardId || staffData?.card.cardId || adminData?.card.cardId,
      });
      playNfcBeep('ok', soundOn);
      pushToast('info', `Đã quẹt thẻ ${tapped.name} · Số dư ${money.format(tapped.balance)} ₫ · ${tapped.points} điểm`);
      await fetchData(tapped.cardId);
    } catch (e) {
      playNfcBeep('err', soundOn);
      if (e instanceof NetworkError) setOnline(false);
      pushToast('err', e instanceof Error ? e.message : 'Không đọc được thẻ');
    } finally {
      if (tapTimer.current) window.clearTimeout(tapTimer.current);
      tapTimer.current = window.setTimeout(() => setTapping(false), 650);
    }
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
  const lostCount = (adminData?.cards ?? []).filter((c) => c.reportedLost && !c.revoked).length;

  return (
    <div className="shell">
      <ToastStack toasts={toasts} onDismiss={dismissToast} />

      <aside>
        <div className="brand">
          <img src="/logo.jpg" alt="Rosé Salon" className="brand-logo-img" />
          <div>
            <b>Rosé Salon</b>
            <small>{isAdmin ? 'Cổng Quản trị' : 'Quầy Thu ngân'}</small>
          </div>
        </div>

        <div className="user-chip">
          <div>
            <b>{session.fullName}</b>
            <small>{isAdmin ? 'Quản trị viên' : 'Nhân viên thu ngân'}</small>
          </div>
          <button
            type="button"
            className="btn btn-ghost btn-sm"
            onClick={() => void handleLogout()}
            title="Đăng xuất"
          >
            <LogOut size={14} />
          </button>
        </div>

        {/* STAFF ONLY SEES 2 CASHIER ITEMS — ZERO ADMIN / ZERO LOG / ZERO DEMO */}
        {!isAdmin ? (
          <nav aria-label="Menu thu ngân">
            <span className="nav-section">Bán hàng</span>
            <button
              type="button"
              className={`nav-item ${staffTab === 'pos' ? 'active' : ''}`}
              onClick={() => setStaffTab('pos')}
            >
              <Wallet size={17} />
              <span>Quầy thu ngân</span>
            </button>
            <button
              type="button"
              className={`nav-item ${staffTab === 'shift' ? 'active' : ''}`}
              onClick={() => setStaffTab('shift')}
            >
              <Receipt size={17} />
              <span>Lịch sử ca làm việc</span>
            </button>
          </nav>
        ) : (
          /* ADMIN SEES 4 CLEAN SEPARATED SECTIONS */
          <nav aria-label="Menu quản trị">
            <span className="nav-section">Quản lý Salon</span>
            <button
              type="button"
              className={`nav-item ${adminTab === 'dashboard' ? 'active' : ''}`}
              onClick={() => setAdminTab('dashboard')}
            >
              <LayoutDashboard size={17} />
              <span>Tổng quan</span>
            </button>
            <button
              type="button"
              className={`nav-item ${adminTab === 'customers' ? 'active' : ''}`}
              onClick={() => setAdminTab('customers')}
            >
              <Users size={17} />
              <span>Khách hàng &amp; Thẻ</span>
              {lostCount > 0 && <span className="nav-badge">{lostCount}</span>}
            </button>
            <button
              type="button"
              className={`nav-item ${adminTab === 'reconcile' ? 'active' : ''}`}
              onClick={() => setAdminTab('reconcile')}
            >
              <CreditCard size={17} />
              <span>Đối soát &amp; SePay</span>
            </button>

            <span className="nav-section" style={{ marginTop: 10 }}>
              Hệ thống
            </span>
            <button
              type="button"
              className={`nav-item ${adminTab === 'technical' ? 'active' : ''}`}
              onClick={() => setAdminTab('technical')}
            >
              <ShieldCheck size={17} />
              <span>Kỹ thuật &amp; Bảo mật</span>
            </button>
          </nav>
        )}

        <div className="side-foot">
          <span className={`dot ${online ? '' : 'bad'}`} />
          <span>{online ? 'Đầu đọc thẻ sẵn sàng' : 'Mất kết nối máy chủ'}</span>
        </div>
      </aside>

      <main>
        <header className="page-header">
          <div>
            <h1>
              {!isAdmin
                ? staffTab === 'pos'
                  ? 'Quầy thu ngân'
                  : 'Lịch sử ca làm việc'
                : adminTab === 'dashboard'
                  ? 'Tổng quan hoạt động Salon'
                  : adminTab === 'customers'
                    ? 'Khách hàng & Thẻ thành viên'
                    : adminTab === 'reconcile'
                      ? 'Đối soát thu ngân & SePay'
                      : 'Kỹ thuật thẻ & Kiểm thử bảo mật'}
            </h1>
            <p>
              {!isAdmin
                ? staffTab === 'pos'
                  ? 'Quẹt thẻ thành viên, thanh toán hóa đơn dịch vụ, nạp tiền và đổi quà cho khách.'
                  : 'Theo dõi các hóa đơn và phiếu nạp bạn đã thực hiện trong ca.'
                : adminTab === 'dashboard'
                  ? 'Theo dõi tổng số dư thẻ, doanh thu dịch vụ, thu ngân và lịch hẹn hôm nay.'
                  : adminTab === 'customers'
                    ? 'Quản lý danh sách thành viên, phát hành thẻ mới, nâng hạng và xử lý thẻ mất.'
                    : adminTab === 'reconcile'
                      ? 'Kiểm kê tiền nạp tại quầy theo từng thu ngân và theo dõi đơn nạp tự động SePay.'
                      : 'Kiểm tra chi tiết khung lệnh APDU, kết nối PostgreSQL và mô phỏng an toàn thẻ.'}
            </p>
          </div>
        </header>

        {!isAdmin && (
          <StaffPosPage
            activeTab={staffTab}
            card={staffData?.card ?? null}
            cards={staffData?.cards ?? []}
            services={staffData?.services ?? []}
            posMenu={staffData?.posMenu ?? []}
            bookings={staffData?.bookings ?? []}
            shiftTransactions={staffData?.shiftTransactions ?? []}
            tapping={tapping}
            soundOn={soundOn}
            photoVersion={photoVersion}
            onToggleSound={() => setSoundOn((s) => !s)}
            onSelectCard={handleSelectCard}
            onTap={() => void handleTapCard()}
            onRefresh={() => fetchData()}
            onToast={pushToast}
          />
        )}

        {isAdmin && adminTab === 'dashboard' && (
          <AdminDashboardPage
            stats={adminData?.stats ?? null}
            bookings={adminData?.bookings ?? []}
            transactions={adminData?.transactions ?? []}
            onGoCustomers={() => setAdminTab('customers')}
            onGoReconcile={() => setAdminTab('reconcile')}
          />
        )}

        {isAdmin && adminTab === 'customers' && (
          <AdminCustomersPage
            card={adminData?.card ?? null}
            cards={adminData?.cards ?? []}
            branches={adminData?.branches ?? []}
            photoVersion={photoVersion}
            onSelectCard={handleSelectCard}
            onPhotoUpdated={() => setPhotoVersion((v) => v + 1)}
            onRefresh={() => fetchData()}
            onToast={pushToast}
          />
        )}

        {isAdmin && adminTab === 'reconcile' && (
          <AdminReconcilePage
            stats={adminData?.stats ?? null}
            transactions={adminData?.transactions ?? []}
            sepayOrders={adminData?.sepayOrders ?? []}
            onRefresh={() => fetchData()}
            onToast={pushToast}
          />
        )}

        {isAdmin && adminTab === 'technical' && (
          <AdminTechnicalPage
            card={adminData?.card ?? null}
            cards={adminData?.cards ?? []}
            ports={adminData?.ports ?? []}
            transactions={adminData?.transactions ?? []}
            postgresConnected={Boolean(adminData?.postgresConnected)}
            mirrorSource={adminData?.source || 'In-Memory'}
            onSelectCard={handleSelectCard}
            onRefresh={() => fetchData()}
            onToast={pushToast}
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
            <CheckCircle2 size={17} color="#0f9d58" />
          ) : t.tone === 'err' ? (
            <AlertTriangle size={17} color="#dc2626" />
          ) : (
            <Wifi size={17} color="#d6336c" />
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
