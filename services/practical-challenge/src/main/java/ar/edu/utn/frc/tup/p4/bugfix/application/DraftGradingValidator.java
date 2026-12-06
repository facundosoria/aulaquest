package ar.edu.utn.frc.tup.p4.bugfix.application;

import java.util.UUID;

/** Validates draft grading with the same contract used by saved exercises. */
public interface DraftGradingValidator {

    /**
     * Rejects invalid grading before retaining or executing a preview.
     * @param gradingConfig unchanged grading.yml from the submitted snapshot
     */
    void validate(String gradingConfig);

    /**
     * Validates the draft with the owning challenge organization.
     * @param gradingConfig unchanged grading.yml from the submitted snapshot
     * @param organizationId organization owning the challenge
     */
    default void validate(String gradingConfig, UUID organizationId) {
        validate(gradingConfig);
    }
}
