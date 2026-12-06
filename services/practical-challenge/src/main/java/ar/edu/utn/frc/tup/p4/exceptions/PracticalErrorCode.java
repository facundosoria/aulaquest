package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Stable, machine-readable error codes of the common error body ({@code code}).
 * Clients branch on the code, never on the human-readable text. Generic codes are
 * shared by every module; business codes carry the {@code PRACTICAL_} prefix.
 * A code is never renamed once published.
 *
 * <p>Each constant may hold the default legacy {@code type} slug of the error.
 * Shared codes that map to several slugs hold {@code null}, and the handler
 * passes the slug explicitly.
 */
@SuppressWarnings("PMD.CommentSize")
public enum PracticalErrorCode {

    // Generic codes shared by every module.
    /** Error code {@code VALIDATION_ERROR}. */
    VALIDATION_ERROR("validation-error"),
    /** Error code {@code BAD_REQUEST}. */
    BAD_REQUEST("malformed-request-body"),
    /** Error code {@code UNAUTHENTICATED}. */
    UNAUTHENTICATED("unauthenticated"),
    /** Error code {@code FORBIDDEN}. */
    FORBIDDEN("access-denied"),
    /** Error code {@code NOT_FOUND}. */
    NOT_FOUND(null),
    /** Error code {@code ROUTE_NOT_FOUND}. */
    ROUTE_NOT_FOUND(null),
    /** Error code {@code METHOD_NOT_ALLOWED}. */
    METHOD_NOT_ALLOWED(null),
    /** Error code {@code NOT_ACCEPTABLE}. */
    NOT_ACCEPTABLE(null),
    /** Error code {@code UNSUPPORTED_MEDIA_TYPE}. */
    UNSUPPORTED_MEDIA_TYPE(null),
    /** Error code {@code PAYLOAD_TOO_LARGE}. */
    PAYLOAD_TOO_LARGE(null),
    /** Error code {@code CONFLICT}. */
    CONFLICT("duplicate-resource"),
    /** Error code {@code RATE_LIMITED}. */
    RATE_LIMITED(null),
    /** Error code {@code SERVICE_UNAVAILABLE}. */
    SERVICE_UNAVAILABLE(null),
    /** Error code {@code BAD_GATEWAY}. */
    BAD_GATEWAY(null),
    /** Error code {@code TIMEOUT}. */
    TIMEOUT(null),
    /** Error code {@code INTERNAL_ERROR}. */
    INTERNAL_ERROR("unexpected-error"),

    // Validation field codes, used in {@code errors[].code}.
    /** Error code {@code VALIDATION_REQUIRED}. */
    VALIDATION_REQUIRED(null),
    /** Error code {@code VALIDATION_TOO_SHORT}. */
    VALIDATION_TOO_SHORT(null),
    /** Error code {@code VALIDATION_TOO_LONG}. */
    VALIDATION_TOO_LONG(null),
    /** Error code {@code VALIDATION_OUT_OF_RANGE}. */
    VALIDATION_OUT_OF_RANGE(null),
    /** Error code {@code VALIDATION_INVALID_FORMAT}. */
    VALIDATION_INVALID_FORMAT(null),
    /** Error code {@code VALIDATION_INVALID_VALUE}. */
    VALIDATION_INVALID_VALUE(null),
    /** Error code {@code VALIDATION_DUPLICATE}. */
    VALIDATION_DUPLICATE(null),

