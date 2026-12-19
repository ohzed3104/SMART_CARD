import React, { useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  ArrowRight,
  CreditCard,
  PlusCircle,
  ShieldCheck,
  Unlock,
  Upload,
  User,
} from 'lucide-react';
import { api, cardPhotoUrl } from '../api';
import { VirtualCard } from '../components/VirtualCard';
import {
  BranchInfo,
  CardState,
  formatCardId,
  money,
  OverwriteResult,
  ReissueResult,
  tierLabel,
} from '../types';

type Props = {
  card: CardState | null;
  cards: CardState[];
  branches: BranchInfo[];
  photoVersion: number;
  onSelectCard: (cardId: string) => void;
  onPhotoUpdated: () => void;
  onRefresh: () => Promise<void>;
  onToast: (tone: 'ok' | 'err' | 'info', msg: string) => void;
};

export function AdminCustomersPage({
  card,
  cards,
  branches,
  photoVersion,
  onSelectCard,
  onPhotoUpdated,
  onRefresh,
  onToast,
}: Props) {
  const [query, setQuery] = useState('');
  const [tierFilter, setTierFilter] = useState<'all' | '0' | '1' | '2'>('all');
  const [busy, setBusy] = useState(false);

  // Edit / Overwrite profile form
  const [editName, setEditName] = useState('');
  const [editTier, setEditTier] = useState(0);
  const [overwriteDiff, setOverwriteDiff] = useState<OverwriteResult | null>(null);
  const [reissueDiff, setReissueDiff] = useState<ReissueResult | null>(null);

  // Issue new card modal (with Branch selector for structured Card ID)
  const [issueOpen, setIssueOpen] = useState(false);
  const [newName, setNewName] = useState('');
  const [newBranch, setNewBranch] = useState('RS01');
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
        formatCardId(c.cardId).toLowerCase().includes(q)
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

  const branchOptions = branches.length
    ? branches
    : [
        { code: 'RS01', name: 'Cơ sở 1 — Hà Nội' },
        { code: 'RS02', name: 'Cơ sở 2 — TP.HCM' },
        { code: 'RS03', name: 'Cơ sở 3 — Đà Nẵng' },
      ];

  return (
    <div className="stack">
      {/* Bảng so sánh Thẻ cũ <-> Thẻ mới ngay khi vừa Cấp lại thẻ */}
      {reissueDiff && (
        <section className="diff-box">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <h3 style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 15.5 }}>
              <CreditCard size={18} color="#e11d68" /> Đối chiếu Thông tin Thẻ cũ <ArrowRight size={15} /> Thẻ mới
            </h3>
            <button type="button" className="btn btn-ghost btn-sm" onClick={() => setReissueDiff(null)}>
              Đóng đối chiếu
            </button>
          </div>
          <div className="diff-grid">
            <div className="diff-col">
              <span className="tag bad">Thẻ cũ — Đã thu hồi (REVOKED)</span>
              <div>
                Mã thẻ: <strong className="mono">{formatCardId(reissueDiff.oldCard.cardId)}</strong>
              </div>
              <div>
                Chủ thẻ: <strong>{reissueDiff.oldCard.name}</strong> ({tierLabel(reissueDiff.oldCard.tier)})
              </div>
              <div>
                Số dư trước thu hồi: <strong className="mono">{money.format(reissueDiff.oldCard.balance)} ₫</strong>
              </div>
              <div className="diff-hex">wrappedMK_User cũ: {reissueDiff.oldCrypto.wrappedMkUserHex}</div>
            </div>
            <div className="diff-col new-side">
              <span className="tag ok">Thẻ mới — Đang hoạt động (ACTIVE)</span>
              <div>
                Mã thẻ mới: <strong className="mono">{formatCardId(reissueDiff.newCard.cardId)}</strong>
              </div>
              <div>
                Chủ thẻ: <strong>{reissueDiff.newCard.name}</strong> ({tierLabel(reissueDiff.newCard.tier)})
              </div>
              <div>
                Số dư đã chuyển sang: <strong className="mono">{money.format(reissueDiff.newCard.balance)} ₫</strong>
              </div>
              <div className="diff-hex">wrappedMK_User mới: {reissueDiff.newCrypto.wrappedMkUserHex}</div>
            </div>
          </div>
        </section>
      )}

      {/* Bảng so sánh Trước <-> Sau khi Ghi đè thông tin (0x22) */}
      {overwriteDiff && (
        <section className="diff-box">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <h3 style={{ display: 'flex', alignItems: 'center', gap: 8, fontSize: 15.5 }}>
              <ShieldCheck size={18} color="#e11d68" /> Đối chiếu Ghi đè thông tin lên thẻ (Trước <ArrowRight size={15} /> Sau)
            </h3>
            <button type="button" className="btn btn-ghost btn-sm" onClick={() => setOverwriteDiff(null)}>
              Đóng đối chiếu
            </button>
          </div>
          <div className="diff-grid">
            <div className="diff-col">
              <span className="tag amber">Trước khi ghi đè</span>
              <div>
                Họ tên: <strong>{overwriteDiff.before.name}</strong> · {tierLabel(overwriteDiff.before.tier)}
              </div>
              <div className="diff-hex">IV cũ: {overwriteDiff.cryptoBefore.profileIvHex}</div>
              <div className="diff-hex">Bản mã cũ: {overwriteDiff.cryptoBefore.encryptedProfileHex.slice(0, 32)}…</div>
            </div>
            <div className="diff-col new-side">
              <span className="tag ok">Sau khi ghi đè (AES-CBC + IV mới)</span>
              <div>
                Họ tên: <strong>{overwriteDiff.after.name}</strong> · {tierLabel(overwriteDiff.after.tier)}
              </div>
              <div className="diff-hex">IV mới: {overwriteDiff.cryptoAfter.profileIvHex}</div>
              <div className="diff-hex">Bản mã mới: {overwriteDiff.cryptoAfter.encryptedProfileHex.slice(0, 32)}…</div>
            </div>
          </div>
        </section>
      )}

      {cards.some((c) => c.reportedLost && !c.revoked) && (
        <section
          className="panel"
          style={{
            padding: '14px 18px',
            borderColor: 'rgba(220, 38, 38, 0.35)',
            background: 'rgba(254, 242, 242, 0.88)',
          }}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}>
            <div>
              <strong style={{ color: '#b91c1c', fontSize: 14 }}>
                Có {cards.filter((c) => c.reportedLost && !c.revoked).length} thẻ khách hàng báo mất từ App đang chờ cấp lại!
              </strong>
              <p style={{ margin: '3px 0 0', fontSize: 12.5, color: '#7f1d1d' }}>
                Chọn thẻ báo mất bên dưới để thu hồi thẻ cũ và cấp thẻ mới bảo toàn toàn bộ số dư &amp; điểm.
              </p>
            </div>
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              {cards
                .filter((c) => c.reportedLost && !c.revoked)
                .map((lostCard) => (
                  <button
                    key={lostCard.cardId}
                    type="button"
                    className="btn btn-danger btn-sm"
                    onClick={() => onSelectCard(lostCard.cardId)}
                  >
                    Xử lý thẻ: {lostCard.name} ({formatCardId(lostCard.cardId)})
                  </button>
                ))}
            </div>
          </div>
        </section>
      )}

      <div className="master-detail">
        {/* LEFT: Danh sách khách hàng */}
        <section className="panel">
          <div className="panel-head">
            <div>
              <h3>Danh sách khách hàng &amp; thẻ ({filtered.length})</h3>
              <p className="panel-sub">Mã thẻ theo quy chuẩn Đơn vị – Ngày cấp – Thứ tự.</p>
            </div>
            <button type="button" className="btn btn-primary btn-sm" onClick={() => setIssueOpen(true)}>
              <PlusCircle size={15} /> Cấp thẻ mới
            </button>
          </div>

          <div className="filter-bar">
            <input
              className="search-input"
              placeholder="Tìm theo họ tên hoặc mã thẻ (RS01-...)…"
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
                  <th>Khách hàng &amp; Mã thẻ</th>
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
                          <div className="mono" style={{ fontSize: 11.5, color: '#938092' }}>
                            {formatCardId(c.cardId)}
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
            <p style={{ color: '#938092' }}>Chọn một khách hàng ở danh sách bên trái.</p>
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
                    Khách hàng đã <strong>báo mất thẻ</strong> từ ứng dụng di động. Hãy bấm <strong>Cấp lại thẻ mới</strong>{' '}
                    để thu hồi thẻ cũ và chuyển toàn bộ số dư sang thẻ mới.
                  </span>
                </div>
              )}

              <form
                className="form-grid"
                onSubmit={(e) => {
                  e.preventDefault();
                  void runAdmin(async () => {
                    const diff = await api<OverwriteResult>('/api/admin/profile', 'POST', {
                      cardId: card.cardId,
                      name: editName,
                      tier: editTier,
                    });
                    setOverwriteDiff(diff);
                  }, `Đã ghi đè hồ sơ cho ${editName} (${tierLabel(editTier)}).`);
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
                  <ShieldCheck size={15} /> Ghi đè &amp; lưu hồ sơ lên thẻ
                </button>
              </form>

              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, paddingTop: 12, borderTop: '1px solid rgba(225,29,104,0.12)' }}>
                {card.pinLocked && !card.revoked && (
                  <button
                    type="button"
                    className="btn btn-ok btn-sm"
                    disabled={busy}
                    onClick={() =>
                      void runAdmin(
                        () => api('/api/admin/unblock-pin', 'POST', { cardId: card.cardId }),
                        'Đã giải bọc MK bằng khóa Admin, mở khóa PIN và giữ nguyên toàn bộ dữ liệu!'
                      )
                    }
                  >
                    <Unlock size={14} /> Mở khóa PIN (Quên PIN)
                  </button>
                )}

                {!card.revoked && (
                  <button
                    type="button"
                    className="btn btn-soft btn-sm"
                    disabled={busy}
                    onClick={() =>
                      void runAdmin(async () => {
                        const res = await api<ReissueResult>('/api/admin/cards/reissue', 'POST', {
                          cardId: card.cardId,
                        });
                        setReissueDiff(res);
                        onSelectCard(res.newCard.cardId);
                      }, 'Đã thu hồi thẻ cũ và cấp lại thẻ mới thành công!')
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

      {/* MODAL CẤP THẺ MỚI (CÓ CHỌN ĐƠN VỊ / CHI NHÁNH) */}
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
                    branchCode: newBranch,
                    tier: newTier,
                    limit: Number(newLimit),
                    pin: newPin,
                  });
                  setNewName('');
                  setIssueOpen(false);
                  onSelectCard(created.cardId);
                }, `Đã phát hành thẻ ${newBranch} cho ${newName}.`);
              }}
            >
              <div className="field">
                <label htmlFor="m-branch">Đơn vị / Chi nhánh phát hành (4 ký tự đầu mã thẻ)</label>
                <select id="m-branch" value={newBranch} onChange={(e) => setNewBranch(e.target.value)}>
                  {branchOptions.map((b) => (
                    <option key={b.code} value={b.code}>
                      {b.code} — {b.name}
                    </option>
                  ))}
                </select>
              </div>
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
