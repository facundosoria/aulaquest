package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortGroupDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCohortGroupRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupMemberRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionConditionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** Manages groups owned by a Course Cohort. */
@Service
public class CohortGroupService {

    /** Error returned when the requested cohort is unavailable. */
    private static final String COHORT_NOT_FOUND = "Course Cohort not found";

    /** Maximum group name length accepted by the persistence model. */
    private static final int MAX_NAME_LENGTH = CohortGroup.MAX_NAME_LENGTH;

    /** Course Cohort persistence. */
    private final CourseCohortRepository courseCohortRepository;

    /** Cohort group persistence. */
    private final CohortGroupRepository cohortGroupRepository;

    /** Cohort group membership persistence. */
    private final CohortGroupMemberRepository cohortGroupMemberRepository;

    /** Content restriction condition persistence. */
    private final ContentRestrictionConditionRepository contentRestrictionConditionRepository;

    /** Resolves the authenticated user's membership in a cohort. */
    private final CohortMembershipResolver membershipResolver;

    /** Supplies the authenticated user identifier and platform role. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * @param cohortRepository cohort persistence
     * @param groupRepository group persistence
     * @param groupMemberRepository member persistence
     * @param conditionRepository restriction persistence
     * @param resolver membership resolver
     * @param userProvider authenticated user provider
     */
    public CohortGroupService(CourseCohortRepository cohortRepository,
                              CohortGroupRepository groupRepository,
                              CohortGroupMemberRepository groupMemberRepository,
                              ContentRestrictionConditionRepository conditionRepository,
                              CohortMembershipResolver resolver,
                              CurrentUserProvider userProvider) {
        this.courseCohortRepository = cohortRepository;
        this.cohortGroupRepository = groupRepository;
        this.cohortGroupMemberRepository = groupMemberRepository;
        this.contentRestrictionConditionRepository = conditionRepository;
        this.membershipResolver = resolver;
        this.currentUserProvider = userProvider;
    }

    /**
     * Creates an active group in an active cohort.
     *
     * @param cohortId owning Course Cohort identifier
     * @param request group creation request
     * @return the persisted group
     */
    @Transactional
    public CohortGroupDto create(UUID cohortId, CreateCohortGroupRequestDto request) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, COHORT_NOT_FOUND));
        ensureCanManage(cohortId);
        ArchivedCohortGuard.assertNotArchived(cohort);

        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Groups can only be created in an active Course Cohort");
        }

        String name = normalizeName(request);
        lockGroupNames(cohortId);
        if (cohortGroupRepository.existsByCourseCohortIdAndNameIgnoreCaseAndActiveTrue(cohortId, name)) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_GROUP_NAME_TAKEN,
                    "An active group with this name already exists in the Course Cohort");
        }

        UUID actorUserId = currentUserProvider.getUserId();
        CohortGroup group = new CohortGroup();
        group.setCourseCohort(cohort);
        group.setName(name);
        group.setActive(true);
        group.setCreatedUser(actorUserId);
        group.setLastUpdatedUser(actorUserId);

        return toDto(cohortGroupRepository.save(group));
    }

    /**
     * Lists active groups belonging to a cohort.
     *
     * @param cohortId Course Cohort identifier
     * @return groups ordered by name
     */
    @Transactional(readOnly = true)
    public List<CohortGroupDto> list(UUID cohortId) {
        if (!courseCohortRepository.existsByIdAndActiveTrue(cohortId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, COHORT_NOT_FOUND);
        }
        ensureCanRead(cohortId);
        return cohortGroupRepository.findAllByCourseCohortIdAndActiveTrueOrderByNameAsc(cohortId)
                .stream()
                .map(CohortGroupService::toDto)
                .toList();
    }

    /**
     * Updates the name of an active group.
     *
     * @param cohortId owning Course Cohort identifier
     * @param groupId group identifier
     * @param request group update request
     * @return the updated group
     */
    @Transactional
    public CohortGroupDto update(UUID cohortId, UUID groupId, CreateCohortGroupRequestDto request) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, COHORT_NOT_FOUND));
        ensureCanManage(cohortId);
        ArchivedCohortGuard.assertNotArchived(cohort);

        CohortGroup group = cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found"));

        String name = normalizeName(request);
        lockGroupNames(cohortId);
        if (cohortGroupRepository.existsByCourseCohortIdAndNameIgnoreCaseAndIdNotAndActiveTrue(cohortId, name, groupId)) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_GROUP_NAME_TAKEN,
                    "An active group with this name already exists in the Course Cohort");
        }

        UUID actorUserId = currentUserProvider.getUserId();
        group.setName(name);
        group.setLastUpdatedUser(actorUserId);

        return toDto(cohortGroupRepository.save(group));
    }

    /**
     * Logically deletes an active group and deactivates its memberships.
     *
     * @param cohortId owning Course Cohort identifier
     * @param groupId group identifier
     */
    @Transactional
    public void delete(UUID cohortId, UUID groupId) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrue(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, COHORT_NOT_FOUND));
        ensureCanManage(cohortId);
        ArchivedCohortGuard.assertNotArchived(cohort);

        CohortGroup group = cohortGroupRepository.findByIdAndCourseCohortIdAndActiveTrue(groupId, cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found"));

        if (contentRestrictionConditionRepository.existsActiveByCohortGroupId(groupId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot delete group because it is referenced by an active content restriction");
        }

        UUID actorUserId = currentUserProvider.getUserId();
        group.setActive(false);
        group.setLastUpdatedUser(actorUserId);
        cohortGroupRepository.save(group);

        // Deactivate all student memberships in this group
        List<CohortGroupMember> members =
                cohortGroupMemberRepository.findAllByCohortGroupIdAndActiveTrue(groupId);
        for (CohortGroupMember member : members) {
            member.setActive(false);
            member.setLastUpdatedUser(actorUserId);
        }
        cohortGroupMemberRepository.saveAll(members);
    }

    /**
     * Serializes group name changes because the database has no unique constraint.
     * The cohort row lock makes the
     * second one wait and then see the first name.
     * @param cohortId Course Cohort whose groups change
     */
    private void lockGroupNames(UUID cohortId) {
        courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId);
    }

    private String normalizeName(CreateCohortGroupRequestDto request) {
        if (request == null || request.getName() == null || request.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Group name is required");
        }
        String name = request.getName().trim();
        if (name.length() > MAX_NAME_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Group name must not exceed " + MAX_NAME_LENGTH + " characters");
        }
        return name;
    }

    private void ensureCanManage(UUID cohortId) {
        if (membershipResolver.canManageAnyCohort()) {
            return;
        }
        CohortMembership membership = membershipResolver.getMembership(cohortId);
        if (membership == null || !membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "User lacks sufficient permissions");
        }
    }

    private void ensureCanRead(UUID cohortId) {
        if (currentUserProvider.hasAuthority("course.sections.read")
                || currentUserProvider.hasAuthority("course.enrollment.read")
                || currentUserProvider.hasAuthority("course.groups.read")) {
            return;
        }
        if (membershipResolver.canReadAnyCohort() || membershipResolver.canManageAnyCohort()) {
            return;
        }
        CohortMembership membership = membershipResolver.getMembership(cohortId);
        if (membership == null || membership.getRole() == CohortMembershipRole.STUDENT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "User lacks sufficient permissions");
        }
    }

    private static CohortGroupDto toDto(CohortGroup group) {
        return new CohortGroupDto()
                .id(group.getId())
                .courseCohortId(group.getCourseCohort().getId())
                .name(group.getName());
    }
}
