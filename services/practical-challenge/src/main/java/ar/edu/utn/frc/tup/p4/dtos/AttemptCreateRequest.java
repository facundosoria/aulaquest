package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptMode;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import org.hibernate.validator.constraints.UUID;

import java.time.Instant;
import java.util.List;

/**
 * Data to start an attempt on a practical challenge.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class AttemptCreateRequest {

    /** Maximum length accepted for the grading mode. */
    public static final int MAX_GRADING_MODE_LENGTH = 32;

    /**
     * The id of the attempt to create.
     */
    @NotBlank(message = "The attemptId is required")
    @UUID(message = "The attemptId must be a UUID")
    @JsonProperty("attempt_id")
    private String attemptId;

    /**
     * The id of the practical challenge being attempted.
     */
    @NotBlank(message = "The practical challenge id is required")
    @UUID(message = "The practical challenge id must be a UUID")
    @JsonProperty("practical_challenge_id")
    private String practicalChallengeId;

    /**
     * The id of the student starting the attempt.
     */
    @NotBlank(message = "The studentId is required")
    @UUID(message = "The studentId must be a UUID")
    @JsonProperty("student_id")
    private String studentId;

    /**
     * The course cohort in which the attempt is opened. Optional only when
     * {@link #courseId} is a UUID: Motor does not send it and identifies the
     * cohort through {@link #courseId}. When present it wins; when absent the
     * cohort is derived from {@link #courseId}.
     */
    @Schema(description = "Cohort in which the attempt is opened. Send it, or send course_id as a UUID "
            + "(at least one of the two is required). When present it wins over course_id.")
    @UUID(message = "The courseCohortId must be a UUID")
    @JsonProperty("course_cohort_id")
    private String courseCohortId;

    /**
     * The course id Motor resolved on its own side when it requested this
     * attempt, if any. It is persisted as-is and echoed back as
     * {@code requested_course_id}; it never selects the template (see
     * {@link #templateCommitSha}). Motor's {@code course_id} is its renamed
     * {@code course_cohort_id}, so it is also the fallback cohort when
     * {@link #courseCohortId} is absent, in which case it must be a UUID.
     */
    @Schema(description = "Course id Motor resolved; echoed as requested_course_id. When course_cohort_id is "
            + "absent it is the cohort and must be a UUID (otherwise the request is rejected with 400).")
    @JsonProperty("course_id")
    private String courseId;

    /**
     * The template commit sha Motor resolved on its own side when it
     * requested this attempt, if any. GitHub's template generate call cannot
     * pin a ref (see {@code GitHubProviderAdapter#createTemplateRepository}),
     * so this is recorded only so the caller can later compare it against the
     * {@code versionCommitSha} this service answers back and detect drift on
     * its own side; the base template is still always resolved from the
     * challenge's own {@code repositoryUrl}/{@code versionCommitSha}.
     */
    @JsonProperty("template_commit_sha")
    private String templateCommitSha;

    /**
     * The deadline of the attempt, decided by Motor (T03), which owns the
     * attempt lifecycle. Optional: without it the attempt is unlimited — the
     * assessment session is capped by the token lifetime alone and nothing
     * closes the attempt by expiry (Motor HU39). When present it must be
     * later than the moment the attempt is opened.
     */
    @Future(message = "The deadline must be in the future")
    @JsonProperty("deadline")
    private Instant deadline;

    /**
     * Whether the tutor and the AI evaluation are enabled for this attempt,
     * decided by the Engine from the challenge version. Optional and fail
     * closed: absent, null and false all deny; only an explicit true allows.
     */
    @JsonProperty("llm_allowed")
    private Boolean llmAllowed;

    /**
     * Optional evaluator roles requested for this attempt. It is a tri-state
     * override captured when the attempt is inserted: absent or {@code null}
     * keeps the challenge selection, an empty list asks for no AI assistant
     * ({@code INTERNAL}), and a list asks for the named roles. Only
     * {@code CORRECTOR} affects the evaluator; {@code TUTOR} and unknown names
     * are ignored, and {@code llm_allowed} is never derived from this list.
     * {@code CORRECTOR} selects {@code LLM} only when the challenge has a
     * rubric version with an approved prompt; otherwise the attempt stays
     * {@code INTERNAL} and the service logs a warning without rejecting it.
     */
    @Schema(description = "Tri-state AI role override captured at insertion. Omitted/null keeps the challenge "
            + "selection; [] means no AI assistant (INTERNAL); supported value CORRECTOR selects LLM only when "
            + "rubric content and its prompt are approved, otherwise INTERNAL. TUTOR and unknown values are "
            + "ignored, and llm_allowed is never derived from this list.",
            example = "[\"TUTOR\", \"CORRECTOR\"]", nullable = true)
    @JsonProperty("ai_roles")
    private List<String> aiRoles;

    /**
     * How the Motor grades the attempt ({@code AUTOMATIC}, {@code MANUAL} or {@code MIXED}), taken from the
     * challenge version it pinned when it opened the attempt. Optional: an absent value is an unknown mode.
     * Any value of up to 32 characters is accepted so that a mode the Motor adds later does not break the
     * creation of attempts; only {@code MANUAL} and {@code MIXED} change what this service does.
     */
    @Size(max = MAX_GRADING_MODE_LENGTH, message = "The grading mode must have at most 32 characters")
    @JsonProperty("grading_mode")
    private String gradingMode;

    /**
     * Stable identity of the published challenge snapshot the attempt starts from.
     * Optional for legacy and never-published challenges; when a publication exists,
     * the service verifies this value against its immutable snapshot before binding.
     */
    @UUID(message = "The publicationId must be a UUID")
    @JsonProperty("publication_id")
    private String publicationId;

    /**
     * Course section (unit or sub-unit) from which the attempt is opened, when the Motor knows it. Optional:
     * it is stored per attempt and forwarded to the tutor to scope its material; without it the tutor
     * searches the whole course.
     */
    @Schema(description = "Course section (unit or sub-unit) uuid used to scope the tutor material. Optional.")
    @UUID(message = "The courseSectionId must be a UUID")
    @JsonProperty("course_section_id")
    private String courseSectionId;

    /**
     * Opt-in of the activation lifecycle agreed with the Motor. Legacy callers omit
     * it, so their attempts keep the previous behaviour (data plane opens at READY).
     */
    @JsonProperty("activation_required")
    private Boolean activationRequired;

    /**
     * Absolute availability cap of the challenge version, decided by the Motor. It is
     * distinct from the academic {@code deadline}: the academic one is only applied at
     * activation, while this one already bounds the preparation and the desktop wait.
     */
    @Future(message = "The absolute deadline must be in the future")
    @JsonProperty("absolute_deadline")
    private Instant absoluteDeadline;

    /**
     * Effective AI policy the Engine froze for the attempt ({@code NONE}, {@code SOCRATIC_TUTOR},
     * {@code ASSISTED} or {@code AGENT}). Optional: an Engine that predates the policy omits it and the
     * policy derives from {@code llm_allowed}. An unknown value fails closed to {@code NONE}.
     */
    @Schema(description = "Effective AI policy frozen by the Engine. Absent: derived from llm_allowed "
            + "(SOCRATIC_TUTOR when true, NONE otherwise). Unknown value: NONE.",
            allowableValues = {"NONE", "SOCRATIC_TUTOR", "ASSISTED", "AGENT"}, nullable = true)
    @JsonProperty("ai_policy")
    private String aiPolicy;

    /**
     * Whether the attempt belongs to an exam node ({@code ASSESSMENT}) or not ({@code PRACTICE}).
     * Optional: absent or unknown means {@code PRACTICE}.
     */
    @Schema(description = "PRACTICE or ASSESSMENT. Absent or unknown: PRACTICE.",
            allowableValues = {"PRACTICE", "ASSESSMENT"}, nullable = true)
    @JsonProperty("attempt_mode")
    private String attemptMode;

    /**
     * Returns the requested publication identity, or {@code null} when the caller
     * uses the legacy attempt contract.
     * @return publication UUID, or null
     */
    public java.util.UUID effectivePublicationId() {
        if (publicationId == null || publicationId.isBlank()) {
            return null;
        }
        try {
            return java.util.UUID.fromString(publicationId);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    /**
     * Resolves the grading mode that is stored with the attempt.
     * @return the mode trimmed and in upper case, or {@code null} when it is absent or blank
     */
    public String effectiveGradingMode() {
        if (gradingMode == null || gradingMode.isBlank()) {
            return null;
        }
        return gradingMode.trim().toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * Resolves the effective permission of the request. An absent or null flag
     * denies the LLM features.
     * @return true only for an explicit true
     */
    public boolean effectiveLlmAllowed() {
        return Boolean.TRUE.equals(llmAllowed);
    }

    /**
     * Resolves the AI policy stored with the attempt (contract 04). The policy the Engine sent is capped
     * to {@code NONE} when the effective {@code llm_allowed} is false; an absent policy derives from
     * {@code llm_allowed}; an unknown one fails closed.
     * @return the policy wire name, never null
     */
    public String effectiveAiPolicy() {
        return AiPolicy.effective(aiPolicy, effectiveLlmAllowed()).name();
    }

    /**
     * Resolves the attempt mode stored with the attempt.
     * @return {@code ASSESSMENT} or {@code PRACTICE}; {@code PRACTICE} when absent or unknown
     */
    public String effectiveAttemptMode() {
        return AttemptMode.of(attemptMode).name();
    }

    /**
     * The cohort the attempt is opened in. An explicit {@code course_cohort_id}
     * wins. Motor sends only {@code course_id}, which is its renamed cohort
     * identifier, so a canonical UUID {@code course_id} is the fallback;
     * anything else yields no cohort instead of an invented one.
     * @return the cohort id, or {@code null} when none can be determined
     */
    public String effectiveCohortId() {
        if (courseCohortId != null && !courseCohortId.isBlank()) {
            return courseCohortId;
        }
        if (courseId == null || courseId.isBlank()) {
            return null;
        }
        try {
            return java.util.UUID.fromString(courseId).toString().equalsIgnoreCase(courseId) ? courseId : null;
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }

    /**
     * Bean-validation rule: every new attempt needs a cohort, so when
     * {@code course_cohort_id} is absent {@code course_id} must be a canonical
     * UUID.
     * @return whether a cohort can be determined from this request
     */
    @JsonIgnore
    @Schema(hidden = true)
    @AssertTrue(message = "course_cohort_id is required unless course_id is present and a UUID")
    public boolean isCohortResolvable() {
        return effectiveCohortId() != null;
    }

    /**
     * Compatibility constructor for callers that predate the grading mode: the mode is unknown.
     * @param initialAttemptId attempt id
     * @param initialChallengeId practical challenge id
     * @param initialStudentId learner id
     * @param initialCourseCohortId course cohort id
     * @param initialCourseId requested course id
     * @param initialTemplateCommitSha requested template commit sha
     * @param initialDeadline attempt deadline
     * @param initialLlmAllowed whether the tutor and the AI evaluation are enabled
     * @param initialAiRoles AI roles enabled for the attempt
     * @param initialGradingMode grading mode of the attempt
     * @param initialPublicationId requested publication id
     * @param initialCourseSectionId requested course section id
     */
    public AttemptCreateRequest(String initialAttemptId, String initialChallengeId, String initialStudentId,
            String initialCourseCohortId, String initialCourseId, String initialTemplateCommitSha,
            Instant initialDeadline, Boolean initialLlmAllowed, List<String> initialAiRoles, String initialGradingMode,
            String initialPublicationId, String initialCourseSectionId) {
        this(initialAttemptId, initialChallengeId, initialStudentId, initialCourseCohortId, initialCourseId,
                initialTemplateCommitSha, initialDeadline, initialLlmAllowed, initialAiRoles, initialGradingMode,
                initialPublicationId, initialCourseSectionId, null, null, null, null);
    }

    /**
     * Compatibility constructor for callers that predate the AI policy snapshot.
     * @param initialAttemptId attempt id
     * @param initialChallengeId practical challenge id
     * @param initialStudentId learner id
     * @param initialCourseCohortId course cohort id
     * @param initialCourseId requested course id
     * @param initialTemplateCommitSha requested template commit sha
     * @param initialDeadline attempt deadline
     * @param initialLlmAllowed whether the tutor and the AI evaluation are enabled
     * @param initialAiRoles AI roles enabled for the attempt
     * @param initialGradingMode grading mode of the attempt
     * @param initialPublicationId requested publication id
     * @param initialCourseSectionId requested course section id
     * @param initialActivationRequired opt-in of the activation lifecycle
     * @param initialAbsoluteDeadline absolute availability cap
     */
    public AttemptCreateRequest(String initialAttemptId, String initialChallengeId, String initialStudentId,
            String initialCourseCohortId, String initialCourseId, String initialTemplateCommitSha,
            Instant initialDeadline, Boolean initialLlmAllowed, List<String> initialAiRoles, String initialGradingMode,
            String initialPublicationId, String initialCourseSectionId, Boolean initialActivationRequired,
            Instant initialAbsoluteDeadline) {
        this(initialAttemptId, initialChallengeId, initialStudentId, initialCourseCohortId, initialCourseId,
                initialTemplateCommitSha, initialDeadline, initialLlmAllowed, initialAiRoles, initialGradingMode,
                initialPublicationId, initialCourseSectionId, initialActivationRequired, initialAbsoluteDeadline,
                null, null);
    }

    /**
     * Compatibility constructor for callers that predate the activation lifecycle.
     * @param initialAttemptId attempt id
     * @param initialChallengeId practical challenge id
     * @param initialStudentId learner id
     * @param initialCourseCohortId course cohort id
     * @param initialCourseId requested course id
     * @param initialTemplateCommitSha requested template commit sha
     * @param initialDeadline attempt deadline
     * @param initialLlmAllowed whether the tutor and the AI evaluation are enabled
     */
    public AttemptCreateRequest(String initialAttemptId, String initialChallengeId, String initialStudentId,
            String initialCourseCohortId, String initialCourseId, String initialTemplateCommitSha,
            Instant initialDeadline, Boolean initialLlmAllowed) {
        this(initialAttemptId, initialChallengeId, initialStudentId, initialCourseCohortId, initialCourseId,
                initialTemplateCommitSha, initialDeadline, initialLlmAllowed, null, null, null, null);
    }

    /**
     * Compatibility constructor for internal callers that have not yet
     * supplied the cohort or requested reference fields.
     * @param initialAttemptId attempt id
     * @param initialChallengeId practical challenge id
     * @param initialStudentId learner id
     */
    public AttemptCreateRequest(String initialAttemptId, String initialChallengeId, String initialStudentId) {
        this(initialAttemptId, initialChallengeId, initialStudentId, null, null, null, null, null, null, null, null,
                null);
    }

    /**
     * Convenience constructor with the required cohort identifier and no
     * optional requested reference fields.
     * @param initialAttemptId attempt id
     * @param initialChallengeId practical challenge id
     * @param initialStudentId learner id
     * @param initialCourseCohortId course cohort id
     */
    public AttemptCreateRequest(String initialAttemptId, String initialChallengeId, String initialStudentId,
            String initialCourseCohortId) {
        this(initialAttemptId, initialChallengeId, initialStudentId, initialCourseCohortId, null, null, null, null,
                null, null, null, null);
    }

    /**
     * Compatibility constructor for internal callers that supply the optional
     * requested reference fields without a cohort identifier.
     * @param initialAttemptId attempt id
     * @param initialChallengeId practical challenge id
     * @param initialStudentId learner id
     * @param initialCourseId requested course id
     * @param initialTemplateCommitSha requested template commit sha
     */
    public AttemptCreateRequest(String initialAttemptId, String initialChallengeId, String initialStudentId,
            String initialCourseId, String initialTemplateCommitSha) {
        this(initialAttemptId, initialChallengeId, initialStudentId, null, initialCourseId, initialTemplateCommitSha,
                null, null, null, null, null, null);
    }
}
