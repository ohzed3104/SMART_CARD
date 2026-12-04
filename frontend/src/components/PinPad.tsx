import { Delete } from 'lucide-react';

type Props = {
  value: string;
  onChange: (next: string) => void;
  disabled?: boolean;
};

export function PinPad({ value, onChange, disabled }: Props) {
  const pushDigit = (d: string) => {
    if (disabled || value.length >= 6) return;
    onChange(value + d);
  };

  const backspace = () => {
    if (disabled || !value.length) return;
    onChange(value.slice(0, -1));
  };

  return (
    <div className="pinpad">
      <div className="pinpad-dots" aria-label={`Đã nhập ${value.length} trên 6 chữ số`}>
        {[0, 1, 2, 3, 4, 5].map((idx) => (
          <span key={idx} className={`pin-dot ${idx < value.length ? 'filled' : ''}`} />
        ))}
      </div>
      <div className="pinpad-keys">
        {['1', '2', '3', '4', '5', '6', '7', '8', '9'].map((d) => (
          <button key={d} type="button" className="pin-key" disabled={disabled} onClick={() => pushDigit(d)}>
            {d}
          </button>
        ))}
        <button type="button" className="pin-key muted" disabled={disabled} onClick={() => onChange('')}>
          Xóa
        </button>
        <button type="button" className="pin-key" disabled={disabled} onClick={() => pushDigit('0')}>
          0
        </button>
        <button type="button" className="pin-key muted" disabled={disabled} onClick={backspace} aria-label="Xóa 1 số">
          <Delete size={16} />
        </button>
      </div>
    </div>
  );
}
