-- V81 attempt grading mode: how the Motor grades the attempt (AUTOMATIC, MANUAL or MIXED), taken from the
-- challenge version the Motor pinned when it opened the attempt and sent with the attempt creation.
--
-- The column is nullable on purpose: attempts created before this change, and attempts opened by a Motor that
-- does not send the field yet, have an unknown mode. An unknown mode never blocks a grade adjustment; the
-- Motor refuses the adjustment of a MANUAL or MIXED attempt by itself. The application never updates it.

ALTER TABLE attempts ADD COLUMN grading_mode varchar(32);
