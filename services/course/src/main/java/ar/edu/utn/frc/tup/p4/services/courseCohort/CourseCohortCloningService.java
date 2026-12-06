package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.mappers.WireKeys;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorAssignmentDto;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Service for cloning Course Cohorts and inheriting configurations.
 */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.AvoidInstantiatingObjectsInLoops"})
public class CourseCohortCloningService {

    /** Platform manager role. */
    private static final String PLATFORM_MANAGER_ROLE = "GESTOR";

    /** Course Cohort persistence repository. */
    private final CourseCohortRepository courseCohortRepository;
    /** Cohort Professor assignments repository. */
    private final CourseCohortProfessorRepository professorRepository;
    /** Authenticated user identity provider. */
    private final CurrentUserProvider currentUserProvider;
    /** Resolver for cohort membership and permissions. */
    private final CohortMembershipResolver membershipResolver;
    /** Content cloner helper. */
    private final CourseCohortContentCloner contentCloner;
    /** Application event publisher. */
    private final ApplicationEventPublisher applicationEvents;
    /** Helper component to assign professors and ensure cohort creator assignment. */
    private final CourseCohortProfessorAssigner professorAssigner;

    /** Institution clock used to compute the clone's start date. */
    private final Clock institutionClock;

        // Tests use this constructor; Spring injects the full one.
    @Autowired
    CourseCohortCloningService(CourseCohortRepository cohortRepo,
                               CourseCohortProfessorRepository profRepo,
                               CourseCohortContentCloner cloner,
                               CurrentUserProvider userProvider,
                               CohortMembershipResolver resolver,
                               ApplicationEventPublisher events,
                               CourseCohortProfessorAssigner assigner,
                               Clock clock) {
        this.courseCohortRepository = cohortRepo;
        this.professorRepository = profRepo;
        this.currentUserProvider = userProvider;
        this.membershipResolver = resolver;
        this.contentCloner = cloner;
        this.applicationEvents = events;
        this.professorAssigner = assigner;
        this.institutionClock = clock;
    }

    CourseCohortCloningService(CourseCohortRepository cohortRepo,
                               CourseCohortProfessorRepository profRepo,
                               CourseCohortContentCloner cloner,
                               CurrentUserProvider userProvider,
                               CohortMembershipResolver resolver,
                               ApplicationEventPublisher events) {
        this(cohortRepo, profRepo, cloner, userProvider, resolver, events, null, Clock.systemDefaultZone());
    }

    /**
     * Clones an existing Course Cohort with selectable inherited components.
     *
     * @param originCohortId identifier of the origin cohort
     * @param request configuration and inheritance options for the clone
     * @return persisted new Course Cohort in DRAFT status
     */
    @Transactional
    public CourseCohort cloneCohort(UUID originCohortId, CloneCourseCohortRequestDto request) {
        return cloneCohortWithMappings(originCohortId, request).cohort();
    }

