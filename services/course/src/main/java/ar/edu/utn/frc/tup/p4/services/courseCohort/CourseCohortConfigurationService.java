package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.mappers.WireKeys;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.hibernate.Hibernate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Service that edits the configurable data of a Course Cohort: its subject,
 * its dates and the keys of its settings.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class CourseCohortConfigurationService {

    /** Repository for persisting and retrieving Course Cohorts. */
    private final CourseCohortRepository courseCohortRepository;

    /** Repository used to count the students holding a place in the cohort. */
    private final EnrollmentRepository enrollmentRepository;

    /** Repository that reads the subject a cohort moves to. */
    private CourseBaseRepository courseBaseRepository;

    /** Resolves whether the authenticated user can write on the cohort. */
    private final CohortMembershipResolver membershipResolver;

    /** Provider for obtaining the authenticated user context. */
    private final CurrentUserProvider currentUserProvider;

    /** Service managing Git provider integrations. */
    private final CourseGitConfigService gitConfigService;

    /** Announces DRAFT cohorts whose AI calibration is due soon. */
    private final CalibrationDueNotifier calibrationDue;

    /** Reads the calibration in force from LLM Evaluation before enabling AI. */
    private final CourseCohortAiService aiService;

    /** Notifies when ai_enabled changes so consumers can invalidate cache. */
    private CohortAiToggledNotifier aiToggledNotifier;

    /**
     * Creates the service with its dependencies.
     * @param cohortRepository repository for cohort persistence
     * @param enrollments repository for cohort enrollments
     * @param cohortMembershipResolver resolver for cohort write access
     * @param userProvider provider for current authenticated user
     * @param calibrationDueNotifier notifier of DRAFT cohorts whose calibration is due
     * @param aiToggle resolves and applies the AI toggle
     */
    public CourseCohortConfigurationService(CourseCohortRepository cohortRepository,
                                            EnrollmentRepository enrollments,
                                            CohortMembershipResolver cohortMembershipResolver,
                                            CurrentUserProvider userProvider,
                                            CalibrationDueNotifier calibrationDueNotifier,
                                            CourseCohortAiService aiToggle) {
        this(cohortRepository, enrollments, cohortMembershipResolver, userProvider, null,
                calibrationDueNotifier, aiToggle);
    }

    /**
     * @param cohortRepository repository for cohort persistence
     * @param enrollments repository for cohort enrollments
     * @param cohortMembershipResolver resolver for cohort write access
     * @param userProvider provider for current authenticated user
     * @param gitService service managing Git provider integrations
     * @param calibrationDueNotifier notifier of DRAFT cohorts whose calibration is due
     * @param aiToggle resolves and applies the AI toggle
     */
    @org.springframework.beans.factory.annotation.Autowired
    public CourseCohortConfigurationService(CourseCohortRepository cohortRepository,
                                            EnrollmentRepository enrollments,
                                            CohortMembershipResolver cohortMembershipResolver,
                                            CurrentUserProvider userProvider,
                                            CourseGitConfigService gitService,
                                            CalibrationDueNotifier calibrationDueNotifier,
                                            CourseCohortAiService aiToggle) {
        this.courseCohortRepository = cohortRepository;
        this.enrollmentRepository = enrollments;
        this.membershipResolver = cohortMembershipResolver;
        this.currentUserProvider = userProvider;
        this.gitConfigService = gitService;
        this.calibrationDue = calibrationDueNotifier;
        this.aiService = aiToggle;
    }

    /**
     * Sets the repository that reads the subject a cohort moves to.
     * @param courseBases repository for Course Bases
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void setCourseBaseRepository(CourseBaseRepository courseBases) {
        this.courseBaseRepository = courseBases;
    }

    /**
     * Sets the notifier for AI toggled events.
     * @param notifier notifier for AI toggled events
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAiToggledNotifier(CohortAiToggledNotifier notifier) {
        this.aiToggledNotifier = notifier;
    }

    /**
     * Updates the configuration of a Course Cohort. Only the subject, the dates
     * and the settings keys present in the request change; a key sent as null
     * or empty text is removed from the settings.
     * @param cohortId Course Cohort identifier
     * @param request fields to update
     * @return the updated Course Cohort
     */
    public CourseCohort update(UUID cohortId, UpdateCourseCohortRequestDto request) {
        if (!membershipResolver.getMembership(cohortId).isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
        CourseCohort snapshot = courseCohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE));
        if (snapshot.getStatus() == CohortStatus.ARCHIVED) {
            throw new CourseException(
                    HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_ARCHIVED,
                    "An archived Course Cohort cannot be edited");
        }
        Map<String, Object> changedSettings = request != null ? settingsOf(request.getSettings()) : Map.of();
        String orgToUpdate = resolveOrganizationUpdate(request, changedSettings);
        boolean hasAnyUpdate = request != null && (
                request.getCourseBaseId() != null
                || request.getStartDate() != null
                || request.getEndDate() != null
                || orgToUpdate != null
                || request.getAiEnabled() != null
                || (request.getAuthoringEnabled() != null && request.getAuthoringEnabled().isPresent()
                        && request.getAuthoringEnabled().get() != null)
                || !changedSettings.isEmpty()
        );
        if (request == null || !hasAnyUpdate) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "At least one field to update must be provided");
        }

        UUID actingUserId = currentUserProvider.getUserId();
        Instant decisionAt = Instant.now();
        CourseCohortAiService.AiDecision decision = aiService.decide(snapshot, request.getAiEnabled());
        return aiService.inTransaction(() -> applyUpdate(
                cohortId, request, changedSettings, orgToUpdate, decision, decisionAt, actingUserId));
    }

    private CourseCohort applyUpdate(UUID cohortId, UpdateCourseCohortRequestDto request,
                                     Map<String, Object> changedSettings, String orgToUpdate,
                                     CourseCohortAiService.AiDecision decision, Instant decisionAt,
                                     UUID actingUserId) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE));
        if (cohort.getStatus() == CohortStatus.ARCHIVED) {
            throw new CourseException(
                    HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_ARCHIVED,
                    "An archived Course Cohort cannot be edited");
        }
        CourseCohortAiService.AiDecision effective = aiService.revalidate(cohort, decision, decisionAt);
        LocalDate previousStartDate = cohort.getStartDate();
        boolean previousAiEnabled = cohort.isAiEnabled();
        boolean previousAiRequested = cohort.getAiRequestedAt() != null;
        boolean calibrationAlertRequired = calibrationDue.requiresAlert(cohort);
        applyCourseBase(cohort, request.getCourseBaseId());
        applyDates(cohort, request);
        aiService.apply(cohort, effective, actingUserId);
        if (request.getAuthoringEnabled() != null && request.getAuthoringEnabled().isPresent()
                && request.getAuthoringEnabled().get() != null) {
            cohort.setAuthoringEnabled(request.getAuthoringEnabled().get());
        }
        Map<String, Object> settings = mergedSettings(cohort.getSettings(), changedSettings);
        CohortSettingsValidator.validateDocument(settings, changedSettings.keySet(),
                cohort.getSettings() == null ? 0 : cohort.getSettings().size());
        validateEnrollmentRules(cohort, CohortEnrollmentRules.from(settings));
        cohort.setSettings(settings);
        CohortDisplayNameRules.assertAvailableIfChanged(courseCohortRepository, cohort, changedSettings);
        cohort.setLastUpdatedUser(actingUserId);
        cohort.setLastUpdatedDatetime(LocalDateTime.now());

        CourseCohort saved = courseCohortRepository.save(cohort);
        if (gitConfigService != null && orgToUpdate != null) {
            gitConfigService.configureGitIntegration(saved, orgToUpdate, actingUserId);
        }
        Hibernate.initialize(saved.getCourseBase());
        // A recorded or cancelled request changes whether the alert is due even
        // though ai_enabled stays false.
        if (!Objects.equals(previousStartDate, saved.getStartDate())
                || previousAiEnabled != saved.isAiEnabled()
                || previousAiRequested != (saved.getAiRequestedAt() != null)) {
            calibrationDue.notifyChange(saved, calibrationAlertRequired);
        }
        if (aiToggledNotifier != null) {
            aiToggledNotifier.notifyIfChanged(saved, previousAiEnabled);
        }
        Hibernate.initialize(saved.getProfessors());
        return saved;
    }

    /**
     * Moves the cohort to another subject. The subject must be active and
     * belong to the organization of the request, like when the cohort is
     * created; sending the current subject changes nothing.
     * @param cohort cohort being updated
     * @param courseBaseId requested subject, or null to keep the current one
     */
    private void applyCourseBase(CourseCohort cohort, UUID courseBaseId) {
        if (courseBaseId == null
                || (cohort.getCourseBase() != null && courseBaseId.equals(cohort.getCourseBase().getId()))) {
            return;
        }
        CourseBase courseBase = courseBaseRepository.findByIdAndActiveTrue(courseBaseId)
                .orElseThrow(() -> new CourseException(
                        HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_BASE_NOT_FOUND,
                        "Course Base not found or inactive"));
        OrganizationScope.requireVisible(courseBase.getOrganizationId());
        cohort.setCourseBase(courseBase);
    }

    private String resolveOrganizationUpdate(UpdateCourseCohortRequestDto request, Map<String, Object> changedSettings) {
        if (request == null) {
            return null;
        }
        if (request.getOrganization() != null) {
            return request.getOrganization();
        }
        if (request.getGitOrganization() != null) {
            return request.getGitOrganization();
        }
        if (changedSettings != null) {
            for (String key : java.util.List.of(
                    "gitOrganization", "git_organization", "githubOrganization", "github_organization", "organization")) {
                if (changedSettings.containsKey(key)) {
                    Object val = changedSettings.get(key);
                    return val == null ? "" : String.valueOf(val);
                }
            }
        }
        return null;
    }

    private Map<String, Object> settingsOf(Object rawSettings) {
        if (rawSettings == null) {
            return Map.of();
        }
        if (!(rawSettings instanceof Map<?, ?> settingsMap)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "settings must be an object");
        }
        Map<String, Object> settings = new HashMap<>();
        settingsMap.forEach((key, value) -> settings.put(String.valueOf(key), value));
        return WireKeys.toDocument(settings);
    }

    private void applyDates(CourseCohort cohort, UpdateCourseCohortRequestDto request) {
        LocalDate startDate = request.getStartDate() != null ? request.getStartDate() : cohort.getStartDate();
        LocalDate endDate = request.getEndDate() != null ? request.getEndDate() : cohort.getEndDate();
        boolean datesChanged = request.getStartDate() != null || request.getEndDate() != null;
        // Same rule as the creation: the cohort lasts at least one day. Checked only when the
        // request moves a date, so an old cohort that broke it can still edit other settings.
        if (datesChanged && !endDate.isAfter(startDate)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "startDate must be strictly before endDate");
        }
        cohort.setStartDate(startDate);
        cohort.setEndDate(endDate);
    }

    private Map<String, Object> mergedSettings(Map<String, Object> current, Map<String, Object> changes) {
        Map<String, Object> settings = current != null ? new HashMap<>(WireKeys.toDocument(current)) : new HashMap<>();
        changes.forEach((key, value) -> {
            if (value == null || value instanceof String text && text.isBlank()) {
                settings.remove(key);
            } else {
                settings.put(key, CohortSettingsValidator.normalize(key, value));
            }
        });
        return settings;
    }

    private void validateEnrollmentRules(CourseCohort cohort, CohortEnrollmentRules rules) {
        LocalDate enrollmentStart = rules.enrollmentStartDate();
        LocalDate enrollmentEnd = rules.enrollmentDeadline();
        if (enrollmentStart != null && enrollmentEnd != null && enrollmentEnd.isBefore(enrollmentStart)) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_ENROLLMENT_PERIOD_INVALID,
                    "enrollmentDeadline must not be before enrollmentStartDate");
        }
        if (enrollmentEnd != null && enrollmentEnd.isAfter(cohort.getEndDate())) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_ENROLLMENT_PERIOD_INVALID,
                    "enrollmentDeadline must not be after endDate");
        }
        if (rules.maxStudents() != null) {
            long enrolled = enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                    cohort.getId(), CohortEnrollmentRules.PLACE_HOLDING_STATUSES);
            if (enrolled > rules.maxStudents()) {
                throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_MAX_STUDENTS_BELOW_ENROLLED,
                        Map.of("enrolled", enrolled),
                        "maxStudents must not be below the " + enrolled + " students already enrolled");
            }
        }
    }
}
