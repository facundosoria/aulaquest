package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/**
 * Stable error codes of the engine, sent as the {@code code} member of every problem response
 * (platform common error contract, issue #270). The frontend chooses its text by this value only.
 * Engine business codes carry {@code ENGINE_}; validated provider codes retain {@code PRACTICAL_}.
 * A code is never renamed or reused: when it stops being emitted it is deprecated instead.
 */
@SuppressWarnings("PMD.CommentSize")
public enum EngineErrorCode {

    // Shared generic codes, identical in every platform service.
    /** Malformed JSON, a missing parameter or a parameter of the wrong type. */
    BAD_REQUEST,
    /** Request body or parameters that break a validation rule. */
    VALIDATION_ERROR,
    /** No valid identity. */
    UNAUTHENTICATED,
    /** Valid identity without the role the operation needs. */
    FORBIDDEN,
    /** Missing resource without a more specific engine code. */
    NOT_FOUND,
    /** Path the engine does not serve. */
    ROUTE_NOT_FOUND,
    /** HTTP method the path does not support. */
    METHOD_NOT_ALLOWED,
    /** Response media type the engine cannot produce. */
    NOT_ACCEPTABLE,
    /** Conflict with the current state without a more specific engine code. */
    CONFLICT,
    /** Request media type the engine cannot read. */
    UNSUPPORTED_MEDIA_TYPE,
    /** Unexpected failure; never carries internal details. */
    INTERNAL_ERROR,
    /** A dependency answered something unreadable or unexpected; see {@code params.dependency}. */
    BAD_GATEWAY,
    /** A dependency is down or timed out; see {@code params.dependency}. */
    SERVICE_UNAVAILABLE,

    // Validated Theoretical provider codes keep their original wire values.
    /** Theoretical provider cause: the student is outside the audience of the challenge (issue #579). */
    CHALLENGE_NOT_AVAILABLE_FOR_STUDENT,

    // Validated Practical provider and preflight codes keep their original wire values.
    /** Practical provider cause: attempt cohort invalid. */
    PRACTICAL_ATTEMPT_COHORT_INVALID,
    /** Practical provider cause: authoring eligibility unavailable. */
    PRACTICAL_AUTHORING_ELIGIBILITY_UNAVAILABLE,
    /** Practical provider cause: bug fix baseline not ready. */
    PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
    /** Practical provider cause: challenge content incomplete. */
    PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE,
    /** Practical provider cause: challenge not found. */
    PRACTICAL_CHALLENGE_NOT_FOUND,
    /** Practical provider cause: course git not configured. */
    PRACTICAL_COURSE_GIT_NOT_CONFIGURED,
    /** Practical provider cause: git credential rejected. */
    PRACTICAL_GIT_CREDENTIAL_REJECTED,
    /** Practical provider cause: git provider rate limited. */
    PRACTICAL_GIT_PROVIDER_RATE_LIMITED,
    /** Practical provider cause: grading prompt approval required. */
    PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED,
    /** Practical provider cause: professor git not configured. */
    PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED,
    /** Practical provider cause: provider unsupported. */
    PRACTICAL_PROVIDER_UNSUPPORTED,
    /** Practical provider cause: student git not configured. */
    PRACTICAL_STUDENT_GIT_NOT_CONFIGURED,
    /** Practical provider cause: template not ready. */
    PRACTICAL_TEMPLATE_NOT_READY,
    /** Practical provider cause: test source misplaced. */
    PRACTICAL_TEST_SOURCE_MISPLACED,
    /** Practical provider cause: workspace not configured. */
    PRACTICAL_WORKSPACE_NOT_CONFIGURED,
    /** Practical provider cause: workspace path invalid. */
    PRACTICAL_WORKSPACE_PATH_INVALID,
    /** Practical provider cause: workspace provisioning. */
    PRACTICAL_WORKSPACE_PROVISIONING,

