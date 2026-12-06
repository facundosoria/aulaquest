-- node.content-required invariant: an available CONTENT node needs material, that is a
-- content_id or a non-blank resource_url. Derived by condition (no ids from any environment),
-- so it holds in every database. Idempotent: a second run finds nothing left to switch off.
UPDATE node
SET available = FALSE
WHERE type = 'CONTENT'
  AND available = TRUE
  AND deleted_at IS NULL
  AND content_id IS NULL
  AND (resource_url IS NULL OR TRIM(resource_url) = '');
