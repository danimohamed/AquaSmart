-- =============================================================================
-- Alert schema (owned exclusively by alert-service).
-- Series and predictions are referenced by UUID only: their schemas belong to
-- other services and are reached through REST.
-- =============================================================================

CREATE TABLE alert_rules (
    id                    UUID PRIMARY KEY,
    series_id             UUID            NOT NULL,
    series_label          VARCHAR(200),
    dataset_kind          VARCHAR(40)     NOT NULL,
    metric                VARCHAR(20)     NOT NULL,
    event_source          VARCHAR(20)     NOT NULL,
    upper_warning         NUMERIC(18, 6),
    upper_critical        NUMERIC(18, 6),
    lower_warning         NUMERIC(18, 6),
    lower_critical        NUMERIC(18, 6),
    severity              VARCHAR(20)     NOT NULL,
    sustained_points      INTEGER         NOT NULL DEFAULT 1,
    unit                  VARCHAR(40)     NOT NULL,
    evaluation_interval_minutes INTEGER,
    notify_webhook        VARCHAR(500),
    notify_email          VARCHAR(200),
    notify_console        BOOLEAN         NOT NULL DEFAULT TRUE,
    enabled               BOOLEAN         NOT NULL DEFAULT TRUE,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uq_alert_rule_series_metric_source UNIQUE (series_id, metric, event_source),
    CONSTRAINT ck_alert_rule_thresholds CHECK (
        upper_warning IS NOT NULL OR upper_critical IS NOT NULL
        OR lower_warning IS NOT NULL OR lower_critical IS NOT NULL),
    CONSTRAINT ck_alert_rule_order_upper CHECK (
        upper_warning IS NULL OR upper_critical IS NULL OR upper_warning < upper_critical),
    CONSTRAINT ck_alert_rule_order_lower CHECK (
        lower_warning IS NULL OR lower_critical IS NULL OR lower_critical < lower_warning)
);
CREATE INDEX idx_alert_rules_series ON alert_rules (series_id);
CREATE INDEX idx_alert_rules_kind ON alert_rules (dataset_kind);

CREATE TABLE alerts (
    id                UUID PRIMARY KEY,
    rule_id           UUID            NOT NULL REFERENCES alert_rules (id),
    series_id         UUID            NOT NULL,
    prediction_id     UUID,
    dedup_key         VARCHAR(200)    NOT NULL,
    severity          VARCHAR(20)     NOT NULL,
    status            VARCHAR(20)     NOT NULL,
    metric            VARCHAR(20)     NOT NULL,
    event_source      VARCHAR(20)     NOT NULL,
    direction         VARCHAR(10)     NOT NULL,
    threshold_value   NUMERIC(18, 6)  NOT NULL,
    observed_value    NUMERIC(18, 6)  NOT NULL,
    unit              VARCHAR(40)     NOT NULL,
    event_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    model             VARCHAR(20),
    model_version     VARCHAR(40),
    message           VARCHAR(500),
    first_occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    occurrences       INTEGER         NOT NULL DEFAULT 1,
    acknowledged_at   TIMESTAMP WITH TIME ZONE,
    acknowledged_by   VARCHAR(80),
    resolved_at       TIMESTAMP WITH TIME ZONE,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uq_alerts_dedup UNIQUE (dedup_key)
);
CREATE INDEX idx_alerts_series_event ON alerts (series_id, event_at DESC);
CREATE INDEX idx_alerts_status_severity ON alerts (status, severity);
CREATE INDEX idx_alerts_created ON alerts (created_at DESC);

CREATE TABLE notifications (
    id            UUID PRIMARY KEY,
    alert_id      UUID        NOT NULL REFERENCES alerts (id),
    channel       VARCHAR(20) NOT NULL,
    recipient     VARCHAR(200),
    status        VARCHAR(20) NOT NULL,
    detail        VARCHAR(1000),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);
CREATE INDEX idx_notifications_alert ON notifications (alert_id);
CREATE INDEX idx_notifications_created ON notifications (created_at DESC);
