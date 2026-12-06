package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersDirectoryClient;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.AssignParticipantGroupRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ChangeParticipantRoleRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantFocusDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.SyncParticipantGroupsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCohortProfessorRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortParticipantView;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.mappers.CohortParticipantMapper;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantFilter;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Service managing cohort participants, group assignments and role changes.
 */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
@RequiredArgsConstructor
public class CohortParticipantService {

    /** Error message returned when the Course Cohort does not exist. */
    public static final String NOT_FOUND_MESSAGE = "Course Cohort not found";

    /** Error message returned when the user lacks permissions. */
    public static final String FORBIDDEN_MESSAGE = "User lacks sufficient permissions";

    /** Student role name constant. */
    public static final String ROLE_STUDENT = "STUDENT";
    /** Gestor role name constant. */
    public static final String ROLE_GESTOR = "GESTOR";
    /** Professor role name constant. */
    public static final String ROLE_PROFESSOR = "PROFESSOR";
    /** Professor read-only role name constant. */
    public static final String ROLE_PROFESSOR_READ_ONLY = "PROFESSOR_READ_ONLY";

    /** Statuses the participants view can return. */
    private static final Set<String> KNOWN_STATUSES =
            Set.of("PENDING", "VALIDATED", "REJECTED", "WITHDRAWN", "ACTIVE");

    /** Combining marks left by NFD decomposition (accents). */
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

    /** Whitespace separating search words. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** Repository for course cohorts. */
    private final CourseCohortRepository courseCohortRepository;

    /** Repository for cohort participant view queries. */
    private final CohortParticipantRepository cohortParticipantRepository;

    /** Mapper to transform cohort participant projections into DTOs. */
    private final CohortParticipantMapper cohortParticipantMapper;

    /** Helper for external user profile enrichment. */
    private final CohortParticipantProfileEnricher profileEnricher;

    /** Helper managing participant groups. */
    private final CohortParticipantGroupManager groupManager;

    /** Helper for role transitions. */
    private final CohortParticipantRoleManager roleManager;

    /** Client to fetch external user profiles. */
    private final UsersProfileClient usersProfileClient;

    /** Current user provider. */
    private final CurrentUserProvider currentUserProvider;

    /** Resolver for cohort membership and permissions. */
    private final CohortMembershipResolver membershipResolver;

    /** Searches the people of the cohort by name, which lives in users-service. */
    private final CohortNameSearch nameSearch;

    /**
     * Gets a paginated list of participants for a given cohort.
     * Every filter applies before counting, so totals describe the filtered set.
     *
     * @param cohortId course cohort identifier
     * @param query optional role, search, status and group filters, and the order
     * @param pageable pagination details
     * @return page of enriched participant DTOs
     */
    @Transactional(readOnly = true)
    public Page<CohortParticipantDto> getParticipants(
            UUID cohortId, CohortParticipantQuery query, Pageable pageable) {
        return getParticipantsPage(cohortId, query, pageable, null).page();
    }

    /**
     * Gets one page of participants and, when a user is asked for, moves to the page
     * that holds that user. The list is read and ordered once for both.
     *
     * @param cohortId course cohort identifier
     * @param query optional role, search, status and group filters, and the order
     * @param pageable requested page; ignored when the focused user is found
     * @param focusUserId user to locate, or null
     * @return the page, with the focus when a user was asked for
     */
    @Transactional(readOnly = true)
    public CohortParticipantsPage getParticipantsPage(
            UUID cohortId, CohortParticipantQuery query, Pageable pageable, UUID focusUserId) {
        CohortParticipantSort sort = CohortParticipantSort.from(query.sort());
        CohortParticipantFilter filter = authorizedFilter(cohortId, query);
        UUID organizationId = organizationOf(cohortId);
        return sort.inDatabase()
                ? databasePage(filter, pageable, focusUserId, organizationId)
                : orderedPage(filter, sort, pageable, focusUserId, organizationId);
    }

