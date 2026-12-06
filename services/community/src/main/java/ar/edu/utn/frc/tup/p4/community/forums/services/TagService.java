package ar.edu.utn.frc.tup.p4.community.forums.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.forums.domain.PostTagContext;
import ar.edu.utn.frc.tup.p4.community.forums.domain.TagNormalizer;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.TagRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Initial post-tag assignment and cohort-authorized autocomplete. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TagService {

    /** Maximum raw tags submitted with a post, before deduplication. */
    private static final int MAX_TAGS = 5;

    /** PostgreSQL VARCHAR limit, measured in Unicode code points. */
    private static final int MAX_NAME_LENGTH = 50;

    /** Unicode whitespace includes non-breaking spaces. */
    private static final Pattern BLANK_QUERY = Pattern.compile("\\s*", Pattern.UNICODE_CHARACTER_CLASS);

    /** PostgreSQL persistence. */
    private final TagRepository repository;

    /** Effective cohort role; an empty membership resolves to NONE and fails closed. */
    private final CohortPermissionService permissions;

    /** Provisions the cohort community on first visit of an authorized reader. */
    private final CohortCommunityService communities;

    /** Read-only transaction for the suggestion query; never wraps the remote calls. */
    private final TransactionTemplate readTransaction;

    /**
     * Creates the service.
     * @param tagRepository PostgreSQL persistence
     * @param cohortPermissions effective cohort role resolution
     * @param cohortCommunities on-demand provisioning of the cohort community
     * @param transactionManager shared JPA and JDBC transaction manager
     */
    public TagService(final TagRepository tagRepository, final CohortPermissionService cohortPermissions,
            final CohortCommunityService cohortCommunities, final PlatformTransactionManager transactionManager) {
        this.repository = tagRepository;
        this.permissions = cohortPermissions;
        this.communities = cohortCommunities;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
    }

    /**
     * Assigns initial tags inside the authorized caller's post transaction.
     * Flush a JPA-created post before calling; retries do not inflate counts.
     * @param postId persisted post identifier
     * @param rawNames raw tag names (up to five)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void assignToPost(final UUID postId, final List<String> rawNames) {
        if (rawNames == null || rawNames.isEmpty()) {
            return;
        }
        if (rawNames.size() > MAX_TAGS) {
            throw CommunityException.validationFailed("tags must contain at most 5 names");
        }
        final List<String> names = rawNames.stream().map(TagService::validatedName).distinct().sorted().toList();
        final PostTagContext post = repository.lockPost(postId)
                .orElseThrow(() -> CommunityException.notFound("Post not found"));
        if (post.readOnly()) {
            throw CommunityException.communityReadOnly("Cannot assign tags in a read-only community");
        }
        // Stable acquisition order prevents deadlocks across multi-tag posts.
        for (final String name : names) {
            final UUID tagId = repository.acquire(post.cohortId(), name, post.authorId());
            repository.associate(postId, tagId);
        }
    }

    /**
     * Updates post tags atomically, adjusting usage counts for added and removed tags.
     *
     * @param postId persisted post identifier
     * @param rawNames raw tag names (up to five)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void updatePostTags(final UUID postId, final List<String> rawNames) {
        if (rawNames == null || rawNames.size() > MAX_TAGS) {
            throw CommunityException.validationFailed("tags must contain at most 5 names");
        }
        final List<String> newNames = rawNames.stream()
                .map(TagService::validatedName)
                .distinct()
                .sorted()
                .toList();
        final PostTagContext post = repository.lockPost(postId)
                .orElseThrow(() -> CommunityException.notFound("Post not found"));
        if (post.readOnly()) {
            throw CommunityException.communityReadOnly("Cannot assign tags in a read-only community");
        }

        final Map<String, UUID> currentTags = repository.findAssignedTags(postId);

        for (final Map.Entry<String, UUID> entry : currentTags.entrySet()) {
            if (!newNames.contains(entry.getKey())) {
                repository.disassociate(postId, entry.getValue());
            }
        }

        for (final String name : newNames) {
            if (!currentTags.containsKey(name)) {
                final UUID tagId = repository.acquire(post.cohortId(), name, post.authorId());
                repository.associate(postId, tagId);
            }
        }
    }

    /**
     * Retrieves assigned normalized tag names for a given post.
     *
     * @param postId persisted post identifier
     * @return sorted list of assigned tag names
     */
    public List<String> findPostTags(final UUID postId) {
        return repository.findAssignedTags(postId).keySet().stream().sorted().toList();
    }

    /**
     * Stops counting a deleted post in the usage of its tags; the links stay.
     *
     * @param postId post being soft deleted
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void releasePostTags(final UUID postId) {
        repository.releaseUsage(postId);
    }

    /**
     * Reads autocomplete suggestions after checking cohort access.
     * The remote membership call holds no transaction; the query runs in a read-only
     * one, reusing the request's open-in-view connection instead of taking a second.
     * @param cohortId requested cohort
     * @param query optional prefix
     * @param caller gateway identity
     * @return up to twenty suggestions
     */
    public List<TagResponse> suggest(final UUID cohortId, final String query, final GatewayPrincipal caller) {
        requireReader(cohortId, caller);
        communities.ensureProvisioned(cohortId);
        final String prefix = query == null || BLANK_QUERY.matcher(query).matches() ? "" : validatedName(query);
        return readTransaction.execute(status -> repository.suggest(cohortId, prefix));
    }

    private void requireReader(final UUID cohortId, final GatewayPrincipal caller) {
        if (caller == null || !caller.isPerson() || caller.userId() == null) {
            throw CommunityException.accessDenied("A user identity is required");
        }
        if (!permissions.resolveRole(cohortId, UserIdentity.from(caller)).hasAccess()) {
            throw CommunityException.accessDenied("Cohort membership is required");
        }
    }

    private static String validatedName(final String rawName) {
        if (rawName == null || rawName.codePointCount(0, rawName.length()) > MAX_NAME_LENGTH) {
            throw CommunityException.validationFailed("Tag names must contain at most 50 characters");
        }
        final String normalized;
        try {
            normalized = TagNormalizer.normalize(rawName);
        } catch (IllegalArgumentException error) {
            final CommunityException invalid = CommunityException.validationFailed("Tag names must not be blank");
            invalid.initCause(error);
            throw invalid;
        }
        if (normalized.codePointCount(0, normalized.length()) > MAX_NAME_LENGTH) {
            throw CommunityException.validationFailed("Normalized tag names must contain at most 50 characters");
        }
        return normalized;
    }
}