    /**
     * Clones a cohort and returns mappings for the sections and materials created.
     * @param originCohortId origin cohort identifier
     * @param request options for the clone
     * @return cloned cohort and origin-to-clone mappings
     */
    @Transactional
    public CloneResult cloneCohortWithMappings(UUID originCohortId, CloneCourseCohortRequestDto request) {
        validateCloneRequest(request);

        CourseCohort originCohort = courseCohortRepository.findByIdAndActiveTrue(originCohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Origin Course Cohort not found"));

        verifyClonePermission(originCohortId);

        UUID actingUserId = resolveActingUserId();

        CourseCohort clonedCohort = buildClonedCohort(originCohort, request, actingUserId);
        CohortDisplayNameRules.assertAvailable(courseCohortRepository, clonedCohort);
        cloneProfessors(originCohort, clonedCohort, request, actingUserId);
        CourseCohort savedCohort = courseCohortRepository.save(clonedCohort);
        if (savedCohort.getProfessors() != null) {
            UUID baseId = savedCohort.getCourseBase() != null ? savedCohort.getCourseBase().getId() : null;
            for (CourseCohortProfessor assignment : savedCohort.getProfessors()) {
                if (assignment.isActive()) {
                    applicationEvents.publishEvent(new ProfessorAssigned(
                            savedCohort.getId(), baseId, assignment.getProfessorId(),
                            assignment.getRole() != null ? assignment.getRole().name() : null,
                            actingUserId, Instant.now()));
                }
            }
        }
        CourseCohortContentCloner.CloneMappings mappings =
                contentCloner.cloneContent(originCohort, savedCohort, request, actingUserId);
        return new CloneResult(savedCohort, mappings.sectionIdMap(), mappings.materialIdMap());
    }

    /**
     * Result of cloning a cohort with mappings for cloned entities.
     * @param cohort newly cloned cohort
     * @param sectionIdMap origin section IDs to clone IDs
     * @param materialIdMap origin material IDs to clone IDs
     */
    public record CloneResult(CourseCohort cohort, Map<UUID, UUID> sectionIdMap,
                              Map<UUID, UUID> materialIdMap) { }

    private void validateCloneRequest(CloneCourseCohortRequestDto request) {
        if (request == null || request.getStartDate() == null || request.getEndDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mandatory dates must not be null");
        }
        if (!StringUtils.hasText(request.getName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A name is required for the cloned cohort");
        }
        if (request.getStartDate().isBefore(LocalDate.now(institutionClock))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "startDate cannot be before today");
        }
        if (!request.getStartDate().isBefore(request.getEndDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "startDate must be strictly before endDate");
        }
    }

    private void verifyClonePermission(UUID originCohortId) {
        if (currentUserProvider.hasRole(PLATFORM_MANAGER_ROLE)) {
            return;
        }
        CohortMembership membership = membershipResolver.getMembership(originCohortId);
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
    }

    private CourseCohort buildClonedCohort(CourseCohort origin,
                                           CloneCourseCohortRequestDto request,
                                           UUID actingUserId) {
        CourseCohort cohort = new CourseCohort(origin.getCourseBase(), request.getStartDate(), request.getEndDate());
        cohort.setOrigin(origin);
        cohort.setStatus(CohortStatus.DRAFT);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        cohort.setAiEnabled(false);
        cohort.setAuthoringEnabled(false);
        if (origin.isAiEnabled() || origin.getAiRequestedAt() != null) {
            CohortAiRules.requestAi(cohort, actingUserId, Instant.now());
        }
        cohort.setActive(true);
        cohort.setCreatedUser(actingUserId);
        cohort.setLastUpdatedUser(actingUserId);

        Map<String, Object> settings = new HashMap<>();
        boolean inheritSettings = request.getInheritSettings() == null
                || Boolean.TRUE.equals(request.getInheritSettings());
        Map<String, Object> originSettings = origin.getSettings() != null
                ? WireKeys.toDocument(origin.getSettings()) : null;
        if (inheritSettings && originSettings != null) {
            settings.putAll(originSettings);
        }
        if (originSettings != null) {
            copySettingGroup(settings, originSettings, request.getInheritModality(),
                    "modality");
            copySettingGroup(settings, originSettings, request.getInheritSchedule(),
                    "startTime", "endTime", "classroom", "classDays");
            copySettingGroup(settings, originSettings, request.getInheritCapacity(),
                    "maxStudents", "enrollmentDeadline", "enrollmentStartDate");
            copySettingGroup(settings, originSettings, request.getInheritDescription(),
                    "description", "shortDescription", "longDescription");
            copySettingGroup(settings, originSettings, request.getInheritColor(), "color");
            copySettingGroup(settings, originSettings, request.getInheritTags(), "tags");
            copySettingGroup(settings, originSettings, request.getInheritVisibility(),
                    "visibility");
        }

        if (StringUtils.hasText(request.getName())) {
            settings.put("name", request.getName().trim());
            settings.put("displayName", request.getName().trim());
        }

        if (request.getSettings() instanceof Map<?, ?> rawSettings) {
            Map<String, Object> wire = new HashMap<>();
            rawSettings.forEach((k, v) -> wire.put(String.valueOf(k), v));
            settings.putAll(WireKeys.toDocument(wire));
        }

        cohort.setSettings(settings);
        return cohort;
    }

    private void copySettingGroup(Map<String, Object> target, Map<String, Object> origin,
                                  Boolean inherit, String... keys) {
        boolean shouldInherit = inherit == null || Boolean.TRUE.equals(inherit);
        for (String key : keys) {
            if (shouldInherit) {
                if (origin.containsKey(key)) {
                    target.put(key, origin.get(key));
                }
            } else {
                target.remove(key);
            }
        }
    }

    private void cloneProfessors(CourseCohort origin, CourseCohort target,
                                 CloneCourseCohortRequestDto request,
                                 UUID actingUserId) {
        if (request.getProfessors() != null && !request.getProfessors().isEmpty()) {
            assignExplicitProfessors(target, request.getProfessors());
        } else {
            boolean inheritProfessors = request.getInheritProfessors() == null
                    || Boolean.TRUE.equals(request.getInheritProfessors());
            if (inheritProfessors) {
                inheritOriginProfessors(origin, target);
            }
        }
        if (professorAssigner != null) {
            professorAssigner.ensureCreatorAssigned(target, actingUserId);
        } else if (actingUserId != null) {
            boolean alreadyAssigned = target.getProfessors() != null && target.getProfessors().stream()
                    .anyMatch(p -> actingUserId.equals(p.getProfessorId()));
            if (!alreadyAssigned) {
                CohortProfessorRole creatorRole = currentUserProvider.hasRole(PLATFORM_MANAGER_ROLE)
                        ? CohortProfessorRole.GESTOR
                        : CohortProfessorRole.PROFESSOR;
                target.addProfessor(actingUserId, creatorRole);
            }
        }
    }

    private void assignExplicitProfessors(CourseCohort target,
                                          List<CohortProfessorAssignmentDto> assignments) {
        for (CohortProfessorAssignmentDto assignment : assignments) {
            if (assignment.getProfessorId() != null) {
                CohortProfessorRole role = assignment.getRole() != null
                        ? CohortProfessorRole.valueOf(assignment.getRole().name())
                        : CohortProfessorRole.PROFESSOR;
                target.addProfessor(assignment.getProfessorId(), role);
            }
        }
    }

    private void inheritOriginProfessors(CourseCohort origin, CourseCohort target) {
        List<CourseCohortProfessor> originProfs = professorRepository.findByCourseCohortIdAndActiveTrue(origin.getId());
        for (CourseCohortProfessor prof : originProfs) {
            target.addProfessor(prof.getProfessorId(), prof.getRole());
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
