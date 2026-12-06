-- Life Accounting moved for a rectification (contract Accounting-Motor v0.2, section 8); null when the answer
-- carried none, as before Accounting's stage 2.
ALTER TABLE attempt_result_propagation
    ADD COLUMN life_delta INTEGER;
