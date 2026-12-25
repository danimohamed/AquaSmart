CREATE TABLE activity.forecast_events (
    prediction_id uuid PRIMARY KEY,
    received_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX activity_recent ON activity.forecast_events (received_at DESC);
