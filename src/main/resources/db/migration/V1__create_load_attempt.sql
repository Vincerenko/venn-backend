CREATE TABLE processing_lock (
    lock_id INTEGER PRIMARY KEY
);
INSERT INTO processing_lock (lock_id) VALUES (1);

CREATE TABLE load_attempt (
    customer_id    VARCHAR(255) NOT NULL,
    load_id        VARCHAR(255) NOT NULL,
    amount_cents   BIGINT NOT NULL CHECK (amount_cents > 0),
    attempted_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    load_day       DATE NOT NULL,
    week_start     DATE NOT NULL,
    accepted       BOOLEAN NOT NULL,
    decline_reason VARCHAR(50),
    PRIMARY KEY (customer_id, load_id),
    CHECK (accepted = (decline_reason IS NULL))
);

CREATE INDEX idx_load_attempt_week ON load_attempt (customer_id, week_start);