    // Practical challenge and attempt domain.
    /** Error code {@code PRACTICAL_EVALUATION_RUBRIC_INVALID}. */
    PRACTICAL_EVALUATION_RUBRIC_INVALID("invalid-evaluation-rubric"),
    /** A current grading prompt must be reviewed and explicitly approved. */
    PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED("grading-prompt-approval-required"),
    /** The challenge owns a grading plan but its Motor grading mode is not AUTOMATIC. */
    PRACTICAL_GRADING_PLAN_MODE_UNSUPPORTED("grading-plan-mode-unsupported"),
    /** Error code {@code PRACTICAL_EVALUATION_RUBRIC_DOCUMENT_INVALID}. */
    PRACTICAL_EVALUATION_RUBRIC_DOCUMENT_INVALID("rubric-document-invalid"),
    /** Error code {@code PRACTICAL_EVALUATION_RUBRIC_NOT_APPLICABLE}. */
    PRACTICAL_EVALUATION_RUBRIC_NOT_APPLICABLE("rubric-not-applicable"),
    /** Error code {@code PRACTICAL_ATTEMPT_COHORT_INVALID}. */
    PRACTICAL_ATTEMPT_COHORT_INVALID("invalid-attempt-cohort"),
    /** Error code {@code PRACTICAL_CHALLENGE_NOT_FOUND}. */
    PRACTICAL_CHALLENGE_NOT_FOUND("challenge-not-found"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_FOUND}. */
    PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_FOUND("challenge-copy-source-not-found"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_READY}. */
    PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_READY("challenge-copy-source-not-ready"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_REVISION_CONFLICT}. */
    PRACTICAL_CHALLENGE_COPY_REVISION_CONFLICT("challenge-copy-revision-conflict"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_CONFLICT}. */
    PRACTICAL_CHALLENGE_COPY_CONFLICT("challenge-copy-conflict"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_IN_PROGRESS}. */
    PRACTICAL_CHALLENGE_COPY_IN_PROGRESS("challenge-copy-in-progress"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_CLEANUP_PENDING}. */
    PRACTICAL_CHALLENGE_COPY_CLEANUP_PENDING("challenge-copy-cleanup-pending"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_PROVIDER_UNAVAILABLE}. */
    PRACTICAL_CHALLENGE_COPY_PROVIDER_UNAVAILABLE("challenge-copy-provider-unavailable"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_PROVIDER_FAILED}. */
    PRACTICAL_CHALLENGE_COPY_PROVIDER_FAILED("challenge-copy-provider-failed"),
    /** Error code {@code PRACTICAL_CHALLENGE_COPY_FAILED}. */
    PRACTICAL_CHALLENGE_COPY_FAILED("challenge-copy-failed"),
    /** Error code {@code PRACTICAL_CHALLENGE_EDIT_FORBIDDEN}. */
    PRACTICAL_CHALLENGE_EDIT_FORBIDDEN("challenge-edit-forbidden"),
    /** Error code {@code PRACTICAL_AUTHORING_CONTEXT_REJECTED}. */
    PRACTICAL_AUTHORING_CONTEXT_REJECTED("authoring-context-mismatch"),
    /** Error code {@code PRACTICAL_ATTEMPT_NOT_FOUND}. */
    PRACTICAL_ATTEMPT_NOT_FOUND("attempt-not-found"),
    /** Error code {@code PRACTICAL_ATTEMPT_ALREADY_EXECUTED}. */
    PRACTICAL_ATTEMPT_ALREADY_EXECUTED("attempt-conflict"),
    /** Error code {@code PRACTICAL_ATTEMPT_CONTEXT_CHANGED}. */
    PRACTICAL_ATTEMPT_CONTEXT_CHANGED("attempt-context-changed"),
    /** Error code {@code FRONTEND_KIND_UNKNOWN}. */
    FRONTEND_KIND_UNKNOWN("frontend-kind-unknown"),
    /**
     * Error code {@code FRONTEND_KIND_REQUIRES_JAVA}. The wire value is kept for compatibility; it
     * now means the backend language does not run a frontend at all (Java and C# do).
     */
    FRONTEND_KIND_REQUIRES_JAVA("frontend-kind-requires-java"),
    /** Error code {@code FRONTEND_KIND_UNAVAILABLE}. */
    FRONTEND_KIND_UNAVAILABLE("frontend-kind-unavailable"),
    /** The composition version of a request is not one this service knows. */
    COMPOSITION_VERSION_UNSUPPORTED("composition-version-unsupported"),
    /** An execution function was sent without the composition version that gives it meaning. */
    COMPOSITION_VERSION_REQUIRED("composition-version-required"),
    /** A standalone JavaScript challenge must say whether it executes as BACKEND or FRONTEND. */
    EXECUTION_FUNCTION_REQUIRED("execution-function-required"),
    /** An execution function was sent for a challenge that is not standalone JavaScript. */
    EXECUTION_FUNCTION_NOT_APPLICABLE("execution-function-not-applicable"),
    /** A persistence kind was sent for a challenge that is not a Java challenge. */
    PERSISTENCE_KIND_NOT_APPLICABLE("persistence-kind-not-applicable"),
    /** The persistence a request names cannot be built in this deployment. */
    PERSISTENCE_KIND_UNAVAILABLE("persistence-kind-unavailable"),
    /** The composition of a published challenge cannot be replaced. */
    COMPOSITION_CONFLICT("composition-conflict"),
    /** A technology selection names an id the catalog does not define. */
    TECHNOLOGY_UNKNOWN("technology-unknown"),
    /** A technology selection is empty or holds a blank id. */
    TECHNOLOGY_SELECTION_INVALID("technology-selection-invalid"),
    /** A creation request names a technology selection that does not resolve to a creatable challenge. */
    TECHNOLOGY_SELECTION_UNRESOLVED("technology-selection-unresolved"),
    /** A creation request sends language, frontend or function fields that disagree with its selection. */
    TECHNOLOGY_SELECTION_INCONSISTENT("technology-selection-inconsistent"),
    /** A creation request names a stack that is not in the stack contract. */
    STACK_ID_UNKNOWN("stack-id-unknown"),
    /** A creation request names a web stack this deployment cannot run. */
    STACK_UNAVAILABLE("stack-unavailable"),
    /** Error code {@code FRONTEND_KIND_NOT_SUPPORTED}. */
    FRONTEND_KIND_NOT_SUPPORTED("frontend-kind-not-supported"),
    /** Invalid code-review authoring or submission content. */
    PRACTICAL_REVIEW_CHALLENGE_INVALID("review-challenge-invalid"),
    /** Invalid code-review comment. */
    PRACTICAL_REVIEW_COMMENT_INVALID("review-comment-invalid"),
    /** Invalid code-review submission. */
    PRACTICAL_REVIEW_SUBMISSION_INVALID("review-submission-invalid"),
    /** A different review was already submitted for the attempt. */
    PRACTICAL_REVIEW_ALREADY_SUBMITTED("review-already-submitted"),
    /** The attempt content is not ready for student delivery. */
    PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED("review-challenge-not-published"),
    /** The review challenge or attempt is not visible to the caller. */
    PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND("review-challenge-not-found"),

