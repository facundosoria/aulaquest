-- Logical removal of a failed variant: the row stays for audit and its attempts, but the pool hides it.
ALTER TABLE practical_challenges ADD COLUMN removed_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE practical_challenges ADD COLUMN removed_by VARCHAR(255);
