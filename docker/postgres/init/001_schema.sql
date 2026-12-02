CREATE TABLE IF NOT EXISTS customer_card_mirror (
  customer_id BIGINT PRIMARY KEY,
  card_id CHAR(32) NOT NULL UNIQUE,
  full_name VARCHAR(64) NOT NULL,
  tier SMALLINT NOT NULL CHECK (tier BETWEEN 0 AND 2),
  photo_path TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS wallet_transaction_mirror (
  id BIGSERIAL PRIMARY KEY,
  card_id CHAR(32) NOT NULL,
  tx_id BIGINT NOT NULL,
  instruction SMALLINT NOT NULL,
  amount BIGINT,
  points BIGINT,
  status INTEGER NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (card_id, tx_id)
);
