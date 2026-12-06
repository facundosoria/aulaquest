-- Casino feature removal. Earlier casino migrations (V48, V49, V50, V52, V54) stay untouched: they are already applied
-- and Flyway validates their checksums.
--
-- No data is deleted. The casino tables are renamed to archived_casino_* so sessions, rounds and bank movements stay
-- available to reconcile buy-ins and payouts; no code reads them anymore. Pending CASINO_SESSION outbox rows are
-- left in place: the relay publishes them like any other row (hold releases are still accepted by Accounting).
-- Rollout: stop opening casino sessions and drain open sessions and pending payouts before deploying this version.
ALTER TABLE IF EXISTS casino_saved_plays RENAME TO archived_casino_saved_plays;
ALTER TABLE IF EXISTS casino_table_seats RENAME TO archived_casino_table_seats;
ALTER TABLE IF EXISTS casino_round_actions RENAME TO archived_casino_round_actions;
ALTER TABLE IF EXISTS casino_bank_movements RENAME TO archived_casino_bank_movements;
ALTER TABLE IF EXISTS casino_rounds RENAME TO archived_casino_rounds;
ALTER TABLE IF EXISTS casino_tables RENAME TO archived_casino_tables;
ALTER TABLE IF EXISTS casino_sessions RENAME TO archived_casino_sessions;
ALTER TABLE IF EXISTS casino_course_configs RENAME TO archived_casino_course_configs;
ALTER TABLE IF EXISTS casino_rooms RENAME TO archived_casino_rooms;
