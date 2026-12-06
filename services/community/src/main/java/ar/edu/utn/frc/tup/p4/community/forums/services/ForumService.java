package ar.edu.utn.frc.tup.p4.community.forums.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.CreateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ReorderForumsRequest;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.UpdateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lists, creates, reorders, edits and deletes cohort forums (D8 matrix).
 * The cohort role is resolved before any database transaction opens.
 */
@Service
public class ForumService {

    /**
     * Maximum forums per cohort, archived ones included; a delete frees a slot.
     * It keeps the list small, so it needs no pagination.
     */
    public static final int MAX_FORUMS_PER_COHORT = 50;

    /** Detail of an unknown forum. */
    private static final String FORUM_NOT_FOUND = "Forum not found";

    /** Detail of a delete refused because the forum still holds posts. */
    private static final String FORUM_HAS_POSTS = "The forum has posts and can only be archived";

    /** Detail of a create refused because the cohort is full. */
    private static final String FORUM_LIMIT_REACHED = "The cohort already has the maximum of "
            + MAX_FORUMS_PER_COHORT + " forums";

    /** Detail of a cohort without a local community row. */
    private static final String COMMUNITY_NOT_FOUND = "Community not found";

    /** PostgreSQL persistence. */
    private final ForumRepository repository;

    /** Effective cohort role; an empty membership resolves to NONE. */
    private final CohortPermissionService permissions;

    /** Provisions the community on first visit; it writes, so never read-only. */
    private final CohortCommunityService communities;

    /** Wraps only the database work, never the role resolution. */
    private final TransactionTemplate transaction;

    /** Read-only variant for the listing, same rule about the role. */
    private final TransactionTemplate readTransaction;

    /**
     * Creates the service.
     * @param forumRepository PostgreSQL persistence
     * @param cohortPermissions effective cohort role resolution
     * @param cohortCommunities on-demand provisioning of the cohort community
     * @param transactionManager shared JPA and JDBC transaction manager
     */
    public ForumService(final ForumRepository forumRepository, final CohortPermissionService cohortPermissions,
            final CohortCommunityService cohortCommunities, final PlatformTransactionManager transactionManager) {
        this.repository = forumRepository;
        this.permissions = cohortPermissions;
        this.communities = cohortCommunities;
        this.transaction = new TransactionTemplate(transactionManager);
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
    }

    /**
     * Lists the cohort forums, archived ones included, for any member.
     * Provisions the community after the role check, outside the transaction.
     * @param cohortId requested cohort
     * @param caller gateway identity
     * @return forums by display order, then title
     */
    public List<ForumResponse> list(final UUID cohortId, final GatewayPrincipal caller) {
        requireRole(cohortId, caller, CommunityRole::hasAccess);
        communities.ensureProvisioned(cohortId);
        return readTransaction.execute(status -> repository.findByCohort(cohortId));
    }

    /**
     * Creates an official forum; teachers and admins only, 409 at the limit.
     * Without display_order the forum goes after the last one of the cohort.
     * @param cohortId owning cohort
     * @param request validated fields
     * @param caller gateway identity, recorded as creator
     * @return the persisted forum
     */
    public ForumResponse create(final UUID cohortId, final CreateForumRequest request,
            final GatewayPrincipal caller) {
        requireRole(cohortId, caller, CommunityRole::isStaffOrAdmin);
        return transaction.execute(status -> {
            // An exclusive lock serializes the creates of the cohort so the count
            // is exact: with FOR SHARE two creates at 49 would both insert.
            requireWritable(repository.lockCommunityExclusively(cohortId));
            if (repository.countByCohort(cohortId) >= MAX_FORUMS_PER_COHORT) {
                throw CommunityException.forumLimitReached(FORUM_LIMIT_REACHED, MAX_FORUMS_PER_COHORT);
            }
            final int displayOrder = request.displayOrder() == null
                    ? repository.nextDisplayOrder(cohortId) : request.displayOrder();
            final ForumFields fields = new ForumFields(request.title(), descriptionOf(request.description()),
                    displayOrder, false);
            return repository.insert(cohortId, fields, caller.userId());
        });
    }

    /**
     * Sets the display order of every cohort forum; teachers and admins only.
     * The forums are locked, so a concurrent reorder or edit waits.
     * @param cohortId owning cohort
     * @param request every forum id of the cohort, in the new order
     * @param caller gateway identity
     * @return the forums of the cohort in the new order
     */
    public List<ForumResponse> reorder(final UUID cohortId, final ReorderForumsRequest request,
            final GatewayPrincipal caller) {
        requireRole(cohortId, caller, CommunityRole::isStaffOrAdmin);
        return transaction.execute(status -> {
            lockWritableCommunity(cohortId);
            requireExactForumSet(request.forumIds(), repository.lockForumsOfCohort(cohortId));
            repository.updateDisplayOrders(cohortId, request.forumIds());
            return repository.findByCohort(cohortId);
        });
    }

