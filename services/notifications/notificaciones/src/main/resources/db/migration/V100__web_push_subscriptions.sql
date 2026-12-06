CREATE TABLE web_push_subscriptions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    endpoint TEXT NOT NULL,
    p256dh TEXT NOT NULL,
    auth TEXT NOT NULL,
    user_agent TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_web_push_subscriptions_user_endpoint UNIQUE (user_id, endpoint)
);

CREATE INDEX idx_web_push_subscriptions_user_id ON web_push_subscriptions (user_id);
