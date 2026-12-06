-- Rollback: U62__drop_manual_correction_deadline_triggers.sql
-- Description: Removes the manual correction deadline templates, triggers and category mappings seeded by V62.

DELETE FROM notification_type_category WHERE notification_type IN ('MANUAL_CORRECTION_DUE_SOON', 'MANUAL_CORRECTION_HANDED_TO_AI', 'MANUAL_CORRECTION_WITHOUT_SUGGESTION');

DELETE FROM notification_trigger_catalog WHERE trigger_id IN ('MANUAL_CORRECTION_DUE_SOON', 'MANUAL_CORRECTION_HANDED_TO_AI', 'MANUAL_CORRECTION_WITHOUT_SUGGESTION');

DELETE FROM notification_templates WHERE event_type IN ('MANUAL_CORRECTION_DUE_SOON', 'MANUAL_CORRECTION_HANDED_TO_AI', 'MANUAL_CORRECTION_WITHOUT_SUGGESTION');
