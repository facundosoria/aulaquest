package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.ChangeParticipantRoleRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCohortProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentWithdrawalRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.enrollment.EnrollmentEventPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Helper component managing participant role transitions and hierarchy.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortParticipantRoleManager {

    /** Student role name constant. */
    public static final String ROLE_STUDENT = "STUDENT";
    /** Gestor role name constant. */
    public static final String ROLE_GESTOR = "GESTOR";
    /** Professor role name constant. */
    public static final String ROLE_PROFESSOR = "PROFESSOR";
    /** Professor read-only role name constant. */
    public static final String ROLE_PROFESSOR_READ_ONLY = "PROFESSOR_READ_ONLY";
    /** Minimum count of people in charge (GESTOR or PROFESSOR) required in a cohort. */
    private static final int MIN_RESPONSIBLE_COUNT = 1;
    /** Reason stored when a student leaves the cohort to join its teaching staff. */
    private static final String ROLE_CHANGE_REASON = "Moved to the teaching staff of the cohort";
    /** Roles that keep a cohort in charge: both can modify it. */
    private static final Set<CohortProfessorRole> RESPONSIBLE_ROLES =
            EnumSet.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR);

    /** Enrollment repository. */
    private final EnrollmentRepository enrollmentRepository;
    /** Course cohort professor repository. */
    private final CourseCohortProfessorRepository professorRepository;
    /** Cohort group member repository. */
    private final CohortGroupMemberRepository cohortGroupMemberRepository;
    /** Cohort membership resolver. */
    private final CohortMembershipResolver membershipResolver;
    /** Current user provider. */
    private final CurrentUserProvider currentUserProvider;
    /** Participant DTO builder helper. */
    private final CohortParticipantDtoBuilder dtoBuilder;
    /** Announces DRAFT cohorts whose AI calibration is due soon. */
    private final CalibrationDueNotifier calibrationDue;
    /** Announces professors withdrawn from a cohort. */
    private final ProfessorUnassignedEventPublisher professorUnassignedEvents;

    /** Announces the student side of a role change (STUDENT_ENROLLED and STUDENT_UNENROLLED). */
    private final EnrollmentEventPublisher enrollmentEvents;
    /** Audit trail of the enrollment a role change retires. */
    private final EnrollmentWithdrawalRepository withdrawalRepository;

    /**
     * Changes a participant's role in a cohort following hierarchy rules.
     * @param cohort course cohort
     * @param participantId enrollment or professor identifier
     * @param request role change request
     * @param client profile client
     * @return updated participant DTO
     */
    public CohortParticipantDto changeParticipantRole(CourseCohort cohort,
                                                      UUID participantId,
                                                      ChangeParticipantRoleRequestDto request,
                                                      UsersProfileClient client) {
        if (request == null || request.getNewRole() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "newRole is required");
        }

        UUID cohortId = cohort.getId();
        UUID actorUserId = currentUserProvider.getUserId();
        CohortParticipantRoleDto newRole = request.getNewRole();

        Optional<Enrollment> enrollmentOpt = enrollmentRepository.findByIdAndActiveTrue(participantId)
                .filter(e -> e.getCourseCohort() != null && e.getCourseCohort().getId().equals(cohortId));
        Optional<CourseCohortProfessor> professorOpt = Optional.empty();

        if (enrollmentOpt.isEmpty()) {
            professorOpt = professorRepository.findById(participantId)
                    .filter(p -> p.isActive() && p.getCourseCohort() != null
                            && p.getCourseCohort().getId().equals(cohortId));
        }

        if (enrollmentOpt.isEmpty() && professorOpt.isEmpty()) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_PARTICIPANT_NOT_FOUND,
                    "Participant not found in this cohort");
        }

        UUID targetUserId = enrollmentOpt.isPresent()
                ? enrollmentOpt.get().getStudentId()
                : professorOpt.get().getProfessorId();

        if (actorUserId.equals(targetUserId)) {
            throw new CourseException(HttpStatus.BAD_REQUEST,
                    CourseErrorCodeDto.COURSE_SELF_MODIFICATION_NOT_ALLOWED, "Users cannot modify their own role");
        }

        String actorRole = resolveActorRole(cohortId);
        String targetCurrentRole = enrollmentOpt.isPresent()
                ? ROLE_STUDENT
                : professorOpt.get().getRole().name();

        validateHierarchy(actorRole, targetCurrentRole, newRole.name());

        CohortParticipantDto changed = newRole == CohortParticipantRoleDto.STUDENT
                ? transitionToStudent(cohort, targetUserId, professorOpt.orElse(null), actorUserId, client)
                : transitionToTeachingStaff(cohort, targetUserId, enrollmentOpt.orElse(null),
                        professorOpt.orElse(null), newRole, actorUserId, client);
        // The titular set may have changed on either side of the move.
        calibrationDue.notifyIfDue(cohort);
        return changed;
    }

    /**
     * Resolves the current actor's role in the cohort.
     * @param cohortId cohort identifier
     * @return role name string
     */
    private String resolveActorRole(UUID cohortId) {
        // The operation permission is checked by the endpoint; this scope enables cohort-wide role management.
        if (membershipResolver.canManageAnyCohort()) {
            return ROLE_GESTOR;
        }
        CohortMembership membership = membershipResolver.getMembership(cohortId);
        if (membership != null && membershipResolver.hasTeachingAssignment(
                cohortId, currentUserProvider.getUserId())) {
            return membership.getRole().name();
        }
        return ROLE_STUDENT;
    }

    private void validateHierarchy(String actorRole, String targetCurrentRole, String newRole) {
        if (ROLE_GESTOR.equals(actorRole)) {
            return;
        }

        if (ROLE_PROFESSOR.equals(actorRole)) {
            if (ROLE_GESTOR.equals(targetCurrentRole)) {
                throw new CourseException(HttpStatus.FORBIDDEN,
                        CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, "PROFESSOR cannot modify GESTOR users");
            }
            if (ROLE_GESTOR.equals(newRole)) {
                throw new CourseException(HttpStatus.FORBIDDEN,
                        CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, "PROFESSOR cannot grant GESTOR role");
            }
            return;
        }

        throw new CourseException(HttpStatus.FORBIDDEN, CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED,
                "User lacks permissions to change participant roles");
    }

    private CohortParticipantDto transitionToStudent(CourseCohort cohort,
                                                     UUID targetUserId,
                                                     CourseCohortProfessor existingProf,
                                                     UUID actorUserId,
                                                     UsersProfileClient client) {
        if (existingProf != null && existingProf.isActive()) {
            if (RESPONSIBLE_ROLES.contains(existingProf.getRole())) {
                ensureAnotherResponsible(cohort.getId(),
                        "Cannot demote the last active person in charge of the cohort");
            }
            existingProf.setActive(false);
            existingProf.setLastUpdatedDatetime(LocalDateTime.now());
            existingProf.setLastUpdatedUser(actorUserId);
            professorRepository.save(existingProf);
            professorUnassignedEvents.professorUnassigned(cohort, targetUserId, actorUserId);
        }

        Optional<Enrollment> existingEnrollmentOpt = enrollmentRepository
                .findFirstByCourseCohortIdAndStudentId(cohort.getId(), targetUserId);
        Enrollment enrollment;
        if (existingEnrollmentOpt.isPresent()) {
            enrollment = existingEnrollmentOpt.get();
            enrollment.setActive(true);
            // The staff member becomes a student now: an old PENDING or REJECTED row must not
            // come back with that state.
            enrollment.setStatus(EnrollmentStatus.VALIDATED);
            enrollment.setLastUpdatedDatetime(LocalDateTime.now());
            enrollment.setLastUpdatedUser(actorUserId);
            enrollment = enrollmentRepository.save(enrollment);
        } else {
            enrollment = Enrollment.builder()
                    .courseCohort(cohort)
                    .studentId(targetUserId)
                    .status(EnrollmentStatus.VALIDATED)
                    .enrollmentType("ROLE_CHANGE")
                    .institutionalEmail(existingProf != null ? existingProf.getInstitutionalEmail() : null)
                    .active(true)
                    .enrolledDatetime(LocalDateTime.now())
                    .createdUser(actorUserId)
                    .lastUpdatedUser(actorUserId)
                    .build();
            enrollment = enrollmentRepository.save(enrollment);
        }
        enrollmentEvents.studentEnrolled(enrollment);

        CohortGroup currentGroup = cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollment.getId())
                .stream()
                .map(CohortGroupMember::getCohortGroup)
                .findFirst()
                .orElse(null);

        return dtoBuilder.buildStudentDto(enrollment, currentGroup, client);
    }

    private void deactivateEnrollmentAndGroups(Enrollment existingEnrollment, UUID actorUserId) {
        if (existingEnrollment == null) {
            return;
        }
        boolean wasStudent = existingEnrollment.isActive()
                && existingEnrollment.getStatus() == EnrollmentStatus.VALIDATED;
        existingEnrollment.setActive(false);
        existingEnrollment.setLastUpdatedDatetime(LocalDateTime.now());
        existingEnrollment.setLastUpdatedUser(actorUserId);
        Enrollment saved = enrollmentRepository.save(existingEnrollment);
        if (wasStudent) {
            // Same audit record and event as a withdrawal: other services stop counting the
            // person as a student of the cohort.
            EnrollmentWithdrawal withdrawal = withdrawalRepository.save(
                    new EnrollmentWithdrawal(saved, ROLE_CHANGE_REASON, actorUserId));
            enrollmentEvents.studentUnenrolled(withdrawal);
        }

        List<CohortGroupMember> activeMemberships =
                cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(existingEnrollment.getId());
        for (CohortGroupMember gm : activeMemberships) {
            gm.setActive(false);
            gm.setLastUpdatedDatetime(LocalDateTime.now());
            gm.setLastUpdatedUser(actorUserId);
        }
        cohortGroupMemberRepository.saveAll(activeMemberships);
        cohortGroupMemberRepository.flush();
    }

    @SuppressWarnings("PMD.CognitiveComplexity")
    private CohortParticipantDto transitionToTeachingStaff(CourseCohort cohort,
                                                           UUID targetUserId,
                                                           Enrollment existingEnrollment,
                                                           CourseCohortProfessor existingProf,
                                                           CohortParticipantRoleDto newRole,
                                                           UUID actorUserId,
                                                           UsersProfileClient client) {
        deactivateEnrollmentAndGroups(existingEnrollment, actorUserId);

        CohortProfessorRole targetProfRole = switch (newRole) {
            case GESTOR -> CohortProfessorRole.GESTOR;
            case PROFESSOR -> CohortProfessorRole.PROFESSOR;
            case PROFESSOR_READ_ONLY -> CohortProfessorRole.PROFESSOR_READ_ONLY;
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid role for teaching staff: " + newRole);
        };

        CourseCohortProfessor profAssignment = existingProf;
        if (profAssignment == null) {
            Optional<CourseCohortProfessor> anyExisting = professorRepository
                    .findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohort.getId(), targetUserId);
            profAssignment = anyExisting.orElse(null);
        }
        boolean assignmentChanged = existingEnrollment != null || profAssignment == null
                || !profAssignment.isActive() || profAssignment.getRole() != targetProfRole;

        String targetEmail = existingEnrollment != null ? existingEnrollment.getInstitutionalEmail() : null;

        if (profAssignment != null) {
            // Moving between GESTOR and PROFESSOR keeps the cohort in charge.
            if (profAssignment.isActive() && RESPONSIBLE_ROLES.contains(profAssignment.getRole())
                    && !RESPONSIBLE_ROLES.contains(targetProfRole)) {
                ensureAnotherResponsible(cohort.getId(),
                        "Cannot demote the last active person in charge of the cohort");
            }
            profAssignment.setActive(true);
            profAssignment.setRole(targetProfRole);
            if (targetEmail != null && profAssignment.getInstitutionalEmail() == null) {
                profAssignment.setInstitutionalEmail(targetEmail);
            }
            profAssignment.setLastUpdatedDatetime(LocalDateTime.now());
            profAssignment.setLastUpdatedUser(actorUserId);
        } else {
            profAssignment = new CourseCohortProfessor(cohort, targetUserId, targetProfRole, targetEmail);
            profAssignment.setCreatedUser(actorUserId);
            profAssignment.setLastUpdatedUser(actorUserId);
        }

        CourseCohortProfessor savedProf = professorRepository.save(profAssignment);
        if (assignmentChanged) {
            professorUnassignedEvents.professorAssigned(cohort, savedProf, actorUserId);
        }
        return dtoBuilder.buildProfessorDto(savedProf, newRole, client);
    }

    /**
     * Updates professor status, supporting hierarchical withdrawal.
     * @param cohort course cohort
     * @param professorId assignment PK or external professor ID
     * @param request update request
     * @param client profile client
     * @return updated participant DTO
     */
    public CohortParticipantDto updateProfessorStatus(CourseCohort cohort,
                                                      UUID professorId,
                                                      UpdateCohortProfessorRequestDto request,
                                                      UsersProfileClient client) {
        UUID cohortId = cohort.getId();
        UUID actorUserId = currentUserProvider.getUserId();

        Optional<CourseCohortProfessor> targetOpt =
                professorRepository.findByIdAndCourseCohortId(professorId, cohortId);
        if (targetOpt.isEmpty()) {
            targetOpt = professorRepository.findFirstByCourseCohortIdAndProfessorId(cohortId, professorId);
        }
        CourseCohortProfessor target = targetOpt.orElseThrow(() ->
                new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_TEACHING_ASSIGNMENT_NOT_FOUND,
                        "Professor assignment not found in this cohort"));

        boolean requestedActive = request != null && Boolean.TRUE.equals(request.getActive());
        boolean wasActive = target.isActive();

        if (requestedActive) {
            performActivation(target, cohortId, actorUserId);
        } else {
            performWithdrawal(target, cohortId, actorUserId);
            professorUnassignedEvents.professorUnassigned(cohort, target.getProfessorId(), actorUserId);
        }

        CourseCohortProfessor saved = professorRepository.save(target);
        if (requestedActive && !wasActive) {
            professorUnassignedEvents.professorAssigned(cohort, saved, actorUserId);
        }
        if (saved.getRole() == CohortProfessorRole.PROFESSOR) {
            calibrationDue.notifyIfDue(cohort);
        }
        CohortParticipantRoleDto roleDto = switch (saved.getRole()) {
            case GESTOR -> CohortParticipantRoleDto.GESTOR;
            case PROFESSOR -> CohortParticipantRoleDto.PROFESSOR;
            case PROFESSOR_READ_ONLY -> CohortParticipantRoleDto.PROFESSOR_READ_ONLY;
        };

        return dtoBuilder.buildProfessorDto(saved, roleDto, client);
    }

    private void performWithdrawal(CourseCohortProfessor target, UUID cohortId, UUID actorUserId) {
        if (!target.isActive()) {
            throw new CourseException(HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_TEACHING_ASSIGNMENT_INVALID_STATE, "Professor assignment is already withdrawn");
        }

        if (actorUserId != null && actorUserId.equals(target.getProfessorId())) {
            throw new CourseException(HttpStatus.BAD_REQUEST,
                    CourseErrorCodeDto.COURSE_SELF_MODIFICATION_NOT_ALLOWED, "Users cannot withdraw their own assignment");
        }

        String actorRole = resolveActorRole(cohortId);
        String targetRole = target.getRole().name();

        validateWithdrawalHierarchy(actorRole, targetRole);

        if (RESPONSIBLE_ROLES.contains(target.getRole())) {
            ensureAnotherResponsible(cohortId, "Cannot withdraw the last active person in charge of the cohort");
        }

        target.setActive(false);
        target.setLastUpdatedDatetime(LocalDateTime.now());
        target.setLastUpdatedUser(actorUserId);
    }

    /**
     * Rejects losing a person in charge when no other GESTOR or PROFESSOR
     * would remain active in the cohort.
     * @param cohortId cohort identifier
     * @param message log message of the rejection
     */
    private void ensureAnotherResponsible(UUID cohortId, String message) {
        long activeResponsibleCount =
                professorRepository.countByCourseCohortIdAndRoleInAndActiveTrue(cohortId, RESPONSIBLE_ROLES);
        if (activeResponsibleCount <= MIN_RESPONSIBLE_COUNT) {
            throw new CourseException(HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_LAST_TITULAR_PROFESSOR, message);
        }
    }

    private void performActivation(CourseCohortProfessor target, UUID cohortId, UUID actorUserId) {
        if (target.isActive()) {
            throw new CourseException(HttpStatus.CONFLICT,
                    CourseErrorCodeDto.COURSE_TEACHING_ASSIGNMENT_INVALID_STATE, "Professor assignment is already active");
        }

        String actorRole = resolveActorRole(cohortId);
        String targetRole = target.getRole().name();

        validateActivationHierarchy(actorRole, targetRole);

        target.setActive(true);
        target.setLastUpdatedDatetime(LocalDateTime.now());
        target.setLastUpdatedUser(actorUserId);
    }

    private void validateWithdrawalHierarchy(String actorRole, String targetRole) {
        if (ROLE_GESTOR.equals(actorRole)) {
            return;
        }

        if (ROLE_PROFESSOR.equals(actorRole)) {
            if (ROLE_GESTOR.equals(targetRole)) {
                throw new CourseException(HttpStatus.FORBIDDEN,
                        CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, "PROFESSOR cannot modify GESTOR users");
            }
            return;
        }

        throw new CourseException(HttpStatus.FORBIDDEN, CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED,
                "User lacks permissions to withdraw professors");
    }

    private void validateActivationHierarchy(String actorRole, String targetRole) {
        if (ROLE_GESTOR.equals(actorRole)) {
            return;
        }

        if (ROLE_PROFESSOR.equals(actorRole)) {
            if (ROLE_GESTOR.equals(targetRole)) {
                throw new CourseException(HttpStatus.FORBIDDEN,
                        CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED, "PROFESSOR cannot modify GESTOR users");
            }
            return;
        }

        throw new CourseException(HttpStatus.FORBIDDEN, CourseErrorCodeDto.COURSE_ROLE_CHANGE_NOT_ALLOWED,
                "User lacks permissions to reactivate professors");
    }
}
