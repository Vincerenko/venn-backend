CREATE SEQUENCE customer_seq;
CREATE SEQUENCE load_attempt_seq;

-- One row per customer, locked while a load is being decided.
CREATE TABLE customer (
    id          BIGINT DEFAULT nextval('customer_seq') PRIMARY KEY,
    customer_id VARCHAR(64) NOT NULL UNIQUE
);

CREATE TABLE load_attempt (
    id              BIGINT DEFAULT nextval('load_attempt_seq') PRIMARY KEY,
    customer_row_id BIGINT NOT NULL REFERENCES customer (id),
    load_id         VARCHAR(64) NOT NULL,
    amount          DECIMAL(19, 4) NOT NULL CHECK (amount > 0),
    currency        CHAR(3) NOT NULL,
    attempted_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    accepted        BOOLEAN NOT NULL,
    decline_reason  VARCHAR(50),
    UNIQUE (customer_row_id, load_id),
    CHECK (accepted = (decline_reason IS NULL))
);

CREATE INDEX idx_load_attempt_time ON load_attempt (customer_row_id, attempted_at);
