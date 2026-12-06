package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Material;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Quiz;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Section;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Unit;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportStepRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportStepResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateQuizActivityRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.QuizOptionInputDto;
import ar.edu.utn.frc.tup.p4.dtos.QuizQuestionInputDto;
import ar.edu.utn.frc.tup.p4.entities.CohortImport;
import ar.edu.utn.frc.tup.p4.entities.CohortImportStep;
import ar.edu.utn.frc.tup.p4.entities.CohortImportStepId;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortImportStepRepository;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.activity.CourseActivityService;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSettingsValidator;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortCreationService;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportCreators;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportDocument;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportErrors;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportPlan;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportSubjectResolver;
import ar.edu.utn.frc.tup.p4.services.courseimport.CourseImportValidator;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Creates a complete course from a canonical JSON document in one transaction
 * (subject, cohort, units, sections, LINK/VIDEO_EXTERNAL materials and quizzes) and
 * keeps the recoverable state the frontend orchestrator uses for the remaining
 * steps in other services (plan section 4.1).
 */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.TooManyMethods", "PMD.CouplingBetweenObjects", "PMD.CommentSize",
        "PMD.AvoidInstantiatingObjectsInLoops", "PMD.AvoidLiteralsInIfCondition"})
public class CourseImportService {

    /** Import still running. */
    public static final String IN_PROGRESS = "IN_PROGRESS";

    /** Import with failed steps, or completion attempted with steps missing. */
    public static final String INCOMPLETE = "INCOMPLETE";

    /** Every expected step resolved. */
    public static final String COMPLETED = "COMPLETED";

    /** The p e n d i n g. */
    private static final String PENDING = "PENDING";

    /** Message of the dry run when the cohort name is already used. */
    private static final String NAME_TAKEN_MESSAGE = "A cohort with this name already exists";

    /** Path of the cohort display name in violations. */
    private static final String DISPLAY_NAME_PATH = "cohort.display_name";

    /** Longest step service name (cohort_import_step.service). */
    private static final int STEP_SERVICE_MAX = 80;

    /** Longest step resource id (cohort_import_step.resource_id). */
    private static final int STEP_RESOURCE_ID_MAX = 64;

    /** Longest step error code (cohort_import_step.error_code). */
    private static final int STEP_ERROR_CODE_MAX = 120;

    /**
     * Clock of the durable queue: absolute instants in UTC. The institution zone is only for
     * calendar dates ("today"), never for claim, lease or retry timestamps: mixing the two clocks
     * makes a queued import wait for the zone offset (three hours in America/Argentina/Cordoba).
     */
    private static final Clock QUEUE_CLOCK = Clock.systemUTC();

    /** The imports. */
    private final CohortImportRepository imports;
    /** The steps. */
    private final CohortImportStepRepository steps;
    /** The users. */
    private final CurrentUserProvider users;
    /** The document. */
    private final CourseImportDocument document;
    /** The subjects. */
    private final CourseImportSubjectResolver subjects;
    /** The cohort creation. */
    private final CourseCohortCreationService cohortCreation;
    /** The section service. */
    private final CourseSectionService sectionService;
    /** The content service. */
    private final CourseContentService contentService;
    /** The activity service. */
    private final CourseActivityService activityService;
    /** The access policy. */
    private final SectionAccessPolicy accessPolicy;
    /** Clock of the institution: "today" for the cohort start date. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param importRepository import persistence
     * @param stepRepository step persistence
     * @param currentUser authenticated user
     * @param importDocument raw document parser
     * @param creators reused creation services
     * @param policy cohort write rules
     * @param attendanceClock clock of the institution zone, used for "today"
     */
    public CourseImportService(CohortImportRepository importRepository, CohortImportStepRepository stepRepository,
            CurrentUserProvider currentUser, CourseImportDocument importDocument, CourseImportCreators creators,
            SectionAccessPolicy policy, Clock attendanceClock) {
        this.imports = importRepository;
        this.steps = stepRepository;
        this.users = currentUser;
        this.document = importDocument;
        this.subjects = creators.subjects();
        this.cohortCreation = creators.cohorts();
        this.sectionService = creators.sections();
        this.contentService = creators.contents();
        this.activityService = creators.activities();
        this.accessPolicy = policy;
        this.clock = attendanceClock;
    }