    // Authoring copilot. The wire code is the snake_case contract of the front,
    // independent from the enum name, so it is never renamed once published.
    /** Error code {@code authoring_operation_not_found}. */
    PRACTICAL_AUTHORING_OPERATION_NOT_FOUND("authoring-operation-not-found", "authoring_operation_not_found"),
    /** Error code {@code authoring_proposal_not_found}. */
    PRACTICAL_AUTHORING_PROPOSAL_NOT_FOUND("authoring-proposal-not-found", "authoring_proposal_not_found"),
    /** Error code {@code authoring_operation_active}. */
    PRACTICAL_AUTHORING_OPERATION_ACTIVE("authoring-operation-active", "authoring_operation_active"),
    /** Error code {@code authoring_proposal_pending}. */
    PRACTICAL_AUTHORING_PROPOSAL_PENDING("authoring-proposal-pending", "authoring_proposal_pending"),
    /** Error code {@code authoring_operation_expired}. */
    PRACTICAL_AUTHORING_OPERATION_EXPIRED("authoring-operation-expired", "authoring_operation_expired"),
    /** Error code {@code authoring_proposal_expired}. */
    PRACTICAL_AUTHORING_PROPOSAL_EXPIRED("authoring-proposal-expired", "authoring_proposal_expired"),
    /** Error code {@code stale_authoring_proposal}. */
    PRACTICAL_AUTHORING_STALE_PROPOSAL("stale-authoring-proposal", "stale_authoring_proposal"),
    /** Error code {@code invalid_authoring_change_set}. */
    PRACTICAL_AUTHORING_CHANGE_SET_INVALID("invalid-authoring-change-set", "invalid_authoring_change_set"),
    /** Error code {@code course_authoring_policy_unavailable}. */
    PRACTICAL_AUTHORING_POLICY_UNAVAILABLE("course-authoring-policy-unavailable",
            "course_authoring_policy_unavailable"),
    /** Error code {@code authoring_provider_unavailable}. */
    PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE("authoring-provider-unavailable", "authoring_provider_unavailable"),
    /** Error code {@code idempotency_key_reused}. */
    PRACTICAL_AUTHORING_IDEMPOTENCY_REUSED("idempotency-key-reused", "idempotency_key_reused"),
    /** Error code {@code authoring_base_revision_unavailable}. */
    PRACTICAL_AUTHORING_BASE_REVISION_UNAVAILABLE("authoring-base-revision-unavailable",
            "authoring_base_revision_unavailable"),
    /** Error code {@code invalid_authoring_request}. */
    PRACTICAL_AUTHORING_REQUEST_INVALID("invalid-authoring-request", "invalid_authoring_request"),
    /** Error code {@code authoring_proposal_decided}. */
    PRACTICAL_AUTHORING_PROPOSAL_DECIDED("authoring-proposal-decided", "authoring_proposal_decided"),

    // Engine endpoints.
    /** Error code {@code PRACTICAL_EVALUATION_REQUEST_INVALID}. */
    PRACTICAL_EVALUATION_REQUEST_INVALID("invalid-evaluation-request"),
    /** Error code {@code PRACTICAL_ENGINE_INPUT_NOT_FOUND}. */
    PRACTICAL_ENGINE_INPUT_NOT_FOUND("engine-input-not-found"),
    /** Error code {@code PRACTICAL_CORRECTION_NOT_FOUND}. */
    PRACTICAL_CORRECTION_NOT_FOUND("correction-not-found"),
    /** Error code {@code PRACTICAL_CORRECTION_NOT_REQUEUEABLE}. */
    PRACTICAL_CORRECTION_NOT_REQUEUEABLE("correction-not-requeueable"),
    /** Error code {@code PRACTICAL_CORRECTION_NOT_REQUEUEABLE_RUN_FAILED}. */
    PRACTICAL_CORRECTION_NOT_REQUEUEABLE_RUN_FAILED("correction-not-requeueable-run-failed"),

