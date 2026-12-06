package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.mappers.WireKeys;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Service dedicated to constructing, validating, and persisting
 * new Course Cohorts.
 */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.AvoidInstantiatingObjectsInLoops"})
public class CourseCohortCreationService {

    /** Repository for persisting and retrieving Course Cohorts. */
    private final CourseCohortRepository courseCohortRepository;
    /** Repository for validating and retrieving Course Bases. */
    private final CourseBaseRepository courseBaseRepository;
    /** Provider for obtaining the authenticated user context. */
    private final CurrentUserProvider currentUserProvider;
    /** Helper component that resolves and assigns professors to cohorts. */
    private final CourseCohortProfessorAssigner professorAssigner;
    /** Service for cloning existing cohorts. */
    private final CourseCohortCloningService cohortCloningService;
    /** Service managing Git provider integrations. */
    private final CourseGitConfigService gitConfigService;
    /** Announces DRAFT cohorts whose AI calibration is due soon. */
    private final CalibrationDueNotifier calibrationDue;
    /** Carries professor assignment snapshots to the after-commit dispatcher. */
    private final ApplicationEventPublisher applicationEvents;

    /** Institution clock used to compute the cohort start date. */
    private final Clock institutionClock;

    /**
     * @param cohortRepository repository for cohort persistence
     * @param baseRepository repository for base course validation
     * @param userProvider provider for current authenticated user
     * @param assigner helper for assigning professors
     * @param cloningService service for cohort cloning
     * @param calibrationDueNotifier notifier of DRAFT cohorts whose calibration is due
     */
    public CourseCohortCreationService(CourseCohortRepository cohortRepository,
                                       CourseBaseRepository baseRepository,
                                       CurrentUserProvider userProvider,
                                       CourseCohortProfessorAssigner assigner,
                                       CourseCohortCloningService cloningService,
                                       CalibrationDueNotifier calibrationDueNotifier) {
        this(cohortRepository, baseRepository, userProvider, assigner, cloningService,
                null, calibrationDueNotifier, null, Clock.systemDefaultZone());
    }

        // Compatibility constructor for callers with Git integration only.
        // Spring uses the full constructor and the institution clock.
    CourseCohortCreationService(CourseCohortRepository cohortRepository,
                                CourseBaseRepository baseRepository,
                                CurrentUserProvider userProvider,
                                CourseCohortProfessorAssigner assigner,
                                CourseCohortCloningService cloningService,
                                CourseGitConfigService gitService,
                                CalibrationDueNotifier calibrationDueNotifier) {
        this(cohortRepository, baseRepository, userProvider, assigner, cloningService,
                gitService, calibrationDueNotifier, null, Clock.systemDefaultZone());
    }

        // Spring constructor with optional Git integration and event dispatching.
        // The clock is the
    // institution one (America/Argentina/Cordoba by default).
    @Autowired
    CourseCohortCreationService(CourseCohortRepository cohortRepository,
                                CourseBaseRepository baseRepository,
                                CurrentUserProvider userProvider,
                                CourseCohortProfessorAssigner assigner,
                                CourseCohortCloningService cloningService,
                                CourseGitConfigService gitService,
                                CalibrationDueNotifier calibrationDueNotifier,
                                ApplicationEventPublisher events,
                                Clock clock) {
        this.courseCohortRepository = cohortRepository;
        this.courseBaseRepository = baseRepository;
        this.currentUserProvider = userProvider;
        this.professorAssigner = assigner;
        this.cohortCloningService = cloningService;
        this.gitConfigService = gitService;
        this.calibrationDue = calibrationDueNotifier;
        this.applicationEvents = events;
        this.institutionClock = clock;
    }

    /**
     * Clones an existing Course Cohort with selectable inherited components.
     *
     * @param originCohortId identifier of the origin cohort
     * @param request configuration and inheritance options for the clone
     * @return persisted new Course Cohort entity
     */
    public CourseCohort cloneCohort(UUID originCohortId, ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto request) {
        CourseCohort cloned = cohortCloningService.cloneCohort(originCohortId, request);
        calibrationDue.notifyIfDue(cloned);
        return cloned;
    }

    /**
     * Clones a cohort while preserving the identifiers created for its content.
     * @param originCohortId origin cohort identifier
     * @param request clone options
     * @return cloned cohort and source-to-clone maps
     */
    public CourseCohortCloningService.CloneResult cloneCohortWithMappings(
            UUID originCohortId, ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto request) {
        CourseCohortCloningService.CloneResult result =
                cohortCloningService.cloneCohortWithMappings(originCohortId, request);
        calibrationDue.notifyIfDue(result.cohort());
        return result;
    }

    /**
     * Read-only form of the display name rule of {@link #createCohort}: whether an
     * active cohort already uses this name.
     * @param settings settings holding the display name
     * @return true when another active cohort has the same display name
     */
    public boolean isDisplayNameTaken(Map<String, Object> settings) {
        return CohortDisplayNameRules.isTaken(courseCohortRepository, settings, null);
    }

