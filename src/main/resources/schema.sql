CREATE TABLE IF NOT EXISTS processing_lock (
    lock_id INTEGER PRIMARY KEY
);
INSERT INTO processing_lock (lock_id) VALUES (1) ON CONFLICT (lock_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS load_attempt (
    customer_id VARCHAR(255) NOT NULL,
    load_id VARCHAR(255) NOT NULL,
    amount_cents BIGINT NOT NULL CHECK (amount_cents > 0),
    attempted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    load_day DATE NOT NULL,
    week_start DATE NOT NULL,
    accepted BOOLEAN NOT NULL,
    PRIMARY KEY (customer_id, load_id)
);

CREATE INDEX IF NOT EXISTS idx_attempt_day ON load_attempt(customer_id, load_day, accepted);
CREATE INDEX IF NOT EXISTS idx_attempt_week ON load_attempt(customer_id, week_start, accepted);
