-- V59 grade adjustments of an attempt that a professor already corrected.
--
-- The automatic correction stays as it was (revision 1). A professor who confirms a different grade
-- appends a row with the next grade_revision; the rows are never edited or removed, so the history
-- of the grade is complete. delivery_status is HELD until the Motor contract is agreed: nothing
-- is sent to the Motor by this migration.

CREATE TABLE attempt_grade_adjustments (
    id              uuid PRIMARY KEY,
    attempt_id      varchar(36) NOT NULL,
    grade_revision  integer NOT NULL CHECK (grade_revision >= 2),
    previous_quality numeric(5,2) CHECK (previous_quality BETWEEN 0 AND 100),
    quality         numeric(5,2) NOT NULL CHECK (quality BETWEEN 0 AND 100),
    reason          text NOT NULL CHECK (char_length(reason) BETWEEN 1 AND 2000),
    performed_by    varchar(64) NOT NULL,
    confirmed_at    timestamptz NOT NULL,
    correction_id   uuid NOT NULL,
    code_review_id  uuid,
    delivery_status varchar(16) NOT NULL DEFAULT 'HELD'
        CHECK (delivery_status IN ('HELD', 'PENDING', 'DELIVERED', 'REJECTED')),
    CONSTRAINT uq_attempt_grade_adjustments_revision UNIQUE (attempt_id, grade_revision),
    CONSTRAINT fk_attempt_grade_adjustments_review FOREIGN KEY (code_review_id)
        REFERENCES attempt_code_reviews (review_id)
);

-- The unique (attempt_id, grade_revision) constraint is also the index that reads the history of an attempt.

-- The grade itself is immutable: only delivery_status may change, once the Motor delivery exists.
-- Rows are never deleted.
CREATE FUNCTION reject_grade_adjustment_mutation() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Grade adjustments are immutable' USING ERRCODE = 'check_violation';
    END IF;
    IF (NEW.id, NEW.attempt_id, NEW.grade_revision, NEW.previous_quality, NEW.quality, NEW.reason,
        NEW.performed_by, NEW.confirmed_at, NEW.correction_id, NEW.code_review_id)
        IS DISTINCT FROM (OLD.id, OLD.attempt_id, OLD.grade_revision, OLD.previous_quality, OLD.quality, OLD.reason,
        OLD.performed_by, OLD.confirmed_at, OLD.correction_id, OLD.code_review_id) THEN
        RAISE EXCEPTION 'Only the delivery status of a grade adjustment can change'
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER attempt_grade_adjustments_immutable
    BEFORE UPDATE OR DELETE ON attempt_grade_adjustments
    FOR EACH ROW EXECUTE FUNCTION reject_grade_adjustment_mutation();
