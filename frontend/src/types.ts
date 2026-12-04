export type UserRole = 'STAFF' | 'ADMIN';
export type PortalTab = 'pos' | 'admin' | 'lab' | 'audit';

export type DemoAccount = {
  username: string;
  fullName: string;
  role: UserRole;
  demoPassword: string;
};

export type SessionInfo = {
  token: string;
  username: string;
  fullName: string;
  role: UserRole;
};

export type ServiceItem = {
  id: number;
  name: string;
  points: number;
};

export type SalonMenuItem = {
  id: number;
  name: string;
  price: number;
  eligibleForPoints: boolean;
};

export type ApduStep = {
  ins: string;
  name: string;
  txBytes: number;
  rxBytes: number;
  cmdHex: string;
  resHex: string;
  sw: string;
  durationMs: number;
};

export type CardState = {
  cardId: string;
  customerId: string;
  name: string;
  tier: number;
  balance: number;
  points: number;
  transaction: number;
  limit: number;
  personalized: boolean;
  pinLocked: boolean;
  revoked: boolean;
  pinTriesRemaining: number;
  demoPinHint: string;
  hasPhoto: boolean;
  hasPendingTx: boolean;
  pendingAmount: number;
};

export type TopupChallenge = {
  challengeId: string;
  code: string;
  cardId: string;
  customerName: string;
  amount: number;
  paymentMethod: 'CASH' | 'TRANSFER';
  note: string;
  staffId: string;
  staffName: string;
  expiresAtEpoch: number;
};

export type TxRecord = {
  id: number;
  time: string;
  cardId: string;
  customerName: string;
  type: string;
  role: string;
  ins: string;
  description: string;
  amount: number | null;
  eligibleAmount: number | null;
  balanceBefore: number;
  balanceAfter: number;
  pointsBefore: number;
  pointsAfter: number;
  ok: boolean;
  statusWord: string;
  durationMs: number;
  actorId: string | null;
  actorName: string | null;
  receiptCode: string | null;
  paymentMethod: string | null;
  note: string | null;
  apdus: ApduStep[];
};

export type StaffTopupSummary = {
  staffId: string;
  staffName: string;
  count: number;
  cashTotal: number;
  transferTotal: number;
  grandTotal: number;
};

export type DashboardStats = {
  totalCards: number;
  activeCards: number;
  lockedCards: number;
  revokedCards: number;
  totalBalance: number;
  totalPoints: number;
  cashTopupTotal: number;
  transferTopupTotal: number;
  debitTotal: number;
  staffTopups: StaffTopupSummary[];
};

export type OverviewPayload = {
  connected: boolean;
  source: string;
  postgresConnected: boolean;
  card: CardState;
  cards: CardState[];
  services: ServiceItem[];
  posMenu: SalonMenuItem[];
  stats: DashboardStats;
  transactions: TxRecord[];
};

export type SecurityLabResult = {
  scenario: string;
  passed: boolean;
  statusWord: string;
  message: string;
  card: CardState;
};

export type ToastItem = {
  id: number;
  tone: 'ok' | 'err' | 'info';
  message: string;
};

// Chuẩn 100% theo DAC_TA_JAVA_CARD.md (00 Bạc, 01 Vàng, 02 Kim Cương)
export const TIER_LABELS = ['Hạng Bạc', 'Hạng Vàng', 'Hạng Kim Cương'] as const;
export const TIER_SHORT = ['BẠC', 'VÀNG', 'KIM CƯƠNG'] as const;

export const money = new Intl.NumberFormat('vi-VN');

export function tierLabel(tier: number): string {
  return TIER_LABELS[tier] ?? `Hạng ${tier}`;
}

export function moneyToVietnamese(amount: number): string {
  if (!Number.isFinite(amount) || amount <= 0) return 'Không đồng';
  const units = ['', 'nghìn', 'triệu', 'tỷ'];
  const digits = ['không', 'một', 'hai', 'ba', 'bốn', 'năm', 'sáu', 'bảy', 'tám', 'chín'];
  const readTriple = (n: number, full: boolean): string => {
    const h = Math.floor(n / 100);
    const t = Math.floor((n % 100) / 10);
    const o = n % 10;
    const parts: string[] = [];
    if (h > 0 || full) parts.push(`${digits[h]} trăm`);
    if (t > 1) {
      parts.push(`${digits[t]} mươi`);
      if (o === 1) parts.push('mốt');
      else if (o === 5) parts.push('lăm');
      else if (o > 0) parts.push(digits[o]);
    } else if (t === 1) {
      parts.push('mười');
      if (o === 5) parts.push('lăm');
      else if (o > 0) parts.push(digits[o]);
    } else if (o > 0) {
      if (h > 0 || full) parts.push('lẻ');
      parts.push(digits[o]);
    }
    return parts.join(' ');
  };
  const groups: number[] = [];
  let rem = Math.floor(amount);
  while (rem > 0) {
    groups.push(rem % 1000);
    rem = Math.floor(rem / 1000);
  }
  const out: string[] = [];
  for (let i = groups.length - 1; i >= 0; i--) {
    if (groups[i] === 0) continue;
    out.push(`${readTriple(groups[i], i < groups.length - 1)} ${units[i]}`.trim());
  }
  const text = `${out.join(' ')} đồng`;
  return text.charAt(0).toUpperCase() + text.slice(1);
}
