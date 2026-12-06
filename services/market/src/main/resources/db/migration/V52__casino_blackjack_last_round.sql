-- Casino blackjack: result of the last settled round, kept on the table as JSON text so players can see it.
-- Additive only: one nullable column; existing rows stay empty until their next round settles.
ALTER TABLE casino_tables ADD COLUMN last_round TEXT;
