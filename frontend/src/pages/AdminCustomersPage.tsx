import React, { useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  CreditCard,
  PlusCircle,
  ShieldCheck,
  Unlock,
  Upload,
  User,
} from 'lucide-react';
import { api, cardPhotoUrl } from '../api';
import { VirtualCard } from '../components/VirtualCard';
import { CardState, money, tierLabel } from '../types';

type Props = {
  card: CardState | null;
  cards: CardState[];
  photoVersion: number;
  onSelectCard: (cardId: string) => void;
  onPhotoUpdated: () => void;
  onRefresh: () => Promise<void>;
  onToast: (tone: 'ok' | 'err' | 'info', msg: string) => void;
};

export function AdminCustomersPage({
  card,
  cards,
  photoVersion,
  onSelectCard,
  onPhotoUpdated,
  onRefresh,
  onToast,
}: Props) {
  const [query, setQuery] = useState('');
  const [tierFilter, setTierFilter] = useState<'all' | '0' | '1' | '2'>('all');
  const [busy, setBusy] = useState(false);

  // Edit profile form
  const [editName, setEditName] = useState('');
  const [editTier, setEditTier] = useState(0);

  // Issue new card modal
  const [issueOpen, setIssueOpen] = useState(false);
  const [newName, setNewName] = useState('');
  const [newTier, setNewTier] = useState(0);
  const [newLimit, setNewLimit] = useState('1000000');
  const [newPin, setNewPin] = useState('654321');

  useEffect(() => {
    if (card) {
      setEditName(card.name);
      setEditTier(card.tier);
    }
  }, [card]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return cards.filter((c) => {
      if (tierFilter !== 'all' && String(c.tier) !== tierFilter) return false;
      if (!q) return true;
      return (
        c.name.toLowerCase().includes(q) ||
        c.cardId.toLowerCase().includes(q) ||
        c.customerId.toLowerCase().includes(q)
      );
    });
  }, [cards, query, tierFilter]);

  const runAdmin = async (fn: () => Promise<unknown>, okMsg: string) => {
    setBusy(true);
    try {
      await fn();
      onToast('ok', okMsg);
      await onRefresh();
    } catch (e) {
      onToast('err', e instanceof Error ? e.message : 'Thao tác thất bại');
      await onRefresh().catch(() => {});
    } finally {
      setBusy(false);
    }
  };

  const handlePhotoFile = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file || !card) return;
    if (file.size > 2 * 1024 * 1024) {
      onToast('err', 'Ảnh tối đa 2MB (JPEG/PNG).');
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      const dataUrl = typeof reader.result === 'string' ? reader.result : '';
      void runAdmin(async () => {
        await api('/api/admin/photo', 'POST', { cardId: card.cardId, dataUrl });
        onPhotoUpdated();
      }, 'Đã cập nhật ảnh đại diện khách hàng.');
    };
    reader.readAsDataURL(file);
    e.target.value = '';
  };

  return (
    <div className="stack">
      <div className="master-detail">
        {/* LEFT: Danh sách khách hàng */}
        <section className="panel">
          <div className="panel-head">
            <div>
              <h3>Danh sách khách hàng &amp; thẻ ({filtered.length})</h3>
              <p className="panel-sub">Chọn khách hàng để xem số dư, cập nhật hạng hoặc cấp lại thẻ.</p>
            </div>
            <button type="button" className="btn btn-primary btn-sm" onClick={() => setIssueOpen(true)}>
              <PlusCircle size={15} /> Cấp thẻ mới
            </button>
          </div>

          <div className="filter-bar">
            <input
              className="search-input"
              placeholder="Tìm theo họ tên hoặc số thẻ…"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
            <select
              className="filter-select"
              value={tierFilter}
              onChange={(e) => setTierFilter(e.target.value as 'all' | '0' | '1' | '2')}
            >
              <option value="all">Tất cả hạng</option>
              <option value="0">Hạng Bạc</option>
              <option value="1">Hạng Vàng</option>
              <option value="2">Hạng Kim Cương</option>
            </select>
          </div>

          <div className="table-wrap">
            <table className="table" style={{ minWidth: 500 }}>
              <thead>
                <tr>
                  <th>Khách hàng</th>
                  <th>Hạng</th>
                  <th>Số dư</th>
                  <th>Trạng thái</th>
                </tr>
              </thead>
              <tbody>
                {filtered.map((c) => (
                  <tr
                    key={c.cardId}
                    className={`clickable ${card?.cardId === c.cardId ? 'selected' : ''}`}
                    onClick={() => onSelectCard(c.cardId)}
                  >
                    <td>
                      <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                        {c.hasPhoto ? (
                          <img src={cardPhotoUrl(c.cardId, photoVersion)} alt={c.name} className="card-avatar" />
                        ) : (
                          <div className="card-avatar-placeholder">
                            <User size={15} />
                          </div>
                        )}
                        <div>
                          <b>{c.name}</b>
                          <div className="mono" style={{ fontSize: 11.5, color: '#988696' }}>
                            {c.cardId.slice(0, 12)}…
                          </div>
                        </div>
                      </div>
                    </td>
                    <td>
                      <span className={`tag ${c.tier === 2 ? 'rose' : c.tier === 1 ? 'amber' : 'blue'}`}>
                        {tierLabel(c.tier)}
                      </span>
                    </td>
                    <td className="mono" style={{ fontWeight: 700 }}>
                      {money.format(c.balance)} ₫
                    </td>
                    <td>
                      {c.revoked ? (
                        <span className="tag bad">Đã thu hồi</span>
                      ) : c.reportedLost ? (
                        <span className="tag bad">Khách báo mất</span>
                      ) : c.pinLocked ? (
                        <span className="tag bad">Khóa PIN</span>
                      ) : (
                        <span className="tag ok">Hoạt động</span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>

        {/* RIGHT: Chi tiết khách hàng đang chọn */}
        <section className="panel">
          {!card ? (
            <p style={{ color: '#988696' }}>Chọn một khách hàng ở danh sách bên trái.</p>
          ) : (
            <div className="stack" style={{ gap: 16 }}>
              <div className="panel-head" style={{ marginBottom: 0 }}>
                <div>
                  <h3>{card.name}</h3>
                  <p className="panel-sub">
                    Số dư: <strong>{money.format(card.balance)} ₫</strong> · Điểm thưởng:{' '}
                    <strong>{card.points} điểm</strong>
                  </p>
                </div>
                {!card.revoked && (
                  <label className="btn btn-soft btn-sm" style={{ cursor: 'pointer' }}>
                    <Upload size={14} /> Đổi ảnh
                    <input type="file" accept="image/jpeg,image/png" hidden onChange={handlePhotoFile} />
                  </label>
                )}
              </div>

              <VirtualCard card={card} tapping={false} photoVersion={photoVersion} />

              {card.reportedLost && !card.revoked && (
                <div className="alert-banner">
                  <AlertTriangle size={18} />
                  <span>
                    Khách hàng đã <strong>báo mất thẻ</strong> từ ứng dụng di động. Hãy bấm <strong>Cấp lại thẻ</strong>{' '}
                    để khóa thẻ cũ và chuyển toàn bộ số dư sang thẻ mới.
                  </span>
                </div>
              )}

              <form
                className="form-grid"
                onSubmit={(e) => {
                  e.preventDefault();
                  void runAdmin(
                    () => api('/api/admin/profile', 'POST', { cardId: card.cardId, name: editName, tier: editTier }),
                    `Đã cập nhật hồ sơ cho ${editName} (${tierLabel(editTier)}).`
                  );
                }}
              >
                <div className="field">
                  <label htmlFor="adm-c-name">Họ và tên khách hàng</label>
                  <input
                    id="adm-c-name"
                    value={editName}
                    onChange={(e) => setEditName(e.target.value)}
                    disabled={card.revoked || card.reportedLost}
                  />
                </div>
                <div className="field">
                  <label htmlFor="adm-c-tier">Hạng thành viên</label>
                  <select
                    id="adm-c-tier"
                    value={editTier}
                    onChange={(e) => setEditTier(Number(e.target.value))}
                    disabled={card.revoked || card.reportedLost}
                  >
                    <option value={0}>Hạng Bạc</option>
                    <option value={1}>Hạng Vàng</option>
                    <option value={2}>Hạng Kim Cương</option>
                  </select>
                </div>
                <button
                  type="submit"
                  className="btn btn-primary"
                  disabled={busy || card.revoked || card.pinLocked || card.reportedLost}
                >
                  <ShieldCheck size={15} /> Lưu thay đổi hồ sơ
                </button>
              </form>

              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, paddingTop: 12, borderTop: '1px solid #f1dae2' }}>
                {card.pinLocked && !card.revoked && (
                  <button
                    type="button"
                    className="btn btn-ok btn-sm"
                    disabled={busy}
                    onClick={() =>
                      void runAdmin(
                        () => api('/api/admin/unblock-pin', 'POST', { cardId: card.cardId }),
                        'Đã mở khóa PIN thành công, giữ nguyên số dư và điểm.'
                      )
                    }
                  >
                    <Unlock size={14} /> Mở khóa PIN
                  </button>
                )}

                {!card.revoked && (
                  <button
                    type="button"
                    className="btn btn-soft btn-sm"
                    disabled={busy}
                    onClick={() =>
                      void runAdmin(async () => {
                        const created = await api<CardState>('/api/admin/cards/reissue', 'POST', {
                          cardId: card.cardId,
                        });
                        onSelectCard(created.cardId);
                      }, 'Đã thu hồi thẻ cũ và cấp lại thẻ mới giữ nguyên số dư & ảnh!')
                    }
                  >
                    <CreditCard size={14} /> Cấp lại thẻ mới
                  </button>
                )}
              </div>
            </div>
          )}
        </section>
      </div>

      {/* MODAL CẤP THẺ MỚI */}
      {issueOpen && (
        <div className="modal-backdrop" onClick={() => setIssueOpen(false)}>
          <div className="modal-box" onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3>Cấp thẻ thành viên mới</h3>
              <button type="button" className="btn btn-ghost btn-sm" onClick={() => setIssueOpen(false)}>
                ✕
              </button>
            </div>
            <form
              className="form-grid"
              onSubmit={(e) => {
                e.preventDefault();
                void runAdmin(async () => {
                  const created = await api<CardState>('/api/admin/cards/issue', 'POST', {
                    name: newName,
                    tier: newTier,
                    limit: Number(newLimit),
                    pin: newPin,
                  });
                  setNewName('');
                  setIssueOpen(false);
                  onSelectCard(created.cardId);
                }, `Đã phát hành thẻ thành viên cho ${newName}.`);
              }}
            >
              <div className="field">
                <label htmlFor="m-name">Họ và tên khách hàng</label>
                <input
                  id="m-name"
                  placeholder="VD: Lê Hoàng Nam"
                  value={newName}
                  onChange={(e) => setNewName(e.target.value)}
                  required
                  autoFocus
                />
              </div>
              <div className="two-col" style={{ gap: 12 }}>
                <div className="field">
                  <label htmlFor="m-tier">Hạng thành viên</label>
                  <select id="m-tier" value={newTier} onChange={(e) => setNewTier(Number(e.target.value))}>
                    <option value={0}>Hạng Bạc</option>
                    <option value={1}>Hạng Vàng</option>
                    <option value={2}>Hạng Kim Cương</option>
                  </select>
                </div>
                <div className="field">
                  <label htmlFor="m-limit">Hạn mức ví (VND)</label>
                  <input id="m-limit" inputMode="numeric" value={newLimit} onChange={(e) => setNewLimit(e.target.value)} />
                </div>
              </div>
              <div className="field">
                <label htmlFor="m-pin">Mã PIN ban đầu (6 chữ số)</label>
                <input
                  id="m-pin"
                  className="mono"
                  maxLength={6}
                  value={newPin}
                  onChange={(e) => setNewPin(e.target.value)}
                />
              </div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
                <button type="button" className="btn btn-ghost" onClick={() => setIssueOpen(false)}>
                  Hủy
                </button>
                <button type="submit" className="btn btn-primary" disabled={busy || !newName.trim()}>
                  <PlusCircle size={15} /> Phát hành thẻ
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
