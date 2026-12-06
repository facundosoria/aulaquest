package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.AssignParticipantGroupRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.SyncParticipantGroupsRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Component managing student participant group assignments and sync operations.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortParticipantGroupManager {

    /** Single group constant. */
    private static final int SINGLE_GROUP = 1;

    /** Error message returned when the Course Cohort does not exist. */
    private static final String NOT_FOUND_MESSAGE = "Course Cohort not found";

    /** Error message returned when the user lacks permissions. */
    private static final String FORBIDDEN_MESSAGE = "User lacks sufficient permissions";

    /** Error message returned when student enrollment does not exist in the cohort. */
    private static final String STUDENT_PARTICIPANT_NOT_FOUND_MESSAGE =
            "Student participant enrollment not found in this cohort";

    /** Error message prefix when student status does not allow group assignment. */
    private static final String CANNOT_ASSIGN_GROUP_STATUS_MESSAGE =
            "Cannot assign a group to a student with enrollment status ";

    /** Error message when cohort group identifier is missing in the request. */
    private static final String COHORT_GROUP_ID_REQUIRED_MESSAGE = "cohortGroupId is required";

    /** Error message when cohort group is not valid for assignment. */
    private static final String GROUP_NOT_ASSIGNABLE_MESSAGE =
            "Assigned group does not exist or does not belong to this cohort";

    /** Enrollment repository. */
    private final EnrollmentRepository enrollmentRepository;

    /** Course cohort repository. */
    private final CourseCohortRepository courseCohortRepository;

    /** Membership resolver. */
    private final CohortMembershipResolver membershipResolver;

    /** Current user provider. */
    private final CurrentUserProvider currentUserProvider;

    /** Cohort group repository. */
    private final CohortGroupRepository cohortGroupRepository;

    /** Cohort group member repository. */
    private final CohortGroupMemberRepository cohortGroupMemberRepository;

    /** DTO builder helper. */
    private final CohortParticipantDtoBuilder dtoBuilder;

    /** Group changed event publisher. */
    private final StudentGroupChangedEventPublisher groupChangedEvents;

    /**
     * Adds a group membership for an enrolled student participant.
     *
     * @param cohortId cohort identifier
     * @param participantId enrollment identifier
     * @param request group assignment request
     * @param client users profile client
     * @return updated participant DTO
     */
    @Transactional
    public CohortParticipantDto assignParticipantGroup(UUID cohortId, UUID participantId,
                                                       AssignParticipantGroupRequestDto request,
                                                       UsersProfileClient client) {
        validateCohortExists(cohortId);
        ensureCanManageGroups(cohortId);

        Enrollment enrollment = findValidatedEnrollment(cohortId, participantId);
        if (request == null || request.getCohortGroupId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, COHORT_GROUP_ID_REQUIRED_MESSAGE);
        }

        UUID targetGroupId = request.getCohortGroupId();
        CohortGroup newGroup = findTargetGroup(cohortId, targetGroupId);

        List<CohortGroupMember> currentMemberships =
                cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollment.getId());
        boolean alreadyAssigned = currentMemberships.stream()
                .map(CohortGroupMember::getCohortGroup)
                .anyMatch(group -> group != null && targetGroupId.equals(group.getId()));
        if (alreadyAssigned) {
            return dtoBuilder.buildStudentDto(enrollment, activeGroups(currentMemberships), client);
        }

        CohortGroupMember newMember = CohortGroupMember.builder()
                .cohortGroup(newGroup)
                .enrollment(enrollment)
                .active(true)
                .createdDatetime(LocalDateTime.now())
                .createdUser(currentUserProvider.getUserId())
                .lastUpdatedDatetime(LocalDateTime.now())
                .lastUpdatedUser(currentUserProvider.getUserId())
                .build();
        cohortGroupMemberRepository.save(newMember);

        List<CohortGroup> groups = new ArrayList<>(activeGroups(currentMemberships));
        groups.add(newGroup);
        return dtoBuilder.buildStudentDto(enrollment, groups, client);
    }

    /**
     * Replaces every active group membership of a student with one target group.
     *
     * @param cohortId cohort identifier
     * @param participantId enrollment identifier
     * @param request target group
     * @param client users profile client
     * @return participant with target group
     */
    @Transactional
    public CohortParticipantDto replaceParticipantGroup(UUID cohortId, UUID participantId,
                                                        AssignParticipantGroupRequestDto request,
                                                        UsersProfileClient client) {
        validateCohortExists(cohortId);
        ensureCanManageGroups(cohortId);

        Enrollment enrollment = findValidatedEnrollment(cohortId, participantId);
        if (request == null || request.getCohortGroupId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, COHORT_GROUP_ID_REQUIRED_MESSAGE);
        }

        UUID targetGroupId = request.getCohortGroupId();
        CohortGroup targetGroup = findTargetGroup(cohortId, targetGroupId);

        UUID actorUserId = currentUserProvider.getUserId();
        LocalDateTime now = LocalDateTime.now();
        List<CohortGroupMember> currentMemberships =
                cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollment.getId());
        List<UUID> previousGroupIds = currentMemberships.stream()
                .map(CohortGroupMember::getCohortGroup)
                .filter(java.util.Objects::nonNull)
                .map(CohortGroup::getId)
                .toList();
        Optional<CohortGroupMember> targetMembership = currentMemberships.stream()
                .filter(member -> member.getCohortGroup() != null
                        && targetGroupId.equals(member.getCohortGroup().getId()))
                .findFirst();

        deactivateMembershipsExcept(currentMemberships, targetMembership, actorUserId, now);
        cohortGroupMemberRepository.saveAll(currentMemberships);

        if (targetMembership.isEmpty()) {
            CohortGroupMember newMember = CohortGroupMember.builder()
                    .cohortGroup(targetGroup)
                    .enrollment(enrollment)
                    .active(true)
                    .createdDatetime(now)
                    .createdUser(actorUserId)
                    .lastUpdatedDatetime(now)
                    .lastUpdatedUser(actorUserId)
                    .build();
            cohortGroupMemberRepository.save(newMember);
        }

        boolean movedFromAnotherGroup = !previousGroupIds.isEmpty()
                && !(previousGroupIds.size() == SINGLE_GROUP
                && targetGroupId.equals(previousGroupIds.get(0)));
        if (movedFromAnotherGroup && groupChangedEvents != null) {
            groupChangedEvents.studentGroupChanged(
                    enrollment, previousGroupIds, targetGroupId, actorUserId, now);
        }

        return dtoBuilder.buildStudentDto(enrollment, List.of(targetGroup), client);
    }

    /**
     * Removes one group membership of a student.
     *
     * @param cohortId cohort identifier
     * @param participantId enrollment identifier
     * @param groupId group to leave
     * @param client users profile client
     * @return participant after group removal
     */
    @Transactional
    public CohortParticipantDto removeParticipantGroup(UUID cohortId, UUID participantId,
                                                       UUID groupId, UsersProfileClient client) {
        validateCohortExists(cohortId);
        ensureCanManageGroups(cohortId);

        Enrollment enrollment = enrollmentRepository.findByIdAndActiveTrue(participantId)
                .filter(e -> e.getCourseCohort() != null && e.getCourseCohort().getId().equals(cohortId))
                .orElseThrow(() -> new CourseException(HttpStatus.NOT_FOUND,
                        CourseErrorCodeDto.COURSE_PARTICIPANT_NOT_FOUND, STUDENT_PARTICIPANT_NOT_FOUND_MESSAGE));

        CohortGroupMember membership = cohortGroupMemberRepository
                .findByCohortGroupIdAndEnrollmentIdAndActiveTrue(groupId, participantId)
                .filter(member -> member.getCohortGroup() != null
                        && member.getCohortGroup().getCourseCohort() != null
                        && cohortId.equals(member.getCohortGroup().getCourseCohort().getId()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Student is not an active member of this group"));

        membership.setActive(false);
        membership.setLastUpdatedUser(currentUserProvider.getUserId());
        cohortGroupMemberRepository.saveAndFlush(membership);

        return dtoBuilder.buildStudentDto(enrollment, activeGroups(
                cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollment.getId())), client);
    }

    /**
     * Synchronizes a student participant's group memberships in batch.
     *
     * @param cohortId cohort identifier
     * @param participantId student enrollment identifier
     * @param request sync request
     * @param client users profile client
     * @return updated participant DTO
     */
    @Transactional
    public CohortParticipantDto syncParticipantGroups(UUID cohortId, UUID participantId,
                                                      SyncParticipantGroupsRequestDto request,
                                                      UsersProfileClient client) {
        validateCohortExists(cohortId);
        ensureCanManageGroups(cohortId);

        Enrollment enrollment = findValidatedEnrollment(cohortId, participantId);
        if (request == null || request.getCohortGroupIds() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cohortGroupIds is required");
        }

        List<CohortGroup> targetGroups = fetchValidatedTargetGroups(cohortId, request.getCohortGroupIds());
        syncGroupMemberships(enrollment, targetGroups);

        return dtoBuilder.buildStudentDto(enrollment, targetGroups, client);
    }

    /**
     * Enriches student participant DTOs with their assigned active groups.
     *
     * @param participants list of participant DTOs
     */
    public void enrichWithGroups(List<CohortParticipantDto> participants) {
        dtoBuilder.enrichWithGroups(participants, cohortGroupMemberRepository);
    }

    private void validateCohortExists(UUID cohortId) {
        if (!courseCohortRepository.existsByIdAndActiveTrue(cohortId)) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_COHORT_NOT_FOUND, NOT_FOUND_MESSAGE);
        }
    }

    private Enrollment findValidatedEnrollment(UUID cohortId, UUID participantId) {
        Enrollment enrollment = enrollmentRepository.findByIdAndActiveTrue(participantId)
                .filter(e -> e.getCourseCohort() != null && e.getCourseCohort().getId().equals(cohortId))
                .orElseThrow(() -> new CourseException(HttpStatus.NOT_FOUND,
                        CourseErrorCodeDto.COURSE_PARTICIPANT_NOT_FOUND, STUDENT_PARTICIPANT_NOT_FOUND_MESSAGE));

        if (enrollment.getStatus() != EnrollmentStatus.VALIDATED) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_ENROLLMENT_INVALID_STATE,
                    CANNOT_ASSIGN_GROUP_STATUS_MESSAGE + enrollment.getStatus());
        }
        return enrollment;
    }

    private CohortGroup findTargetGroup(UUID cohortId, UUID targetGroupId) {
        return cohortGroupRepository.findById(targetGroupId)
                .filter(g -> g.isActive() && g.getCourseCohort() != null
                        && g.getCourseCohort().getId().equals(cohortId))
                .orElseThrow(() -> new CourseException(HttpStatus.BAD_REQUEST,
                        CourseErrorCodeDto.COURSE_GROUP_NOT_ASSIGNABLE, GROUP_NOT_ASSIGNABLE_MESSAGE));
    }

    private List<CohortGroup> fetchValidatedTargetGroups(UUID cohortId, List<UUID> requestedGroupIds) {
        List<UUID> targetGroupIds = requestedGroupIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();

        List<CohortGroup> targetGroups = targetGroupIds.isEmpty()
                ? List.of()
                : cohortGroupRepository.findAllById(targetGroupIds);

        if (targetGroups.size() != targetGroupIds.size()
                || targetGroups.stream().anyMatch(g -> !g.isActive() || g.getCourseCohort() == null
                        || !cohortId.equals(g.getCourseCohort().getId()))) {
            throw new CourseException(HttpStatus.BAD_REQUEST,
                    CourseErrorCodeDto.COURSE_GROUP_NOT_ASSIGNABLE, GROUP_NOT_ASSIGNABLE_MESSAGE);
        }
        return targetGroups;
    }

    private void syncGroupMemberships(Enrollment enrollment, List<CohortGroup> targetGroups) {
        UUID actorUserId = currentUserProvider.getUserId();
        LocalDateTime now = LocalDateTime.now();
        List<CohortGroupMember> currentMemberships =
                cohortGroupMemberRepository.findAllByEnrollmentIdAndActiveTrue(enrollment.getId());

        Set<UUID> targetIds = targetGroups.stream()
                .map(CohortGroup::getId)
                .collect(Collectors.toSet());

        for (CohortGroupMember m : currentMemberships) {
            if (m.getCohortGroup() != null && !targetIds.contains(m.getCohortGroup().getId())) {
                m.setActive(false);
                m.setLastUpdatedDatetime(now);
                m.setLastUpdatedUser(actorUserId);
            }
        }
        if (!currentMemberships.isEmpty()) {
            cohortGroupMemberRepository.saveAll(currentMemberships);
        }

        Set<UUID> currentActiveIds = currentMemberships.stream()
                .filter(CohortGroupMember::isActive)
                .map(m -> m.getCohortGroup() != null ? m.getCohortGroup().getId() : null)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());

        List<CohortGroupMember> toAdd = targetGroups.stream()
                .filter(tg -> !currentActiveIds.contains(tg.getId()))
                .map(tg -> CohortGroupMember.builder()
                        .cohortGroup(tg)
                        .enrollment(enrollment)
                        .active(true)
                        .createdDatetime(now)
                        .createdUser(actorUserId)
                        .lastUpdatedDatetime(now)
                        .lastUpdatedUser(actorUserId)
                        .build())
                .toList();

        if (!toAdd.isEmpty()) {
            cohortGroupMemberRepository.saveAll(toAdd);
        }
        cohortGroupMemberRepository.flush();
    }

    private void deactivateMembershipsExcept(List<CohortGroupMember> memberships,
                                             Optional<CohortGroupMember> retainedMembership,
                                             UUID actorUserId,
                                             LocalDateTime updatedAt) {
        for (CohortGroupMember membership : memberships) {
            if (retainedMembership.isPresent() && membership.equals(retainedMembership.get())) {
                continue;
            }
            membership.setActive(false);
            membership.setLastUpdatedDatetime(updatedAt);
            membership.setLastUpdatedUser(actorUserId);
        }
    }

    private static List<CohortGroup> activeGroups(List<CohortGroupMember> memberships) {
        return memberships.stream()
                .map(CohortGroupMember::getCohortGroup)
                .filter(group -> group != null && group.isActive())
                .toList();
    }

    private void ensureCanManageGroups(UUID cohortId) {
        if (membershipResolver.canManageAnyCohort()) {
            return;
        }
        CohortMembership membership = membershipResolver.getMembership(cohortId);
        if (membership == null || !membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
        }
    }
}
