CREATE TABLE IF NOT EXISTS customer_card_mirror (
  customer_id BIGINT PRIMARY KEY,
  card_id VARCHAR(32) NOT NULL UNIQUE,
  full_name VARCHAR(64) NOT NULL,
  tier SMALLINT NOT NULL CHECK (tier BETWEEN 0 AND 2),
  photo_path TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS wallet_transaction_mirror (
  id BIGSERIAL PRIMARY KEY,
  card_id VARCHAR(32) NOT NULL,
  tx_id BIGINT NOT NULL,
  instruction SMALLINT NOT NULL,
  amount BIGINT,
  points BIGINT,
  status INTEGER NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (card_id, tx_id)
);

CREATE TABLE IF NOT EXISTS customer_accounts (
  phone VARCHAR(20) PRIMARY KEY,
  password_hash VARCHAR(128) NOT NULL,
  salt VARCHAR(64) NOT NULL,
  customer_id BIGINT NOT NULL UNIQUE,
  full_name VARCHAR(64) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS salon_bookings (
  id VARCHAR(24) PRIMARY KEY,
  customer_id BIGINT NOT NULL,
  card_id VARCHAR(32) NOT NULL,
  customer_name VARCHAR(64) NOT NULL,
  services_json TEXT NOT NULL,
  total_amount BIGINT NOT NULL,
  eligible_amount BIGINT NOT NULL,
  stylist VARCHAR(64) NOT NULL,
  branch_code VARCHAR(8) NOT NULL DEFAULT 'RS01',
  appointment_time VARCHAR(40) NOT NULL,
  status VARCHAR(20) NOT NULL,
  note TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS sepay_topup_orders (
  id VARCHAR(24) PRIMARY KEY,
  order_code VARCHAR(32) NOT NULL UNIQUE,
  customer_id BIGINT NOT NULL,
  card_id VARCHAR(32) NOT NULL,
  amount BIGINT NOT NULL,
  status VARCHAR(20) NOT NULL,
  sepay_tx_id VARCHAR(64) UNIQUE,
  qr_url TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  paid_at TIMESTAMPTZ
);
