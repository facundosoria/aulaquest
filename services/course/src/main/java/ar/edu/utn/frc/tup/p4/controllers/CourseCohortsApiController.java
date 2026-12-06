package ar.edu.utn.frc.tup.p4.controllers;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.server.ResponseStatusException;

import ar.edu.utn.frc.tup.p4.dtos.ActivateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.AssignParticipantGroupRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ChangeParticipantRoleRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortGroupDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantPageResponseDto;

import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortGitConfigResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortGitInstallationStartResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseMembershipReplayResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCohortGroupRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.InviteProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.OrganizationCourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.RosterMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SetInvitationCodeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.TeachingMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SyncParticipantGroupsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCohortProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.mappers.CohortParticipantMapper;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGroupService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortParticipantQuery;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortParticipantsPage;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortParticipantService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortListingResponseService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortProfessorResponseService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortResponseService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseMembershipReplayService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseGitConfigService;

/**
 * REST controller implementing the generated Course Cohort API contract.
 */
@Controller
@SuppressWarnings({"PMD.GodClass", "PMD.AvoidDuplicateLiterals"})
public class CourseCohortsApiController implements CourseCohortsApi {

    /** Catalogue permission course.cohort.read. */
    private static final String COHORT_READ = "course.cohort.read";
    /** Catalogue permission course.cohort-git.read. */
    private static final String COHORT_GIT_READ = "course.cohort-git.read";
    /** Catalogue permission course.cohort-professors.read. */
    private static final String COHORT_PROFESSORS_READ = "course.cohort-professors.read";
    /** Catalogue permission course.cohort-creation.write. */
    private static final String COHORT_CREATE = "course.cohort-creation.write";
    /**
     * Catalogue permission course.cohort.write.
     * Its legacyRoles (and those of course.groups.write) keep STUDENT for
     * student TAs; the per-cohort write check in the service is what
     * stops every other student.
     */
    private static final String COHORT_WRITE = "course.cohort.write";
    /** Catalogue permission course.groups.write. */
    private static final String GROUPS_WRITE = "course.groups.write";
    /** Catalogue permission course.professor-invitation.write. */
    private static final String PROFESSOR_INVITATION_WRITE = "course.professor-invitation.write";
    /** Catalogue permission course.git-installation.write. */
    private static final String GIT_INSTALLATION_WRITE = "course.git-installation.write";
    /** Catalogue permission course.memberships.replay. */
    private static final String MEMBERSHIPS_REPLAY = "course.memberships.replay";

    /** Default page size when pagination size parameter is not specified. */
    private static final int DEFAULT_PAGE_SIZE = 10;

    /** Default page size for the organization cohort listing. */
    private static final int DEFAULT_ORGANIZATION_PAGE_SIZE = 20;

    /** Default page size for the teaching staff roster listing. */
    private static final int DEFAULT_ROSTER_PAGE_SIZE = 20;

    /** Maps public sort properties to the entity properties used by Spring Data. */
    private static final Map<String, String> ROSTER_SORT_PROPERTY_MAP =
            Map.of(
                    "id", "id",
                    "professorId", "professorId",
                    "createdAt", "createdDatetime",
                    "active", "active");

    /** Maximum number of terms allowed in the roster sort parameter. */
    private static final int MAX_SORT_TERMS = 2;

    /** Course Cohort lifecycle answered as response DTOs. */
    private final CourseCohortResponseService courseCohortService;

    /** Cohort listings of a user answered as response DTOs. */
    private final CourseCohortListingResponseService cohortListingService;

    /** Teaching assignments answered as response DTOs. */
    private final CourseCohortProfessorResponseService courseCohortProfessorService;

    /** Creates and lists groups owned by a Course Cohort. */
    private CohortGroupService cohortGroupService;

    /** Tells which role the authenticated user holds. */
    private final CurrentUserProvider currentUserProvider;

    /** Service managing Git provider integrations. */
    @Autowired(required = false)
    private CourseGitConfigService courseGitConfigService;

    /** Service for retrieving cohort participants. */
    @Autowired(required = false)
    private CohortParticipantService cohortParticipantService;

    /** Mapper to transform cohort participant projections into API response DTOs. */
    @Autowired(required = false)
    private CohortParticipantMapper cohortParticipantMapper = new CohortParticipantMapper();

    /** Service executing the membership replay. */
    @Autowired(required = false)
    private CourseMembershipReplayService courseMembershipReplayService;

