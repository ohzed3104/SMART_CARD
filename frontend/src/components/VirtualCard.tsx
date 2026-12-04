import { User, Wifi } from 'lucide-react';
import { cardPhotoUrl } from '../api';
import { CardState, money, TIER_SHORT } from '../types';

type Props = {
  card: CardState | null;
  tapping: boolean;
  photoVersion: number;
  onTap?: () => void;
};

export function VirtualCard({ card, tapping, photoVersion, onTap }: Props) {
  const tierClass = card?.revoked
    ? 'revoked'
    : card?.pinLocked
      ? 'locked'
      : card?.tier === 2
        ? 'diamond'
        : card?.tier === 1
          ? 'gold'
          : 'silver';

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
        title={onTap ? 'Bấm trực tiếp vào thẻ để quẹt NFC' : undefined}
      >
        <div className="card-scan-beam" />
        <div className="nfc-rings" />

        <div className="card-top">
          <div className="card-brand">
            SALON<span>CARD</span>
          </div>
          <span className="card-tier">
            {card?.revoked
              ? 'THU HỒI'
              : card?.pinLocked
                ? 'KHÓA PIN'
                : TIER_SHORT[card?.tier ?? 0] || 'BẠC'}
          </span>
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
          <Wifi size={22} className="nfc-icon" />
        </div>

        <div className="card-number">
          {card?.cardId?.match(/.{1,4}/g)?.join(' ') || '---- ---- ---- ----'}
        </div>

        <div className="card-bottom">
          <div>
            <small>Chủ thẻ</small>
            <b>{card?.name || 'Đang chờ thẻ'}</b>
          </div>
          <div style={{ textAlign: 'right' }}>
            <small>Số dư ví</small>
            <b>{money.format(card?.balance ?? 0)} ₫</b>
          </div>
        </div>
      </div>
    </div>
  );
}
