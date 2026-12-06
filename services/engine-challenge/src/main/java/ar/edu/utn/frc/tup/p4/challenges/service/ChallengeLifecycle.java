package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Creates drafts and applies lifecycle transitions atomically. */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class ChallengeLifecycle {
    /** Opening mode that opens a published challenge right away; the default. */
    private static final String OPENING_NOW = "NOW";
    /** Opening mode that keeps the challenge closed until its opening date. */
    private static final String OPENING_SCHEDULED = "SCHEDULED";

    /** Accepted opening values, as a validation error lists them. */
    private static final List<String> OPENING_VALUES = List.of(OPENING_NOW, OPENING_SCHEDULED);

    /** Statuses a lifecycle transition may request; a draft is never requested. */
    private static final List<String> TARGET_STATUSES = List.of(
            ChallengeStatus.PUBLISHED.name(), ChallengeStatus.ARCHIVED.name());
    /** Stable identity persistence. */
    private final ChallengeRepository challenges;
    /** Academic snapshots. */
    private final AcademicVersions versions;
    /** Local definition validation. */
    private final DefinitionValidation validation;
    /** Authoritative professor Git eligibility preflight for practical authoring. */
    private final GatewayPracticalChallengeClient practicalAuthoring;
    /** Application clock that decides whether a new deadline is still ahead. */
    private final Clock clock;
    /** Transactional draft persistence, called only after the external preflight. */
    private final ChallengeDraftTransactions draftTransactions;
    /** Atomic idempotent creation coordinator. */
    private final ChallengeCreationIdempotencyService idempotencyService;
    /** Courses lookup that confirms the author may create challenges for a course cohort. */
    private final CourseAccessClient courseAccess;
    /** Locking transitions, called only after the grading-plan preflight. */
    private final ChallengePublicationTransactions transactions;

    /** Checks the course cohort and practical eligibility before opening the draft-creation transaction.
     * @param request proposed metadata
     * @param creator authenticated author; the draft joins their organization
     * @param idempotencyKey optional key; a repeated key returns the draft it already created
     * @return created draft
     */
    public ChallengeResponse create(ChallengeCreateRequest request, CurrentUser creator, String idempotencyKey) {
        ChallengeCreationIdempotency.validate(idempotencyKey);
        UUID author = creator.id();
        ChallengeType type = validation.type(request.type());
        boolean ideTutorial = request.ideTutorialOrDefault();
        if (ideTutorial && type != ChallengeType.PRACTICAL) {
            throw ValidationException.invalidValue(
                    "ide_tutorial is only valid for a PRACTICAL challenge", "ide_tutorial", request.ideTutorial());
        }
        ChallengeSettings settings = initialSettings(request, type, ideTutorial);
        LocalDateTime now = LocalDateTime.now(clock);
        AcademicDefinition definition = new AcademicDefinition(
                AcademicDefinition.plainTitle(request.title()), request.description(),
                validation.difficulty(request.difficulty()), validation.retries(request.retries()),
                ideTutorial ? 0 : validation.approvalThreshold(request.approvalThreshold(), settings), null, null,
                settings,
                validation.xpSemantics(request.settings(), null, settings));
        String courseCohortId = CourseCohortIds.canonical(request.courseCohortId());
        if (courseCohortId != null
                && !courseAccess.isEditorOf(author, UUID.fromString(courseCohortId), creator.organizationId())) {
            throw new CourseAccessDeniedException("User is not a PROFESSOR or GESTOR of the requested course cohort");
        }
        if (type == ChallengeType.PRACTICAL) {
            practicalAuthoring.requireProfessorGitIdentity(author, creator.organizationId());
            if (courseCohortId != null && !courseAccess.hasGitOrganization(
                    UUID.fromString(courseCohortId), creator.organizationId())) {
                throw PracticalAuthoringEligibilityException.courseGitNotConfigured();
            }
        }
        boolean autoPublish = request.autoPublishOrDefault();
        if (idempotencyKey == null) {
            return ideTutorial
                    ? draftTransactions.createTutorial(author, creator.organizationId(), type, definition, now,
                            courseCohortId, autoPublish)
                    : draftTransactions.create(author, creator.organizationId(), type, definition, now,
                            courseCohortId, autoPublish);
        }
        String fingerprint = ChallengeCreationIdempotency.fingerprint(request);
        return idempotencyService.create(creator.organizationId(), author, idempotencyKey, fingerprint,
                () -> ideTutorial
                        ? draftTransactions.createTutorial(author, creator.organizationId(), type, definition, now,
                                courseCohortId, autoPublish)
                        : draftTransactions.create(author, creator.organizationId(), type, definition, now,
                                courseCohortId, autoPublish));
    }

    /** Validates the initial settings; the IDE tutorial never offers the assistant, whatever the request asked.
     * @param request proposed metadata
     * @param type validated challenge type
     * @param ideTutorial whether the draft is the IDE tutorial
     * @return normalized settings
     */
    private ChallengeSettings initialSettings(ChallengeCreateRequest request, ChallengeType type,
            boolean ideTutorial) {
        ChallengeSettings validated = validation.settings(request.settings(), type);
        return ideTutorial ? validated.withAiDisabled() : validated;
    }

    /** Publishes or archives, choosing what happens to a future opening date.
     * Publishing an already published challenge is an idempotent no-op unless the request asks to open it now.
     * @param id challenge identity
     * @param requested requested status
     * @param opening NOW (default) opens a published challenge right away; SCHEDULED keeps its opening date
     * @param editor authenticated editor
     * @return resulting challenge
     */
    public ChallengeResponse status(UUID id, String requested, String opening, CurrentUser editor) {
        ChallengeStatus next = parseStatus(requested);
        boolean keepSchedule = parseOpening(opening);
        return transactions.status(id, next, keepSchedule, editor, gradingPlanActiveForStatus(id, next));
    }

    /** Publishes a draft whose content is already available, whatever its opening date.
     * The lock and the content lookup move to {@link ChallengePublicationTransactions}; the grading-plan
     * guard runs here instead, so that call never holds a row lock. A draft that is not ready is
     * scheduled for another try at {@code retryAt}, so it never holds back the ones that are ready.
     * @param id challenge identity
     * @param retryAt earliest instant for the next try when the draft is not ready
     * @return true when the challenge was published, false when it stays a draft
     */
    public boolean publishDue(UUID id, LocalDateTime retryAt) {
        return transactions.publishDue(id, retryAt, gradingPlanActiveForSweep(id));
    }

    /** Publishes a draft whose first content was just confirmed, even before its opening date.
     * A draft held by an unfinished marketplace copy waits for its own flow, and one created with
     * {@code auto_publish = false} waits for its author.
     * @param id challenge identity
     * @return true when the challenge was published
     */
    public boolean publishConfirmedDraft(UUID id) {
        return transactions.publishConfirmedDraft(id, gradingPlanActiveForSweep(id));
    }

    /** Defers a failed publication only after its transaction has rolled back.
     * @param id challenge identity
     * @param retryAt next eligible reconciliation time
     */
    public void deferPublication(UUID id, LocalDateTime retryAt) {
        transactions.deferPublication(id, retryAt);
    }

    private boolean gradingPlanActiveForStatus(UUID id, ChallengeStatus next) {
        if (next != ChallengeStatus.PUBLISHED) {
            return false;
        }
        ChallengeEntity candidate = challenges.findById(id).orElse(null);
        return candidate != null && candidate.getStatus() != ChallengeStatus.PUBLISHED
                && candidate.getStatus().canTransitionTo(next)
                && gradingPlanActiveFor(candidate);
    }

    private boolean gradingPlanActiveForSweep(UUID id) {
        ChallengeEntity candidate = challenges.findById(id).orElse(null);
        return candidate != null && candidate.getStatus() == ChallengeStatus.DRAFT && candidate.isAutoPublish()
                && gradingPlanActiveFor(candidate);
    }

    private boolean gradingPlanActiveFor(ChallengeEntity challenge) {
        if (challenge.getType() != ChallengeType.PRACTICAL) {
            return false;
        }
        ChallengeVersionEntity version = versions.current(challenge);
        // A plan created after this preflight is accepted: the guard is creator-facing, not a
        // serialization point with Tema 05.
        return AcademicVersions.definition(version).settings().gradingMode() != GradingMode.AUTOMATIC
                && practicalAuthoring.hasActiveGradingPlan(challenge.getId(), challenge.getOrganizationId());
    }

    private static boolean parseOpening(String value) {
        if (value == null || OPENING_NOW.equals(value)) {
            return false;
        }
        if (OPENING_SCHEDULED.equals(value)) {
            return true;
        }
        throw ValidationException.notAllowed("opening inválido: " + value, "opening", value, OPENING_VALUES);
    }

    private static ChallengeStatus parseStatus(String value) {
        if (value == null) {
            throw ValidationException.required("status inválido: null", "status");
        }
        try {
            ChallengeStatus status = ChallengeStatus.valueOf(value);
            if (status == ChallengeStatus.DRAFT) {
                throw ValidationException.notAllowed("status inválido para esta operación: " + value, "status",
                        value, TARGET_STATUSES);
            }
            return status;
        } catch (IllegalArgumentException invalid) {
            throw ValidationException.notAllowed("status inválido: " + value, "status", value, TARGET_STATUSES, invalid);
        }
    }
}