    // The order of the database: it paginates, and only the page is completed with
    // the accounts of users-service.
    private CohortParticipantsPage databasePage(CohortParticipantFilter filter, Pageable pageable,
                                                UUID focusUserId, UUID organizationId) {
        CohortParticipantFocusDto focus = null;
        Pageable requested = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        if (focusUserId != null) {
            focus = focusOf(storedUserIds(filter), focusUserId, pageable.getPageSize());
            requested = movedTo(focus, requested);
        }
        Page<CohortParticipantView> rows = cohortParticipantRepository.findParticipants(filter, requested);
        List<CohortParticipantDto> content = rows.getContent().stream()
                .map(cohortParticipantMapper::mapToDto)
                .toList();
        profileEnricher.enrichParticipantsBatch(content, usersProfileClient, organizationId);
        groupManager.enrichWithGroups(content);
        return new CohortParticipantsPage(new PageImpl<>(content, requested, rows.getTotalElements()), focus);
    }

    // An order that needs the names or logins of users-service, which the database does
    // not hold: the whole filtered cohort, which is bounded, is completed and ordered here.
    private CohortParticipantsPage orderedPage(CohortParticipantFilter filter, CohortParticipantSort sort,
                                               Pageable pageable, UUID focusUserId, UUID organizationId) {
        OrderedParticipants ordered = orderedParticipants(filter, sort, organizationId);
        List<CohortParticipantDto> all = ordered.participants();

        CohortParticipantFocusDto focus = null;
        Pageable requested = pageable;
        if (focusUserId != null) {
            focus = focusOf(all.stream().map(CohortParticipantDto::getUserId).toList(),
                    focusUserId, pageable.getPageSize());
            requested = movedTo(focus, pageable);
        }
        int from = (int) Math.min(requested.getOffset(), all.size());
        int to = Math.min(from + requested.getPageSize(), all.size());
        List<CohortParticipantDto> content = new ArrayList<>(all.subList(from, to));

        // One lookup per person: only for the page, never for the whole cohort.
        profileEnricher.enrichUnresolved(content, ordered.resolvedEmails(), usersProfileClient, organizationId);
        groupManager.enrichWithGroups(content);
        return new CohortParticipantsPage(new PageImpl<>(content, requested, all.size()), focus);
    }

    // Every participant matching the filters, with the name and last login of its account, ordered.
    private OrderedParticipants orderedParticipants(CohortParticipantFilter filter,
                                                    CohortParticipantSort sort, UUID organizationId) {
        List<CohortParticipantDto> all = cohortParticipantRepository.findAllParticipants(filter).stream()
                .map(cohortParticipantMapper::mapToDto)
                .collect(Collectors.toCollection(ArrayList::new));
        Set<String> resolvedEmails = profileEnricher.enrichFromBatch(all, usersProfileClient, organizationId);
        all.sort(sort.comparator());
        return new OrderedParticipants(all, resolvedEmails);
    }

    /**
     * Participants of a cohort in the order of the list.
     *
     * @param participants every participant matching the filters, ordered
     * @param resolvedEmails lowercase emails the batch lookup answered
     */
    private record OrderedParticipants(List<CohortParticipantDto> participants, Set<String> resolvedEmails) {
    }

    private List<UUID> storedUserIds(CohortParticipantFilter filter) {
        return cohortParticipantRepository.findAllParticipants(filter).stream()
                .map(CohortParticipantView::getUserId)
                .toList();
    }

    private UUID organizationOf(UUID cohortId) {
        return courseCohortRepository.findById(cohortId)
                .map(CourseCohort::getOrganizationId)
                .orElse(null);
    }

    private static Pageable movedTo(CohortParticipantFocusDto focus, Pageable pageable) {
        return Boolean.TRUE.equals(focus.getFound())
                ? PageRequest.of(focus.getPage(), pageable.getPageSize(), pageable.getSort())
                : pageable;
    }

    private static CohortParticipantFocusDto focusOf(List<UUID> userIds, UUID userId, int pageSize) {
        int position = IntStream.range(0, userIds.size())
                .filter(i -> userId.equals(userIds.get(i)))
                .findFirst()
                .orElse(-1);
        if (position < 0) {
            return new CohortParticipantFocusDto().found(false);
        }
        return new CohortParticipantFocusDto()
                .found(true)
                .page(position / pageSize)
                .index(position % pageSize);
    }

