-- US-7697 T03: widen the CHECK on orders.cancellation_reason for CONFIRMATION_DEADLINE_EXCEEDED.
-- Why: Hibernate 6 generates a CHECK for @Enumerated(STRING) columns, and ddl-auto=update
-- never widens it, so inserting the new value fails until this script runs.
-- When: run BEFORE deploying this version, inside one database transaction.
-- Idempotent: it drops every CHECK on orders that mentions cancellation_reason and recreates one.
-- The value list mirrors OrderCancellationReason; update it whenever the enum changes.

-- Preflight (read-only): current CHECK constraints on orders that mention cancellation_reason.
SELECT con.conname, pg_get_constraintdef(con.oid) AS definition
FROM pg_constraint con
WHERE con.conrelid = 'orders'::regclass
  AND con.contype = 'c'
  AND pg_get_constraintdef(con.oid) ILIKE '%cancellation_reason%';

BEGIN;

-- The generated constraint name may vary, so drop every matching CHECK by its definition.
DO $$
DECLARE
    constraint_row RECORD;
BEGIN
    FOR constraint_row IN
        SELECT con.conname
        FROM pg_constraint con
        WHERE con.conrelid = 'orders'::regclass
          AND con.contype = 'c'
          AND pg_get_constraintdef(con.oid) ILIKE '%cancellation_reason%'
    LOOP
        EXECUTE format('ALTER TABLE orders DROP CONSTRAINT %I', constraint_row.conname);
    END LOOP;
END $$;

ALTER TABLE orders
    ADD CONSTRAINT orders_cancellation_reason_check
    CHECK (cancellation_reason IN ('ITEM_PROVISION_FAILED', 'HOLD_NOT_SETTLED', 'CONFIRMATION_DEADLINE_EXCEEDED', 'ITEM_CREDIT_FAILED'));

COMMIT;