    // Git workspace.
    /** Error code {@code PRACTICAL_WORKSPACE_PATH_INVALID}. */
    PRACTICAL_WORKSPACE_PATH_INVALID("invalid-workspace-path"),
    /** Error code {@code PRACTICAL_PROVIDER_UNSUPPORTED}. */
    PRACTICAL_PROVIDER_UNSUPPORTED("unsupported-provider"),
    /** Error code {@code PRACTICAL_GITHUB_TOKEN_SCOPE}. */
    PRACTICAL_GITHUB_TOKEN_SCOPE("github-token-scope"),
    /** Error code {@code PRACTICAL_GIT_CREDENTIAL_REJECTED}. */
    PRACTICAL_GIT_CREDENTIAL_REJECTED("provider-credential-rejected"),
    /** Error code {@code PRACTICAL_TEMPLATE_COMMIT_INCOMPLETE}. */
    PRACTICAL_TEMPLATE_COMMIT_INCOMPLETE("template-commit-incomplete"),
    /** Error code {@code PRACTICAL_TEST_SOURCE_MISPLACED}. */
    PRACTICAL_TEST_SOURCE_MISPLACED("misplaced-test-source"),
    /** Error code {@code PRACTICAL_HIDDEN_TESTS_OF_UNSELECTED_COMPONENT}. */
    PRACTICAL_HIDDEN_TESTS_OF_UNSELECTED_COMPONENT("hidden-tests-of-unselected-component"),
    /** Error code {@code PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE}. */
    PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE("incomplete-challenge-content"),
    /** Error code {@code PRACTICAL_ATTEMPT_NOT_OWNER}. */
    PRACTICAL_ATTEMPT_NOT_OWNER("attempt-owner-mismatch"),
    /** Error code {@code PRACTICAL_REPOSITORY_CONFLICT}. */
    PRACTICAL_REPOSITORY_CONFLICT("repository-conflict"),
    /** Error code {@code PRACTICAL_TEMPLATE_NOT_READY}. */
    PRACTICAL_TEMPLATE_NOT_READY("challenge-template-not-ready"),
    /**
     * Error code {@code PRACTICAL_CHALLENGE_ALREADY_PUBLISHED}. No longer answered: an edited published challenge
     * gets a new publication revision instead. Kept so the published catalogue of codes does not change.
     */
    PRACTICAL_CHALLENGE_ALREADY_PUBLISHED("challenge-already-published"),
    /** Error code {@code PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT}: the same operation_id is still being saved. */
    PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT("template-operation-in-flight"),
    /** Error code {@code PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH}: the operation_id finished with another request. */
    PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH("template-operation-payload-mismatch"),
    /** Error code {@code PRACTICAL_TEMPLATE_OPERATION_NOT_COMPLETED}: the first attempt wrote part of the save. */
    PRACTICAL_TEMPLATE_OPERATION_NOT_COMPLETED("template-operation-not-completed"),
    /** Error code {@code PRACTICAL_GIT_PROVIDER_RATE_LIMITED}. */
    PRACTICAL_GIT_PROVIDER_RATE_LIMITED("provider-rate-limited"),
    /** Error code {@code PRACTICAL_WORKSPACE_NOT_CONFIGURED}. */
    PRACTICAL_WORKSPACE_NOT_CONFIGURED("workspace-not-configured"),
    /** Error code {@code PRACTICAL_HIDDEN_TEST_RELOCATION_CONFLICT}: a blank file blocks the hidden test move. */
    PRACTICAL_HIDDEN_TEST_RELOCATION_CONFLICT("hidden-test-relocation-conflict"),
    /** Error code {@code PRACTICAL_STUDENT_GIT_NOT_CONFIGURED}. */
    PRACTICAL_STUDENT_GIT_NOT_CONFIGURED("student-git-not-configured"),
    /** Error code {@code PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED}. */
    PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED("professor-git-not-configured"),
    /** Error code {@code PRACTICAL_REPOSITORY_NAME_INVALID}. */
    PRACTICAL_REPOSITORY_NAME_INVALID("repository-name-invalid"),
    /** Error code {@code PRACTICAL_CHALLENGE_PROVISIONING}. */
    PRACTICAL_CHALLENGE_PROVISIONING("challenge-provisioning"),
    /** Error code {@code PRACTICAL_CHALLENGE_NOT_FAILED}. */
    PRACTICAL_CHALLENGE_NOT_FAILED("challenge-not-failed"),
    /** Error code {@code PRACTICAL_WORKSPACE_NOT_READY}. */
    PRACTICAL_WORKSPACE_NOT_READY("workspace-not-ready"),
    /** Error code {@code PRACTICAL_WORKSPACE_PROVISIONING}. */
    PRACTICAL_WORKSPACE_PROVISIONING("workspace-provisioning"),
    /** Error code {@code PRACTICAL_WORKSPACE_FAILED}. */
    PRACTICAL_WORKSPACE_FAILED("workspace-failed"),
    /** The activation of a READY attempt is still pending: the data plane is closed. */
    PRACTICAL_ACTIVATION_PENDING("workspace-activation-pending"),
    /** A second, different activation identity was sent for an already activated attempt. */
    PRACTICAL_ALREADY_ACTIVATED("activation-conflict"),
    /** The desktop session that should activate the attempt is no longer connected. */
    PRACTICAL_DESKTOP_NOT_CONNECTED("desktop-not-connected"),
    /** The connected desktop session changed between the status read and the activation. */
    PRACTICAL_DESKTOP_SESSION_CHANGED("desktop-session-changed"),
    /** The absolute deadline passed before the attempt could be activated. */
    PRACTICAL_ACTIVATION_DEADLINE_PASSED("activation-deadline-passed"),
    /** The attempt was technically aborted and its identity is dead. */
    PRACTICAL_ATTEMPT_TECHNICALLY_ABORTED("attempt-technically-aborted"),
    /** The repository preparation exceeded its two-minute technical limit. */
    PRACTICAL_PREPARATION_TIMEOUT("preparation-timeout"),
    /** A technical abort stored without a more specific provider code. */
    PRACTICAL_TECHNICAL_ABORT("technical-abort"),

    // Teacher Git credential profile.
    /** A live credential group of the caller already uses the requested name. */
    GIT_CREDENTIAL_GROUP_NAME_CONFLICT("conflict"),
    /** Permissions of an issued credential cannot be increased in place. */
    GIT_CREDENTIAL_ACCESS_UPGRADE_FORBIDDEN("conflict"),
    /** Access can only be reduced while the credential is active. */
    GIT_CREDENTIAL_INACTIVE("conflict"),

