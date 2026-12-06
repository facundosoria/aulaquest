-- Teacher reopening (student exception): the closing instant the Roadmap gate granted one student,
-- frozen on the attempt when it opens. NULL means "no student exception": every reader keeps the
-- pinned version due date, exactly as before this column existed.
ALTER TABLE attempt
    ADD COLUMN effective_closes_at TIMESTAMP NULL;