    /**
     * Sets the Git configuration service.
     *
     * @param service Git configuration service
     */
    @Autowired
    public void setCourseGitConfigService(CourseGitConfigService service) {
        this.courseGitConfigService = service;
    }

    /**
     * Sets the membership replay service.
     *
     * @param service membership replay service
     */
    @Autowired
    public void setCourseMembershipReplayService(CourseMembershipReplayService service) {
        this.courseMembershipReplayService = service;
    }

    /**
     * @param service Course Cohort lifecycle answered as response DTOs
     * @param listingService cohort listings of a user
     * @param professorService teaching assignments answered as response DTOs
     * @param userProvider roles of the authenticated user
     */
    public CourseCohortsApiController(CourseCohortResponseService service,
                                      CourseCohortListingResponseService listingService,
                                      CourseCohortProfessorResponseService professorService,
                                      CurrentUserProvider userProvider) {
        this.courseCohortService = service;
        this.cohortListingService = listingService;
        this.courseCohortProfessorService = professorService;
        this.currentUserProvider = userProvider;
    }

    /**
     * Sets the cohort participant service.
     *
     * @param service cohort participant service
     */
    @Autowired
    public void setCohortParticipantService(CohortParticipantService service) {
        this.cohortParticipantService = service;
    }

    /**
     * Sets the cohort participant mapper.
     *
     * @param mapper cohort participant mapper
     */
    @Autowired
    public void setCohortParticipantMapper(CohortParticipantMapper mapper) {
        this.cohortParticipantMapper = mapper;
    }

    /**
     * Sets the cohort group service.
     *
     * @param service cohort group service
     */
    @Autowired
    public void setCohortGroupService(CohortGroupService service) {
        this.cohortGroupService = service;
    }

    /**
     * Updates the configurable data of a Course Cohort. The service checks
     * that the user can write on the cohort and that it is not archived.
     *
     * @param id Course Cohort identifier
     * @param request fields to update
     * @return 200 OK with the updated Course Cohort
     */
    @Override
    @RequirePermission(value = COHORT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseCohortResponseDto> updateCourseCohort(
            UUID id, UpdateCourseCohortRequestDto request) {
        CourseCohortResponseDto response = courseCohortService.update(id, request);
        if (CourseCohortResponseService.CALIBRATE_STEP.equals(response.getNextStep())) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
        }
        return ResponseEntity.ok(response);
    }