    // Private reference solutions.
    /** Error code {@code PRACTICAL_REFERENCE_SOLUTION_CONFLICT}. */
    PRACTICAL_REFERENCE_SOLUTION_CONFLICT("reference-solution-409"),
    /** Error code {@code PRACTICAL_REFERENCE_SOLUTION_CHALLENGE_NOT_FOUND}. */
    PRACTICAL_REFERENCE_SOLUTION_CHALLENGE_NOT_FOUND("reference-solution-404"),
    /** Error code {@code PRACTICAL_REFERENCE_SOLUTION_FORBIDDEN}. */
    PRACTICAL_REFERENCE_SOLUTION_FORBIDDEN("reference-solution-403"),
    /** Error code {@code PRACTICAL_REFERENCE_SOLUTION_CONTENT_INVALID}. */
    PRACTICAL_REFERENCE_SOLUTION_CONTENT_INVALID("reference-solution-400"),
    /** Error code {@code PRACTICAL_REFERENCE_STORAGE_UNAVAILABLE}. */
    PRACTICAL_REFERENCE_STORAGE_UNAVAILABLE("reference-solution-503"),
    /** Error code {@code PRACTICAL_BUG_FIX_BASELINE_NOT_READY}. */
    PRACTICAL_BUG_FIX_BASELINE_NOT_READY("bug-fix-baseline-not-ready"),
    /** Error code {@code PRACTICAL_BUG_FIX_BASELINE_NOT_FOUND}. */
    PRACTICAL_BUG_FIX_BASELINE_NOT_FOUND("bug-fix-baseline-not-found"),
    /** Error code {@code PRACTICAL_BUG_FIX_BASELINE_FORBIDDEN}. */
    PRACTICAL_BUG_FIX_BASELINE_FORBIDDEN("bug-fix-baseline-forbidden"),
    /** Error code {@code PRACTICAL_NOT_BUG_FIXING_CHALLENGE}. */
    PRACTICAL_NOT_BUG_FIXING_CHALLENGE("not-bug-fixing-challenge"),
    /** Error code {@code PRACTICAL_BUG_FIX_TEMPLATE_NOT_SAVED}. */
    PRACTICAL_BUG_FIX_TEMPLATE_NOT_SAVED("bug-fix-template-not-saved"),
    /** Error code {@code PRACTICAL_BUG_FIX_PREVIEW_INVALID}. */
    PRACTICAL_BUG_FIX_PREVIEW_INVALID("bug-fix-preview-invalid"),
    /** A complete draft preview is required before saving. */
    PRACTICAL_BUG_FIX_PREVIEW_REQUIRED("bug-fix-preview-required"),
    /** The draft changed after its preview. */
    PRACTICAL_BUG_FIX_PREVIEW_STALE("bug-fix-preview-stale"),
    /** The draft preview has not finished. */
    PRACTICAL_BUG_FIX_PREVIEW_PENDING("bug-fix-preview-pending"),
    /** The draft preview could not execute successfully. */
    PRACTICAL_BUG_FIX_PREVIEW_FAILED("bug-fix-preview-failed"),
    /** Optional preview exceeds its file or byte budget. */
    PRACTICAL_BUG_FIX_PREVIEW_TOO_LARGE("bug-fix-preview-too-large"),
    /** Draft code or tests did not compile. */
    PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED("bug-fix-preview-compilation-failed"),
    /** No private test executed in the draft. */
    PRACTICAL_BUG_FIX_PREVIEW_NO_PRIVATE_TESTS("bug-fix-preview-no-private-tests"),
    /** The execution returned no test cases. */
    PRACTICAL_BUG_FIX_PREVIEW_NO_TESTS("bug-fix-preview-no-tests"),
    /** Some tests or suites did not finish. */
    PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE("bug-fix-preview-execution-incomplete"),
    /** The preview exceeded its execution deadline. */
    PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT("bug-fix-preview-timeout"),
    /** Sandbox could not start the execution. */
    PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_UNAVAILABLE("bug-fix-preview-execution-unavailable"),
    /** The submitted grading configuration violates the Sandbox contract. */
    PRACTICAL_BUG_FIX_PREVIEW_GRADING_INVALID("bug-fix-preview-grading-invalid"),
    /** The canonical grading validation service is unavailable. */
    PRACTICAL_BUG_FIX_PREVIEW_GRADING_UNAVAILABLE("bug-fix-preview-grading-unavailable"),
    /** Error code {@code PRACTICAL_BUG_FIX_PREVIEW_LANGUAGE_UNSUPPORTED}. */
    PRACTICAL_BUG_FIX_PREVIEW_LANGUAGE_UNSUPPORTED("bug-fix-preview-language-unsupported"),
    /** Error code {@code PRACTICAL_REFACTORING_BASELINE_NOT_READY}. */
    PRACTICAL_REFACTORING_BASELINE_NOT_READY("refactoring-baseline-not-ready"),
    /** Error code {@code PRACTICAL_REFACTORING_BASELINE_NOT_FOUND}. */
    PRACTICAL_REFACTORING_BASELINE_NOT_FOUND("refactoring-baseline-not-found"),
    /** Error code {@code PRACTICAL_REFACTORING_PREVIEW_NOT_FOUND}. */
    PRACTICAL_REFACTORING_PREVIEW_NOT_FOUND("refactoring-preview-not-found"),
    /** Error code {@code PRACTICAL_REFACTORING_BASELINE_FORBIDDEN}. */
    PRACTICAL_REFACTORING_BASELINE_FORBIDDEN("refactoring-baseline-forbidden"),
    /** Error code {@code PRACTICAL_NOT_REFACTORING_CHALLENGE}. */
    PRACTICAL_NOT_REFACTORING_CHALLENGE("not-refactoring-challenge"),
    /** Error code {@code PRACTICAL_REFACTORING_TEMPLATE_NOT_SAVED}. */
    PRACTICAL_REFACTORING_TEMPLATE_NOT_SAVED("refactoring-template-not-saved"),
    /** Error code {@code PRACTICAL_REFACTORING_PREVIEW_INVALID}. */
    PRACTICAL_REFACTORING_PREVIEW_INVALID("refactoring-preview-invalid"),
    /** Error code {@code PRACTICAL_REFACTORING_PREVIEW_LANGUAGE_UNSUPPORTED}. */
    PRACTICAL_REFACTORING_PREVIEW_LANGUAGE_UNSUPPORTED("refactoring-preview-language-unsupported"),
    /** Error code {@code PRACTICAL_REFACTORING_METRICS_UNAVAILABLE}. */
    PRACTICAL_REFACTORING_METRICS_UNAVAILABLE("refactoring-metrics-unavailable"),

