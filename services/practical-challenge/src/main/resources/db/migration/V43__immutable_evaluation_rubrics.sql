-- Additive transition: existing profiles, weights and corrections are retained.
-- Legacy attempts are pinned once by the application, preferring stored corrections.
ALTER TABLE evaluation_profiles ADD COLUMN owner_challenge_id varchar(36);
ALTER TABLE evaluation_profiles ADD COLUMN base_profile_id uuid;
ALTER TABLE evaluation_profiles ADD CONSTRAINT fk_rubric_owner
    FOREIGN KEY (owner_challenge_id) REFERENCES practical_challenges (practical_challenge_id);
ALTER TABLE evaluation_profiles ADD CONSTRAINT fk_rubric_base
    FOREIGN KEY (base_profile_id) REFERENCES evaluation_profiles (evaluation_profile_id);
CREATE UNIQUE INDEX uq_custom_rubric_version
    ON evaluation_profiles (owner_challenge_id, version);
ALTER TABLE practical_challenges ADD COLUMN evaluation_profile_id uuid;
ALTER TABLE practical_challenges ADD CONSTRAINT fk_challenge_rubric
    FOREIGN KEY (evaluation_profile_id) REFERENCES evaluation_profiles (evaluation_profile_id);
ALTER TABLE attempts ADD COLUMN evaluation_profile_id uuid;
ALTER TABLE attempts ADD CONSTRAINT fk_attempt_rubric
    FOREIGN KEY (evaluation_profile_id) REFERENCES evaluation_profiles (evaluation_profile_id);
