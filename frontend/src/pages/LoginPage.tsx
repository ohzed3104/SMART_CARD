import { useEffect, useState } from 'react';
import { CreditCard, KeyRound, ShieldCheck, UserCheck } from 'lucide-react';
import { api } from '../api';
import { DemoAccount, SessionInfo } from '../types';

type Props = {
  onLogin: (session: SessionInfo) => void;
};

export function LoginPage({ onLogin }: Props) {
  const [accounts, setAccounts] = useState<DemoAccount[]>([]);
  const [username, setUsername] = useState('staff01');
  const [password, setPassword] = useState('1234');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    api<{ accounts: DemoAccount[] }>('/api/auth/accounts')
      .then((res) => setAccounts(res.accounts || []))
      .catch(() => {
        setAccounts([
          { username: 'staff01', fullName: 'Thu ngân Lan (Quầy 1)', role: 'STAFF', demoPassword: '1234' },
          { username: 'staff02', fullName: 'Thu ngân Minh (Quầy 2)', role: 'STAFF', demoPassword: '1234' },
          { username: 'admin', fullName: 'Quản trị viên Salon', role: 'ADMIN', demoPassword: 'admin123' },
        ]);
      });
  }, []);

  const submitLogin = async (u: string, p: string) => {
    setLoading(true);
    setError('');
    try {
      const session = await api<SessionInfo>('/api/auth/login', 'POST', { username: u, password: p });
      onLogin(session);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Đăng nhập thất bại');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="login-shell">
      <div className="login-card">
        <div className="login-hero">
          <div className="brand" style={{ padding: 0 }}>
            <div className="logo">
              <CreditCard size={20} />
            </div>
            <div>
              <b>Salon Smart Card</b>
              <small>Java Card Virtual Ecosystem</small>
            </div>
          </div>
          <h1>Hệ thống thẻ thành viên trả trước chạy trên SalonApplet thật</h1>
          <p>
            Tách biệt hoàn toàn không gian <strong>Nhân viên Quầy POS</strong> (nạp tiền có mã xác nhận chống nhầm lẫn,
            thanh toán tích điểm, quẹt thẻ NFC) và <strong>Quản trị viên Admin</strong> (phát hành/cấp lại đa thẻ,
            upload ảnh hồ sơ, mở khóa PIN, đối soát thu tiền theo từng nhân viên).
          </p>
          <div className="login-badges">
            <span className="tag ok">jCardSim SalonApplet</span>
            <span className="tag role">AES-128 CBC + CMAC</span>
            <span className="tag purple">RBAC STAFF / ADMIN</span>
            <span className="tag amber">Anti-Mistake Top-Up</span>
          </div>
        </div>

        <div className="login-form-col">
          <div>
            <span className="eyebrow">CHỌN PHÂN HỆ DEMO NHANH</span>
            <h2 style={{ color: '#fff', marginTop: 4, fontSize: 20 }}>Đăng nhập hệ thống</h2>
          </div>

          <div className="quick-accounts">
            {accounts.map((acc) => (
              <button
                key={acc.username}
                type="button"
                className="account-pill"
                disabled={loading}
                onClick={() => void submitLogin(acc.username, acc.demoPassword)}
              >
                <div>
                  <b>{acc.fullName}</b>
                  <small className="mono">
                    {acc.username} / {acc.demoPassword}
                  </small>
                </div>
                <span className={`tag ${acc.role === 'ADMIN' ? 'purple' : 'ok'}`}>
                  {acc.role === 'ADMIN' ? <ShieldCheck size={12} /> : <UserCheck size={12} />}
                  {acc.role}
                </span>
              </button>
            ))}
          </div>

          <form
            className="form-grid"
            style={{ borderTop: '1px solid #22334f', paddingTop: 14 }}
            onSubmit={(e) => {
              e.preventDefault();
              void submitLogin(username, password);
            }}
          >
            <div className="field">
              <label htmlFor="login-user">Tên đăng nhập</label>
              <input
                id="login-user"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                autoComplete="username"
              />
            </div>
            <div className="field">
              <label htmlFor="login-pass">Mật khẩu</label>
              <input
                id="login-pass"
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="current-password"
              />
            </div>
            {error && <div className="inline-err">{error}</div>}
            <button type="submit" className="btn btn-primary" disabled={loading}>
              <KeyRound size={15} /> {loading ? 'Đang xác thực…' : 'Đăng nhập'}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
