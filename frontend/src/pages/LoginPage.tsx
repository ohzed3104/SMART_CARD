import { useState } from 'react';
import { KeyRound, Scissors } from 'lucide-react';
import { api } from '../api';
import { SessionInfo } from '../types';

type Props = {
  onLogin: (session: SessionInfo) => void;
};

export function LoginPage({ onLogin }: Props) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const submitLogin = async (u: string, p: string) => {
    setLoading(true);
    setError('');
    try {
      const session = await api<SessionInfo>('/api/auth/login', 'POST', { username: u, password: p });
      onLogin(session);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Đăng nhập không thành công');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="login-shell">
      <div className="login-card">
        <div className="login-hero">
          <div>
            <div style={{ display: 'inline-flex', alignItems: 'center', gap: 10 }}>
              <div
                style={{
                  width: 40,
                  height: 40,
                  borderRadius: 12,
                  background: 'rgba(255,255,255,0.22)',
                  display: 'grid',
                  placeItems: 'center',
                }}
              >
                <Scissors size={20} />
              </div>
              <span style={{ fontWeight: 600, letterSpacing: '0.04em' }}>ROSÉ HAIR SALON</span>
            </div>
            <h1>Chăm sóc mái tóc, nâng niu từng trải nghiệm</h1>
            <p>
              Hệ thống quản lý thẻ thành viên trả trước, thanh toán dịch vụ, tích điểm đổi quà và đặt lịch chăm sóc
              tóc dành cho đội ngũ thu ngân và quản lý Salon.
            </p>
          </div>
          <div className="login-hero-foot">
            Rosé Hair Salon · Hệ thống nội bộ dành cho Thu ngân &amp; Quản trị viên
          </div>
        </div>

        <div className="login-form-col">
          <div>
            <h2>Đăng nhập hệ thống</h2>
            <p className="login-sub">Nhập tài khoản nhân viên hoặc quản trị viên để bắt đầu ca làm việc.</p>
          </div>

          <form
            className="form-grid"
            onSubmit={(e) => {
              e.preventDefault();
              void submitLogin(username, password);
            }}
          >
            <div className="field">
              <label htmlFor="login-user">Tên đăng nhập</label>
              <input
                id="login-user"
                placeholder="VD: staff01 hoặc admin"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                autoComplete="username"
                required
              />
            </div>
            <div className="field">
              <label htmlFor="login-pass">Mật khẩu</label>
              <input
                id="login-pass"
                type="password"
                placeholder="Nhập mật khẩu"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="current-password"
                required
              />
            </div>
            {error && <div className="inline-err">{error}</div>}
            <button type="submit" className="btn btn-primary" disabled={loading}>
              <KeyRound size={15} /> {loading ? 'Đang đăng nhập…' : 'Đăng nhập'}
            </button>
          </form>

          <div className="quick-switch">
            <span className="quick-switch-label">Đăng nhập nhanh tài khoản nội bộ:</span>
            <div className="quick-row">
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                disabled={loading}
                onClick={() => void submitLogin('staff01', '1234')}
              >
                Thu ngân Lan
              </button>
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                disabled={loading}
                onClick={() => void submitLogin('staff02', '1234')}
              >
                Thu ngân Minh
              </button>
              <button
                type="button"
                className="btn btn-soft btn-sm"
                disabled={loading}
                onClick={() => void submitLogin('admin', 'admin123')}
              >
                Chủ Salon (Admin)
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