    // Assessment evidence and telemetry.
    /** Error code {@code PRACTICAL_TELEMETRY_RANGE_INVALID}. */
    PRACTICAL_TELEMETRY_RANGE_INVALID("invalid-telemetry-range"),
    /** Error code {@code PRACTICAL_TELEMETRY_BUCKET_INVALID}. */
    PRACTICAL_TELEMETRY_BUCKET_INVALID("invalid-telemetry-bucket"),
    /** Error code {@code PRACTICAL_TELEMETRY_BUDGET_EXCEEDED}. */
    PRACTICAL_TELEMETRY_BUDGET_EXCEEDED("telemetry-budget-exceeded"),
    /** Error code {@code PRACTICAL_EVIDENCE_QUERY_INVALID}. */
    PRACTICAL_EVIDENCE_QUERY_INVALID("invalid-evidence-query"),
    /** Error code {@code PRACTICAL_EVIDENCE_EVENT_NOT_FOUND}. */
    PRACTICAL_EVIDENCE_EVENT_NOT_FOUND("event-not-found"),
    /** Error code {@code PRACTICAL_PAYLOAD_ALREADY_ERASED}. */
    PRACTICAL_PAYLOAD_ALREADY_ERASED("payload-already-erased"),
    /** Error code {@code PRACTICAL_EVENT_NOT_ERASABLE}. */
    PRACTICAL_EVENT_NOT_ERASABLE("event-not-erasable"),
    /** Error code {@code PRACTICAL_ERASURE_FAILED}. */
    PRACTICAL_ERASURE_FAILED("erasure-failed"),
    /** Error code {@code PRACTICAL_ASSESSMENT_DISABLED}. */
    PRACTICAL_ASSESSMENT_DISABLED("assessment-disabled"),

    // Inline challenges (bug hunting and code completion).
    /** Error code {@code PRACTICAL_CHALLENGE_TYPE_UNSUPPORTED}. */
    PRACTICAL_CHALLENGE_TYPE_UNSUPPORTED("unsupported-challenge-type"),
    /** Error code {@code PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED}. */
    PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED("challenge-variant-not-allowed"),
    /** Error code {@code PRACTICAL_GRADING_RECALCULATION_REJECTED}. */
    PRACTICAL_GRADING_RECALCULATION_REJECTED("grading-recalculation-rejected"),
    /** Error code {@code PRACTICAL_GRADING_RECALCULATION_NOT_FOUND}. */
    PRACTICAL_GRADING_RECALCULATION_NOT_FOUND("grading-recalculation-not-found"),
    /** Error code {@code PRACTICAL_GRADING_RECALCULATION_CONFLICT}. */
    PRACTICAL_GRADING_RECALCULATION_CONFLICT("grading-recalculation-conflict"),
    /** Error code {@code PRACTICAL_GRADING_RECALCULATION_ITEM_STALE}. */
    PRACTICAL_GRADING_RECALCULATION_ITEM_STALE("grading-recalculation-item-stale"),
    /** Error code {@code PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS}. */
    PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS("grading-suite-spans-components"),
    /** Error code {@code PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT}. */
    PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT("grading-suite-without-component"),
    /** Error code {@code PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT}. */
    PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT("grading-suite-in-support-component"),
    /** Error code {@code PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE}. */
    PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE("grading-suite-map-unwritable"),
    /** Error code {@code PRACTICAL_LANGUAGE_UNSUPPORTED}. */
    PRACTICAL_LANGUAGE_UNSUPPORTED("unsupported-language"),
    /** Error code {@code PRACTICAL_CHALLENGE_CONTENT_INVALID}. */
    PRACTICAL_CHALLENGE_CONTENT_INVALID("challenge-content-invalid"),
    /** Error code {@code PRACTICAL_TEMPLATE_NOT_VALIDATED}. */
    PRACTICAL_TEMPLATE_NOT_VALIDATED("template-not-validated"),
    /** Error code {@code PRACTICAL_ATTEMPT_NOT_INLINE}. */
    PRACTICAL_ATTEMPT_NOT_INLINE("not-inline-attempt"),
    /** Error code {@code PRACTICAL_INLINE_ANSWER_STALE}. */
    PRACTICAL_INLINE_ANSWER_STALE("stale-answer"),
    /** Error code {@code PRACTICAL_INLINE_ATTEMPT_FROZEN}. */
    PRACTICAL_INLINE_ATTEMPT_FROZEN("attempt-frozen"),
    /** Error code {@code PRACTICAL_INLINE_DEADLINE_PASSED}. */
    PRACTICAL_INLINE_DEADLINE_PASSED("deadline-passed"),
    /** Error code {@code PRACTICAL_INLINE_ANSWER_INVALID}. */
    PRACTICAL_INLINE_ANSWER_INVALID("invalid-inline-answer"),

    // Submission read.
    /** Error code {@code PRACTICAL_SUBMISSION_TOO_LARGE}. */
    PRACTICAL_SUBMISSION_TOO_LARGE("submission-too-large"),

