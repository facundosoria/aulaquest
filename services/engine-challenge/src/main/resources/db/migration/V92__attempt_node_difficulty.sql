-- #403: node difficulty override reported by the Roadmap gate when an attempt opens.
-- The override is frozen on the attempt so later course changes do not alter a running attempt.
-- NULL means "no override": the pinned challenge version difficulty stays in charge.
ALTER TABLE attempt
    ADD COLUMN node_difficulty VARCHAR(50) NULL;
