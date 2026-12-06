package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorAssignmentDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Helper component that resolves and attaches professor assignments
 * during Course Cohort creation.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class CourseCohortProfessorAssigner {

    /** Logger instance for professor assignments. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseCohortProfessorAssigner.class);

    /** Platform role allowed to manage any cohort as an administrator. */
    private static final String PLATFORM_MANAGER_ROLE = "GESTOR";

    /** Key for professors in settings map. */
    private static final String SETTINGS_PROFESSORS_KEY = "professors";

    /** Role name for GESTOR in settings payload. */
    private static final String ROLE_NAME_GESTOR = "GESTOR";

    /** Role name for PROFESSOR in settings payload. */
    private static final String ROLE_NAME_PROFESSOR = "PROFESSOR";

    /** Role name for PROFESSOR_READ_ONLY in settings payload. */
    private static final String ROLE_NAME_PROFESSOR_READ_ONLY = "PROFESSOR_READ_ONLY";

    /** Alias role name for READ_ONLY in settings payload. */
    private static final String ROLE_NAME_READ_ONLY = "READ_ONLY";

    /** Provider for obtaining the authenticated user context. */
    private final CurrentUserProvider currentUserProvider;

    /** Client to fetch user profile information from users service. */
    private final UsersProfileClient usersProfileClient;

    /** Cross-cohort management permission used when assigning cohort roles. */
    private final CourseCohortScopeAuthorization scopeAuthorization;

    /**
     * Constructs a new {@link CourseCohortProfessorAssigner} with external profile client.
     *
     * @param userProvider provider for current authenticated user
     * @param profileClient client for external user profiles
     */
    public CourseCohortProfessorAssigner(CurrentUserProvider userProvider,
                                         UsersProfileClient profileClient) {
        this(userProvider, profileClient, null);
    }

    /**
     * Constructs the assigner with external profile and scope authorization collaborators.
     * @param userProvider provider for current authenticated user
     * @param profileClient client for external user profiles
     * @param cohortScopeAuthorization permission-based cohort management scope
     */
    @Autowired
    public CourseCohortProfessorAssigner(CurrentUserProvider userProvider,
                                         UsersProfileClient profileClient,
                                         CourseCohortScopeAuthorization cohortScopeAuthorization) {
        this.currentUserProvider = userProvider;
        this.usersProfileClient = profileClient;
        this.scopeAuthorization = cohortScopeAuthorization;
    }

    /**
     * Constructs a new {@link CourseCohortProfessorAssigner}.
     *
     * @param userProvider provider for current authenticated user
     */
    public CourseCohortProfessorAssigner(CurrentUserProvider userProvider) {
        this(userProvider, null);
    }

    /**
     * Assigns professors to the cohort based on the request payload.
     *
     * @param cohort cohort entity
     * @param request creation request
     * @param actingUserId identifier of the user performing the creation
     */
    public void assignProfessors(CourseCohort cohort,
                                 CreateCourseCohortRequestDto request,
                                 UUID actingUserId) {
        List<CohortProfessorAssignmentDto> explicitProfessors = request.getProfessors();
        if (explicitProfessors == null || explicitProfessors.isEmpty()) {
            explicitProfessors = extractFromSettings(request.getSettings());
        }

        if (explicitProfessors != null && !explicitProfessors.isEmpty()) {
            assignExplicitProfessors(cohort, explicitProfessors);
        } else if (request.getProfessorIds() != null && !request.getProfessorIds().isEmpty()) {
            assignProfessorsFromIds(cohort, request.getProfessorIds(), actingUserId);
        } else if (request.getProfessorId() != null) {
            cohort.addProfessor(request.getProfessorId(),
                    determineRoleForProfessor(request.getProfessorId(), actingUserId),
                    resolveEmail(request.getProfessorId(), cohort.getOrganizationId()));
        }
        assertProfessorsExist(professorIdsOf(cohort, actingUserId), cohort.getOrganizationId());
        ensureCreatorAssigned(cohort, actingUserId);
    }

    /**
     * Refuses professor ids Users reports as unknown in the organization (another organization,
     * a deleted account or a made-up id). When Users cannot answer (no service token, the service
     * down) the ids are let through, as {@link #resolveEmail} does: an outage of Users does not
     * block creating a cohort, and their email stays empty as before.
     *
     * @param professorIds ids about to be assigned
     * @param organizationId organization of the cohort
     */
    private void assertProfessorsExist(Collection<UUID> professorIds, UUID organizationId) {
        if (usersProfileClient == null || professorIds == null || professorIds.isEmpty() || organizationId == null) {
            return;
        }
        List<UserRosterByIdDto> roster;
        try {
            roster = usersProfileClient.fetchRosterByIds(professorIds, organizationId);
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Could not check the professors of a new cohort: {}", unavailable.getMessage());
            return;
        }
        List<UUID> unknown = roster.stream()
                .filter(row -> !row.found())
                .map(UserRosterByIdDto::userId)
                .toList();
        if (!unknown.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "These professors do not belong to the organization: " + unknown);
        }
    }

    private static List<UUID> professorIdsOf(CourseCohort cohort, UUID actingUserId) {
        if (cohort.getProfessors() == null) {
            return List.of();
        }
        return cohort.getProfessors().stream()
                .map(CourseCohortProfessor::getProfessorId)
                .filter(id -> id != null && !id.equals(actingUserId))
                .distinct()
                .toList();
    }

    private List<CohortProfessorAssignmentDto> extractFromSettings(Object settings) {
        if (!(settings instanceof Map<?, ?> map)) {
            return Collections.emptyList();
        }
        Object profsObj = map.get(SETTINGS_PROFESSORS_KEY);
        if (!(profsObj instanceof List<?> list) || list.isEmpty()) {
            return Collections.emptyList();
        }
        List<CohortProfessorAssignmentDto> dtos = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> itemMap) {
                CohortProfessorAssignmentDto dto = parseProfessorAssignment(itemMap);
                if (dto != null) {
                    dtos.add(dto);
                }
            }
        }
        return Collections.unmodifiableList(dtos);
    }

    private CohortProfessorAssignmentDto parseProfessorAssignment(Map<?, ?> itemMap) {
        UUID id = parseProfessorId(itemMap);
        if (id == null) {
            return null;
        }
        CohortProfessorRoleDto roleDto = parseRole(itemMap.get("role"));
        CohortProfessorAssignmentDto dto = new CohortProfessorAssignmentDto();
        dto.setProfessorId(id);
        dto.setRole(roleDto);
        return dto;
    }

    private UUID parseProfessorId(Map<?, ?> itemMap) {
        Object idObj = itemMap.get("id");
        if (idObj == null) {
            idObj = itemMap.get("professor_id");
        }
        if (idObj == null) {
            idObj = itemMap.get("professorId");
        }
        if (idObj == null) {
            LOGGER.warn("Professor item in settings lacks an identifier: {}", itemMap);
            return null;
        }
        try {
            return UUID.fromString(idObj.toString());
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("Invalid UUID format for professor id '{}' in settings", idObj);
            return null;
        }
    }

    private CohortProfessorRoleDto parseRole(Object roleObj) {
        if (roleObj == null) {
            return null;
        }
        String roleStr = roleObj.toString().trim().toUpperCase(Locale.ROOT);
        if (roleStr.isEmpty()) {
            return null;
        }
        if (ROLE_NAME_GESTOR.equals(roleStr)) {
            return CohortProfessorRoleDto.GESTOR;
        }
        if (ROLE_NAME_PROFESSOR_READ_ONLY.equals(roleStr) || ROLE_NAME_READ_ONLY.equals(roleStr)) {
            return CohortProfessorRoleDto.PROFESSOR_READ_ONLY;
        }
        if (ROLE_NAME_PROFESSOR.equals(roleStr)) {
            return CohortProfessorRoleDto.PROFESSOR;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown professor role in settings: " + roleObj);
    }

    private void assignExplicitProfessors(CourseCohort cohort,
                                          List<CohortProfessorAssignmentDto> explicitProfessors) {
        Map<UUID, CohortProfessorRole> uniqueAssignments = new LinkedHashMap<>();
        for (CohortProfessorAssignmentDto assignment : explicitProfessors) {
            processExplicitAssignment(uniqueAssignments, assignment);
        }
        uniqueAssignments.forEach((profId, role) ->
                cohort.addProfessor(profId, role, resolveEmail(profId, cohort.getOrganizationId())));
    }

    private void processExplicitAssignment(Map<UUID, CohortProfessorRole> uniqueAssignments,
                                           CohortProfessorAssignmentDto assignment) {
        if (assignment == null || assignment.getProfessorId() == null) {
            return;
        }
        CohortProfessorRole role = resolveAssignmentRole(assignment.getRole());
        UUID professorId = assignment.getProfessorId();
        if (uniqueAssignments.containsKey(professorId)) {
            validateNotConflicting(uniqueAssignments.get(professorId), role, professorId);
        }
        uniqueAssignments.put(professorId, role);
    }

    private CohortProfessorRole resolveAssignmentRole(CohortProfessorRoleDto dtoRole) {
        CohortProfessorRole role = mapToCohortProfessorRole(dtoRole);
        if (role == CohortProfessorRole.GESTOR && !canManageCohorts()) {
            return CohortProfessorRole.PROFESSOR;
        }
        return role;
    }

    /**
     * Checks whether the acting user may hold the GESTOR role in a cohort,
     * which is reserved for the roles that manage cohorts without an
     * assignment.
     * @return true for the academic manager
     */
    private boolean canManageCohorts() {
        return scopeAuthorization == null ? currentUserProvider.hasRole(PLATFORM_MANAGER_ROLE)
                : scopeAuthorization.canManageAnyCohort();
    }

    private void validateNotConflicting(CohortProfessorRole existingRole,
                                        CohortProfessorRole newRole,
                                        UUID professorId) {
        if (existingRole != newRole) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Duplicate professor assignment with conflicting roles");
        }
        throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Duplicate professor assignment: " + professorId);
    }

    /**
     * Ensures that the creator or acting user is assigned to the cohort
     * with the appropriate role (GESTOR or PROFESSOR) and resolved institutional email.
     *
     * @param cohort cohort entity to attach the professor to
     * @param actingUserId external identifier of the acting user creating or cloning the cohort
     */
    public void ensureCreatorAssigned(CourseCohort cohort,
                                      UUID actingUserId) {
        if (actingUserId == null) {
            return;
        }
        boolean alreadyAssigned = cohort.getProfessors() != null && cohort.getProfessors().stream()
                .anyMatch(p -> actingUserId.equals(p.getProfessorId()));
        if (alreadyAssigned) {
            return;
        }
        CohortProfessorRole creatorRole = canManageCohorts()
                ? CohortProfessorRole.GESTOR
                : CohortProfessorRole.PROFESSOR;
        cohort.addProfessor(actingUserId, creatorRole,
                resolveEmail(actingUserId, cohort.getOrganizationId()));
    }

    private void assignProfessorsFromIds(CourseCohort cohort,
                                         List<UUID> professorIds,
                                         UUID actingUserId) {
        Set<UUID> uniqueIds = new HashSet<>();
        for (UUID pid : professorIds) {
            if (pid != null) {
                if (!uniqueIds.add(pid)) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST, "Duplicate professor ID in assignment list: " + pid);
                }
                cohort.addProfessor(pid, determineRoleForProfessor(pid, actingUserId),
                        resolveEmail(pid, cohort.getOrganizationId()));
            }
        }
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

    private CohortProfessorRole determineRoleForProfessor(UUID professorId, UUID actingUserId) {
        boolean isActingManager = professorId.equals(actingUserId) && canManageCohorts();
        return isActingManager ? CohortProfessorRole.GESTOR : CohortProfessorRole.PROFESSOR;
    }

    private CohortProfessorRole mapToCohortProfessorRole(CohortProfessorRoleDto dtoRole) {
        if (dtoRole == null) {
            return CohortProfessorRole.PROFESSOR;
        }
        return switch (dtoRole) {
            case GESTOR -> CohortProfessorRole.GESTOR;
            case PROFESSOR_READ_ONLY -> CohortProfessorRole.PROFESSOR_READ_ONLY;
            case PROFESSOR -> CohortProfessorRole.PROFESSOR;
        };
    }
}