    /**
     * Retrieves an active Course Cohort by its identifier.
     * Accessible by GESTOR, PROFESSOR, STUDENT, ADMIN, or service tokens with
     * course.cohorts.read or course.enrollment.read.
     *
     * @param id Course Cohort identifier
     * @return 200 OK with the requested Course Cohort
     */
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') "
            + "and (hasAuthority('course.cohorts.read') or hasAuthority('course.enrollment.read')))")
    @Override
    @RequirePermission(value = COHORT_READ,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"},
            serviceScopes = {"course.cohorts.read", "course.enrollment.read"})
    public ResponseEntity<CourseCohortResponseDto> getCourseCohortById(UUID id, UUID organizationId) {
        return ResponseEntity.ok(courseCohortService.getById(id));
    }

    /**
     * Activates a Course Cohort after validating its roster, optionally
     * choosing whether it uses AI.
     *
     * @param courseCohortId Course Cohort identifier
     * @param request optional activation options
     * @return 200 OK with the activated Course Cohort
     */
    @Override
    @RequirePermission(value = COHORT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseCohortResponseDto> activateCourseCohort(
            UUID courseCohortId, ActivateCourseCohortRequestDto request) {
        Boolean aiEnabled = request != null ? request.getAiEnabled() : null;
        return ResponseEntity.ok(courseCohortService.activate(courseCohortId, aiEnabled));
    }

    /**
     * Archives an ACTIVE Course Cohort once nothing academic is left pending.
     *
     * @param courseCohortId Course Cohort identifier
     * @return 200 OK with the archived Course Cohort
     */
    @Override
    @RequirePermission(value = COHORT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseCohortResponseDto> archiveCourseCohort(UUID courseCohortId) {
        return ResponseEntity.ok(courseCohortService.archive(courseCohortId));
    }

    /**
     * Creates a new Course Cohort and returns the response DTO.
     *
     * @param request creation request body
     * @return 201 CREATED with the mapped response DTO
     */
    @Override
    @RequirePermission(value = COHORT_CREATE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<CourseCohortResponseDto> createCourseCohort(
            CreateCourseCohortRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(courseCohortService.create(request));
    }

    /**
     * Retrieves paginated cohorts of the authenticated user: those they teach when
     * they are staff, and those they are enrolled in when they are a student.
     * A platform ADMIN is not assigned to any cohort, so it lists every
     * non-deleted cohort instead, for the backoffice selector.
     */
    @Override
    @RequirePermission(value = COHORT_READ,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"})
    public ResponseEntity<CourseCohortPageResponseDto> getMyCourseCohorts(
            UUID xUserId, Integer page, Integer size, CohortStatusDto status, String search) {
        if (xUserId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user ID is required");
        }
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        return ResponseEntity.ok(cohortListingService.myCohorts(xUserId, status, search, pageNumber, pageSize));
    }

    /**
     * Lists a professor's cohorts; only for services with course.enrollment.read.
     * @param professorId external professor identifier
     * @param status optional cohort lifecycle status filter
     * @param page zero-based page index
     * @param size page size
     * @return 200 OK with the paginated cohorts of the professor
     */
    @Override
    @PreAuthorize("hasRole('MS') and hasAuthority('course.enrollment.read')")
    @RequirePermission(value = COHORT_READ, serviceScopes = "course.enrollment.read")
    public ResponseEntity<CourseCohortPageResponseDto> listProfessorCourseCohorts(
            UUID professorId, UUID organizationId, CohortStatusDto status, Integer page, Integer size) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize);

        return ResponseEntity.ok(cohortListingService.professorCohorts(professorId, status, pageable));
    }

    /**
     * Lists an organization's cohorts; only for services with course.cohorts.read.
     * @param status optional cohort lifecycle status filter
     * @param page zero-based page index
     * @param size page size
     * @return 200 OK with the paginated cohorts of the organization
     */
    @Override
    @PreAuthorize("hasRole('MS') and hasAuthority('course.cohorts.read')")
    @RequirePermission(value = COHORT_READ, serviceScopes = "course.cohorts.read")
    public ResponseEntity<OrganizationCourseCohortPageResponseDto> listOrganizationCourseCohorts(
            UUID organizationId, CohortStatusDto status, Integer page, Integer size) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_ORGANIZATION_PAGE_SIZE;
        return ResponseEntity.ok(cohortListingService.organizationCohorts(status, pageNumber, pageSize));
    }

    /**
     * Validates a student email against a cohort roster by invitation code.
     * @param invitationCode code handed to the students of the cohort
     * @param email institutional email to look up in the roster
     * @return owning cohort and organization when the email is listed
     */
    @Override
    @PreAuthorize("hasRole('MS') and hasAuthority('course.enrollment.read')")
    @RequirePermission(value = "course.enrollments.read", serviceScopes = "course.enrollment.read")
    public ResponseEntity<RosterMembershipResponseDto> getRosterMembershipByInvitationCode(
            String invitationCode, String email, UUID organizationId) {
        if (invitationCode == null || invitationCode.isBlank()
                || email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "invitationCode and email are required");
        }
        return ResponseEntity.ok(courseCohortService.rosterMembership(invitationCode, email));
    }

    /**
     * Generates or replaces the invitation code of a Course Cohort.
     * @param id Course Cohort identifier
     * @return 200 OK with the Course Cohort carrying the new code
     */
    @Override
    @RequirePermission(value = COHORT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseCohortResponseDto> regenerateInvitationCode(UUID id) {
        return ResponseEntity.ok(courseCohortService.regenerateInvitationCode(id));
    }

    /**
     * Replaces the invitation code with a custom one chosen by the user.
     * @param id Course Cohort identifier
     * @param request the custom code, stored trimmed and upper-cased
     * @return 200 OK with the Course Cohort carrying the new code
     */
    @Override
    @RequirePermission(value = COHORT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseCohortResponseDto> setInvitationCode(
            UUID id, SetInvitationCodeRequestDto request) {
        return ResponseEntity.ok(courseCohortService.customizeInvitationCode(id, request.getInvitationCode()));
    }

    /**
     * Resolves the caller's membership in a Course Cohort, or that of userId.
     * Available to platform roles or services with course.enrollment.read.
     *
     * @param id Course Cohort identifier
     * @param userId optional target user identifier
     * @return 200 OK with the resolved membership
     */
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and hasAuthority('course.enrollment.read'))")
    @Override
    @RequirePermission(value = COHORT_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"},
            serviceScopes = "course.enrollment.read")
    public ResponseEntity<CohortMembershipResponseDto> getCourseCohortMembership(
            UUID id, UUID organizationId, UUID userId) {
        if (userId != null && !currentUserProvider.hasAuthority("course.enrollment.read")
                && !courseCohortService.canReadAnyCohort() && !courseCohortService.canManageAnyCohort()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Forbidden to query other users' membership");
        }
        return ResponseEntity.ok(courseCohortService.membership(id, userId));
    }

    /**
     * Validates active teaching assignment of a user in a Course Cohort.
     * Only for microservices with the course.teaching-membership.read scope.
     *
     * @param courseCohortId Course Cohort identifier
     * @param userId External user identifier
     * @return 200 OK with the teaching membership DTO and Cache-Control: no-store
     */
    @PreAuthorize("hasRole('MS') and hasAuthority('course.teaching-membership.read')")
    @Override
    @RequirePermission(value = COHORT_READ, serviceScopes = "course.teaching-membership.read")
    public ResponseEntity<TeachingMembershipResponseDto> getTeachingMembership(
            UUID courseCohortId, UUID userId, UUID organizationId) {
        TeachingMembershipResponseDto responseDto =
                courseCohortProfessorService.teachingMembership(courseCohortId, userId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(responseDto);
    }

    /**
     * Invites teaching staff to a Course Cohort and returns the assignment DTO.
     *
     * @param courseCohortId Course Cohort identifier
     * @param request invitation request body
     * @return 201 CREATED with the mapped assignment DTO
     */
    @RequirePermission(value = PROFESSOR_INVITATION_WRITE, legacyRoles = {"GESTOR"})
    @Override
    public ResponseEntity<CourseCohortProfessorResponseDto> inviteProfessorToCohort(
            UUID courseCohortId, InviteProfessorRequestDto request) {
        CourseCohortProfessorResponseDto responseDto =
                courseCohortProfessorService.invite(courseCohortId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(responseDto);
    }

    /**
     * Lists the teaching staff of a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return 200 OK with the paginated teaching staff roster
     */
    @RequirePermission(value = COHORT_PROFESSORS_READ, legacyRoles = {"ADMIN", "GESTOR"})
    @Override
    public ResponseEntity<CourseCohortProfessorPageResponseDto> getCourseCohortProfessors(
            UUID courseCohortId, Integer page, Integer size, String sort) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_ROSTER_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize, resolveRosterSort(sort));

        CourseCohortProfessorPageResponseDto responseDto =
                courseCohortProfessorService.assignedProfessors(courseCohortId, pageable);
        return ResponseEntity.ok(responseDto);
    }

    /**
     * Lists the participants; each filter is described in the OpenAPI operation.
     * With focus_user_id, answers the page that contains that user.
     *
     * @return 200 OK with the students and teaching staff, paginated
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and hasAuthority('course.enrollment.read'))")
    @RequirePermission(value = COHORT_READ,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"},
            serviceScopes = "course.enrollment.read")
    public ResponseEntity<CohortParticipantPageResponseDto> getCourseCohortParticipants(
            UUID courseCohortId, Integer page, Integer size, String role, String search,
            List<String> status, UUID groupId, Boolean withoutGroup, String sort, UUID focusUserId) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        CohortParticipantQuery query = new CohortParticipantQuery(
                role, search, status, groupId, Boolean.TRUE.equals(withoutGroup), sort);

        // The list is read and ordered once, also when it has to find the focused user.
        CohortParticipantsPage result = cohortParticipantService.getParticipantsPage(
                courseCohortId, query, PageRequest.of(pageNumber, pageSize), focusUserId);
        CohortParticipantPageResponseDto responseDto =
                cohortParticipantMapper.mapDtoPageToPageResponse(result.page()).focus(result.focus());
        return ResponseEntity.ok(responseDto);
    }

    /**
     * Creates a named group in an active Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param requestDto group creation request
     * @return 201 CREATED with the persisted group
     */
    @Override
    @RequirePermission(value = GROUPS_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CohortGroupDto> createCourseCohortGroup(
            UUID courseCohortId, CreateCohortGroupRequestDto requestDto) {
        CohortGroupDto created = cohortGroupService.create(courseCohortId, requestDto);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Updates an active group in an active Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param groupId group identifier
     * @param requestDto group update request
     * @return 200 OK with the updated group
     */
    @Override
    @RequirePermission(value = GROUPS_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CohortGroupDto> updateCourseCohortGroup(
            UUID courseCohortId, UUID groupId, CreateCohortGroupRequestDto requestDto) {
        CohortGroupDto updated = cohortGroupService.update(courseCohortId, groupId, requestDto);
        return ResponseEntity.ok(updated);
    }

    /**
     * Deletes an active group in an active Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param groupId group identifier
     * @return 204 NO_CONTENT
     */
    @Override
    @RequirePermission(value = GROUPS_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<Void> deleteCourseCohortGroup(
            UUID courseCohortId, UUID groupId) {
        cohortGroupService.delete(courseCohortId, groupId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Lists the active groups of a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return 200 OK with groups ordered by name
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and (hasAuthority('course.sections.read') "
            + "or hasAuthority('course.enrollment.read') or hasAuthority('course.groups.read')))")
    @RequirePermission(value = COHORT_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"},
            serviceScopes = {"course.sections.read", "course.enrollment.read", "course.groups.read"})
    public ResponseEntity<List<CohortGroupDto>> getCourseCohortGroups(
            UUID courseCohortId) {
        return ResponseEntity.ok(cohortGroupService.list(courseCohortId));
    }

    /**
     * Changes a participant's role in a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param participantId Participant assignment or enrollment identifier
     * @param requestDto Role change request
     * @return 200 OK with the updated participant
     */
    @Override
    @RequirePermission(value = COHORT_WRITE,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CohortParticipantDto> changeCourseCohortParticipantRole(
            UUID courseCohortId, UUID participantId, ChangeParticipantRoleRequestDto requestDto) {
        CohortParticipantDto updated = cohortParticipantService
                .changeParticipantRole(courseCohortId, participantId, requestDto);
        return ResponseEntity.ok(updated);
    }

    /**
     * Assigns or clears a group for an enrolled student participant.
     *
     * @param courseCohortId Course Cohort identifier
     * @param participantId Student enrollment identifier
     * @param requestDto Group assignment request
     * @return 200 OK with the updated participant
     */
    @Override
    @RequirePermission(value = GROUPS_WRITE,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CohortParticipantDto> assignCourseCohortParticipantGroup(
            UUID courseCohortId, UUID participantId, AssignParticipantGroupRequestDto requestDto) {
        CohortParticipantDto updated = cohortParticipantService
                .assignParticipantGroup(courseCohortId, participantId, requestDto);
        return ResponseEntity.ok(updated);
    }

    /**
     * Replaces a student's active group memberships with one group.
     *
     * @param courseCohortId Course Cohort identifier
     * @param participantId Student enrollment identifier
     * @param requestDto target group request
     * @return 200 OK with the updated participant
     */
    @Override
    @RequirePermission(value = GROUPS_WRITE,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CohortParticipantDto> replaceCourseCohortParticipantGroup(
            UUID courseCohortId, UUID participantId, AssignParticipantGroupRequestDto requestDto) {
        CohortParticipantDto updated = cohortParticipantService
                .replaceParticipantGroup(courseCohortId, participantId, requestDto);
        return ResponseEntity.ok(updated);
    }

    /**
     * Removes a student from one group while preserving their other memberships.
     *
     * @param courseCohortId Course Cohort identifier
     * @param participantId Student enrollment identifier
     * @param cohortGroupId group identifier to remove
     * @return 200 OK with the updated participant
     */
    @Override
    @RequirePermission(value = GROUPS_WRITE,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CohortParticipantDto> removeCourseCohortParticipantGroup(
            UUID courseCohortId, UUID participantId, UUID cohortGroupId) {
        CohortParticipantDto updated = cohortParticipantService
                .removeParticipantGroup(courseCohortId, participantId, cohortGroupId);
        return ResponseEntity.ok(updated);
    }

    /**
     * Synchronizes a student participant's group memberships in batch.
     *
     * @param courseCohortId Course Cohort identifier
     * @param participantId Student enrollment identifier
     * @param requestDto Group synchronization request
     * @return 200 OK with the updated participant
     */
    @Override
    @RequirePermission(value = GROUPS_WRITE,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CohortParticipantDto> syncCourseCohortParticipantGroups(
            UUID courseCohortId, UUID participantId, SyncParticipantGroupsRequestDto requestDto) {
        CohortParticipantDto updated = cohortParticipantService
                .syncParticipantGroups(courseCohortId, participantId, requestDto);
        return ResponseEntity.ok(updated);
    }

    /**
     * Updates or withdraws a professor assignment in a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param professorId Assignment or external professor identifier
     * @param requestDto Professor update or withdrawal request
     * @return 200 OK with the updated participant
     */
    @Override
    @RequirePermission(value = COHORT_WRITE,
            legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CohortParticipantDto> updateCourseCohortProfessor(
            UUID courseCohortId, UUID professorId, UpdateCohortProfessorRequestDto requestDto) {
        CohortParticipantDto updated = cohortParticipantService
                .updateProfessorStatus(courseCohortId, professorId, requestDto);
        return ResponseEntity.ok(updated);
    }

    /**
     * Logically deactivates a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return 204 NO_CONTENT
     */
    @Override
    @RequirePermission(value = COHORT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<Void> deactivateCourseCohort(UUID courseCohortId) {
        courseCohortService.deactivate(courseCohortId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Clones an existing Course Cohort with selectable inherited components.
     *
     * @param courseCohortId origin Course Cohort identifier
     * @param cloneCourseCohortRequestDto configuration and inheritance options
     * @return 201 CREATED with cloned Course Cohort
     */
    @Override
    @RequirePermission(value = COHORT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CloneCourseCohortResponseDto> cloneCourseCohort(
            UUID courseCohortId, CloneCourseCohortRequestDto cloneCourseCohortRequestDto) {
        CloneCourseCohortResponseDto responseDto =
                courseCohortService.cloneCohort(courseCohortId, cloneCourseCohortRequestDto);
        return ResponseEntity.status(HttpStatus.CREATED).body(responseDto);
    }

    /**
     * Resolves the roster sort parameter into a Spring Sort.
     *
     * @param sort raw sort parameter
     * @return the resolved Sort, or unsorted when absent
     */
    private Sort resolveRosterSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return Sort.unsorted();
        }
        String[] tokens = sort.trim().split(",");
        if (tokens.length > MAX_SORT_TERMS) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Sort must be a field name and an optional direction");
        }
        String property = tokens[0].trim();
        if (!ROSTER_SORT_PROPERTY_MAP.containsKey(property)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid sort field: " + property);
        }
        Sort.Direction direction = Sort.Direction.ASC;
        if (tokens.length == MAX_SORT_TERMS) {
            String directionToken = tokens[1].trim();
            try {
                direction = Sort.Direction.fromString(directionToken);
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Invalid sort direction: " + directionToken, ex);
            }
        }
        return Sort.by(direction, ROSTER_SORT_PROPERTY_MAP.get(property));
    }

    /**
     * Retrieves the Git provider integration configuration for a cohort.
     * Accessible by microservices and staff with read access to the cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return 200 OK with the Git configuration
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and hasAuthority('course.git-config.read'))")
    @RequirePermission(value = COHORT_GIT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"},
            serviceScopes = "course.git-config.read")
    public ResponseEntity<CourseCohortGitConfigResponseDto> getCourseCohortGitConfig(
            UUID courseCohortId, UUID organizationId) {
        if (!currentUserProvider.hasRole("MS") && !courseCohortService.canRead(courseCohortId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "User lacks sufficient permissions");
        }
        CourseCohortGitConfigResponseDto response = courseGitConfigService.getGitConfig(courseCohortId);
        return ResponseEntity.ok(response);
    }

    /**
     * Starts a GitHub App installation for a cohort. The service enforces the
     * same cohort write membership used by the rest of the cohort mutations.
     *
     * @param courseCohortId Course Cohort identifier
     * @return 200 OK with the provider redirect URL and state expiry
     */
    @Override
    @RequirePermission(value = GIT_INSTALLATION_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<CourseCohortGitInstallationStartResponseDto> startCourseCohortGitInstallation(
            UUID courseCohortId) {
        CourseCohortGitInstallationStartResponseDto response = courseGitConfigService
                .startInstallation(courseCohortId, currentUserProvider.getUserId());
        return ResponseEntity.ok(response);
    }

    /**
     * Replays active course memberships downstream to Kafka.
     *
     * @return 200 OK with the replay counts
     */
    @Override
    @RequirePermission(value = MEMBERSHIPS_REPLAY, legacyRoles = {"GESTOR"})
    public ResponseEntity<CourseMembershipReplayResponseDto> replayActiveCourseMemberships() {
        if (courseMembershipReplayService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Replay service not available");
        }
        CourseMembershipReplayService.ReplayResult result = courseMembershipReplayService.replayActiveMemberships();
        CourseMembershipReplayResponseDto dto = new CourseMembershipReplayResponseDto()
                .professors(result.professors())
                .students(result.students());
        return ResponseEntity.ok(dto);
    }
}
