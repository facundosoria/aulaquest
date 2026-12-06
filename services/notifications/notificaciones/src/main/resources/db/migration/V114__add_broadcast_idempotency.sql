-- Idempotency for diffusion creation and for appending another message to a campaign.
-- A retry with the same key returns the previous result instead of sending twice.
ALTER TABLE chat_broadcast
    ADD COLUMN request_id VARCHAR(160);

CREATE UNIQUE INDEX uq_chat_broadcast_sender_request
    ON chat_broadcast (sender_id, request_id)
    WHERE request_id IS NOT NULL;

ALTER TABLE chat_broadcast_message
    ADD COLUMN request_id VARCHAR(160);

CREATE UNIQUE INDEX uq_chat_broadcast_message_request
    ON chat_broadcast_message (broadcast_id, request_id)
    WHERE request_id IS NOT NULL;
