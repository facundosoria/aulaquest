-- Casino phase 3 (truco): tables say their game, truco tables may have an invitation code,
-- and seats go up to 6 and remember since when their player is absent.
-- Additive only: existing tables are blackjack tables and keep every value.
ALTER TABLE casino_tables ADD COLUMN game VARCHAR(30) NOT NULL DEFAULT 'BLACKJACK';
ALTER TABLE casino_tables ADD CONSTRAINT chk_casino_table_game CHECK (game IN ('BLACKJACK', 'TRUCO'));
-- Empty for blackjack tables and for truco tables open to anyone.
ALTER TABLE casino_tables ADD COLUMN invite_code VARCHAR(12);
ALTER TABLE casino_tables ADD CONSTRAINT uk_casino_table_invite_code UNIQUE (invite_code);

ALTER TABLE casino_table_seats DROP CONSTRAINT chk_casino_table_seat_no;
ALTER TABLE casino_table_seats ADD CONSTRAINT chk_casino_table_seat_no CHECK (seat_no BETWEEN 1 AND 6);
-- First timed-out turn of the current run; empty while the player keeps playing.
ALTER TABLE casino_table_seats ADD COLUMN absent_since TIMESTAMP(6) WITHOUT TIME ZONE;
