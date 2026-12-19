import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  Database,
  KeyRound,
  Lock,
  Plug,
  Plus,
  RefreshCw,
  Repeat,
  ShieldAlert,
  ShieldCheck,
  Terminal,
  Trash2,
  Unlock,
  WifiOff,
} from 'lucide-react';
import { api } from '../api';
import {
  CardState,
  CryptoSnapshot,
  formatCardId,
  PortAuthResult,
  PortInfo,
  SecurityLabResult,
  TxRecord,
} from '../types';

type Props = {
  card: CardState | null;
  cards: CardState[];
  ports: PortInfo[];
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
  ports,
  transactions,
  postgresConnected,
  mirrorSource,
  onSelectCard,
  onRefresh,
  onToast,
}: Props) {
  const [subTab, setSubTab] = useState<'crypto' | 'ports' | 'apdu'>('crypto');
  const [query, setQuery] = useState('');
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);

  // Crypto Inspector (Envelope Encryption: KDF + wrappedMK_User + wrappedMK_Admin + Ciphertext)
  const [cryptoSnap, setCryptoSnap] = useState<CryptoSnapshot | null>(null);

  // Add Port & TCP Auth
  const [newPort, setNewPort] = useState('9026');
  const [newPortLabel, setNewPortLabel] = useState('Đầu đọc ảo Quầy 2');
  const [portAuthResult, setPortAuthResult] = useState<PortAuthResult | null>(null);

  // Security Lab results
  const [results, setResults] = useState<Record<string, SecurityLabResult>>({});

  const loadCrypto = useCallback(async (targetId?: string) => {
    const id = targetId ?? card?.cardId;
    if (!id) return;
    try {
      const snap = await api<CryptoSnapshot>(`/api/lab/crypto?cardId=${encodeURIComponent(id)}`);
      setCryptoSnap(snap);
    } catch {
      setCryptoSnap(null);
    }
  }, [card?.cardId]);

  useEffect(() => {
    if (subTab === 'crypto' && card?.cardId) {
      void loadCrypto(card.cardId);
    }
  }, [subTab, card?.cardId, loadCrypto]);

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
            className={`sub-tab ${subTab === 'crypto' ? 'active' : ''}`}
            onClick={() => setSubTab('crypto')}
          >
            <KeyRound size={14} style={{ verticalAlign: -2, marginRight: 6 }} />
            Bọc khóa (KDF / MK)
          </button>
          <button
            type="button"
            className={`sub-tab ${subTab === 'ports' ? 'active' : ''}`}
            onClick={() => setSubTab('ports')}
          >
            <Plug size={14} style={{ verticalAlign: -2, marginRight: 6 }} />
            Giả lập Port &amp; Bảo mật
          </button>
          <button
            type="button"
            className={`sub-tab ${subTab === 'apdu' ? 'active' : ''}`}
            onClick={() => setSubTab('apdu')}
          >
            <Terminal size={14} style={{ verticalAlign: -2, marginRight: 6 }} />
            Nhật ký APDU &amp; CSDL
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

      {/* Chọn thẻ mục tiêu */}
      <section className="panel" style={{ padding: '14px 18px' }}>
        <div style={{ marginBottom: 8, fontSize: 13, fontWeight: 600, color: '#655264' }}>
          Thẻ mục tiêu kiểm tra kỹ thuật:
        </div>
        <div className="card-deck">
          {cards.map((c) => (
            <button
              key={c.cardId}
              type="button"
              className={`deck-chip ${card?.cardId === c.cardId ? 'active' : ''}`}
              onClick={() => onSelectCard(c.cardId)}
            >
              <span className={`dot ${c.revoked || c.pinLocked ? 'bad' : ''}`} />
              <span>{c.name}</span>
              <span className="mono">{formatCardId(c.cardId)}</span>
            </button>
          ))}
        </div>
      </section>

      {/* ==================== TAB 1: KEY WRAPPING & ENVELOPE ENCRYPTION INSPECTOR ==================== */}
      {subTab === 'crypto' && (
        <section className="panel">
          <div className="panel-head">
            <div>
              <h3>Trình soi Bọc khóa trên Chip (Envelope Encryption · INS 0x23)</h3>
              <p className="panel-sub">
                Master Key (MK) sinh ngẫu nhiên trên chip, không bao giờ lưu bản rõ — chỉ lưu 2 bản bọc bằng KEK_User
                (dẫn xuất từ PIN qua KDF 64 vòng SHA-256) và KEK_Admin (phục hồi khi quên PIN).
              </p>
            </div>
            <button type="button" className="btn btn-soft btn-sm" onClick={() => void loadCrypto()}>
              <RefreshCw size={14} /> Đọc lại từ chip
            </button>
          </div>

          {!cryptoSnap ? (
            <p style={{ color: '#938092' }}>Đang tải dữ liệu mật mã từ chip…</p>
          ) : (
            <div className="form-grid">
              <div className="two-col" style={{ gap: 12 }}>
                <div className="crypto-kv">
                  <small>1. pinSalt (16B ngẫu nhiên — đổi mới mỗi lần đổi/mở khóa PIN)</small>
                  <code>{cryptoSnap.pinSaltHex}</code>
                </div>
                <div className="crypto-kv">
                  <small>2. profileIV (16B ngẫu nhiên — đổi mới mỗi lần ghi đè 0x22)</small>
                  <code>{cryptoSnap.profileIvHex}</code>
                </div>
                <div className="crypto-kv">
                  <small>3. wrappedMK_User = AES(KDF(PIN, pinSalt), MK)</small>
                  <code>{cryptoSnap.wrappedMkUserHex}</code>
                </div>
                <div className="crypto-kv">
                  <small>4. wrappedMK_Admin = AES(KEK_Admin, MK) — Phục hồi khi quên PIN</small>
                  <code>{cryptoSnap.wrappedMkAdminHex}</code>
                </div>
              </div>
              <div className="crypto-kv">
                <small>5. encryptedProfile trên EEPROM = AES-128-CBC(MK, profileIV, CustomerID||Name||Tier)</small>
                <code>{cryptoSnap.encryptedProfileHex}… (80 bytes bản mã, KHÔNG lưu bản rõ)</code>
              </div>

              <div style={{ display: 'flex', gap: 10, flexWrap: 'wrap', paddingTop: 6 }}>
                {!card?.pinLocked ? (
                  <button
                    type="button"
                    className="btn btn-danger btn-sm"
                    disabled={busy || !card || card.revoked}
                    onClick={async () => {
                      if (!card) return;
                      setBusy(true);
                      try {
                        await api('/api/admin/lock-pin', 'POST', { cardId: card.cardId });
                        onToast('ok', 'Đã khóa PIN (sai 3 lần — SW 6983). Hãy bấm Mở khóa PIN để xem Admin giải bọc MK!');
                        await onRefresh();
                        await loadCrypto(card.cardId);
                      } finally {
                        setBusy(false);
                      }
                    }}
                  >
                    <Lock size={14} /> Giả lập Quên PIN (khóa 3 lần sai)
                  </button>
                ) : (
                  <button
                    type="button"
                    className="btn btn-ok btn-sm"
                    disabled={busy || !card || card.revoked}
                    onClick={async () => {
                      if (!card) return;
                      setBusy(true);
                      try {
                        await api('/api/admin/unblock-pin', 'POST', { cardId: card.cardId });
                        onToast('ok', 'Admin đã giải bọc wrappedMK_Admin, khôi phục MK và bọc lại bằng PIN mới!');
                        await onRefresh();
                        await loadCrypto(card.cardId);
                      } finally {
                        setBusy(false);
                      }
                    }}
                  >
                    <Unlock size={14} /> Admin Mở khóa (Giải bọc MK dự phòng)
                  </button>
                )}
              </div>
            </div>
          )}
        </section>
      )}

      {/* ==================== TAB 2: ADD PORT (TCP READER) & SECURITY LAB ==================== */}
      {subTab === 'ports' && (
        <div className="stack">
          <section className="panel">
            <div className="panel-head">
              <div>
                <h3>Quản lý Cổng Đầu đọc giả lập (Add Port · TCP APDU Bridge)</h3>
                <p className="panel-sub">
                  Mở cổng TCP thật (127.0.0.1:9000–9999) để giả lập đầu đọc thẻ gắn ở từng quầy và xác thực 2 chiều qua
                  Socket.
                </p>
              </div>
            </div>

            <form
              style={{ display: 'flex', gap: 10, flexWrap: 'wrap', marginBottom: 16 }}
              onSubmit={async (e) => {
                e.preventDefault();
                setBusy(true);
                try {
                  await api('/api/lab/ports', 'POST', {
                    port: Number(newPort),
                    label: newPortLabel,
                    cardId: card?.cardId,
                  });
                  onToast('ok', `Đã mở cổng đầu đọc ảo TCP 127.0.0.1:${newPort}!`);
                  setNewPort(String(Number(newPort) + 1));
                  await onRefresh();
                } catch (err) {
                  onToast('err', err instanceof Error ? err.message : 'Không mở được cổng');
                } finally {
                  setBusy(false);
                }
              }}
            >
              <input
                className="search-input mono"
                style={{ maxWidth: 130 }}
                placeholder="Port 9026"
                value={newPort}
                onChange={(e) => setNewPort(e.target.value)}
              />
              <input
                className="search-input"
                placeholder="Tên đầu đọc (VD: Đầu đọc ảo Quầy 2)"
                value={newPortLabel}
                onChange={(e) => setNewPortLabel(e.target.value)}
              />
              <button type="submit" className="btn btn-primary btn-sm" disabled={busy}>
                <Plus size={15} /> Add Port
              </button>
            </form>

            <div className="form-grid" style={{ gap: 10 }}>
              {ports.map((p) => (
                <div key={p.port} className="service-card">
                  <div>
                    <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                      <span className={`dot ${p.active ? '' : 'bad'}`} />
                      <b>{p.label}</b>
                      <span className="tag rose mono">127.0.0.1:{p.port}</span>
                    </div>
                    <div style={{ fontSize: 12, color: '#655264', marginTop: 4 }}>
                      {p.lastAuthStatus} · Đã truyền {p.apduCount} APDU · Mở lúc {p.createdAt}
                    </div>
                  </div>
                  <div style={{ display: 'flex', gap: 8 }}>
                    <button
                      type="button"
                      className="btn btn-soft btn-sm"
                      disabled={busy || !card}
                      onClick={async () => {
                        setBusy(true);
                        try {
                          const res = await api<PortAuthResult>('/api/lab/ports/auth', 'POST', {
                            port: p.port,
                            cardId: card?.cardId,
                            role: 1,
                          });
                          setPortAuthResult(res);
                          onToast('ok', res.message);
                          await onRefresh();
                        } catch (err) {
                          onToast('err', err instanceof Error ? err.message : 'Xác thực qua port thất bại');
                        } finally {
                          setBusy(false);
                        }
                      }}
                    >
                      <ShieldCheck size={14} /> Xác thực qua Port
                    </button>
                    {ports.length > 1 && (
                      <button
                        type="button"
                        className="btn btn-danger btn-sm"
                        disabled={busy}
                        onClick={async () => {
                          setBusy(true);
                          try {
                            await api('/api/lab/ports/remove', 'POST', { port: p.port });
                            onToast('info', `Đã đóng cổng ${p.port}.`);
                            await onRefresh();
                          } finally {
                            setBusy(false);
                          }
                        }}
                      >
                        <Trash2 size={14} />
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>

            {portAuthResult && (
              <div className="lab-result" style={{ marginTop: 12 }}>
                <strong>{portAuthResult.message}</strong>
                <div className="mono" style={{ fontSize: 11.5, marginTop: 6 }}>
                  {portAuthResult.steps.join('  |  ')}
                </div>
              </div>
            )}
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
                <h4>4. Reset thẻ về trạng thái gốc</h4>
                <RefreshCw size={18} color="#e11d68" />
              </div>
              <p>Khởi tạo lại chip ảo cho thẻ đang chọn (sinh lại MK, pinSalt mới và đặt số dư về 0 ₫).</p>
              <button
                type="button"
                className="btn btn-ghost"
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
                <RefreshCw size={14} /> Reset thẻ đang chọn
              </button>
            </div>
          </div>
        </div>
      )}

      {/* ==================== TAB 3: APDU TRACE INSPECTOR ==================== */}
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
                    <span style={{ color: '#938092' }}>#{idx + 1}</span>
                    <strong style={{ color: '#e11d68' }}>{s.ins}</strong>
                    <span>{s.name}</span>
                    <span style={{ color: '#655264' }}>
                      TX {s.txBytes}B → RX {s.rxBytes}B
                    </span>
                    <span
                      style={{
                        marginLeft: 'auto',
                        fontWeight: 700,
                        color: s.sw === '9000' ? '#059669' : '#dc2626',
                      }}
                    >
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
    </div>
  );
}
