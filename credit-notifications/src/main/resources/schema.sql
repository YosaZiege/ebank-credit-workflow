CREATE TABLE IF NOT EXISTS credit_notification (
    event_id UUID PRIMARY KEY,
    customer_id VARCHAR(128) NOT NULL,
    reference VARCHAR(40) NOT NULL,
    status VARCHAR(10) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS notification_customer ON credit_notification(customer_id, occurred_at);
