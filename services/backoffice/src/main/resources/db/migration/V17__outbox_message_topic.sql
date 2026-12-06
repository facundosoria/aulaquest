-- MVP Sprint 1 · S3 (H10): destination topic per outbox row.
-- NULL keeps the previous behaviour: the row goes to the default topic
-- (outbox.publisher.topic, administration.events). A row with a topic, for
-- instance the notifications topic assigned by T11, is published there and,
-- when it exhausts its retries, to "{topic}.DLT" (T11 convention).
ALTER TABLE administration.outbox_message
    ADD COLUMN topic VARCHAR(255);
