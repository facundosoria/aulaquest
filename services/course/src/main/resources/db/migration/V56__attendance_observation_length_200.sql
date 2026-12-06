-- The observation of an attendance record follows the same 200-character cap the entity, contract and service enforce.
ALTER TABLE attendance_record ALTER COLUMN observation TYPE VARCHAR(200);
