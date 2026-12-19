import { User, Wifi } from 'lucide-react';
import { cardPhotoUrl } from '../api';
import { CardState, formatCardId, money, TIER_SHORT } from '../types';

type Props = {
  card: CardState | null;
  tapping: boolean;
  photoVersion: number;
  onTap?: () => void;
};

export function VirtualCard({ card, tapping, photoVersion, onTap }: Props) {
  const tierClass = card?.revoked
    ? 'revoked'
    : card?.reportedLost || card?.pinLocked
      ? 'locked'
      : card?.tier === 2
        ? 'diamond'
        : card?.tier === 1
          ? 'gold'
          : 'silver';

  const statusBadge = card?.revoked
    ? 'ĐÃ THU HỒI'
    : card?.reportedLost
      ? 'BÁO MẤT'
      : card?.pinLocked
        ? 'KHÓA PIN'
        : TIER_SHORT[card?.tier ?? 0] || 'BẠC';

  return (
    <div className="card-visual-wrap">
      <div
        className={`card-visual ${tierClass} ${tapping ? 'tapping' : ''}`}
        onClick={onTap}
        role={onTap ? 'button' : undefined}
        tabIndex={onTap ? 0 : undefined}
        onKeyDown={(e) => {
          if (onTap && (e.key === 'Enter' || e.key === ' ')) {
            e.preventDefault();
            onTap();
          }
        }}
        title={onTap ? 'Chạm vào thẻ để quẹt' : undefined}
      >
        <div className="card-scan-beam" />
        <div className="nfc-rings" />

        <div className="card-top">
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <img src="/logo.jpg" alt="Rosé" className="card-mini-logo" />
            <div className="card-brand">
              Rosé <span>Salon</span>
            </div>
          </div>
          <span className="card-tier">{statusBadge}</span>
        </div>

        <div className="card-mid">
          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <div className="chip" />
            {card?.hasPhoto ? (
              <img
                src={cardPhotoUrl(card.cardId, photoVersion)}
                alt={card.name}
                className="card-avatar"
              />
            ) : (
              <div className="card-avatar-placeholder">
                <User size={16} />
              </div>
            )}
          </div>
          <Wifi size={20} className="nfc-icon" />
        </div>

        <div className="card-number">{formatCardId(card?.cardId)}</div>

        <div className="card-bottom">
          <div>
            <small>Thành viên</small>
            <b>{card?.name || 'Chưa chọn thẻ'}</b>
          </div>
          <div style={{ textAlign: 'right' }}>
            <small>Số dư thẻ</small>
            <b>{money.format(card?.balance ?? 0)} ₫</b>
          </div>
        </div>
      </div>
    </div>
  );
}
