-- A request created without a preview still rings the bell once. The timestamp lets the service
-- tell the first notification from later blank retries of the same request.
ALTER TABLE chat_message_request
    ADD COLUMN notified_at TIMESTAMP WITH TIME ZONE;
