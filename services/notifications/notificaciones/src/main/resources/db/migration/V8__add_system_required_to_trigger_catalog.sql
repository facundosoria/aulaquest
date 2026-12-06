-- US2/US3 T15 prerequisite: mark triggers that are mandatory and therefore cannot be
-- administratively disabled. V7 is notification templates on develop, so this column lands as V8.
ALTER TABLE notification_trigger_catalog
    ADD COLUMN system_required BOOLEAN NOT NULL DEFAULT false;