    /**
     * Dry run: the same parsing and validation as {@link #create}, plus the read-only
     * subject and cohort name checks. Nothing is persisted.
     * @param body raw request body
     * @return validation result
     */
    @Transactional(readOnly = true)
    public CourseImportResponseDto validate(String body) {
        CourseImportRequestDto request = document.parse(body);
        CourseImportPayloadDto payload = request.payload();
        List<CourseImportViolationDto> violations = new ArrayList<>(
                CourseImportValidator.validate(payload, LocalDate.now(clock)));
        UUID courseBaseId = null;
        if (violations.isEmpty()) {
            courseBaseId = subjects.check(payload);
            // Unique among the organization's active cohorts, whatever the subject.
            if (displayNameTaken(payload)) {
                violations.add(new CourseImportViolationDto(CourseErrorCodeDto.COURSE_IMPORT_NAME_TAKEN.getValue(),
                        DISPLAY_NAME_PATH, NAME_TAKEN_MESSAGE));
            }
        }
        boolean valid = violations.isEmpty();
        boolean agent = AgentContext.isAgent();
        return new CourseImportResponseDto(request.importId(), null, courseBaseId, valid ? "VALID" : "INVALID",
                valid, violations, document.hash(payload), agent ? null : document.toMap(payload), Map.of(), Map.of(),
                List.of(), CourseImportPlan.keys(payload), null, agent);
    }

    /**
     * Outcome of a create: the import state, and whether it replayed an
     * existing import.
     * @param response import state
     * @param replayed true when the same {@code import_id} and document
     *                 already existed
     */
    public record CreateResult(CourseImportResponseDto response, boolean replayed) {
    }

    /**
     * Creates the course in one transaction. An identical replay of the same
     * {@code import_id} returns the stored result; a different document answers 409.
     * @param body raw request body
     * @return the import state
     */
    @Transactional
    public CourseImportResponseDto create(String body) {
        return createImport(body).response();
    }

    /**
     * Enqueues the creation of the course. The document is validated here (cheap), the import row
     * is stored as {@code QUEUED} and a worker creates the subject/cohort/units. The client polls
     * {@code GET /course-imports/{id}} until the status leaves {@code QUEUED}/{@code CREATING}.
     *
     * @param body raw document
     * @return the queued import and whether it replayed an existing one
     */
    @Transactional
    public CreateResult enqueue(String body) {
        Enqueued enqueued = insertQueued(body);
        return new CreateResult(enqueued.response(), enqueued.replayed());
    }

    /**
     * Creates the course in one transaction (synchronous path, for tests and for a deployment with
     * the queue disabled). An identical replay of the same {@code import_id} returns the stored
     * result; a different document answers 409.
     * @param body raw request body
     * @return the import state and the replay flag
     */
    @Transactional
    public CreateResult createImport(String body) {
        Enqueued enqueued = insertQueued(body);
        if (enqueued.replayed()) {
            return new CreateResult(enqueued.response(), true);
        }
        createCourse(enqueued.item());
        return new CreateResult(response(enqueued.item()), false);
    }

    /**
     * Validates the document and stores (or replays) the queued import. The name/subject checks run
     * only for a new import: a replay of the same document must not see its own cohort as taken.
     *
     * @param body raw document
     * @return the stored (or replayed) import and its state
     */
    private Enqueued insertQueued(String body) {
        CourseImportRequestDto request = document.parse(body);
        CourseImportPayloadDto payload = request.payload();
        List<CourseImportViolationDto> violations = new ArrayList<>(
                CourseImportValidator.validate(payload, LocalDate.now(clock)));
        if (!violations.isEmpty()) {
            throw CourseImportErrors.rejected(violations);
        }
        // Serializes creates of the same import: a concurrent one waits here and then sees the committed row.
        subjects.lockInstitution(payload);
        String hash = document.hash(payload);
        Optional<CohortImport> existing = imports.findById(request.importId());
        if (existing.isPresent()) {
            CohortImport stored = existing.get();
            requireAccess(stored);
            if (!stored.getPayloadHash().equals(hash)) {
                throw CourseImportErrors.of(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_IMPORT_IDEMPOTENCY_CONFLICT,
                        "import_id", stored.getImportId(), "import_id was already used with a different document");
            }
            return new Enqueued(stored, response(stored), true);
        }

        UUID courseBaseId = subjects.check(payload);
        if (displayNameTaken(payload)) {
            throw CourseImportErrors.rejected(List.of(new CourseImportViolationDto(
                    CourseErrorCodeDto.COURSE_IMPORT_NAME_TAKEN.getValue(), DISPLAY_NAME_PATH, NAME_TAKEN_MESSAGE)));
        }

        LocalDateTime now = LocalDateTime.now(QUEUE_CLOCK);
        CohortImport item = new CohortImport();
        item.setImportId(request.importId());
        item.setPayload(document.toMap(payload));
        item.setPayloadHash(hash);
        item.setStatus(CohortImport.QUEUED);
        item.setCourseBaseId(courseBaseId);
        item.setCreatedBy(users.getUserId());
        item.setCreatorGestor(users.isGestor());
        // The worker runs without the request, so the agent marker is stored with the import.
        item.setCreatedByAgent(AgentContext.isAgent());
        item.setOrganizationId(OrganizationScope.forCreation());
        item.setCreatedAt(now);
        item.setUpdatedAt(now);
        item.setNextAttemptAt(now);
        imports.save(item);
        return new Enqueued(item, response(item), false);
    }

