import { useMemo, useState } from 'react';
import {
  AlertTriangle,
  Database,
  Lock,
  RefreshCw,
  Repeat,
  ShieldAlert,
  ShieldCheck,
  Terminal,
  Unlock,
  WifiOff,
} from 'lucide-react';
import { api } from '../api';
import { CardState, money, SecurityLabResult, TxRecord } from '../types';

type Props = {
  card: CardState | null;
  cards: CardState[];
  transactions: TxRecord[];
  postgresConnected: boolean;
  mirrorSource: string;
  onSelectCard: (cardId: string) => void;
  onRefresh: () => Promise<void>;
  onToast: (tone: 'ok' | 'err' | 'info', msg: string) => void;
};

export function AdminTechnicalPage({
  card,
  cards,
  transactions,
  postgresConnected,
  mirrorSource,
  onSelectCard,
  onRefresh,
  onToast,
}: Props) {
  const [subTab, setSubTab] = useState<'apdu' | 'security'>('apdu');
  const [query, setQuery] = useState('');
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [results, setResults] = useState<Record<string, SecurityLabResult>>({});

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return transactions.filter((t) => {
      if (!q) return true;
      return (
        t.description.toLowerCase().includes(q) ||
        t.ins.toLowerCase().includes(q) ||
        t.statusWord.toLowerCase().includes(q) ||
        t.customerName.toLowerCase().includes(q)
      );
    });
  }, [transactions, query]);

  const activeTx = filtered.find((t) => t.id === selectedId) || filtered[0] || null;

  const runLab = async (key: string, path: string, body?: unknown) => {
    if (!card) return;
    setBusy(true);
    try {
      const res = await api<SecurityLabResult>(path, 'POST', { cardId: card.cardId, ...(body as object) });
      setResults((prev) => ({ ...prev, [key]: res }));
      onToast('ok', res.message);
      await onRefresh();
    } catch (e) {
      onToast('err', e instanceof Error ? e.message : 'Kiểm thử thất bại');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="stack">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12 }}>
        <div className="sub-tabs" style={{ marginBottom: 0 }}>
          <button
            type="button"
            className={`sub-tab ${subTab === 'apdu' ? 'active' : ''}`}
            onClick={() => setSubTab('apdu')}
          >
            <Terminal size={14} style={{ verticalAlign: -2, marginRight: 6 }} />
            Nhật ký APDU &amp; CSDL
          </button>
          <button
            type="button"
            className={`sub-tab ${subTab === 'security' ? 'active' : ''}`}
            onClick={() => setSubTab('security')}
          >
            <ShieldCheck size={14} style={{ verticalAlign: -2, marginRight: 6 }} />
            Kiểm thử bảo mật thẻ
          </button>
        </div>

        <button
          type="button"
          className="btn btn-ghost btn-sm"
          disabled={busy}
          onClick={async () => {
            setBusy(true);
            try {
              await api('/api/admin/postgres/probe', 'POST');
              onToast('info', 'Đã kiểm tra lại kết nối PostgreSQL.');
              await onRefresh();
            } finally {
              setBusy(false);
            }
          }}
        >
          <Database size={14} /> {postgresConnected ? 'PostgreSQL: Đã kết nối' : mirrorSource}
        </button>
      </div>

      {subTab === 'apdu' && (
        <section className="panel">
          <div className="panel-head">
            <div>
              <h3>Trình kiểm tra khung lệnh APDU ({filtered.length} bản ghi)</h3>
              <p className="panel-sub">Bấm vào từng dòng để xem chi tiết từng gói tin APDU trao đổi với chip.</p>
            </div>
            <input
              className="search-input"
              style={{ maxWidth: 300 }}
              placeholder="Lọc theo lệnh 0x31, SW, tên khách…"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </div>

          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Thời gian</th>
                  <th>Vai trò</th>
                  <th>Khách hàng</th>
                  <th>Lệnh</th>
                  <th>Mô tả</th>
                  <th>SW</th>
                  <th>Độ trễ</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((tx) => (
                  <tr
                    key={tx.id}
                    className={`clickable ${activeTx?.id === tx.id ? 'selected' : ''}`}
                    onClick={() => setSelectedId(tx.id)}
                  >
                    <td className="mono">{tx.time}</td>
                    <td>
                      <span className="tag blue">{tx.role}</span>
                    </td>
                    <td>{tx.customerName}</td>
                    <td className="mono" style={{ fontWeight: 600 }}>
                      {tx.ins}
                    </td>
                    <td>{tx.description}</td>
                    <td>
                      <span className={`tag ${tx.ok ? 'ok' : 'bad'}`}>{tx.statusWord}</span>
                    </td>
                    <td className="mono">{tx.durationMs}ms</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {activeTx && (
            <div className="trace-detail">
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <b>
                  Chi tiết #{activeTx.id} · {activeTx.description}
                </b>
                <span className={`tag ${activeTx.ok ? 'ok' : 'bad'}`}>
                  {activeTx.statusWord} · {activeTx.apdus.length} khung APDU
                </span>
              </div>
              {activeTx.apdus.map((s, idx) => (
                <div key={idx} className="apdu-step mono">
                  <div style={{ display: 'flex', gap: 10, alignItems: 'center', flexWrap: 'wrap' }}>
                    <span style={{ color: '#988696' }}>#{idx + 1}</span>
                    <strong style={{ color: '#d6336c' }}>{s.ins}</strong>
                    <span>{s.name}</span>
                    <span style={{ color: '#6b5869' }}>
                      TX {s.txBytes}B → RX {s.rxBytes}B
                    </span>
                    <span style={{ marginLeft: 'auto', fontWeight: 700, color: s.sw === '9000' ? '#0f9d58' : '#dc2626' }}>
                      SW {s.sw} ({s.durationMs}ms)
                    </span>
                  </div>
                  <div className="apdu-hex">
                    C-APDU: {s.cmdHex || '—'} | R-APDU: {s.resHex || '—'}
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      {subTab === 'security' && (
        <div className="stack">
          <section className="panel" style={{ padding: '14px 18px' }}>
            <div style={{ marginBottom: 8, fontSize: 13, fontWeight: 600, color: '#6b5869' }}>
              Chọn thẻ mục tiêu để kiểm thử bảo mật:
            </div>
            <div className="card-deck">
              {cards
                .filter((c) => !c.revoked)
                .map((c) => (
                  <button
                    key={c.cardId}
                    type="button"
                    className={`deck-chip ${card?.cardId === c.cardId ? 'active' : ''}`}
                    onClick={() => onSelectCard(c.cardId)}
                  >
                    <span>{c.name}</span>
                    <span className="mono">{money.format(c.balance)}₫</span>
                  </button>
                ))}
            </div>
          </section>

          <div className="lab-grid">
            <div className="lab-card">
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <h4>1. Chống phát lại (Replay Attack)</h4>
                <ShieldAlert size={18} color="#d97706" />
              </div>
              <p>Phát lại nguyên vẹn 1 khung APDU hợp lệ cũ → Chip kiểm tra Counter và chặn với SW 6982.</p>
              {results.replay && <div className="lab-result">{results.replay.message}</div>}
              <button
                type="button"
                className="btn btn-soft"
                disabled={busy || !card}
                onClick={() => void runLab('replay', '/api/lab/replay')}
              >
                Chạy kiểm thử Replay
              </button>
            </div>

            <div className="lab-card">
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <h4>2. Chống sửa gói tin (AES-CMAC)</h4>
                <AlertTriangle size={18} color="#dc2626" />
              </div>
              <p>Đảo 1 bit trong bản mã ciphertext → Chip xác minh CMAC trước khi giải mã và chặn SW 6982.</p>
              {results.tamper && <div className="lab-result">{results.tamper.message}</div>}
              <button
                type="button"
                className="btn btn-danger"
                disabled={busy || !card}
                onClick={() => void runLab('tamper', '/api/lab/tamper')}
              >
                Chạy kiểm thử Tamper
              </button>
            </div>

            <div className="lab-card">
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <h4>3. Đứt mạng &amp; Đối soát (.pending)</h4>
                <WifiOff size={18} color="#0284c7" />
              </div>
              <p>Đánh rơi phản hồi sau khi thẻ đã trừ 10.000 ₫ → Retry hoặc Admin Reconcile không trừ trùng.</p>
              {results.drop && <div className="lab-result">{results.drop.message}</div>}
              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                {!card?.hasPendingTx ? (
                  <button
                    type="button"
                    className="btn btn-soft"
                    disabled={busy || !card || card.pinLocked}
                    onClick={() => void runLab('drop', '/api/lab/network-drop', { amount: 10000 })}
                  >
                    Giả lập rớt mạng (10.000₫)
                  </button>
                ) : (
                  <>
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
                      className="btn btn-soft btn-sm"
                      disabled={busy}
                      onClick={() => void runLab('drop', '/api/lab/reconcile')}
                    >
                      <ShieldCheck size={14} /> Admin Reconcile
                    </button>
                  </>
                )}
              </div>
            </div>

            <div className="lab-card">
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <h4>4. Khóa PIN 3 lần sai &amp; Reset thẻ</h4>
                <Lock size={18} color="#7c3aed" />
              </div>
              <p>Kiểm thử khóa cứng PIN (SW 6983), mở khóa bằng quyền Admin (0x14) hoặc reset thẻ về 0 ₫.</p>
              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                {!card?.pinLocked ? (
                  <button
                    type="button"
                    className="btn btn-danger btn-sm"
                    disabled={busy || !card}
                    onClick={async () => {
                      if (!card) return;
                      setBusy(true);
                      try {
                        await api('/api/admin/lock-pin', 'POST', { cardId: card.cardId });
                        onToast('ok', 'Đã khóa PIN sau 3 lần sai (SW 6983).');
                        await onRefresh();
                      } finally {
                        setBusy(false);
                      }
                    }}
                  >
                    <Lock size={14} /> Khóa thử PIN
                  </button>
                ) : (
                  <button
                    type="button"
                    className="btn btn-ok btn-sm"
                    disabled={busy || !card}
                    onClick={async () => {
                      if (!card) return;
                      setBusy(true);
                      try {
                        await api('/api/admin/unblock-pin', 'POST', { cardId: card.cardId });
                        onToast('ok', 'Đã mở khóa PIN thành công.');
                        await onRefresh();
                      } finally {
                        setBusy(false);
                      }
                    }}
                  >
                    <Unlock size={14} /> Mở khóa PIN
                  </button>
                )}
                <button
                  type="button"
                  className="btn btn-ghost btn-sm"
                  disabled={busy || !card}
                  onClick={async () => {
                    if (!card) return;
                    setBusy(true);
                    try {
                      await api('/api/card/reset', 'POST', { cardId: card.cardId });
                      onToast('info', 'Đã reset thẻ về trạng thái ban đầu.');
                      await onRefresh();
                    } finally {
                      setBusy(false);
                    }
                  }}
                >
                  <RefreshCw size={14} /> Reset thẻ
                </button>
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