    // Assessment sessions.
    /** Error code {@code PRACTICAL_ENVIRONMENT_NOT_ELIGIBLE}. */
    PRACTICAL_ENVIRONMENT_NOT_ELIGIBLE("environment-not-eligible"),
    /** Error code {@code PRACTICAL_PAIRING_CODE_INVALID}. */
    PRACTICAL_PAIRING_CODE_INVALID("pairing-code-invalid"),
    /** Error code {@code PRACTICAL_PAIRING_CODE_CONFLICT}. */
    PRACTICAL_PAIRING_CODE_CONFLICT("pairing-code-conflict"),
    /** Error code {@code PRACTICAL_SESSION_NOT_FOUND}. */
    PRACTICAL_SESSION_NOT_FOUND("session-not-found"),
    /** Error code {@code PRACTICAL_CONTRACT_VERSION_UNSUPPORTED}. */
    PRACTICAL_CONTRACT_VERSION_UNSUPPORTED("unsupported-contract-version"),
    /** Error code {@code PRACTICAL_SESSION_TOKEN_INVALID}. */
    PRACTICAL_SESSION_TOKEN_INVALID("session-token-invalid"),
    /** Error code {@code PRACTICAL_SESSION_REVOKED}. */
    PRACTICAL_SESSION_REVOKED("session-revoked"),
    /** Error code {@code PRACTICAL_SESSION_EXPIRED}. */
    PRACTICAL_SESSION_EXPIRED("session-expired"),
    /** Error code {@code PRACTICAL_SIGNATURE_INVALID}. */
    PRACTICAL_SIGNATURE_INVALID("signature-invalid"),
    /** Error code {@code PRACTICAL_SESSION_NOT_ACTIVE}. */
    PRACTICAL_SESSION_NOT_ACTIVE("session-not-active"),
    /** Error code {@code PRACTICAL_ATTEMPT_NOT_ACTIVE}. */
    PRACTICAL_ATTEMPT_NOT_ACTIVE("attempt-not-active"),
    /** Error code {@code PRACTICAL_ASSESSMENT_NOT_CONFIGURED}. */
    PRACTICAL_ASSESSMENT_NOT_CONFIGURED("assessment-not-configured"),
    /** Error code {@code PRACTICAL_SUBMISSION_HEAD_UNAVAILABLE}. */
    PRACTICAL_SUBMISSION_HEAD_UNAVAILABLE("submission-head-unavailable"),
    /** Error code {@code PRACTICAL_DEADLINE_UPLOAD_REFUSED}. */
    PRACTICAL_DEADLINE_UPLOAD_REFUSED("deadline-upload-refused"),
    /** Error code {@code PRACTICAL_CONSENT_REQUIRED}. */
    PRACTICAL_CONSENT_REQUIRED("consent-required"),

    // Git proxy.
    /** Error code {@code PRACTICAL_GIT_PACK_TOO_LARGE}. */
    PRACTICAL_GIT_PACK_TOO_LARGE("pack-too-large"),
    /** Error code {@code PRACTICAL_EVIDENCE_BACKEND_UNAVAILABLE}. */
    PRACTICAL_EVIDENCE_BACKEND_UNAVAILABLE("assessment-disabled"),
    /** Error code {@code PRACTICAL_EVIDENCE_INDETERMINATE}. */
    PRACTICAL_EVIDENCE_INDETERMINATE("evidence-indeterminate"),
    /** Error code {@code PRACTICAL_DEVICE_PROOF_INVALID}. */
    PRACTICAL_DEVICE_PROOF_INVALID("device-proof-invalid"),

    // Event batch ingestion.
    /** Error code {@code PRACTICAL_BATCH_CHAIN_BREAK}. */
    PRACTICAL_BATCH_CHAIN_BREAK("chain-break"),
    /** Error code {@code PRACTICAL_IDEMPOTENCY_CONFLICT}. */
    PRACTICAL_IDEMPOTENCY_CONFLICT("idempotency-conflict"),
    /** Error code {@code PRACTICAL_EVENT_ID_CONFLICT}. */
    PRACTICAL_EVENT_ID_CONFLICT("event-id-conflict"),
    /** Error code {@code PRACTICAL_BATCH_TOO_LARGE}. */
    PRACTICAL_BATCH_TOO_LARGE("batch-too-large"),
    /** Error code {@code PRACTICAL_BATCH_MALFORMED}. */
    PRACTICAL_BATCH_MALFORMED("malformed"),

    // AI tutor.
    /** Error code {@code TUTOR_DISABLED}; the attempt's immutable permission denies the tutor. */
    TUTOR_DISABLED(null),
    /** Error code {@code PRACTICAL_TUTOR_INTERACTION_NOT_ALLOWED}. */
    PRACTICAL_TUTOR_INTERACTION_NOT_ALLOWED(null),
    /** Error code {@code PRACTICAL_TUTOR_SESSION_NOT_INITIALIZED}. */
    PRACTICAL_TUTOR_SESSION_NOT_INITIALIZED(null),
    /** Error code {@code PRACTICAL_TUTOR_USAGE_LIMIT_REACHED}. */
    PRACTICAL_TUTOR_USAGE_LIMIT_REACHED(null),
    /** Error code {@code PRACTICAL_TUTOR_RESULT_UNCERTAIN}. */
    PRACTICAL_TUTOR_RESULT_UNCERTAIN("tutor-result-uncertain"),
    /** Error code {@code PRACTICAL_TUTOR_SERVER_ERROR}. */
    PRACTICAL_TUTOR_SERVER_ERROR("tutor-server-error"),
    /** Error code {@code PRACTICAL_TUTOR_DOCUMENT_SELECTION_INVALID}; the selected material is unusable. */
    PRACTICAL_TUTOR_DOCUMENT_SELECTION_INVALID("tutor-document-selection-invalid"),

    /** Preview configuration resolution failed. */
    PRACTICAL_PREVIEW_GIT_CONFIGURATION_FAILED(null),
    /** Preview Git snapshot creation failed. */
    PRACTICAL_PREVIEW_SNAPSHOT_CREATION_FAILED(null),
    /** Preview snapshot registration failed. */
    PRACTICAL_PREVIEW_SNAPSHOT_PERSISTENCE_FAILED(null),
    /** Preview dispatch to Sandbox failed. */
    PRACTICAL_PREVIEW_SANDBOX_DISPATCH_FAILED(null),
    /** Local mode cannot run a complete refactoring draft. */
    PRACTICAL_PREVIEW_LOCAL_DRAFT_UNSUPPORTED(null),
    /** The refactoring draft or its tests do not compile. */
    PRACTICAL_REFACTORING_PREVIEW_COMPILATION_FAILED(null),