    /**
     * What {@link #insertQueued(String)} resolved.
     *
     * @param item stored import
     * @param response public state
     * @param replayed whether the import already existed
     */
    private record Enqueued(CohortImport item, CourseImportResponseDto response, boolean replayed) {
    }

    /**
     * Creates the course of a claimed import. The row is locked and the worker must still own the
     * claim: a worker that lost its lease cannot create the cohort after another one reclaimed it.
     * Runs inside the worker's transaction: if anything fails, the course is rolled back and the
     * row stays {@code CREATING} for the retry.
     * @param importId import identifier
     * @param worker worker that holds the claim
     */
    @Transactional
    public void process(UUID importId, String worker) {
        CohortImport item = imports.findLockedByImportId(importId).orElse(null);
        if (item == null || !CohortImport.CREATING.equals(item.getStatus())
                || !worker.equals(item.getLockedBy())) {
            return;
        }
        createCourse(item);
    }

    /**
     * Imports ready for the creation worker.
     * @param limit how many
     * @param maxAttempts attempt ceiling
     * @return ids, oldest first
     */
    @Transactional(readOnly = true)
    public List<UUID> claimable(int limit, int maxAttempts) {
        return imports.findClaimable(CohortImport.QUEUED, CohortImport.CREATING, LocalDateTime.now(QUEUE_CLOCK),
                maxAttempts, PageRequest.of(0, limit));
    }

    /**
     * Claims an import for a worker.
     * @param importId import
     * @param worker worker id
     * @param lease lease duration
     * @param maxAttempts attempt ceiling
     * @return true when this worker won it
     */
    @Transactional
    public boolean claim(UUID importId, String worker, Duration lease, int maxAttempts) {
        LocalDateTime now = LocalDateTime.now(QUEUE_CLOCK);
        return imports.claim(importId, CohortImport.CREATING, CohortImport.QUEUED, worker,
                now.plus(lease), now, maxAttempts) == 1;
    }

    /**
     * Fails imports that exhausted their attempts while queued or with an expired lease.
     * @param maxAttempts attempt ceiling
     */
    @Transactional
    public void failExhausted(int maxAttempts) {
        imports.failExhausted(CohortImport.FAILED, CohortImport.QUEUED, CohortImport.CREATING,
                maxAttempts, "COURSE_IMPORT_INVALID", LocalDateTime.now(QUEUE_CLOCK));
    }

