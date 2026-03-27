CREATE TABLE order_states (
    order_id        VARCHAR(36)  PRIMARY KEY,
    idempotency_key VARCHAR(255) UNIQUE,
    status          VARCHAR(50)  NOT NULL,
    order_request_json TEXT,
    step_results_json  TEXT,
    failure_reason     TEXT,
    created_at      TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP    NOT NULL DEFAULT NOW(),
    version         BIGINT       NOT NULL DEFAULT 0
);

CREATE INDEX idx_order_states_idempotency_key ON order_states (idempotency_key);
CREATE INDEX idx_order_states_status          ON order_states (status);
CREATE INDEX idx_order_states_created_at      ON order_states (created_at DESC);