    // Shared field codes, used inside errors[] (one entry per invalid field).
    /** A required field is missing or blank. */
    VALIDATION_REQUIRED,
    /** A text or list is shorter than allowed; see {@code params.min}. */
    VALIDATION_TOO_SHORT,
    /** A text or list is longer than allowed; see {@code params.max}. */
    VALIDATION_TOO_LONG,
    /** A number outside its accepted range; see {@code params.min} and {@code params.max}. */
    VALIDATION_OUT_OF_RANGE,
    /** A value that does not have the expected format. */
    VALIDATION_INVALID_FORMAT,
    /** A value that is not accepted; see {@code params.allowed} or {@code params.requires}. */
    VALIDATION_INVALID_VALUE,

    // Engine business codes: ENGINE_ followed by the internal AttemptBusinessException code.
    /** Accounting refused the life reservation of the attempt. */
    ENGINE_ACCOUNTING_RESERVATION_REJECTED,
    /** The student already has a pending attempt. */
    ENGINE_ACTIVE_ATTEMPT_EXISTS,
    /** An attempt already has a pending or applied reversal. */
    ENGINE_ATTEMPT_ALREADY_REVERSED,
    /** An attempt has no settled closure to reverse. */
    ENGINE_ATTEMPT_NOT_SETTLED,
    /** No reversal is recorded for the attempt. */
    ENGINE_REVERSAL_NOT_FOUND,
    /** The engine could not compute whether the course can be archived. */
    ENGINE_ARCHIVE_READINESS_UNAVAILABLE,
    /** The attempt is already closed. */
    ENGINE_ATTEMPT_ALREADY_CLOSED,
    /** A new attempt cannot be opened yet. */
    ENGINE_ATTEMPT_COOLDOWN_ACTIVE,
    /** The attempt does not exist. */
    ENGINE_ATTEMPT_NOT_FOUND,
    /** The attempt belongs to another student. */
    ENGINE_ATTEMPT_OWNERSHIP_FORBIDDEN,
    /** The attempt already has a result. */
    ENGINE_ATTEMPT_RESULT_CONFLICT,
    /** The challenge does not admit that attempt type. */
    ENGINE_ATTEMPT_TYPE_NOT_ALLOWED,
    /** No attempts left. */
    ENGINE_ATTEMPTS_EXHAUSTED,
    /** Editing an archived challenge. */
    ENGINE_CHALLENGE_ARCHIVED,
    /** The copy operation does not exist or belongs to another requester. */
    ENGINE_CHALLENGE_COPY_NOT_FOUND,
    /** The idempotency key was already used for another copy request. */
    ENGINE_CHALLENGE_COPY_KEY_CONFLICT,
    /** The destination course cohort does not exist in the caller's organization. */
    ENGINE_CHALLENGE_COPY_DESTINATION_NOT_FOUND,
    /** The caller may not read the origin cohort or does not author the origin challenge. */
    ENGINE_CHALLENGE_COPY_SOURCE_FORBIDDEN,
    /** The caller is not an active teacher of the destination course cohort. */
    ENGINE_CHALLENGE_COPY_DESTINATION_FORBIDDEN,
    /** Only a published challenge can be copied into another cohort. */
    ENGINE_CHALLENGE_COPY_SOURCE_NOT_PUBLISHED,
    /** Tema 04 refused theoretical challenge archival. */
    ENGINE_THEORETICAL_ARCHIVE_NOT_ALLOWED,
    /** Publishing a challenge without material. */
    ENGINE_CHALLENGE_INCOMPLETE,
    /** An active grading plan needs the automatic grading mode. */
    ENGINE_GRADING_PLAN_MODE_CONFLICT,
    /** The challenge does not exist. */
    ENGINE_CHALLENGE_NOT_FOUND,
    /** The challenge belongs to another professor. */
    ENGINE_CHALLENGE_NOT_OWNER,
    /** The challenge does not accept attempts before its opening instant. */
    ENGINE_CHALLENGE_NOT_OPEN_YET,
    /** Editing a version that is no longer the current one. */
    ENGINE_CHALLENGE_STALE_VERSION,
    /** The challenge cannot be attempted. */
    ENGINE_CHALLENGE_UNAVAILABLE,
    /** The challenge version does not exist. */
    ENGINE_CHALLENGE_VERSION_NOT_FOUND,
    /** The challenge has no version available for attempts. */
    ENGINE_CHALLENGE_VERSION_UNAVAILABLE,
    /** Concurrent writes on the same challenge; retrying later succeeds. */
    ENGINE_CHALLENGE_WRITE_CONTENTION,
    /** The idempotency key was reused with different challenge content. */
    ENGINE_IDEMPOTENCY_KEY_REUSED,
    /** A correction callback without a valid HMAC signature. */
    ENGINE_CALLBACK_SIGNATURE_INVALID,
    /** The caller has no access to the course. */
    ENGINE_COURSE_ACCESS_DENIED,
    /** The attempt is outside its time window. */
    ENGINE_INVALID_ATTEMPT_TIMING,
    /** Challenge status change that the lifecycle does not allow. */
    ENGINE_INVALID_STATE_TRANSITION,
    /** Late delivery refused by the late policy. */
    ENGINE_LATE_DELIVERY_REJECTED,
    /** Tema 05 reports a conflicting practical attempt. */
    ENGINE_PRACTICAL_ATTEMPT_CONFLICT,
    /** Tema 05 rejected the practical attempt request. */
    ENGINE_PRACTICAL_ATTEMPT_REJECTED,
    /** The practical attempt is in a state that does not allow the operation. */
    ENGINE_PRACTICAL_ATTEMPT_STATE_CONFLICT,
    /** The workspace failed before the practical attempt could start. */
    ENGINE_PRACTICAL_WORKSPACE_FAILED,
    /** Practical content not confirmed when opening an attempt. */
    ENGINE_PRACTICAL_CONTENT_NOT_READY,
    /** The practical publication freeze is not enabled in this deployment. */
    ENGINE_PUBLICATION_FREEZE_DISABLED,
    /** Only practical challenges have a publication freeze. */
    ENGINE_PUBLICATION_FREEZE_NOT_PRACTICAL,
    /** The challenge is not a draft any more, so its content is frozen already. */
    ENGINE_PUBLICATION_FREEZE_NOT_DRAFT,
    /** The freeze operation id was already used for another challenge. */
    ENGINE_PUBLICATION_FREEZE_OPERATION_REUSED,
    /** Tema 05 answered with an identity that differs from the one already confirmed. */
    ENGINE_PUBLICATION_FREEZE_IDENTITY_CONFLICT,
    /** Delivery not supported for practical attempts. */
    ENGINE_PRACTICAL_DELIVERY_NOT_SUPPORTED,
    /** Practical material edited before Tema 05 confirmed its content. */
    ENGINE_PRACTICAL_CONTENT_UNCONFIRMED,
    /** Roadmap does not know the requested resource. */
    ENGINE_ROADMAP_RESOURCE_NOT_FOUND,
    /** A manual grade above the maximum score of the challenge; see {@code params.max}. */
    ENGINE_SCORE_ABOVE_MAXIMUM,
    /** The student does not meet the requirements to attempt the challenge. */
    ENGINE_STUDENT_NOT_ELIGIBLE,
    /** Conflict while provisioning the theoretical attempt. */
    ENGINE_THEORETICAL_ATTEMPT_CONFLICT,
    /** Tema 04 rejected the theoretical attempt request. */
    ENGINE_THEORETICAL_ATTEMPT_REJECTED,
    /** The theoretical attempt is in a state that does not allow the operation. */
    ENGINE_THEORETICAL_ATTEMPT_STATE_CONFLICT,
    /** Theoretical content not confirmed. */
    ENGINE_THEORETICAL_CONTENT_NOT_READY,
    /** Conflict in the theoretical content copy. */
    ENGINE_THEORETICAL_COPY_CONFLICT,
    /** Invalid origin of the theoretical content copy. */
    ENGINE_THEORETICAL_COPY_ORIGIN_INVALID,
    /** Tema 04 rejected the theoretical content copy. */
    ENGINE_THEORETICAL_COPY_REJECTED,
    /** Conflict in the practical challenge copy. */
    ENGINE_PRACTICAL_COPY_CONFLICT,
    /** Tema 05 rejected the practical challenge copy. */
    ENGINE_PRACTICAL_COPY_REJECTED,
    /** Delivery not supported for theoretical attempts. */
    ENGINE_THEORETICAL_DELIVERY_NOT_SUPPORTED;

