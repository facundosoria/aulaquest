-- V212 immutable criterion and dimension snapshots for grade adjustments.
--
-- A professor can rectify individual rubric criteria or correction-engine dimensions instead of
-- overriding only the global grade. Each criterion-based revision records its complete snapshot
-- of criteria or dimensions in attempt_grade_adjustment_criteria, sealed against updates and
-- deletes just like the parent attempt_grade_adjustments row.

ALTER TABLE attempt_grade_adjustments
    ADD COLUMN required_minimums_met boolean,
    ADD COLUMN criteria_revision boolean NOT NULL DEFAULT false;

CREATE TABLE attempt_grade_adjustment_criteria (
    adjustment_id    uuid NOT NULL REFERENCES attempt_grade_adjustments (id),
    criterion_id     varchar(100) NOT NULL CHECK (char_length(btrim(criterion_id)) > 0),
    label            text,
    kind             varchar(16) NOT NULL CHECK (kind IN ('CRITERION', 'DIMENSION')),
    weight           numeric NOT NULL CHECK (weight BETWEEN 0 AND 100),
    effective_weight numeric NOT NULL CHECK (effective_weight BETWEEN 0 AND 100),
    score            numeric NOT NULL CHECK (score BETWEEN 0 AND 100),
    contribution     numeric NOT NULL CHECK (contribution >= 0),
    minimum          numeric CHECK (minimum IS NULL OR minimum BETWEEN 0 AND 100),
    minimum_met      boolean,
    not_applicable   boolean NOT NULL DEFAULT false,
    edited           boolean NOT NULL,
    source           varchar(32),
    capped           boolean,
    PRIMARY KEY (adjustment_id, criterion_id),
    CONSTRAINT ck_attempt_grade_adjustment_criteria_criterion_fields
        CHECK (kind <> 'CRITERION' OR capped IS NULL),
    CONSTRAINT ck_attempt_grade_adjustment_criteria_dimension_fields
        CHECK (kind <> 'DIMENSION' OR (
            minimum IS NULL
            AND minimum_met IS NULL
            AND criterion_id IN ('CORRECTNESS', 'STYLE', 'COMPLEXITY', 'PERFORMANCE', 'CUSTOM_CRITERIA')
        ))
);

CREATE TRIGGER attempt_grade_adjustment_criteria_immutable
    BEFORE UPDATE OR DELETE ON attempt_grade_adjustment_criteria
    FOR EACH ROW EXECUTE FUNCTION reject_grade_adjustment_mutation();