    /**
     * Applies a partial update; teachers and admins of the forum's cohort only.
     * @param forumId forum to edit
     * @param request present fields replace the current ones
     * @param caller gateway identity
     * @return the updated forum
     */
    public ForumResponse update(final UUID forumId, final UpdateForumRequest request,
            final GatewayPrincipal caller) {
        final UUID cohortId = repository.findCohortId(forumId)
                .orElseThrow(() -> CommunityException.notFound(FORUM_NOT_FOUND));
        requireRole(cohortId, caller, CommunityRole::isStaffOrAdmin);
        return transaction.execute(status -> {
            lockWritableCommunity(cohortId);
            final ForumResponse current = repository.lockForum(forumId)
                    .orElseThrow(() -> CommunityException.notFound(FORUM_NOT_FOUND));
            return repository.update(forumId, merge(current, request));
        });
    }

    /**
     * Deletes a forum without live posts (soft-deleted ones do not count,
     * hidden ones do) by marking it deleted, so its soft-deleted posts keep
     * their history; teachers and admins of its cohort only.
     * The forum is locked before counting, so a concurrent question waits.
     * @param forumId forum to delete
     * @param caller gateway identity
     */
    public void delete(final UUID forumId, final GatewayPrincipal caller) {
        final UUID cohortId = repository.findCohortId(forumId)
                .orElseThrow(() -> CommunityException.notFound(FORUM_NOT_FOUND));
        requireRole(cohortId, caller, CommunityRole::isStaffOrAdmin);
        transaction.executeWithoutResult(status -> {
            lockWritableCommunity(cohortId);
            repository.lockForum(forumId).orElseThrow(() -> CommunityException.notFound(FORUM_NOT_FOUND));
            if (repository.hasLivePosts(forumId)) {
                throw CommunityException.conflict(FORUM_HAS_POSTS);
            }
            repository.markDeleted(forumId);
        });
    }

    // D8: every role but NONE lists; only ADMIN, GESTOR and PROFESSOR create
    // and edit (isStaffOrAdmin), so PROFESSOR_READ_ONLY and students get 403.
    private void requireRole(final UUID cohortId, final GatewayPrincipal caller,
            final Predicate<CommunityRole> allowed) {
        if (caller == null || !caller.isPerson() || caller.userId() == null) {
            throw CommunityException.accessDenied("A user identity is required");
        }
        if (!allowed.test(permissions.resolveRole(cohortId, UserIdentity.from(caller)))) {
            throw CommunityException.accessDenied("Your cohort role does not allow this action");
        }
    }

    // The shared lock makes a concurrent archiving wait for this write to commit.
    private void lockWritableCommunity(final UUID cohortId) {
        requireWritable(repository.lockCommunity(cohortId));
    }

    // The argument is the lock result: absent without a community.
    private static void requireWritable(final Optional<Boolean> readOnly) {
        if (readOnly.orElseThrow(() -> CommunityException.notFound(COMMUNITY_NOT_FOUND))) {
            throw CommunityException.communityReadOnly("Cannot change forums in a read-only community");
        }
    }

    // The order names every forum of the cohort exactly once, archived included.
    private static void requireExactForumSet(final List<UUID> requested, final List<UUID> existing) {
        final Set<UUID> distinct = new HashSet<>(requested);
        if (distinct.size() != requested.size()) {
            throw CommunityException.validationFailed("forum_ids must not contain duplicates");
        }
        final Set<UUID> expected = new HashSet<>(existing);
        if (!expected.containsAll(distinct)) {
            throw CommunityException.validationFailed("forum_ids contains forums that do not belong to the cohort");
        }
        if (distinct.size() != expected.size()) {
            throw CommunityException.validationFailed("forum_ids must list every forum of the cohort");
        }
    }

    private static ForumFields merge(final ForumResponse current, final UpdateForumRequest request) {
        return new ForumFields(
                request.title() == null ? current.title() : request.title(),
                request.description() == null ? current.description() : descriptionOf(request.description()),
                request.displayOrder() == null ? current.displayOrder() : request.displayOrder(),
                request.isArchived() == null ? current.isArchived() : request.isArchived());
    }

    private static String descriptionOf(final String raw) {
        return raw == null || raw.isBlank() ? null : raw;
    }
}