    /** Dependency name of Teóricos (Tema 04). */
    private static final String THEORETICAL = "theoretical";

    /** Dependency name of Prácticos (Tema 05). */
    private static final String PRACTICAL = "practical";

    /** Dependency name of Accounting. */
    private static final String ACCOUNTING = "accounting";

    /** Prefix that turns an internal business code into its public code. */
    private static final String ENGINE_PREFIX = "ENGINE_";

    /**
     * Internal codes of dependency failures, with the short dependency name they report.
     * They answer the generic SERVICE_UNAVAILABLE or BAD_GATEWAY instead of an engine code.
     */
    private static final Map<String, String> DEPENDENCY_FAILURES = Map.ofEntries(
            Map.entry("ACCOUNTING_RESERVATION_UNAVAILABLE", ACCOUNTING),
            Map.entry("ACCOUNTING_RESERVATION_INVALID", ACCOUNTING),
            Map.entry("ROADMAP_UNAVAILABLE", "roadmap"),
            Map.entry("THEORETICAL_ATTEMPT_UNAVAILABLE", THEORETICAL),
            Map.entry("THEORETICAL_ATTEMPT_INVALID_RESPONSE", THEORETICAL),
            Map.entry("THEORETICAL_COPY_UNAVAILABLE", THEORETICAL),
            Map.entry("THEORETICAL_COPY_INVALID_RESPONSE", THEORETICAL),
            Map.entry("THEORETICAL_ARCHIVE_UNAVAILABLE", THEORETICAL),
            Map.entry("PRACTICAL_ATTEMPT_UNAVAILABLE", PRACTICAL),
            Map.entry("PRACTICAL_ATTEMPT_INVALID_RESPONSE", PRACTICAL),
            Map.entry("PRACTICAL_CONTENT_UNAVAILABLE", PRACTICAL),
            Map.entry("PRACTICAL_COPY_UNAVAILABLE", PRACTICAL),
            Map.entry("PRACTICAL_COPY_INVALID_RESPONSE", PRACTICAL));

