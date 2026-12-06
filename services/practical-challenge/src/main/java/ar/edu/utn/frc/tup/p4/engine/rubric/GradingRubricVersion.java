package ar.edu.utn.frc.tup.p4.engine.rubric;

import java.util.UUID;

/**
 * An immutable, challenge-scoped rubric snapshot intended for attempt-start binding.
 * Version allocation, persistence and attempt binding belong to the application layer, not this value object.
 * @param versionId exact version identity
 * @param challengeId owning practical challenge
 * @param version positive challenge-local version number
 * @param promptTemplateVersion exact platform prompt template to use with these instructions
 * @param rubric public criteria and private teacher instructions
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition"})
public record GradingRubricVersion(UUID versionId, String challengeId, int version,
                                  String promptTemplateVersion, GradingRubric rubric) {

    /**
     * Validates a snapshot without resolving mutable defaults or generating a new identity.
     * @param versionId exact version identity
     * @param challengeId owning challenge
     * @param version positive version number
     * @param promptTemplateVersion exact prompt template identity
     * @param rubric immutable rubric content
     */
    public GradingRubricVersion {
        if (versionId == null) {
            throw new IllegalArgumentException("A rubric version identity is required");
        }
        if (challengeId == null || challengeId.isBlank()) {
            throw new IllegalArgumentException("A challenge identity is required");
        }
        if (version < 1) {
            throw new IllegalArgumentException("The rubric version must be positive");
        }
        if (promptTemplateVersion == null || promptTemplateVersion.isBlank()) {
            throw new IllegalArgumentException("An exact prompt template version is required");
        }
        if (rubric == null) {
            throw new IllegalArgumentException("Rubric content is required");
        }
    }
}
