package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.InviteProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Service for assigning teaching staff to a Course Cohort.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseCohortProfessorService {

    /** Logger instance for professor assignments. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseCohortProfessorService.class);

    /** Persistence repository for professor assignments. */
    private final CourseCohortProfessorRepository courseCohortProfessorRepository;

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Carries assignment snapshots to the after-commit dispatcher. */
    private final ApplicationEventPublisher applicationEvents;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /** Announces DRAFT cohorts whose AI calibration is due soon. */
    private final CalibrationDueNotifier calibrationDue;

    /** Client to fetch user profile information from users service. */
    private final UsersProfileClient usersProfileClient;

    /**
     * Creates the service with its persistence, event and external client dependencies.
     *
     * @param assignmentsRepository persistence for professor assignments
     * @param cohortRepository persistence for Course Cohorts
     * @param publisher event publisher for Kafka domain events
     * @param userProvider provider for authenticated user context
     * @param calibrationDueNotifier notifier of DRAFT cohorts whose calibration is due
     * @param profileClient client for external user profiles
     */
    @Autowired
    public CourseCohortProfessorService(CourseCohortProfessorRepository assignmentsRepository,
                                        CourseCohortRepository cohortRepository,
                                        ApplicationEventPublisher publisher,
                                        CurrentUserProvider userProvider,
                                        CalibrationDueNotifier calibrationDueNotifier,
                                        UsersProfileClient profileClient) {
        this.courseCohortProfessorRepository = assignmentsRepository;
        this.courseCohortRepository = cohortRepository;
        this.applicationEvents = publisher;
        this.currentUserProvider = userProvider;
        this.calibrationDue = calibrationDueNotifier;
        this.usersProfileClient = profileClient;
    }

    /**
     * Creates the service with its persistence and event dependencies.
     *
     * @param assignmentsRepository persistence for professor assignments
     * @param cohortRepository persistence for Course Cohorts
     * @param publisher event publisher for Kafka domain events
     * @param userProvider provider for authenticated user context
     * @param calibrationDueNotifier notifier of DRAFT cohorts whose calibration is due
     */
    public CourseCohortProfessorService(CourseCohortProfessorRepository assignmentsRepository,
                                        CourseCohortRepository cohortRepository,
                                        ApplicationEventPublisher publisher,
                                        CurrentUserProvider userProvider,
                                        CalibrationDueNotifier calibrationDueNotifier) {
        this(assignmentsRepository, cohortRepository, publisher, userProvider, calibrationDueNotifier, null);
    }

    /**
     * Invites a platform user to join an active Course Cohort as teaching staff.
     *
     * @param courseCohortId Course Cohort identifier
     * @param request invitation request with user and role
     * @return persisted professor assignment entity
     */
    @Transactional
    public CourseCohortProfessor invite(UUID courseCohortId, InviteProfessorRequestDto request) {
        if (request == null || request.getProfessorId() == null || request.getRol() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Mandatory fields must not be null");
        }

        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(courseCohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Course Cohort not found or inactive"));
        ArchivedCohortGuard.assertNotArchived(cohort);

        if (courseCohortProfessorRepository.existsByCourseCohortIdAndProfessorIdAndActiveTrue(
                courseCohortId, request.getProfessorId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Professor is already assigned to this Course Cohort");
        }

        CohortProfessorRole role = toEntityRole(request.getRol());
        String email = resolveEmail(request.getProfessorId(), cohort.getOrganizationId());
        UUID actingUserId = resolveActingUserId();

        Optional<CourseCohortProfessor> existingOpt = courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorId(courseCohortId, request.getProfessorId());

        CourseCohortProfessor assignment;
        if (existingOpt.isPresent()) {
            assignment = existingOpt.get();
            assignment.setActive(true);
            assignment.setRole(role);
            if (email != null) {
                assignment.setInstitutionalEmail(email);
            }
            assignment.setLastUpdatedDatetime(LocalDateTime.now());
            assignment.setLastUpdatedUser(actingUserId);
        } else {
            assignment = new CourseCohortProfessor(cohort, request.getProfessorId(), role, email);
            assignment.setCreatedUser(actingUserId);
            assignment.setLastUpdatedUser(actingUserId);
        }
        CourseCohortProfessor saved = courseCohortProfessorRepository.save(assignment);
        publishProfessorAssignedEvent(cohort, saved);
        if (role == CohortProfessorRole.PROFESSOR) {
            calibrationDue.notifyIfDue(cohort);
        }
        return saved;
    }

    private String resolveEmail(UUID professorId, UUID organizationId) {
        if (usersProfileClient == null || professorId == null) {
            return null;
        }
        try {
            return usersProfileClient.fetchEmail(professorId.toString(), organizationId).orElse(null);
        } catch (Exception ex) {
            LOGGER.warn("Could not fetch email for professor {}: {}", professorId, ex.getMessage());
            return null;
        }
    }

    private void publishProfessorAssignedEvent(CourseCohort cohort, CourseCohortProfessor assignment) {
        UUID assignedBy = resolveActingUserId();
        UUID baseId = cohort.getCourseBase() != null ? cohort.getCourseBase().getId() : null;
        String roleName = assignment.getRole() != null ? assignment.getRole().name() : null;
        ProfessorAssigned payload = new ProfessorAssigned(
                cohort.getId(),
                baseId,
                assignment.getProfessorId(),
                roleName,
                assignedBy,
                Instant.now());
        applicationEvents.publishEvent(payload);
    }

    private UUID resolveActingUserId() {
        try {
            return currentUserProvider.getUserId();
        } catch (ResponseStatusException ignored) {
            return null;
        }
    }

    /**
     * Translates the API role value into the domain role.
     *
     * @param rol API role value
     * @return matching domain role
     */
    private CohortProfessorRole toEntityRole(CohortProfessorRoleDto rol) {
        if (rol == null) {
            return CohortProfessorRole.PROFESSOR;
        }
        return switch (rol) {
            case GESTOR -> CohortProfessorRole.GESTOR;
            case PROFESSOR -> CohortProfessorRole.PROFESSOR;
            case PROFESSOR_READ_ONLY -> CohortProfessorRole.PROFESSOR_READ_ONLY;
        };
    }

    /**
     * Lists the active professor assignments of an active Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param pageable pagination parameters
     * @return paginated active assignments of the cohort
     */
    @Transactional(readOnly = true)
    public Page<CourseCohortProfessor> getAssignedProfessors(UUID courseCohortId, Pageable pageable) {
        courseCohortRepository.findByIdAndActiveTrue(courseCohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Course Cohort not found or inactive"));
        return courseCohortProfessorRepository.findByCourseCohortIdAndActiveTrue(courseCohortId, pageable);
    }

    /**
     * Retrieves active cohorts for a professor, optionally filtered by status.
     *
     * @param professorId external professor identifier
     * @param status optional cohort lifecycle status filter
     * @param pageable pagination parameters
     * @return paginated active assignments of the professor to cohorts
     */
    @Transactional(readOnly = true)
    public Page<CourseCohortProfessor> getCohortsForProfessor(
            UUID professorId, CohortStatus status, Pageable pageable) {
        if (professorId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }
        return courseCohortProfessorRepository.findByProfessorIdAndStatus(professorId, status, pageable);
    }

    /**
     * Retrieves active cohorts for a professor, optionally filtered by status and search pattern.
     *
     * @param professorId external professor identifier
     * @param status optional cohort lifecycle status filter
     * @param searchPattern optional search pattern
     * @param pageable pagination parameters
     * @return paginated active assignments of the professor to cohorts
     */
    @Transactional(readOnly = true)
    public Page<CourseCohortProfessor> getCohortsForProfessor(
            UUID professorId, CohortStatus status, String searchPattern, Pageable pageable) {
        if (professorId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }
        if (searchPattern == null || searchPattern.isBlank()) {
            return getCohortsForProfessor(professorId, status, pageable);
        }
        return courseCohortProfessorRepository.findByProfessorIdAndStatusAndSearch(
                professorId, status, searchPattern, pageable);
    }

    /**
     * Resolves the active teaching assignment of a user in a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param userId external user identifier
     * @return active teaching assignment
     */
    @Transactional(readOnly = true)
    public CourseCohortProfessor getTeachingMembership(UUID courseCohortId, UUID userId) {
        if (courseCohortId == null || userId == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Course Cohort identifier and user identifier are required");
        }

        courseCohortRepository.findByIdAndActiveTrue(courseCohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Teaching assignment not found"));

        return courseCohortProfessorRepository
                .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(courseCohortId, userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Teaching assignment not found"));
    }
}
