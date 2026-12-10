CREATE TABLE IF NOT EXISTS payment (
                                       payment_id   UUID PRIMARY KEY,
                                       tenant_id    VARCHAR(128) NOT NULL,
    request_id   VARCHAR(128),
    currency     VARCHAR(3)   NOT NULL,
    amount_minor BIGINT       NOT NULL,
    status       VARCHAR(32)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL
    );
CREATE INDEX IF NOT EXISTS idx_payment_request_id ON payment (request_id);

CREATE TABLE IF NOT EXISTS payment_event (
                                             id          BIGSERIAL PRIMARY KEY,
                                             payment_id  UUID        NOT NULL,
                                             event_type  VARCHAR(64) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    payload     TEXT
    );
CREATE INDEX IF NOT EXISTS idx_payment_event_payment ON payment_event (payment_id, occurred_at);

CREATE TABLE IF NOT EXISTS payment_inbox (
                                             request_id        VARCHAR(128) PRIMARY KEY,
    tenant_id         VARCHAR(128) NOT NULL,
    payload           TEXT         NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    result_payment_id UUID,
    attempts          INT          NOT NULL DEFAULT 0,
    last_error        TEXT,
    next_attempt_at   TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL
    );
CREATE INDEX IF NOT EXISTS idx_inbox_status_created ON payment_inbox (status, created_at);
CREATE INDEX IF NOT EXISTS idx_inbox_tenant_status ON payment_inbox (tenant_id, status);

CREATE TABLE IF NOT EXISTS payment_outbox (
                                              id         BIGSERIAL PRIMARY KEY,
                                              payment_id UUID        NOT NULL,
                                              event_type VARCHAR(64) NOT NULL,
    payload    TEXT        NOT NULL,
    published  BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL
    );
CREATE INDEX IF NOT EXISTS idx_outbox_unpublished ON payment_outbox (published, id);
