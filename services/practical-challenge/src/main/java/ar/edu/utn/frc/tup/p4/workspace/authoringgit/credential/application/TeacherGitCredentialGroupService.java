package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupJpaRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Private credential groups of one professor inside one organization. Deleting
 * a group revokes its credentials and cancels its pending bootstraps while
 * keeping the group row and the whole history.
 */
@Service
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize", "PMD.PreserveStackTrace"})
public class TeacherGitCredentialGroupService {

    /** Field path of the group name. */
    private static final String FIELD_NAME = "name";

    /** Maximum length of a group name. */
    private static final int MAX_NAME_LENGTH = 80;

    /** Maximum allowed page size. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Maximum accepted length of a search literal. */
    private static final int MAX_SEARCH_LENGTH = 100;

    /** Number of status counters of one group. */
    private static final int STATUS_COUNTERS = 4;

    /** Index of the total counter. */
    private static final int COUNTER_TOTAL = 0;

    /** Index of the active counter. */
    private static final int COUNTER_ACTIVE = 1;

    /** Index of the expired counter. */
    private static final int COUNTER_EXPIRED = 2;

    /** Index of the revoked counter. */
    private static final int COUNTER_REVOKED = 3;

    /** Column of the total count in a grouped row. */
    private static final int COLUMN_TOTAL = 1;

    /** Column of the active count in a grouped row. */
    private static final int COLUMN_ACTIVE = 2;

    /** Column of the expired count in a grouped row. */
    private static final int COLUMN_EXPIRED = 3;

    /** Column of the revoked count in a grouped row. */
    private static final int COLUMN_REVOKED = 4;

    /** Credentials, source of the response-time counts. */
    private final TeacherGitCredentialGroupJpaRepository groups;

    /** Credentials of the groups, source of the counts and revocations. */
    private final TeacherGitAuthorizationJpaRepository authorizations;

    /** Pending bootstraps of the groups. */
    private final TeacherGitBootstrapJpaRepository bootstraps;

    /** Immutable history. */
    private final TeacherGitCredentialActivityRecorder activity;

    /** Bounded serializable mutations. */
    private final TeacherGitSerializableTransactions transactions;

    /** Trusted person organization. */
    private final OrganizationAccess organizationAccess;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the group service.
     * @param groupRepository groups
     * @param authorizationRepository credentials
     * @param bootstrapRepository bootstraps
     * @param activityRecorder history
     * @param serializableTransactions serializable mutations
     * @param organizationGuard trusted organization guard
     * @param timeSource time source
     */
    public TeacherGitCredentialGroupService(TeacherGitCredentialGroupJpaRepository groupRepository,
            TeacherGitAuthorizationJpaRepository authorizationRepository,
            TeacherGitBootstrapJpaRepository bootstrapRepository,
            TeacherGitCredentialActivityRecorder activityRecorder,
            TeacherGitSerializableTransactions serializableTransactions, OrganizationAccess organizationGuard,
            Clock timeSource) {
        this.groups = groupRepository;
        this.authorizations = authorizationRepository;
        this.bootstraps = bootstrapRepository;
        this.activity = activityRecorder;
        this.transactions = serializableTransactions;
        this.organizationAccess = organizationGuard;
        this.clock = timeSource;
    }

    /**
     * Lists the live groups of the caller in the current organization.
     * @param callerId the authenticated professor
     * @param q optional literal substring of the name
     * @param page zero-based page
     * @param pageSize page size
     * @return the page with exact totals and response-time counts
     */
    @Transactional(readOnly = true)
    public TeacherGitPage<TeacherGitGroupView> list(String callerId, String q, int page, int pageSize) {
        int safePage = requirePage(page);
        int safePageSize = requirePageSize(pageSize);
        String pattern = searchPattern(q);
        UUID organizationId = organizationAccess.currentPersonOrganization();
        Page<TeacherGitCredentialGroupEntity> found = groups.search(organizationId, callerId, pattern,
                PageRequest.of(safePage, safePageSize,
                        Sort.by(Sort.Order.asc("name").ignoreCase(), Sort.Order.asc("id"))));
        return new TeacherGitPage<>(views(found.getContent(), callerId, organizationId, clock.instant()),
                found.getTotalElements(), safePage, safePageSize);
    }

