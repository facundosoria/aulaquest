package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.hibernate.Hibernate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Service for Course Cohort lifecycle, queries, and management operations.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class CourseCohortService {

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Persistence repository for Course Cohort student roster entries. */
    private final StudentRosterRepository studentRosterRepository;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /** Generator of collision-free invitation codes. */
    private final InvitationCodeGenerator invitationCodeGenerator;

    /** Creation service for Course Cohorts. */
    private final CourseCohortCreationService cohortCreationService;

    /** Single source of truth for cohort membership and write-access resolution. */
    private final CohortMembershipResolver membershipResolver;

    /** Tells the platform, and invites the roster, when a cohort becomes ACTIVE. */
    private final CohortActivationNotifier activationNotifier;

    /** Notifies when ai_enabled changes so consumers can invalidate cache. */
    private CohortAiToggledNotifier aiToggledNotifier;

    /** Platform role allowed to manage any cohort as an administrator. */
    private static final String PLATFORM_MANAGER_ROLE = "GESTOR";

    /** Cohort assignment roles allowed to manage the invitation code and mutations. */
    private static final List<CohortProfessorRole> WRITE_ROLES =
            List.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR);

    /** Error message for missing cohort. */
    private static final String NOT_FOUND_MSG = "Course Cohort not found";

    /** Error message for a custom invitation code with an invalid format. */
    private static final String INVALID_CODE_MSG =
            "The invitation code must have 1 to 20 letters, digits, '-' or '_'";

    /** Error message for a custom invitation code another cohort already uses. */
    private static final String CODE_IN_USE_MSG =
            "The invitation code is already in use by another Course Cohort";

    /**
     * Generic message for a roster lookup that finds nothing. Deliberately
     * identical whether the invitation code is unknown or the email is simply
     * not listed, so a caller cannot enumerate codes or roster emails.
     */
    private static final String ROSTER_LOOKUP_NOT_FOUND_MSG = "Roster entry not found";

    /**
     * Generic message for any cohort authorization failure. Deliberately
     * identical whether the cohort does not exist or the user simply lacks
     * access to it, so a caller cannot enumerate cohort identifiers.
     */
    public static final String FORBIDDEN_MESSAGE = CohortMembershipResolver.FORBIDDEN_MESSAGE;

    // Package-private: Spring needs no more, and seven @param do not fit a Javadoc.
    CourseCohortService(CourseCohortRepository cohortRepository,
                        StudentRosterRepository rosterRepository,
                        CurrentUserProvider userProvider,
                        InvitationCodeGenerator codeGenerator,
                        CourseCohortCreationService creationService,
                        CohortMembershipResolver cohortMembershipResolver,
                        CohortActivationNotifier notifier) {
        this.courseCohortRepository = cohortRepository;
        this.studentRosterRepository = rosterRepository;
        this.currentUserProvider = userProvider;
        this.invitationCodeGenerator = codeGenerator;
        this.cohortCreationService = creationService;
        this.membershipResolver = cohortMembershipResolver;
        this.activationNotifier = notifier;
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
     * Activates a Course Cohort after validating all required conditions. A
     * cohort that uses AI also requires an approved calibration. Allowed for
     * a GESTOR or a professor with write access on the cohort.
     * @param cohortId Course Cohort identifier
     * @param aiEnabled whether the cohort uses AI; null keeps the current value
     * @return activated Course Cohort carrying its generated invitation code
     */
    @Transactional
    public CourseCohort activateCohort(UUID cohortId, Boolean aiEnabled) {
        if (OrganizationScope.current() != null) {
            getCohortEntity(cohortId);
        }
        UUID actingUserId = currentUserProvider.getUserId();
        // GESTOR keeps lifecycle scope; ADMIN receives it through an explicit permission.
        boolean canActivate = membershipResolver.canChangeAnyCohortLifecycle()
                || membershipResolver.hasWriteAssignment(cohortId, actingUserId);
        if (!canActivate) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
        }
        CourseCohort cohort = findForStateTransition(cohortId);
        boolean previousAiEnabled = cohort.isAiEnabled();

        if (cohort.getStatus() != CohortStatus.DRAFT) {
            Map<String, Object> params = cohort.getStatus() != null
                    ? Map.of("status", cohort.getStatus().name())
                    : Map.of();
            throw new CourseException(
                    HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_COHORT_NOT_DRAFT,
                    params,
                    "Only a DRAFT Course Cohort can be activated");
        }
        boolean usesAi = aiEnabled != null ? aiEnabled : cohort.isAiEnabled();
        if (usesAi && cohort.getCalibrationStatus() != CalibrationStatus.APPROVED) {
            Map<String, Object> params = cohort.getCalibrationStatus() != null
                    ? Map.of("calibrationStatus", cohort.getCalibrationStatus().name())
                    : Map.of();
            throw new CourseException(
                    HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_COHORT_CALIBRATION_NOT_APPROVED,
                    params,
                    "Course Cohort calibration must be APPROVED");
        }

        applyAiActivationChoice(cohort, aiEnabled, usesAi);
        cohort.setInvitationCode(invitationCodeGenerator.generateUniqueCode());
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setLastUpdatedUser(actingUserId);
        cohort.setLastUpdatedDatetime(LocalDateTime.now());
        CourseCohort activated = courseCohortRepository.save(cohort);
        // Activar dispara las invitaciones: hasta aca las filas estaban NOT_INVITED.
        activationNotifier.activated(activated, actingUserId);
        if (aiToggledNotifier != null) {
            aiToggledNotifier.notifyIfChanged(activated, previousAiEnabled);
        }
        return initializeForResponse(activated);
    }

    /**
     * Projects the latest calibration result received from LLM Evaluation.
     * Reprocessing an event with the current status has no additional effect.
     *
     * @param cohortId Course Cohort identifier
     * @param calibrationStatus evaluated calibration status
     * @return updated Course Cohort
     */
    @Transactional
    public CourseCohort updateCalibrationStatus(
            UUID cohortId, CalibrationStatus calibrationStatus) {
        if (calibrationStatus == null) {
            throw new IllegalArgumentException("Calibration status is required");
        }
        CourseCohort cohort = findForStateTransition(cohortId);
        if (cohort.getCalibrationStatus() == calibrationStatus) {
            return cohort;
        }
        cohort.setCalibrationStatus(calibrationStatus);
        cohort.setLastUpdatedDatetime(LocalDateTime.now());
        return courseCohortRepository.save(cohort);
    }

    private void applyAiActivationChoice(CourseCohort cohort, Boolean aiEnabled, boolean usesAi) {
        if (aiEnabled == null) {
            cohort.setAiEnabled(usesAi);
        } else if (usesAi) {
            CohortAiRules.enable(cohort);
        } else {
            // An explicit "no AI" also cancels a pending request, so a later
            // activation event does not turn AI on against the teacher's choice.
            CohortAiRules.disable(cohort);
        }
    }

    private CourseCohort findForStateTransition(UUID cohortId) {
        return courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, NOT_FOUND_MSG));
    }

    /**
     * Replaces the invitation code a professor hands to students. The first
     * code is created when the cohort is activated (RF-USR-05g1).
     * @param cohortId Course Cohort identifier
     * @return the Course Cohort carrying the new invitation code
     */
    @Transactional
    public CourseCohort regenerateInvitationCode(UUID cohortId) {
        CourseCohort cohort = findForInvitationChange(cohortId);
        cohort.setInvitationCode(invitationCodeGenerator.generateUniqueCode());
        return saveInvitationChange(cohort);
    }

    /**
     * Replaces the invitation code with one chosen by a professor or manager,
     * trimmed and upper-cased. Same access rules as regenerating.
     * @param cohortId Course Cohort identifier
     * @param code custom code: 1 to 20 letters, digits, '-' or '_'
     * @return the Course Cohort carrying the new invitation code
     */
    @Transactional
    public CourseCohort customizeInvitationCode(UUID cohortId, String code) {
        CourseCohort cohort = findForInvitationChange(cohortId);
        if (!InvitationCodes.isValidCustomCode(code)) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_INVITATION_CODE_INVALID, INVALID_CODE_MSG);
        }
        String normalized = InvitationCodes.normalize(code);
        boolean takenByOther = courseCohortRepository.findByInvitationCodeAndActiveTrue(normalized)
                .filter(owner -> !owner.getId().equals(cohort.getId()))
                .isPresent();
        if (takenByOther) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.CONFLICT, CODE_IN_USE_MSG);
        }
        cohort.setInvitationCode(normalized);
        try {
            CourseCohort saved = saveInvitationChange(cohort);
            courseCohortRepository.flush();
            return saved;
        } catch (DataIntegrityViolationException raced) {
            // Otra cohorte tomo el mismo codigo entre la busqueda y el guardado.
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.CONFLICT, null, CODE_IN_USE_MSG, raced);
        }
    }

    private CourseCohort findForInvitationChange(UUID cohortId) {
        CohortMembership membership = membershipResolver.getMembership(cohortId);
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
        }
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE));

        if (cohort.getStatus() == CohortStatus.ARCHIVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "An archived Course Cohort cannot hold a valid invitation code");
        }

        // El primer codigo lo crea la activacion de la cohorte (RF-CUR-08b).
        if (!StringUtils.hasText(cohort.getInvitationCode())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The invitation code is created when the Course Cohort is activated");
        }
        return cohort;
    }

    private CourseCohort saveInvitationChange(CourseCohort cohort) {
        cohort.setLastUpdatedUser(currentUserProvider.getUserId());
        cohort.setLastUpdatedDatetime(LocalDateTime.now());
        CourseCohort saved = courseCohortRepository.save(cohort);
        return initializeForResponse(saved);
    }

    private CourseCohort initializeForResponse(CourseCohort cohort) {
        Hibernate.initialize(cohort.getCourseBase());
        Hibernate.initialize(cohort.getProfessors());
        return cohort;
    }

    /**
     * Resolves the cohort owning an invitation code with the email in its roster.
     * @param invitationCode code handed to the students of the cohort
     * @param email institutional email to look up in the cohort roster
     * @return the cohort that owns the code and the organization it belongs to
     */
    @Transactional(readOnly = true)
    public RosterCohort resolveRosterCohort(String invitationCode, String email) {
        String normalizedEmail = email == null ? null : email.trim();
        CourseCohort cohort = courseCohortRepository
                .findByInvitationCodeAndActiveTrue(InvitationCodes.normalize(invitationCode))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, ROSTER_LOOKUP_NOT_FOUND_MSG));
        // 409 y no 404: users trata el 404 como "no es miembro" y descarta al alumno,
        // mientras que un conflicto lo reintenta cuando la cohorte vuelva a estar activa.
        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Course Cohort is not ACTIVE");
        }
        boolean listed = normalizedEmail != null && !normalizedEmail.isEmpty()
                && studentRosterRepository
                        .existsByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
                                cohort.getId(), normalizedEmail);
        if (!listed) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, ROSTER_LOOKUP_NOT_FOUND_MSG);
        }
        return new RosterCohort(cohort.getId(), cohort.getOrganizationId());
    }

    /**
     * Cohort that owns an invitation code. Users binds the invitation link to
     * the organization, so it needs the cohort's organization to accept it.
     * @param courseCohortId identifier of the cohort
     * @param organizationId organization of the cohort's course base, if known
     */
    public record RosterCohort(UUID courseCohortId, UUID organizationId) { }

    /**
     * Creates and persists a new Course Cohort.
     *
     * @param request creation request
     * @return persisted Course Cohort entity
     */
    @Transactional
    public CourseCohort create(CreateCourseCohortRequestDto request) {
        return cohortCreationService.createCohort(request);
    }

    /**
     * Clones an existing Course Cohort with selectable inherited components.
     *
     * @param originCohortId identifier of the origin cohort
     * @param request configuration and inheritance options for the clone
     * @return persisted new Course Cohort entity
     */
    @Transactional
    public CourseCohort cloneCohort(UUID originCohortId, CloneCourseCohortRequestDto request) {
        return initializeForResponse(cohortCreationService.cloneCohort(originCohortId, request));
    }

    /**
     * Clones a cohort and returns its section and material ID mappings.
     * @param originCohortId origin cohort identifier
     * @param request clone options
     * @return cloned cohort and source-to-clone maps
     */
    @Transactional
    public CourseCohortCloningService.CloneResult cloneCohortWithMappings(
            UUID originCohortId, CloneCourseCohortRequestDto request) {
        CourseCohortCloningService.CloneResult result =
                cohortCreationService.cloneCohortWithMappings(originCohortId, request);
        initializeForResponse(result.cohort());
        return result;
    }

    /**
     * Finds an active Course Cohort by identifier.
     *
     * @param id Course Cohort identifier
     * @return active Course Cohort or null if not found
     */
    @Transactional(readOnly = true)
    public CourseCohort findById(UUID id) {
        return courseCohortRepository.findByIdAndActiveTrue(id).orElse(null);
    }

    /**
     * Retrieves active Course Cohorts for a Course Base identifier.
     *
     * @param courseBaseId Course Base identifier
     * @return list of active Course Cohorts
     */
    @Transactional(readOnly = true)
    public List<CourseCohort> getCohortsByCourseBaseId(UUID courseBaseId) {
        return courseCohortRepository.findAllByCourseBaseIdAndActiveTrue(courseBaseId);
    }

    /**
     * Gets a Course Cohort entity or throws 404 NOT_FOUND if missing.
     *
     * @param id Course Cohort identifier
     * @return active Course Cohort
     */
    @Transactional(readOnly = true)
    public CourseCohort getCohortEntity(UUID id) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, NOT_FOUND_MSG));
        return initializeForResponse(cohort);
    }

    /**
     * Checks whether an active Course Cohort exists.
     *
     * @param courseCohortId Course Cohort identifier
     * @return true if the Course Cohort exists, false otherwise
     */
    @Transactional(readOnly = true)
    public boolean exists(UUID courseCohortId) {
        return findById(courseCohortId) != null;
    }

    /**
     * Checks whether a teacher has write access to a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param professorId identifier of the teacher
     * @return true if the teacher has active write access, false otherwise
     */
    @Transactional(readOnly = true)
    public boolean hasWriteAccess(UUID courseCohortId, UUID professorId) {
        if (professorId == null) {
            return false;
        }
        CourseCohort cohort = findById(courseCohortId);
        if (cohort == null || cohort.getProfessors() == null) {
            return false;
        }
        return cohort.getProfessors().stream()
                .anyMatch(assignment -> professorId.equals(assignment.getProfessorId())
                        && WRITE_ROLES.contains(assignment.getRole())
                        && assignment.isActive());
    }

    /** @return whether the caller has cross-cohort roster and group scope */
    public boolean canManageAnyCohort() {
        return membershipResolver.canManageAnyCohort();
    }

    /** @return whether the caller has cross-cohort read scope */
    public boolean canReadAnyCohort() {
        return membershipResolver.canReadAnyCohort();
    }

    /** @return whether the caller may archive a cohort without an assignment */
    public boolean canArchiveAnyCohort() {
        return membershipResolver.canArchiveAnyCohort();
    }

    /**
     * Checks whether the user has an active teaching assignment in the cohort.
     * @param cohortId cohort identifier
     * @param professorId professor identifier
     * @return whether the assignment is active
     */
    public boolean hasTeachingAssignment(UUID cohortId, UUID professorId) {
        return membershipResolver.hasTeachingAssignment(cohortId, professorId);
    }

    /**
     * Logically deactivates (soft deletes) a Course Cohort. Allowed for Gestors
     * or professors of the cohort with write permissions. A nonexistent cohort
     * raises the same generic 403 as a lack of access, so it never leaks.
     *
     * @param cohortId identifier of the cohort to deactivate
     */
    @Transactional
    public void deactivate(UUID cohortId) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        OrganizationScope.current() == null ? HttpStatus.FORBIDDEN : HttpStatus.NOT_FOUND,
                        OrganizationScope.current() == null ? FORBIDDEN_MESSAGE : NOT_FOUND_MSG));

        UUID actingUserId = currentUserProvider.getUserId();
        // GESTOR keeps lifecycle scope; ADMIN receives it through an explicit permission.
        boolean canManage = membershipResolver.canChangeAnyCohortLifecycle()
                || membershipResolver.hasWriteAssignment(cohort.getId(), actingUserId);

        if (!canManage) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
        }

        cohort.deactivate();
        cohort.setLastUpdatedUser(actingUserId);
        courseCohortRepository.save(cohort);
        activationNotifier.deactivated(cohort);
    }

    /**
     * Resolves the authenticated user's membership in a Course Cohort. The
     * response never distinguishes a nonexistent cohort from one the user
     * does not belong to: both cases raise the same generic 403, so cohort
     * existence is never leaked to a caller without access.
     * @param cohortId Course Cohort identifier
     * @return the resolved membership of the authenticated user
     */
    @Transactional(readOnly = true)
    public CohortMembership getMembership(UUID cohortId) {
        return membershipResolver.getMembership(cohortId);
    }

    /**
     * Resolves a target user's membership in a Course Cohort for
     * service callers or administrative lookups.
     *
     * @param cohortId Course Cohort identifier
     * @param targetUserId Target user identifier
     * @return the resolved membership for the target user
     */
    @Transactional(readOnly = true)
    public CohortMembership getMembershipForUser(UUID cohortId, UUID targetUserId) {
        return membershipResolver.getMembershipForUser(cohortId, targetUserId);
    }

    /**
     * Lists non-deleted cohorts for the platform administrator selector.
     * @param status optional lifecycle status filter
     * @param pageable pagination parameters
     * @return page of matching active cohorts
     */
    @Transactional(readOnly = true)
    public Page<CourseCohort> listCohortsForAdmin(CohortStatus status, Pageable pageable) {
        if (status == null) {
            return courseCohortRepository.findByActiveTrue(pageable);
        }
        return courseCohortRepository.findByActiveTrueAndStatus(status, pageable);
    }

    /**
     * Lists non-deleted cohorts for the platform administrator selector matching a search pattern.
     * @param status optional lifecycle status filter
     * @param searchPattern optional search pattern
     * @param pageable pagination parameters
     * @return page of matching active cohorts
     */
    @Transactional(readOnly = true)
    public Page<CourseCohort> listCohortsForAdmin(CohortStatus status, String searchPattern, Pageable pageable) {
        if (searchPattern == null || searchPattern.isBlank()) {
            return listCohortsForAdmin(status, pageable);
        }
        return courseCohortRepository.findForAdmin(status, searchPattern, pageable);
    }

}