    /**
     * Renews the lease of the creations this worker is running. Only the imports the pool accepted
     * are renewed: a claim the executor refused must expire instead of living while the instance does.
     * @param worker worker id
     * @param lease lease duration
     * @param importIds imports accepted by the pool
     */
    @Transactional
    public void heartbeat(String worker, Duration lease, Collection<UUID> importIds) {
        if (importIds == null || importIds.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(QUEUE_CLOCK);
        imports.heartbeat(CohortImport.CREATING, worker, List.copyOf(importIds), now.plus(lease), now);
    }

    /**
     * Returns a claim to the queue when the pool refuses to run it.
     * @param importId import
     * @param worker worker that holds the claim
     */
    @Transactional
    public void release(UUID importId, String worker) {
        imports.release(importId, CohortImport.CREATING, CohortImport.QUEUED, worker);
    }

    /**
     * Loads an import.
     * @param importId import identifier
     * @return the import, or null
     */
    @Transactional(readOnly = true)
    public CohortImport load(UUID importId) {
        return imports.findById(importId).orElse(null);
    }

    /**
     * Records a failed creation. With {@code retryAt}, the import goes back to the queue; without it,
     * it stays {@code FAILED} with the violations the client shows.
     * @param importId import
     * @param code stable code
     * @param violations validation failures, possibly empty
     * @param retryAt next attempt, or null for a definitive failure
     */
    @Transactional
    public void fail(UUID importId, String code, List<CourseImportViolationDto> violations, LocalDateTime retryAt) {
        CohortImport item = imports.findById(importId).orElse(null);
        if (item == null || !CohortImport.CREATING.equals(item.getStatus())) {
            return;
        }
        item.setLastErrorCode(code);
        item.setViolations(violations == null || violations.isEmpty() ? null : List.copyOf(violations));
        item.setLockedBy(null);
        item.setLockedUntil(null);
        item.setHeartbeatAt(null);
        item.setUpdatedAt(LocalDateTime.now(QUEUE_CLOCK));
        if (retryAt != null) {
            item.setStatus(CohortImport.QUEUED);
            item.setNextAttemptAt(retryAt);
        } else {
            item.setStatus(CohortImport.FAILED);
            item.setNextAttemptAt(null);
        }
        imports.save(item);
    }

    /**
     * Creates the subject, cohort, units, contents and quizzes of a queued import.
     *
     * @param item stored import
     */
    private void createCourse(CohortImport item) {
        CourseImportPayloadDto payload = document.fromMap(item.getPayload());
        LocalDateTime now = LocalDateTime.now(QUEUE_CLOCK);
        UUID courseBaseId = subjects.resolveForJob(payload);
        item.setCourseBaseId(courseBaseId);
        CourseCohort cohort = cohortCreation.createCohort(cohortRequest(courseBaseId, payload.cohort()));
        item.setCohortId(cohort.getId());

        Map<String, UUID> resources = new LinkedHashMap<>();
        createUnits(payload, cohort.getId(), item, resources, Boolean.TRUE.equals(item.getCreatedByAgent()));
        List<CourseImportPlan.Step> planned = CourseImportPlan.steps(payload);
        List<CohortImportStep> rows = new ArrayList<>(planned.size());
        for (CourseImportPlan.Step expected : planned) {
            CohortImportStep step = new CohortImportStep();
            step.setImportId(item.getImportId());
            step.setStepKey(expected.key());
            step.setService(expected.service());
            UUID resource = resources.get(expected.key());
            step.setResourceId(resource == null ? null : resource.toString());
            step.setStatus(resource != null ? COMPLETED : PENDING);
            step.setCreatedAt(now);
            step.setUpdatedAt(now);
            rows.add(step);
        }
        // Never closed here, not even for an agent: the teacher's completion applies the visibility intent first.
        item.setStatus(IN_PROGRESS);
        item.setLockedBy(null);
        item.setLockedUntil(null);
        item.setHeartbeatAt(null);
        item.setNextAttemptAt(null);
        item.setViolations(null);
        item.setUpdatedAt(now);
        imports.save(item);
        rows.forEach(steps::save);
    }

    /**
     * Steps that are neither COMPLETED nor SKIPPED.
     * @param rows step rows of one import
     * @return their keys, in the order given
     */
    private static List<String> unresolvedSteps(Collection<CohortImportStep> rows) {
        return rows.stream()
                .filter(step -> !CourseImportPlan.RESOLVED.contains(step.getStatus()))
                .map(CohortImportStep::getStepKey)
                .toList();
    }

    /**
     * Reads an import: allowed to its creator and to any teacher who can write on the cohort,
     * always within its organization. Writes keep requiring cohort write access.
     * @param importId import identifier
     * @return the import state
     */
    @Transactional(readOnly = true)
    public CourseImportResponseDto get(UUID importId) {
        CohortImport item = find(importId, false);
        requireAccess(item, true);
        return response(item);
    }

    /**
     * Records the result of an expected step. Unknown keys answer 400.
     * @param importId import identifier
     * @param stepKey expected step key
     * @param request step result
     * @return the import state
     */
    @Transactional
    public CourseImportResponseDto updateStep(UUID importId, String stepKey, CourseImportStepRequestDto request) {
        CohortImport item = require(importId, true);
        CohortImportStepId stepId = new CohortImportStepId(importId, stepKey);
        if (steps.findById(stepId).isEmpty()) {
            // Imports saved before a step kind existed (publish:) get its rows now, as PENDING.
            ensureSteps(item);
        }
        CohortImportStep step = steps.findById(stepId)
                .orElseThrow(() -> CourseImportErrors.of(HttpStatus.BAD_REQUEST,
                        CourseErrorCodeDto.COURSE_IMPORT_UNKNOWN_STEP, "step_key", stepKey,
                        "The step is not part of the import plan"));
        if (CourseImportPlan.serverOwned(stepKey)) {
            throw CourseImportErrors.of(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_IMPORT_STEP_SERVER_OWNED,
                    "step_key", stepKey, "Courses completes this step inside the import transaction");
        }
        if (request == null || request.status() == null || !CourseImportPlan.STATUSES.contains(request.status())) {
            throw CourseImportErrors.of(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_IMPORT_INVALID_STEP_STATUS,
                    "allowed", CourseImportPlan.STATUSES.stream().sorted().toList(),
                    "status must be PENDING, COMPLETED, FAILED or SKIPPED");
        }
        // Column sizes of cohort_import_step (V76, V78): checked before anything is written.
        requireMaxLength(request.service(), "service", STEP_SERVICE_MAX);
        requireMaxLength(request.resourceId(), "resource_id", STEP_RESOURCE_ID_MAX);
        requireMaxLength(request.errorCode(), "error_code", STEP_ERROR_CODE_MAX);
        if (request.service() != null && !request.service().isBlank()) {
            step.setService(request.service());
        }
        if (request.resourceId() != null) {
            step.setResourceId(request.resourceId());
        }
        step.setStatus(request.status());
        step.setErrorCode("FAILED".equals(request.status()) ? request.errorCode() : null);
        step.setUpdatedAt(LocalDateTime.now(QUEUE_CLOCK));
        steps.save(step);
        List<CohortImportStep> all = steps.findAllByImportIdOrderByStepKey(importId);
        item.setStatus(nextStatus(item.getStatus(), all.stream().map(CohortImportStep::getStatus).toList()));
        item.setUpdatedAt(LocalDateTime.now(QUEUE_CLOCK));
        imports.save(item);
        return response(item);
    }

    /**
     * Completes the import when every expected step is COMPLETED or SKIPPED;
     * otherwise marks it INCOMPLETE and answers 409 with the missing keys.
     * @param importId import identifier
     * @return the completed import
     */
    @Transactional(noRollbackFor = CourseException.class)
    public CourseImportResponseDto complete(UUID importId) {
        CohortImport item = require(importId, true);
        ensureSteps(item);
        List<String> missing = unresolvedSteps(steps.findAllByImportIdOrderByStepKey(importId));
        item.setUpdatedAt(LocalDateTime.now(QUEUE_CLOCK));
        if (!missing.isEmpty()) {
            item.setStatus(INCOMPLETE);
            imports.save(item);
            throw CourseImportErrors.of(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_IMPORT_STEPS_INCOMPLETE,
                    "missing", missing, "Steps still missing: " + missing);
        }
        item.setStatus(COMPLETED);
        imports.save(item);
        return response(item);
    }

    /**
     * Adds as PENDING the planned steps an import saved by an older version does not have yet.
     * Does nothing while the import has no step rows (its creation did not finish).
     * @param item import
     */
    private void ensureSteps(CohortImport item) {
        List<CohortImportStep> rows = steps.findAllByImportIdOrderByStepKey(item.getImportId());
        if (rows.isEmpty()) {
            return;
        }
        Set<String> present = rows.stream().map(CohortImportStep::getStepKey).collect(Collectors.toSet());
        LocalDateTime now = LocalDateTime.now(QUEUE_CLOCK);
        for (CourseImportPlan.Step expected : CourseImportPlan.steps(document.fromMap(item.getPayload()))) {
            if (present.contains(expected.key())) {
                continue;
            }
            CohortImportStep step = new CohortImportStep();
            step.setImportId(item.getImportId());
            step.setStepKey(expected.key());
            step.setService(expected.service());
            step.setStatus(PENDING);
            step.setCreatedAt(now);
            step.setUpdatedAt(now);
            steps.save(step);
        }
    }

    /**
     * Status after a step changed: any FAILED step makes it INCOMPLETE, as does an
     * unresolved step on a COMPLETED import; otherwise it keeps its status.
     * @param current current status
     * @param statuses statuses of every step
     * @return new status
     */
    public static String nextStatus(String current, Collection<String> statuses) {
        if (statuses.contains("FAILED")) {
            return INCOMPLETE;
        }
        if (COMPLETED.equals(current) && !CourseImportPlan.RESOLVED.containsAll(statuses)) {
            return INCOMPLETE;
        }
        return current;
    }

    /**
     * Loads an import the caller may write: a teacher with write permission on its
     * cohort (the creator before the cohort exists). Others get 403.
     * @param importId import identifier
     * @param lock whether to lock the row for an update
     * @return the import
     */
    public CohortImport require(UUID importId, boolean lock) {
        CohortImport item = find(importId, lock);
        requireAccess(item, false);
        return item;
    }

    private CohortImport find(UUID importId, boolean lock) {
        Optional<CohortImport> found = lock ? imports.findLockedByImportId(importId) : imports.findById(importId);
        return found.orElseThrow(() -> CourseImportErrors.of(HttpStatus.NOT_FOUND,
                CourseErrorCodeDto.COURSE_IMPORT_NOT_FOUND, "import_id", importId, "Import not found"));
    }

    private void requireAccess(CohortImport item) {
        requireAccess(item, false);
    }

    private void requireAccess(CohortImport item, boolean creatorMayUse) {
        if (item.getOrganizationId() != null) {
            OrganizationScope.requireVisible(item.getOrganizationId());
        }
        if (creatorMayUse && isCreator(item)) {
            return;
        }
        if (!canWrite(item)) {
            throw CourseImportErrors.of(HttpStatus.FORBIDDEN, CourseErrorCodeDto.COURSE_IMPORT_FORBIDDEN, "import_id",
                    item.getImportId(), "Only teachers with write access to the cohort can use this import");
        }
    }

    private boolean isCreator(CohortImport item) {
        UUID user = users.getUserId();
        return user != null && user.equals(item.getCreatedBy());
    }

    /**
     * Same rule as {@link #require} without throwing: the creator before the cohort
     * exists, then only teachers who can write on the cohort (the creator included).
     * @param item import
     * @return whether the caller may use it
     */
    private boolean canWrite(CohortImport item) {
        if (item.getCohortId() == null) {
            return isCreator(item);
        }
        UUID user = users.getUserId();
        try {
            accessPolicy.assertCanWrite(item.getCohortId(), user);
            return true;
        } catch (ResponseStatusException denied) {
            if (denied.getStatusCode().value() != HttpStatus.FORBIDDEN.value()) {
                throw denied;
            }
            return false;
        }
    }

    /**
     * Lists the imports of a cohort the caller may use, oldest first. Imports the
     * caller cannot access are left out, so an empty list never reveals whether one exists.
     * @param cohortId cohort identifier
     * @param statuses statuses to keep; empty keeps all
     * @return accessible imports, same shape as {@link #get}
     */
    @Transactional(readOnly = true)
    public List<CourseImportResponseDto> list(UUID cohortId, Collection<String> statuses) {
        List<CohortImport> found = imports.findAllByCohortIdOrderByCreatedAtAsc(cohortId).stream()
                .filter(item -> statuses == null || statuses.isEmpty() || statuses.contains(item.getStatus()))
                .filter(this::inOrganization)
                .toList();
        // Every import listed belongs to the same cohort, so the write check is made once.
        if (found.isEmpty() || !writesCohort(cohortId)) {
            return List.of();
        }
        Map<UUID, List<CohortImportStep>> stepsByImport = steps.findAllByImportIdInOrderByStepKey(
                        found.stream().map(CohortImport::getImportId).toList()).stream()
                .collect(Collectors.groupingBy(CohortImportStep::getImportId, LinkedHashMap::new,
                        Collectors.toList()));
        return found.stream()
                .map(item -> responseWith(item, stepsByImport.getOrDefault(item.getImportId(), List.of())))
                .toList();
    }

    private boolean inOrganization(CohortImport item) {
        if (item.getOrganizationId() == null) {
            return true;
        }
        try {
            OrganizationScope.requireVisible(item.getOrganizationId());
            return true;
        } catch (RuntimeException hidden) {
            return false;
        }
    }

    private boolean writesCohort(UUID cohortId) {
        try {
            accessPolicy.assertCanWrite(cohortId, users.getUserId());
            return true;
        } catch (ResponseStatusException denied) {
            return false;
        }
    }

    private static void requireMaxLength(String value, String field, int max) {
        if (value != null && value.length() > max) {
            throw CourseImportErrors.of(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_IMPORT_INVALID, "path", field,
                    field + " must have at most " + max + " characters");
        }
    }

    /**
     * The same uniqueness rule the real create applies, read-only. The document is
     * already valid, so the cohort and its display name are present.
     * @param payload validated document
     * @return whether another active cohort already uses the display name
     */
    private boolean displayNameTaken(CourseImportPayloadDto payload) {
        Map<String, Object> settings = Map.of(CohortSettingsValidator.DISPLAY_NAME_KEY,
                payload.cohort().displayName());
        return cohortCreation.isDisplayNameTaken(settings);
    }

    private static CreateCourseCohortRequestDto cohortRequest(UUID courseBaseId, CourseImportPayloadDto.Cohort c) {
        CreateCourseCohortRequestDto request = new CreateCourseCohortRequestDto();
        request.setCourseBaseId(courseBaseId);
        request.setStartDate(LocalDate.parse(c.startDate()));
        request.setEndDate(LocalDate.parse(c.endDate()));
        request.setAiEnabled(Boolean.TRUE.equals(c.aiEnabled()));
        request.setGitOrganization(c.gitOrganization());
        if (c.professorIds() != null && !c.professorIds().isEmpty()) {
            request.setProfessorIds(new ArrayList<>(c.professorIds()));
        }
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("displayName", c.displayName());
        settings.put("shortDescription", c.shortDescription());
        settings.put("longDescription", c.longDescription());
        settings.put("modality", c.modality());
        settings.put("startTime", c.startTime());
        settings.put("endTime", c.endTime());
        settings.put("classroom", c.classroom());
        settings.put("maxStudents", c.maxStudents());
        settings.put("enrollmentStartDate", c.enrollmentStartDate());
        settings.put("enrollmentDeadline", c.enrollmentDeadline());
        settings.put("color", c.color());
        settings.put("tags", c.tags());
        // A new cohort is private unless the document says otherwise (plan 4.1).
        settings.put("visibility", c.visibility() == null ? "PRIVATE" : c.visibility());
        // Absent means every biome is available: the key is only stored when the document sends it.
        settings.put(CohortSettingsValidator.BIOMES_KEY, c.biomes());
        settings.values().removeIf(java.util.Objects::isNull);
        request.setSettings(settings);
        return request;
    }

    /**
     * Creates the units, sections, materials and quizzes of the document. An agent import creates
     * everything hidden: the visibility flags of the document are the agent's intent, and the frontend
     * applies them once the professor has reviewed the import.
     * @param payload validated document
     * @param cohortId cohort the course is created in
     * @param item import being created
     * @param resources document refs to created identifiers
     * @param agentImport whether an AI agent created the import
     */
    private void createUnits(CourseImportPayloadDto payload, UUID cohortId, CohortImport item,
            Map<String, UUID> resources, boolean agentImport) {
        Map<String, String> sectionIds = new LinkedHashMap<>();
        Map<String, String> materialIds = new LinkedHashMap<>();
        for (Unit unit : list(payload.units())) {
            CourseSection created = sectionService.create(cohortId,
                    section(unit.name(), unit.description(), visible(unit.isVisible(), agentImport), null));
            sectionIds.put(unit.ref(), created.getId().toString());
            for (Section value : list(unit.sections())) {
                CourseSection subsection = sectionService.create(cohortId,
                        section(value.name(), value.description(), visible(value.isVisible(), agentImport),
                                created.getId()));
                sectionIds.put(value.ref(), subsection.getId().toString());
                for (Material material : list(value.materials())) {
                    if ("GITHUB_REPO".equals(material.type())) {
                        // Created later through POST /course-cohorts/{id}/contents (github:{ref} step).
                        continue;
                    }
                    CreateCourseContentRequestDto content = new CreateCourseContentRequestDto();
                    content.setCourseSectionId(subsection.getId());
                    content.setType(CourseContentTypeDto.fromValue(material.type()));
                    content.setTitle(material.title());
                    content.setExternalUrl(material.url().trim());
                    UUID contentId = contentService.create(cohortId, content).content().getId();
                    materialIds.put(material.ref(), contentId.toString());
                    resources.put("material:" + material.ref(), contentId);
                }
                for (Quiz quiz : list(value.quizzes())) {
                    UUID quizId = activityService.createQuiz(subsection.getId(), quizRequest(quiz),
                            visible(quiz.isVisible(), agentImport)).getId();
                    resources.put("quiz:" + quiz.ref(), quizId);
                }
            }
        }
        item.setSectionIds(sectionIds);
        item.setMaterialIds(materialIds);
    }

    /**
     * Visibility a created unit, section or quiz gets: the document's flag, visible when omitted, and
     * always hidden in an agent import.
     * @param flag the document's flag, may be null
     * @param agentImport whether an AI agent created the import
     * @return true when the item is created visible
     */
    private static boolean visible(Boolean flag, boolean agentImport) {
        return !agentImport && !Boolean.FALSE.equals(flag);
    }

    private static CreateSectionRequestDto section(String name, String description, boolean visible, UUID parent) {
        CreateSectionRequestDto request = new CreateSectionRequestDto();
        request.setTitle(name.trim());
        request.setDescription(description);
        request.setIsVisible(visible);
        request.setParentSectionId(parent);
        return request;
    }

    private static CreateQuizActivityRequestDto quizRequest(Quiz quiz) {
        CreateQuizActivityRequestDto request = new CreateQuizActivityRequestDto();
        request.setTitle(quiz.title());
        request.setDescription(quiz.description());
        request.setActivityType(ActivityTypeDto.QUIZ);
        List<QuizQuestionInputDto> questions = new ArrayList<>();
        for (CourseImportPayloadDto.QuizQuestion question : list(quiz.questions())) {
            QuizQuestionInputDto input = new QuizQuestionInputDto();
            input.setText(question.text());
            List<QuizOptionInputDto> options = new ArrayList<>();
            for (CourseImportPayloadDto.Option option : list(question.options())) {
                QuizOptionInputDto out = new QuizOptionInputDto();
                out.setText(option.text());
                out.setIsCorrect(Boolean.TRUE.equals(option.correct()));
                options.add(out);
            }
            input.setOptions(options);
            questions.add(input);
        }
        request.setQuestions(questions);
        return request;
    }

    /**
     * Builds the response from the stored state, so a replay and a GET return the same maps.
     * @param item import
     * @return response
     */
    public CourseImportResponseDto response(CohortImport item) {
        return responseWith(item, steps.findAllByImportIdOrderByStepKey(item.getImportId()));
    }

    private CourseImportResponseDto responseWith(CohortImport item, List<CohortImportStep> rows) {
        CourseImportPayloadDto payload = document.fromMap(item.getPayload());
        List<CourseImportStepResponseDto> stepDtos = new ArrayList<>(rows.stream()
                .map(s -> new CourseImportStepResponseDto(s.getStepKey(), s.getService(), s.getResourceId(),
                        s.getStatus(), s.getErrorCode()))
                .toList());
        if (!rows.isEmpty()) {
            // Steps of a newer plan that an old import has no row for yet are shown as pending.
            Set<String> present = rows.stream().map(CohortImportStep::getStepKey).collect(Collectors.toSet());
            for (CourseImportPlan.Step expected : CourseImportPlan.steps(payload)) {
                if (!present.contains(expected.key())) {
                    stepDtos.add(new CourseImportStepResponseDto(expected.key(), expected.service(), null,
                            PENDING, null));
                }
            }
        }
        boolean failed = CohortImport.FAILED.equals(item.getStatus());
        // The document is only needed once the creation stopped (resume/repair): omitting it keeps
        // every status poll small instead of transferring the whole JSON once per second. An agent
        // never receives it: the document holds the hidden tests of the templates.
        Map<String, Object> storedPayload = creating(item) || AgentContext.isAgent() ? null : item.getPayload();
        return new CourseImportResponseDto(item.getImportId(), item.getCohortId(), item.getCourseBaseId(),
                item.getStatus(), !failed, failed ? list(item.getViolations()) : List.of(),
                item.getPayloadHash(), storedPayload, ids(item.getSectionIds()), ids(item.getMaterialIds()),
                stepDtos, CourseImportPlan.keys(payload), item.getLastErrorCode(),
                Boolean.TRUE.equals(item.getCreatedByAgent()));
    }

    /**
     * Whether the import is still being created, so its document is not useful to the client yet.
     * @param item stored import
     * @return true while the creation is queued or running
     */
    private static boolean creating(CohortImport item) {
        return CohortImport.QUEUED.equals(item.getStatus()) || CohortImport.CREATING.equals(item.getStatus());
    }

    private static Map<String, UUID> ids(Map<String, String> stored) {
        Map<String, UUID> out = new LinkedHashMap<>();
        if (stored != null) {
            stored.forEach((ref, id) -> out.put(ref, UUID.fromString(id)));
        }
        return out;
    }

    private static <T> List<T> list(List<T> values) {
        return values == null ? List.of() : values;
    }
}