    /**
     * Finds the page and position of a user in the filtered participants list.
     *
     * @param cohortId course cohort identifier
     * @param query same filters and order as the list
     * @param userId user to locate
     * @param pageSize page size of the list
     * @return focus with page and index, or found false
     */
    @Transactional(readOnly = true)
    public CohortParticipantFocusDto locateParticipant(
            UUID cohortId, CohortParticipantQuery query, UUID userId, int pageSize) {
        CohortParticipantSort sort = CohortParticipantSort.from(query.sort());
        CohortParticipantFilter filter = authorizedFilter(cohortId, query);
        List<UUID> userIds = sort.inDatabase()
                ? storedUserIds(filter)
                : orderedParticipants(filter, sort, organizationOf(cohortId)).participants().stream()
                        .map(CohortParticipantDto::getUserId)
                        .toList();
        return focusOf(userIds, userId, pageSize);
    }

    /**
     * Changes a participant's role within a Course Cohort following hierarchy rules.
     *
     * @param cohortId identifier of the cohort
     * @param participantId identifier of the participant
     * @param request role change request
     * @return updated participant DTO
     */
    @Transactional
    public CohortParticipantDto changeParticipantRole(UUID cohortId, UUID participantId,
                                                      ChangeParticipantRoleRequestDto request) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND_MESSAGE));

        ArchivedCohortGuard.assertNotArchived(cohort);
        return roleManager.changeParticipantRole(cohort, participantId, request, usersProfileClient);
    }

    /**
     * Adds a group membership for an enrolled student participant.
     *
     * @param cohortId identifier of the cohort
     * @param participantId identifier of the student enrollment
     * @param request group assignment request
     * @return updated participant DTO
     */
    @Transactional
    public CohortParticipantDto assignParticipantGroup(UUID cohortId, UUID participantId,
                                                       AssignParticipantGroupRequestDto request) {
        assertNotArchived(cohortId);
        return groupManager.assignParticipantGroup(cohortId, participantId, request, usersProfileClient);
    }

    /**
     * Replaces every active group membership of a student with one target group.
     *
     * @param cohortId cohort identifier
     * @param participantId enrollment identifier
     * @param request target group
     * @return participant with target group
     */
    @Transactional
    public CohortParticipantDto replaceParticipantGroup(UUID cohortId, UUID participantId,
                                                        AssignParticipantGroupRequestDto request) {
        assertNotArchived(cohortId);
        return groupManager.replaceParticipantGroup(cohortId, participantId, request, usersProfileClient);
    }

    /**
     * Removes one group membership of a student.
     *
     * @param cohortId cohort identifier
     * @param participantId enrollment identifier
     * @param groupId group to leave
     * @return participant after group removal
     */
    @Transactional
    public CohortParticipantDto removeParticipantGroup(UUID cohortId, UUID participantId, UUID groupId) {
        assertNotArchived(cohortId);
        return groupManager.removeParticipantGroup(cohortId, participantId, groupId, usersProfileClient);
    }

    /**
     * Synchronizes a student participant's group memberships in batch.
     *
     * @param cohortId cohort identifier
     * @param participantId student enrollment identifier
     * @param request sync request
     * @return updated participant DTO
     */
    @Transactional
    public CohortParticipantDto syncParticipantGroups(UUID cohortId, UUID participantId,
                                                      SyncParticipantGroupsRequestDto request) {
        assertNotArchived(cohortId);
        return groupManager.syncParticipantGroups(cohortId, participantId, request, usersProfileClient);
    }

    /**
     * Updates or withdraws a professor assignment in a cohort.
     *
     * @param cohortId identifier of the cohort
     * @param professorId identifier of the professor assignment or external professor
     * @param request update request carrying active flag and optional reason
     * @return updated participant DTO
     */
    @Transactional
    public CohortParticipantDto updateProfessorStatus(UUID cohortId, UUID professorId,
                                                      UpdateCohortProfessorRequestDto request) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND_MESSAGE));

        ArchivedCohortGuard.assertNotArchived(cohort);
        return roleManager.updateProfessorStatus(cohort, professorId, request, usersProfileClient);
    }

    /**
     * Validates permission to view participants:
     * Platform ADMIN or GESTOR, or teacher of the cohort.
     *
     * @param cohortId identifier of the cohort
     * @param normalizedRole normalized participant role filter
     */
    private void ensureCanAccess(UUID cohortId, String normalizedRole) {
        if (currentUserProvider.hasAuthority("course.enrollment.read")) {
            return;
        }
        if (membershipResolver.canManageAnyCohort() || membershipResolver.canReadAnyCohort()) {
            return;
        }

        CohortMembership membership = membershipResolver.getMembership(cohortId);
        if (membership == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
        }
        if (membership.getRole() == CohortMembershipRole.STUDENT
                && !ROLE_STUDENT.equals(normalizedRole)
                && !ROLE_PROFESSOR.equals(normalizedRole)
                && !ROLE_PROFESSOR_READ_ONLY.equals(normalizedRole)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_MESSAGE);
        }
    }

    /**
     * Normalizes the role filter string into one of the allowed roles, or null if all.
     *
     * @param role filter input
     * @return normalized role or null
     */
    private String normalizeRole(String role) {
        if (role == null || role.isBlank() || "ALL".equalsIgnoreCase(role.trim())) {
            return null;
        }
        String clean = role.trim().toUpperCase(Locale.ROOT);
        return switch (clean) {
            case "STUDENT", "ESTUDIANTE", "ALUMNO" -> ROLE_STUDENT;
            case "PROFESSOR", "PROFESOR", "DOCENTE", "TEACHER" -> ROLE_PROFESSOR;
            case "PROFESSOR_READ_ONLY", "PROFESOR_LECTURA" -> ROLE_PROFESSOR_READ_ONLY;
            case "GESTOR" -> ROLE_GESTOR;
            default -> clean;
        };
    }

    /**
     * Checks the cohort and the caller access, then normalizes the filters.
     *
     * @param cohortId course cohort identifier
     * @param query raw filters
     * @return normalized filter
     */
    private CohortParticipantFilter authorizedFilter(UUID cohortId, CohortParticipantQuery query) {
        if (!courseCohortRepository.existsByIdAndActiveTrue(cohortId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND_MESSAGE);
        }
        String normalizedRole = normalizeRole(query.role());
        ensureCanAccess(cohortId, normalizedRole);
        // A term shorter than the minimum searches nothing. The view carries no names: the
        // accounts whose name matches are kept by their email or, for the rows without one,
        // by their account id.
        String search = CohortSearchTerms.searchable(query.search());
        UsersDirectoryClient.Matches byName = nameSearch.matching(cohortId, search);
        return new CohortParticipantFilter(cohortId, normalizedRole,
                normalizeStatuses(query.statuses()), query.groupId(), query.withoutGroup(),
                toSearchTokens(search), byName.emails(), byName.userIds());
    }

    /**
     * Validates the status filter against the statuses of the view.
     *
     * @param statuses raw statuses
     * @return distinct upper case statuses, empty when none was sent
     */
    private List<String> normalizeStatuses(List<String> statuses) {
        if (statuses == null) {
            return List.of();
        }
        return statuses.stream()
                .filter(status -> status != null && !status.isBlank())
                .map(this::normalizeStatus)
                .distinct()
                .toList();
    }

    private String normalizeStatus(String status) {
        String clean = status.trim().toUpperCase(Locale.ROOT);
        if (!KNOWN_STATUSES.contains(clean)) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.VALIDATION_ERROR,
                    "Unknown participant status: " + status.trim());
        }
        return clean;
    }

    /**
     * Splits the search into lower case words without accents, like search_text.
     *
     * @param search search term
     * @return distinct words, empty when blank
     */
    static List<String> toSearchTokens(String search) {
        if (search == null || search.isBlank()) {
            return List.of();
        }
        String plain = COMBINING_MARKS.matcher(Normalizer.normalize(search, Normalizer.Form.NFD))
                .replaceAll("")
                .toLowerCase(Locale.ROOT);
        return Arrays.stream(WHITESPACE.split(plain.trim()))
                .filter(token -> !token.isEmpty())
                .distinct()
                .toList();
    }

    private void assertNotArchived(UUID cohortId) {
        if (courseCohortRepository.existsByIdAndStatus(cohortId, CohortStatus.ARCHIVED)) {
            throw ArchivedCohortGuard.readOnly();
        }
    }
}
