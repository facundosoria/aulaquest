-- Owner token of a practical challenge copy. A retry that takes over an expired IN_PROGRESS row gets a new
-- token, and only the holder of the current one may complete the copy or mark it failed, so an original attempt
-- that is still alive cannot overwrite the outcome of the retry that now owns the row. Additive and nullable:
-- rows created before it carry no token and are matched by the absence of one.
ALTER TABLE practical_challenge_copies ADD COLUMN claim_token varchar(36);