    /**
     * Generic code of an HTTP status, for failures without a more specific code.
     *
     * @param status HTTP status of the problem
     * @return shared generic code
     */
    public static EngineErrorCode forStatus(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> BAD_REQUEST;
            case UNAUTHORIZED -> UNAUTHENTICATED;
            case FORBIDDEN -> FORBIDDEN;
            case NOT_FOUND -> NOT_FOUND;
            case METHOD_NOT_ALLOWED -> METHOD_NOT_ALLOWED;
            case NOT_ACCEPTABLE -> NOT_ACCEPTABLE;
            case CONFLICT -> CONFLICT;
            case UNSUPPORTED_MEDIA_TYPE -> UNSUPPORTED_MEDIA_TYPE;
            case BAD_GATEWAY -> BAD_GATEWAY;
            case SERVICE_UNAVAILABLE -> SERVICE_UNAVAILABLE;
            default -> INTERNAL_ERROR;
        };
    }

    /**
     * Public code of an internal {@link AttemptBusinessException} code: the same name with the
     * {@code ENGINE_} prefix, or the generic code of its status when the engine has none.
     *
     * @param businessCode internal code, such as {@code ATTEMPTS_EXHAUSTED}
     * @param status HTTP status of the failure
     * @return public code
     */
    public static EngineErrorCode forBusiness(String businessCode, HttpStatus status) {
        if (CHALLENGE_NOT_AVAILABLE_FOR_STUDENT.name().equals(businessCode)) {
            // A validated Tema 04 refusal keeps its wire value: the front words it by this code.
            return CHALLENGE_NOT_AVAILABLE_FOR_STUDENT;
        }
        for (EngineErrorCode code : values()) {
            if (code.name().equals(ENGINE_PREFIX + businessCode)) {
                return code;
            }
        }
        return forStatus(status);
    }

    /**
     * Dependency that caused an internal failure code, when the code reports one.
     *
     * @param businessCode internal code of the failure
     * @return short dependency name, such as {@code accounting}, or empty
     */
    public static Optional<String> dependencyOf(String businessCode) {
        return Optional.ofNullable(DEPENDENCY_FAILURES.get(businessCode));
    }
}
