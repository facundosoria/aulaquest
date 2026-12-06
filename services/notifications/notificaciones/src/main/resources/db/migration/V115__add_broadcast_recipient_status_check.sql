-- The application only writes these two statuses; let the database enforce the same invariant.
ALTER TABLE chat_broadcast_recipient
    ADD CONSTRAINT ck_chat_broadcast_recipient_status
        CHECK (status IN ('SENT', 'FAILED'));