    // Student feedback items ({@code feedback_items[].code}), never an HTTP error.
    /** Feedback code {@code PRACTICAL_FEEDBACK_ENVIRONMENT_ERROR}. */
    PRACTICAL_FEEDBACK_ENVIRONMENT_ERROR(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_PENDING}. */
    PRACTICAL_FEEDBACK_PENDING(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_ALL_CASES_PASSED}. */
    PRACTICAL_FEEDBACK_ALL_CASES_PASSED(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_CASE_FAILED}. */
    PRACTICAL_FEEDBACK_CASE_FAILED(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_MORE_CASES_FAILED}. */
    PRACTICAL_FEEDBACK_MORE_CASES_FAILED(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_PERFORMANCE}. */
    PRACTICAL_FEEDBACK_PERFORMANCE(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_NO_CHANGES}. */
    PRACTICAL_FEEDBACK_NO_CHANGES(null),
    /** Error code {@code PRACTICAL_FEEDBACK_BUG_FIXED}. */
    PRACTICAL_FEEDBACK_BUG_FIXED(null),
    /** Error code {@code PRACTICAL_FEEDBACK_BUG_NOT_FIXED}. */
    PRACTICAL_FEEDBACK_BUG_NOT_FIXED(null),
    /** Error code {@code PRACTICAL_FEEDBACK_BUG_FIX_REGRESSIONS}. */
    PRACTICAL_FEEDBACK_BUG_FIX_REGRESSIONS(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_REFACTORING_BEHAVIOR_PRESERVED}. */
    PRACTICAL_FEEDBACK_REFACTORING_BEHAVIOR_PRESERVED(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_REFACTORING_BEHAVIOR_BROKEN}. */
    PRACTICAL_FEEDBACK_REFACTORING_BEHAVIOR_BROKEN(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_REFACTORING_MAINTAINABILITY_IMPROVED}. */
    PRACTICAL_FEEDBACK_REFACTORING_MAINTAINABILITY_IMPROVED(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_REFACTORING_MAINTAINABILITY_NOT_IMPROVED}. */
    PRACTICAL_FEEDBACK_REFACTORING_MAINTAINABILITY_NOT_IMPROVED(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_STYLE_DEDUCTION}. */
    PRACTICAL_FEEDBACK_STYLE_DEDUCTION(null),
    /** Feedback code {@code PRACTICAL_FEEDBACK_CORRECTNESS_GATE}. */
    PRACTICAL_FEEDBACK_CORRECTNESS_GATE(null),

    // Grade adjustments (criterion and dimension rectification).
    /** Referenced criterion identifier does not exist in the frozen attempt baseline. */
    GRADE_ADJUSTMENT_CRITERION_UNKNOWN(null),
    /** Referenced criterion is not applicable or has non-positive effective weight. */
    GRADE_ADJUSTMENT_CRITERION_NOT_EDITABLE(null),
    /** Referenced dimension is outside the attempt profile, not applicable, or has non-positive effective weight. */
    GRADE_ADJUSTMENT_DIMENSION_NOT_EDITABLE(null),
    /** Criterion or dimension score is outside the allowed 0..100 range. */
    GRADE_ADJUSTMENT_SCORE_OUT_OF_RANGE(null),
    /** Criterion or dimension score has more than two significant decimal places. */
    GRADE_ADJUSTMENT_SCORE_PRECISION(null),
    /** Attempt has no frozen criterion/dimension baseline or no applicable entries to rectify. */
    GRADE_ADJUSTMENT_CRITERIA_UNAVAILABLE("grade-adjustment-criteria-unavailable"),
    /** Adjustment was decided on an outdated grade revision. */
    GRADE_ADJUSTMENT_STALE_REVISION("grade-adjustment-stale-revision"),
    /** Criterion and dimension grade adjustments are currently disabled by configuration. */
    GRADE_ADJUSTMENT_CRITERIA_DISABLED("grade-adjustment-criteria-disabled"),

    /** Robot skins: the student does not own the skin to equip. Its wire code is its slug. */
    ROBOT_SKIN_NOT_OWNED("robot-skin-not-owned", "robot-skin-not-owned"),

    /** Robot skins: the skin id is not one of the known skins. */
    ROBOT_SKIN_UNKNOWN("unknown-robot-skin", "unknown-robot-skin"),

    /** Robot skins: Roadmap or Market cannot answer now. */
    ROBOT_SKIN_UNAVAILABLE("robot-skin-unavailable", "robot-skin-unavailable");

    /** Default legacy type slug, or null when shared. */
    private final String slug;

    /** Explicit wire code, or null to use the constant name. */
    private final String wireCode;

    PracticalErrorCode(String typeSlug) {
        this(typeSlug, null);
    }

    PracticalErrorCode(String typeSlug, String stableWireCode) {
        this.slug = typeSlug;
        this.wireCode = stableWireCode;
    }

    /**
     * Returns the stable wire value of the code.
     * @return the explicit wire code when set, otherwise the constant name
     */
    public String code() {
        return wireCode == null ? name() : wireCode;
    }

    /**
     * Returns the default legacy {@code type} slug of this code.
     * @return the slug, or {@code null} when the code is shared by several slugs
     */
    public String legacySlug() {
        return slug;
    }
}
