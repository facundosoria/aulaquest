package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Request to provision a Tema 05 workspace.
 *
 * @param attemptId Motor attempt ID
 * @param practicalChallengeId Motor challenge ID
 * @param studentId student ID
 * @param courseId course authorized by Roadmap
 * @param courseCohortId course cohort authorized by Roadmap
 * @param deadline attempt expiration instant in ISO-8601 UTC
 * @param llmAllowed effective AI permission: the node decision when it froze one, otherwise the
 *     pinned challenge version, always vetoed by the course cohort
 * @param gradingMode who grades the attempts of the pinned version; omitted when unknown
 * @param publicationId opaque publication the attempt is bound to; omitted unless a freeze was confirmed
 * @param aiRoles AI roles the node granted, or null when the challenge evaluator stays; omitted when null
 * @param courseSectionId Cursos section Roadmap reported the node is anchored to; omitted when unreported
 * @param activationRequired whether the asynchronous opening requires the explicit activation command
 * @param absoluteDeadline challenge absolute deadline for the pre-activation wait, or null
 * @param aiPolicy effective AI assistance level frozen for the attempt; omitted when not computed
 * @param attemptMode PRACTICE or ASSESSMENT; omitted when not computed
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalAttemptCreationRequest(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("practical_challenge_id")
        UUID practicalChallengeId,

        @JsonProperty("student_id")
        UUID studentId,

        @JsonProperty("course_id")
        UUID courseId,

        @JsonProperty("course_cohort_id")
        UUID courseCohortId,

        @JsonProperty("deadline")
        Instant deadline,

        @JsonProperty("llm_allowed")
        boolean llmAllowed,

        @JsonProperty("grading_mode")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        GradingMode gradingMode,

        @JsonProperty("publication_id")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String publicationId,

        @JsonProperty("ai_roles")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<String> aiRoles,

        @JsonProperty("course_section_id")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        UUID courseSectionId,

        @JsonProperty("activation_required")
        boolean activationRequired,

        @JsonProperty("absolute_deadline")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant absoluteDeadline,

        @JsonProperty("ai_policy")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AiPolicy aiPolicy,

        @JsonProperty("attempt_mode")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AttemptMode attemptMode) {

    /**
     * Backward-compatible constructor without a grading mode.
     *
     * @param targetAttemptId Motor attempt ID
     * @param targetChallengeId Motor challenge ID
     * @param targetStudentId student ID
     * @param targetCourseId course authorized by Roadmap
     * @param targetCourseCohortId course cohort authorized by Roadmap
     * @param targetDeadline attempt expiration instant in ISO-8601 UTC
     * @param targetLlmAllowed effective AI permission
     */
    public PracticalAttemptCreationRequest(
            UUID targetAttemptId,
            UUID targetChallengeId,
            UUID targetStudentId,
            UUID targetCourseId,
            UUID targetCourseCohortId,
            Instant targetDeadline,
            boolean targetLlmAllowed) {
        this(targetAttemptId, targetChallengeId, targetStudentId, targetCourseId, targetCourseCohortId,
                targetDeadline, targetLlmAllowed, null, null, null, null, false, null, null, null);
    }

    /**
     * Backward-compatible constructor for six-argument creation without an AI permission.
     *
     * @param targetAttemptId Motor attempt ID
     * @param targetChallengeId Motor challenge ID
     * @param targetStudentId student ID
     * @param targetCourseId course authorized by Roadmap
     * @param targetCourseCohortId course cohort authorized by Roadmap
     * @param targetDeadline attempt expiration instant in ISO-8601 UTC
     */
    public PracticalAttemptCreationRequest(
            UUID targetAttemptId,
            UUID targetChallengeId,
            UUID targetStudentId,
            UUID targetCourseId,
            UUID targetCourseCohortId,
            Instant targetDeadline) {
        this(targetAttemptId, targetChallengeId, targetStudentId, targetCourseId, targetCourseCohortId,
                targetDeadline, false, null, null, null, null, false, null, null, null);
    }

    /**
     * Backward-compatible constructor for four-argument creation.
     *
     * @param targetAttemptId Motor attempt ID
     * @param targetChallengeId Motor challenge ID
     * @param targetStudentId student ID
     * @param targetCourseId course authorized by Roadmap
     */
    public PracticalAttemptCreationRequest(
            UUID targetAttemptId,
            UUID targetChallengeId,
            UUID targetStudentId,
            UUID targetCourseId) {
        this(targetAttemptId, targetChallengeId, targetStudentId, targetCourseId, targetCourseId,
                null, false, null, null, null, null, false, null, null, null);
    }
}
