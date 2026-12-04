import React from 'react';

type Props = {
  label: string;
  value: string;
  sub?: string;
  icon: React.ReactNode;
  tone: 'green' | 'purple' | 'blue' | 'amber' | 'red';
};

export function MetricCard({ label, value, sub, icon, tone }: Props) {
  return (
    <div className={`metric ${tone}`}>
      <div className="metric-icon">{icon}</div>
      <div className="metric-body">
        <small>{label}</small>
        <strong title={value}>{value}</strong>
        {sub && <span className="metric-sub">{sub}</span>}
      </div>
    </div>
  );
}