    private static String searchPattern(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String clean = q.trim();
        if (clean.codePointCount(0, clean.length()) > MAX_SEARCH_LENGTH) {
            throw new TeacherGitProfileValidationException("q", "q must have at most 100 characters");
        }
        return "%" + escapeLike(clean.toLowerCase(java.util.Locale.ROOT)) + "%";
    }

    private static int requirePage(int page) {
        if (page < 0) {
            throw new TeacherGitProfileValidationException("page", "page must not be negative");
        }
        return page;
    }

    private static int requirePageSize(int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new TeacherGitProfileValidationException("page_size", "page_size must be between 1 and 100");
        }
        return pageSize;
    }

    /**
     * Creates a live group for the caller.
     * @param callerId the authenticated professor
     * @param name the requested name
     * @return the created group
     */
    public TeacherGitGroupView create(String callerId, String name) {
        UUID organizationId = organizationAccess.currentPersonOrganization();
        String clean = requireName(name);
        return executeNameAware(() -> {
            if (groups.existsByOrganizationIdAndOwnerUserIdAndNameIgnoreCaseAndDeletedAtIsNull(
                    organizationId, callerId, clean)) {
                throw new TeacherGitCredentialGroupNameConflictException();
            }
            Instant now = clock.instant();
            TeacherGitCredentialGroupEntity group = TeacherGitCredentialGroupEntity.builder()
                    .id(UUID.randomUUID())
                    .organizationId(organizationId)
                    .ownerUserId(callerId)
                    .name(clean)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            groups.save(group);
            activity.recordGroup(organizationId, callerId, group, TeacherGitActivityAction.GROUP_CREATED,
                    List.of(), now);
            return view(group, callerId, organizationId, now);
        });
    }

    /**
     * Renames a live group of the caller without renaming its credentials.
     * @param callerId the authenticated professor
     * @param groupId the group id
     * @param name the requested name
     * @return the renamed group
     */
    public TeacherGitGroupView rename(String callerId, UUID groupId, String name) {
        UUID organizationId = organizationAccess.currentPersonOrganization();
        String clean = requireName(name);
        return executeNameAware(() -> {
            TeacherGitCredentialGroupEntity group = requireLive(groupId, callerId, organizationId);
            if (group.getName().equals(clean)) {
                return view(group, callerId, organizationId, clock.instant());
            }
            groups.findFirstByOrganizationIdAndOwnerUserIdAndNameIgnoreCaseAndDeletedAtIsNull(
                    organizationId, callerId, clean)
                    .filter(other -> !other.getId().equals(groupId))
                    .ifPresent(other -> {
                        throw new TeacherGitCredentialGroupNameConflictException();
                    });
            Instant now = clock.instant();
            String previous = group.getName();
            group.rename(clean, now);
            groups.save(group);
            activity.recordGroup(organizationId, callerId, group, TeacherGitActivityAction.GROUP_RENAMED,
                    List.of(new TeacherGitActivityChange(FIELD_NAME, previous, clean)), now);
            return view(group, callerId, organizationId, now);
        });
    }

    /**
     * Soft-deletes a live group, revokes its credentials and cancels its pending
     * bootstraps atomically. Repeating the deletion of an own archived group
     * returns zero counts.
     * @param callerId the authenticated professor
     * @param groupId the group id
     * @return the actual revocation counts
     */
    public TeacherGitRevocationResult delete(String callerId, UUID groupId) {
        UUID organizationId = organizationAccess.currentPersonOrganization();
        return transactions.execute(() -> {
            TeacherGitCredentialGroupEntity group = groups
                    .findByIdAndOrganizationIdAndOwnerUserId(groupId, organizationId, callerId)
                    .orElseThrow(TeacherGitCredentialGroupNotFoundException::new);
            if (group.getDeletedAt() != null) {
                return new TeacherGitRevocationResult(0, 0);
            }
            Instant now = clock.instant();
            List<UUID> revocable = authorizations.findRevocableGroupIds(groupId, organizationId, callerId);
            revokeAll(revocable, now);
            int cancelled = bootstraps.cancelPendingOfGroup(callerId, groupId, now);
            group.delete(now);
            groups.save(group);
            activity.recordGroup(organizationId, callerId, group, TeacherGitActivityAction.GROUP_DELETED,
                    List.of(), now);
            return new TeacherGitRevocationResult(revocable.size(), cancelled);
        });
    }

    private <T> T executeNameAware(Supplier<T> work) {
        try {
            return transactions.execute(work);
        } catch (DataIntegrityViolationException violation) {
            throw new TeacherGitCredentialGroupNameConflictException();
        }
    }

    private void revokeAll(List<UUID> ids, Instant now) {
        if (ids.isEmpty()) {
            return;
        }
        List<TeacherGitAuthorizationEntity> found = authorizations.findAllById(ids);
        for (TeacherGitAuthorizationEntity authorization : found) {
            if (authorization.getRevokedAt() == null) {
                authorization.revoke(now);
                activity.recordCredential(authorization, TeacherGitActivityAction.REVOKED,
                        TeacherGitActivityOutcome.SUCCEEDED, null, List.of(), now);
            }
        }
        authorizations.saveAll(found);
    }

    private TeacherGitCredentialGroupEntity requireLive(UUID groupId, String callerId, UUID organizationId) {
        return groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(groupId, organizationId, callerId)
                .orElseThrow(TeacherGitCredentialGroupNotFoundException::new);
    }

    private List<TeacherGitGroupView> views(List<TeacherGitCredentialGroupEntity> page, String callerId,
            UUID organizationId, Instant now) {
        if (page.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = page.stream().map(TeacherGitCredentialGroupEntity::getId).toList();
        Map<UUID, long[]> counts = new HashMap<>();
        for (Object[] row : authorizations.countByGroup(organizationId, callerId, ids, now)) {
            counts.put((UUID) row[0], new long[] {number(row[COLUMN_TOTAL]), number(row[COLUMN_ACTIVE]),
                    number(row[COLUMN_EXPIRED]), number(row[COLUMN_REVOKED])});
        }
        Map<UUID, Long> pending = new HashMap<>();
        for (Object[] row : bootstraps.countPendingByGroup(callerId, organizationId, ids, now)) {
            pending.put((UUID) row[0], number(row[1]));
        }
        return page.stream().map(group -> {
            long[] count = counts.getOrDefault(group.getId(), new long[STATUS_COUNTERS]);
            return new TeacherGitGroupView(group.getId(), group.getName(), group.getCreatedAt(),
                    group.getUpdatedAt(), count[COUNTER_TOTAL], count[COUNTER_ACTIVE], count[COUNTER_EXPIRED],
                    count[COUNTER_REVOKED],
                    pending.getOrDefault(group.getId(), 0L));
        }).toList();
    }

    private TeacherGitGroupView view(TeacherGitCredentialGroupEntity group, String callerId, UUID organizationId,
            Instant now) {
        return views(List.of(group), callerId, organizationId, now).get(0);
    }

    private static long number(Object value) {
        return value == null ? 0L : ((Number) value).longValue();
    }

    /**
     * Validates a group name.
     * @param name the requested name
     * @return the trimmed name
     */
    static String requireName(String name) {
        if (name == null) {
            throw new TeacherGitProfileValidationException(FIELD_NAME, "name is required");
        }
        String clean = name.trim();
        if (clean.isEmpty() || clean.codePointCount(0, clean.length()) > MAX_NAME_LENGTH) {
            throw new TeacherGitProfileValidationException(FIELD_NAME, "name must have 1 to 80 characters");
        }
        if (clean.codePoints().anyMatch(Character::isISOControl)) {
            throw new TeacherGitProfileValidationException(FIELD_NAME, "name must not contain control characters");
        }
        return clean;
    }

    /**
     * Escapes SQL wildcard characters of a literal search.
     * @param literal the lowered literal
     * @return the escaped literal
     */
    static String escapeLike(String literal) {
        return literal.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