    /**
     * Builds, validates, and persists a Course Cohort with professor
     * assignments.
     * @param request creation request
     * @return persisted Course Cohort entity
     */
    public CourseCohort createCohort(CreateCourseCohortRequestDto request) {
        validateCreateRequest(request);

        CourseBase courseBase = courseBaseRepository.findByIdAndActiveTrue(request.getCourseBaseId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Course Base not found or inactive"));
        OrganizationScope.requireVisible(courseBase.getOrganizationId());

        CourseCohort cohort = new CourseCohort(courseBase, request.getStartDate(), request.getEndDate());

        final UUID actingUserId = resolveActingUserId();
        if (Boolean.TRUE.equals(request.getAiEnabled())) {
            CohortAiRules.requestAi(cohort, actingUserId, Instant.now());
        }
        if (actingUserId != null) {
            cohort.setCreatedUser(actingUserId);
            cohort.setLastUpdatedUser(actingUserId);
        }

        applySettings(cohort, request.getSettings());
        CohortDisplayNameRules.assertAvailable(courseCohortRepository, cohort);
        professorAssigner.assignProfessors(cohort, request, actingUserId);

        CourseCohort savedCohort = courseCohortRepository.save(cohort);
        publishProfessorAssignments(savedCohort, actingUserId);
        String organization = resolveOrganization(request);
        if (gitConfigService != null && organization != null) {
            gitConfigService.setGitIntegrationOnCreation(savedCohort, organization, actingUserId);
        }
        calibrationDue.notifyIfDue(savedCohort);
        return savedCohort;
    }

    /**
     * Announces each teaching assignment separately. The dispatcher consumes
     * these application events after the enclosing transaction commits.
     * @param cohort persisted cohort with its professor assignments
     * @param assignedByUserId user that created the cohort
     */
    private void publishProfessorAssignments(CourseCohort cohort, UUID assignedByUserId) {
        if (applicationEvents == null || cohort.getProfessors() == null) {
            return;
        }
        UUID courseBaseId = cohort.getCourseBase() != null ? cohort.getCourseBase().getId() : null;
        for (CourseCohortProfessor assignment : cohort.getProfessors()) {
            applicationEvents.publishEvent(new ProfessorAssigned(
                    cohort.getId(),
                    courseBaseId,
                    assignment.getProfessorId(),
                    assignment.getRole() != null ? assignment.getRole().name() : null,
                    assignedByUserId,
                    Instant.now()));
        }
    }

    private String resolveOrganization(CreateCourseCohortRequestDto request) {
        if (request == null) {
            return null;
        }
        if (request.getOrganization() != null && !request.getOrganization().isBlank()) {
            return request.getOrganization().trim();
        }
        if (request.getGitOrganization() != null && !request.getGitOrganization().isBlank()) {
            return request.getGitOrganization().trim();
        }
        if (request.getSettings() instanceof Map<?, ?> map) {
            for (String key : java.util.List.of(
                    "gitOrganization", "git_organization", "githubOrganization", "github_organization", "organization")) {
                Object val = map.get(key);
                if (val instanceof String text && !text.isBlank()) {
                    return text.trim();
                }
            }
        }
        return null;
    }

    private void validateCreateRequest(CreateCourseCohortRequestDto request) {
        if (request == null || request.getCourseBaseId() == null
                || request.getStartDate() == null || request.getEndDate() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Mandatory fields must not be null");
        }

        if (request.getStartDate().isBefore(LocalDate.now(institutionClock))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "startDate cannot be before today");
        }

        if (!request.getStartDate().isBefore(request.getEndDate())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "startDate must be strictly before endDate");
        }

        if (!hasAssignedProfessors(request)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "At least one professor must be assigned to the course cohort");
        }
    }

    private boolean hasAssignedProfessors(CreateCourseCohortRequestDto request) {
        return (request.getProfessors() != null && request.getProfessors().stream().anyMatch(p -> p != null && p.getProfessorId() != null))
                || (request.getProfessorIds() != null && request.getProfessorIds().stream().anyMatch(java.util.Objects::nonNull))
                || request.getProfessorId() != null
                || hasActingCreator();
    }

    private boolean hasActingCreator() {
        return resolveActingUserId() != null;
    }

    private void applySettings(CourseCohort cohort, Object rawSettings) {
        if (rawSettings instanceof Map<?, ?> settingsMap) {
            Map<String, Object> map = new HashMap<>();
            Map<String, Object> wire = new HashMap<>();
            settingsMap.forEach((k, v) -> wire.put(String.valueOf(k), v));
            WireKeys.toDocument(wire).forEach((k, v) -> {
                if (v != null && !(v instanceof String text && text.isBlank())) {
                    map.put(String.valueOf(k), CohortSettingsValidator.normalize(String.valueOf(k), v));
                }
            });
            CohortSettingsValidator.validateDocument(map, map.keySet(), 0);
            validateEnrollmentRules(cohort, CohortEnrollmentRules.from(map));
            cohort.setSettings(map);
        }
    }

    private void validateEnrollmentRules(CourseCohort cohort, CohortEnrollmentRules rules) {
        LocalDate enrollmentStart = rules.enrollmentStartDate();
        LocalDate enrollmentEnd = rules.enrollmentDeadline();
        if (enrollmentStart != null && enrollmentEnd != null && enrollmentEnd.isBefore(enrollmentStart)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "enrollmentDeadline must not be before enrollmentStartDate");
        }
        if (enrollmentEnd != null && enrollmentEnd.isAfter(cohort.getEndDate())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "enrollmentDeadline must not be after endDate");
        }
    }

    private UUID resolveActingUserId() {
        try {
            return currentUserProvider.getUserId();
        } catch (ResponseStatusException ignored) {
            return null;
        }
    }
}
