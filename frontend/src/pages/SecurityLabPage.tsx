import { useState } from 'react';
import {
  AlertTriangle,
  Lock,
  Radio,
  Repeat,
  ShieldAlert,
  ShieldCheck,
  Unlock,
  WifiOff,
} from 'lucide-react';
import { api } from '../api';
import { VirtualCard } from '../components/VirtualCard';
import { CardState, money, SecurityLabResult, SessionInfo } from '../types';

type Props = {
  session: SessionInfo;
  card: CardState | null;
  cards: CardState[];
  tapping: boolean;
  photoVersion: number;
  onSelectCard: (cardId: string) => void;
  onTap: () => void;
  onRefresh: () => Promise<void>;
  onToast: (tone: 'ok' | 'err' | 'info', msg: string) => void;
};

export function SecurityLabPage({
  session,
  card,
  cards,
  tapping,
  photoVersion,
  onSelectCard,
  onTap,
  onRefresh,
  onToast,
}: Props) {
  const [busy, setBusy] = useState(false);
  const [results, setResults] = useState<Record<string, SecurityLabResult>>({});
  const [dropAmount, setDropAmount] = useState('10000');

  const runLab = async (key: string, path: string, body?: unknown) => {
    if (!card) return;
    setBusy(true);
    try {
      const res = await api<SecurityLabResult>(path, 'POST', { cardId: card.cardId, ...(body as object) });
      setResults((prev) => ({ ...prev, [key]: res }));
      onToast(res.passed ? 'ok' : 'info', res.message);
      await onRefresh();
    } catch (e) {
      onToast('err', e instanceof Error ? e.message : 'Thử nghiệm thất bại');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="stack">
      <section className="panel" style={{ padding: '14px 16px' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
          <span className="eyebrow">CHỌN THẺ ĐỂ KIỂM THỬ TẤN CÔNG & QUẸT NFC</span>
          <span className="tag role">Mọi kịch bản chạy trực tiếp trên SalonApplet</span>
        </div>
        <div className="card-deck">
          {cards.map((c) => (
            <button
              key={c.cardId}
              type="button"
              className={`deck-chip ${card?.cardId === c.cardId ? 'active' : ''} ${c.revoked ? 'revoked' : ''}`}
              onClick={() => onSelectCard(c.cardId)}
            >
              <span className={`dot ${c.revoked || c.pinLocked ? 'bad' : ''}`} />
              <span>{c.name}</span>
              <span className="mono">{money.format(c.balance)}₫</span>
            </button>
          ))}
        </div>
      </section>

      <div className="pos-grid">
        <div className="stack">
          <section className="card-stage">
            <VirtualCard card={card} tapping={tapping} photoVersion={photoVersion} onTap={onTap} />
            <div className="reader-pad">
              <div className="reader-led">
                <span className={`dot ${card?.hasPendingTx ? 'warn' : card?.pinLocked ? 'bad' : ''}`} />
                <span>
                  {card?.hasPendingTx
                    ? `Có giao dịch chờ .pending (${money.format(card.pendingAmount)} ₫)`
                    : card?.pinLocked
                      ? 'Thẻ đang khóa PIN (SW 6983)'
                      : 'Thẻ sẵn sàng kiểm thử'}
                </span>
              </div>
              <button type="button" className="btn btn-primary btn-sm" onClick={onTap}>
                <Radio size={14} /> Test Quẹt NFC
              </button>
            </div>
          </section>
        </div>

        <div className="lab-grid">
          {/* 1. Replay Attack */}
          <div className="lab-card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span className="eyebrow">COUNTER ANTI-REPLAY</span>
              <ShieldAlert size={18} color="#f59e0b" />
            </div>
            <h4>1. Mô phỏng Replay Attack</h4>
            <p>
              Bắt lại 1 khung APDU hợp lệ đã mã hóa rồi phát lại nguyên vẹn xuống thẻ. Applet kiểm tra bộ đếm
              4-byte tăng dần và phải từ chối với <strong className="mono">SW 6982</strong>.
            </p>
            {results.replay && (
              <div className={`lab-result ${results.replay.passed ? 'pass' : 'warn'}`}>
                <strong>{results.replay.statusWord}:</strong> {results.replay.message}
              </div>
            )}
            <button
              type="button"
              className="btn btn-amber"
              style={{ marginTop: 'auto' }}
              disabled={busy || !card || card.revoked}
              onClick={() => void runLab('replay', '/api/lab/replay')}
            >
              Chạy thử Replay Attack
            </button>
          </div>

          {/* 2. Tamper / MITM Attack */}
          <div className="lab-card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span className="eyebrow">AES-CMAC INTEGRITY</span>
              <AlertTriangle size={18} color="#f43f5e" />
            </div>
            <h4>2. Mô phỏng Sửa gói APDU (MITM)</h4>
            <p>
              Đảo đúng 1 bit trong bản mã ciphertext của khung APDU đang truyền. Applet kiểm tra MAC trước khi
              giải mã và phải chặn ngay với <strong className="mono">SW 6982</strong>.
            </p>
            {results.tamper && (
              <div className={`lab-result ${results.tamper.passed ? 'pass' : 'warn'}`}>
                <strong>{results.tamper.statusWord}:</strong> {results.tamper.message}
              </div>
            )}
            <button
              type="button"
              className="btn btn-danger"
              style={{ marginTop: 'auto' }}
              disabled={busy || !card || card.revoked}
              onClick={() => void runLab('tamper', '/api/lab/tamper')}
            >
              Chạy thử Tamper Attack
            </button>
          </div>

          {/* 3. Network Drop + WalletJournal Retry / Reconcile */}
          <div className="lab-card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span className="eyebrow">WALLET JOURNAL · IDEMPOTENCY</span>
              <WifiOff size={18} color="#38bdf8" />
            </div>
            <h4>3. Giả lập Đứt mạng & Đối soát (.pending)</h4>
            <p>
              Gửi thanh toán <span className="mono">0x32</span> qua <code>WalletJournal</code> rồi đánh rơi phản hồi
              sau khi thẻ đã trừ tiền. Sau đó thử <strong>Retry</strong> (không trừ lần 2) hoặc{' '}
              <strong>Admin Reconcile</strong> (không cần PIN khách).
            </p>
            {!card?.hasPendingTx ? (
              <div style={{ display: 'flex', gap: 8 }}>
                <input
                  style={{
                    width: 110,
                    padding: '8px 10px',
                    borderRadius: 8,
                    border: '1px solid #22334f',
                    background: '#0a1222',
                    color: '#fff',
                  }}
                  inputMode="numeric"
                  value={dropAmount}
                  onChange={(e) => setDropAmount(e.target.value)}
                />
                <button
                  type="button"
                  className="btn btn-blue"
                  style={{ flex: 1 }}
                  disabled={busy || !card || card.revoked || card.pinLocked}
                  onClick={() => void runLab('drop', '/api/lab/network-drop', { amount: Number(dropAmount) || 10000 })}
                >
                  <WifiOff size={15} /> Giả lập rớt mạng
                </button>
              </div>
            ) : (
              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  disabled={busy}
                  onClick={() => void runLab('drop', '/api/lab/retry')}
                >
                  <Repeat size={14} /> Retry (có PIN)
                </button>
                <button
                  type="button"
                  className="btn btn-purple btn-sm"
                  disabled={busy || session.role !== 'ADMIN'}
                  title={session.role !== 'ADMIN' ? 'Cần đăng nhập tài khoản ADMIN để đối soát' : undefined}
                  onClick={() => void runLab('drop', '/api/lab/reconcile')}
                >
                  <ShieldCheck size={14} /> Admin Reconcile (không PIN)
                </button>
              </div>
            )}
            {results.drop && (
              <div className={`lab-result ${results.drop.passed ? 'pass' : 'warn'}`}>
                <strong>{results.drop.statusWord}:</strong> {results.drop.message}
              </div>
            )}
          </div>

          {/* 4. PIN Bruteforce Lock + Admin Unblock */}
          <div className="lab-card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span className="eyebrow">OWNERPIN 3-TRIES LOCK</span>
              <Lock size={18} color="#a78bfa" />
            </div>
            <h4>4. Khóa PIN (3 lần sai) & Admin Mở khóa</h4>
            <p>
              Giả lập nhập sai PIN 3 lần liên tiếp (<span className="mono">63C2 → 63C1 → 6983</span>). Khi khóa,
              mọi lệnh giao dịch bị chặn nhưng Admin vẫn mở khóa <span className="mono">0x14</span> giữ nguyên tiền &
              điểm.
            </p>
            <div style={{ display: 'flex', gap: 8, marginTop: 'auto', flexWrap: 'wrap' }}>
              <button
                type="button"
                className="btn btn-danger btn-sm"
                disabled={busy || !card || card.revoked || card.pinLocked}
                onClick={async () => {
                  if (!card) return;
                  setBusy(true);
                  try {
                    await api('/api/admin/lock-pin', 'POST', { cardId: card.cardId });
                    onToast('ok', 'Đã khóa PIN sau 3 lần nhập sai (SW 6983).');
                    await onRefresh();
                  } catch (e) {
                    onToast('err', e instanceof Error ? e.message : 'Lỗi khóa PIN');
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                <Lock size={14} /> Nhập sai 3 lần
              </button>
              <button
                type="button"
                className="btn btn-primary btn-sm"
                disabled={busy || !card || !card.pinLocked || session.role !== 'ADMIN'}
                title={session.role !== 'ADMIN' ? 'Chỉ ADMIN mới có quyền mở khóa PIN 0x14' : undefined}
                onClick={async () => {
                  if (!card) return;
                  setBusy(true);
                  try {
                    await api('/api/admin/unblock-pin', 'POST', { cardId: card.cardId });
                    onToast('ok', 'Admin mở khóa PIN 0x14 thành công, số dư & điểm giữ nguyên!');
                    await onRefresh();
                  } catch (e) {
                    onToast('err', e instanceof Error ? e.message : 'Lỗi mở khóa PIN');
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                <Unlock size={14} /> Admin Mở khóa (0x14)
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
