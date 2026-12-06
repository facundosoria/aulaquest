-- The publication revision the Motor named when it opened an attempt. A published challenge can be edited, so the
-- background provisioning must build the student repository from that revision even if a newer one is frozen
-- meanwhile. Additive and nullable: older attempts and attempts of challenges that were never published have none.
ALTER TABLE attempts ADD COLUMN requested_publication_id uuid;
