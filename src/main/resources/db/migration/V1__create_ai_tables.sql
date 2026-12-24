-- PostgreSQL DDL migration for Tomato Live (OrderPulse) Spring AI module.
-- Applied automatically in development via spring.jpa.hibernate.ddl-auto=update;
-- run explicitly when managing production schema migrations manually.

CREATE TABLE IF NOT EXISTS delay_analyses (
    id                 UUID PRIMARY KEY,
    order_id           UUID NOT NULL,
    restaurant_id      UUID,
    event_reference    VARCHAR(120) NOT NULL,
    order_status       VARCHAR(30),
    delay_detected     BOOLEAN NOT NULL,
    reason             VARCHAR(40) NOT NULL,
    confidence         DOUBLE PRECISION NOT NULL CHECK (confidence >= 0.0 AND confidence <= 1.0),
    explanation        VARCHAR(1000) NOT NULL,
    recommended_action VARCHAR(500) NOT NULL,
    analysis_source    VARCHAR(40) NOT NULL,
    verified_facts     VARCHAR(1000),
    analyzed_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_delay_analyses_order_event UNIQUE (order_id, event_reference)
);

CREATE INDEX IF NOT EXISTS idx_delay_analyses_order_id ON delay_analyses (order_id);
CREATE INDEX IF NOT EXISTS idx_delay_analyses_reason_analyzed ON delay_analyses (reason, analyzed_at);
CREATE INDEX IF NOT EXISTS idx_delay_analyses_analyzed_at ON delay_analyses (analyzed_at);

CREATE TABLE IF NOT EXISTS support_conversation_history (
    id           UUID PRIMARY KEY,
    user_id      UUID NOT NULL,
    order_id     UUID NOT NULL,
    question     VARCHAR(500) NOT NULL,
    answer       VARCHAR(2000) NOT NULL,
    order_status VARCHAR(30),
    eta_minutes  INTEGER,
    source       VARCHAR(40) NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_support_history_user_created ON support_conversation_history (user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_support_history_order_id ON support_conversation_history (order_id);
