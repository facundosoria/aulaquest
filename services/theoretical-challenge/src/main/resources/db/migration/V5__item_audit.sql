-- V5: Audit trail of the bank administration (HU11 CA4).
--
-- One row per alta, edicion and baja: who did what, on which item, and when. It
-- keeps no criterion nor statement, and no foreign key to the item on purpose, so
-- the trail survives whatever happens to the item row (CI-76: timestamptz).

CREATE TABLE IF NOT EXISTS teoricos.item_audit (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL,
    author_id VARCHAR(64) NOT NULL,
    operation VARCHAR(20) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_item_audit_item_id ON teoricos.item_audit(item_id);
