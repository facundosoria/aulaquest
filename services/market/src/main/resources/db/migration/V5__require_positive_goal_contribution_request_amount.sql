-- US-9464: accepted contributions have a strictly positive effective amount.
-- Fail migration if any pre-existing request violates the tightened invariant.
ALTER TABLE goal_contribution_request
    DROP CONSTRAINT IF EXISTS chk_goal_contribution_request_amounts_non_negative;

ALTER TABLE goal_contribution_request
    ADD CONSTRAINT chk_goal_contribution_request_effective_amount_positive
    CHECK (effective_amount > 0
       AND (requested_amount IS NULL OR requested_amount >= 0));
