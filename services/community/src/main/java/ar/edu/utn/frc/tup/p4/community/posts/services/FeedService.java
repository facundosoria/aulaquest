package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.domain.TagNormalizer;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedAuthorScope;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedFilter;
import ar.edu.utn.frc.tup.p4.community.posts.domain.FeedTab;
import ar.edu.utn.frc.tup.p4.community.posts.domain.PostViewer;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedItemResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedPageResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.FeedRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Lists a cohort's visible posts by tab, forum, tag and full-text query. */
@Service
public class FeedService {

    /** Unicode whitespace includes non-breaking spaces. */
    private static final Pattern BLANK = Pattern.compile("\\s*", Pattern.UNICODE_CHARACTER_CLASS);

    /** Feed queries. */
    private final FeedRepository repository;

    /** Effective cohort role; an empty membership resolves to NONE. */
    private final CohortPermissionService permissions;

    /** Provisions the community on first visit; it writes, so before the snapshot. */
    private final CohortCommunityService communities;

    /** Read-only snapshot for the count and the page; never wraps the remote calls. */
    private final TransactionTemplate snapshot;

    /** Author names, cached; users-service failures fall back to a placeholder. */
    private final UserDisplayNames displayNames;

    /** Decides and records when the resolutions of a challenge are released (D18). */
    private final ChallengeReleaseService releases;

    /** Throttles the evaluation of pending releases to one per cohort per window. */
    private final FeedReleaseSweep releaseSweep;

    FeedService(final FeedRepository feedRepository, final CohortPermissionService cohortPermissions,
            final CohortCommunityService cohortCommunities, final PlatformTransactionManager transactionManager,
            final UserDisplayNames userDisplayNames, final ChallengeReleaseService challengeReleases,
            final FeedReleaseSweep feedReleaseSweep) {
        this.repository = feedRepository;
        this.permissions = cohortPermissions;
        this.communities = cohortCommunities;
        this.displayNames = userDisplayNames;
        this.releases = challengeReleases;
        this.releaseSweep = feedReleaseSweep;
        this.snapshot = new TransactionTemplate(transactionManager);
        // Under READ COMMITTED every statement sees its own snapshot, so the
        // count and the page could disagree; REPEATABLE READ shares one.
        this.snapshot.setReadOnly(true);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    /**
     * Lists one page of the posts the caller may see, with author names.
     * Provisions the community after the role check; remote calls hold no tx.
     * @param cohortId requested cohort
     * @param request validated filters
     * @param caller gateway identity
     * @return the page and its total
     */
    public FeedPageResponse list(final UUID cohortId, final FeedRequest request, final GatewayPrincipal caller) {
        final PostViewer viewer = resolveViewer(cohortId, caller);
        communities.ensureProvisioned(cohortId);
        final FeedFilter filter = new FeedFilter(cohortId, request.forumId(), FeedTab.fromParam(request.tab()),
                canonicalTags(request.tag()), blankToNull(request.q()), request.page(), request.size(),
                FeedAuthorScope.fromParam(request.authorScope()));
        releaseDueResolutions(cohortId, viewer);
        final Snapshot read = snapshot.execute(status -> {
            if (!repository.communityExists(cohortId)) {
                throw CommunityException.notFound("Community not found");
            }
            final long total = repository.count(filter, viewer);
            final FeedPageResponse page = new FeedPageResponse(
                    repository.page(filter, viewer), filter.page(), filter.size(), total, null, null);
            return new Snapshot(page, filter.tab() == FeedTab.RESOLUTIONS
                    ? repository.lockedResolutions(filter, viewer) : null);
        });
        return withLockInfo(withAuthorNames(read.page()), cohortId, read.locked());
    }

    // The visibility SQL only reads challenge_releases, so the pending releases are
    // evaluated (and recorded) first. Teachers see every resolution and skip this.
    // The JDBC read runs in its own read-only snapshot so it reuses the
    // open-in-view connection; the evaluation writes and calls HTTP, so it stays out.
    // The sweep runs at most once per cohort per window (issue #112).
    private void releaseDueResolutions(final UUID cohortId, final PostViewer viewer) {
        if (!viewer.teacher()) {
            releaseSweep.sweep(cohortId, () -> snapshot.execute(
                    status -> repository.unreleasedResolutionChallenges(cohortId)));
        }
    }

    // locked_count and unlocks_at exist only in the resolutions tab. unlocks_at is an
    // estimate and needs a single challenge: with several, no one date fits all.
    private FeedPageResponse withLockInfo(final FeedPageResponse page, final UUID cohortId,
            final Map<UUID, Long> locked) {
        if (locked == null) {
            return page;
        }
        final long lockedCount = locked.values().stream().mapToLong(Long::longValue).sum();
        final UUID single = locked.size() == 1 ? locked.keySet().iterator().next() : null;
        final Instant unlocksAt = single == null ? null : releases.unlocksAt(cohortId, single).orElse(null);
        return new FeedPageResponse(page.items(), page.page(), page.size(), page.total(), lockedCount, unlocksAt);
    }

    /**
     * What the read-only snapshot returns.
     * @param page the page and its total
     * @param locked locked resolutions per challenge; null outside that tab
     */
    private record Snapshot(FeedPageResponse page, Map<UUID, Long> locked) {
    }

    // Every author of the page in one batch (HU-C5.1, HU-C5.2); only authors missing
    // from the cache reach users-service.
    private FeedPageResponse withAuthorNames(final FeedPageResponse page) {
        final Map<UUID, PostAuthorResponse> authors = PostAuthors.byUserId(displayNames.resolve(
                page.items().stream().map(item -> item.author().userId()).toList()));
        final List<FeedItemResponse> items = page.items().stream()
                .map(item -> item.withAuthor(item.author().named(authors)))
                .toList();
        return new FeedPageResponse(items, page.page(), page.size(), page.total(), page.lockedCount(),
                page.unlocksAt());
    }

    // The only place that turns a caller into a PostViewer. Mapped role by
    // role: PROFESSOR_READ_ONLY reads as a teacher (every D8 read row), and
    // CommunityRole.isStaffOrAdmin() leaves it out.
    private PostViewer resolveViewer(final UUID cohortId, final GatewayPrincipal caller) {
        if (caller == null || !caller.isPerson() || caller.userId() == null) {
            throw CommunityException.accessDenied("A user identity is required");
        }
        final CommunityRole role = permissions.resolveRole(cohortId, UserIdentity.from(caller));
        final boolean teacher = switch (role) {
            case ADMIN, GESTOR, PROFESSOR, PROFESSOR_READ_ONLY -> true;
            case STUDENT_MODERATOR, STUDENT -> false;
            case NONE -> throw CommunityException.accessDenied("Cohort membership is required");
        };
        return new PostViewer(caller.userId(), teacher);
    }

    // Same normalization as new tags; blanks dropped, repeats count once.
    private static List<String> canonicalTags(final List<String> rawTags) {
        if (rawTags == null) {
            return List.of();
        }
        return rawTags.stream()
                .filter(raw -> raw != null && !BLANK.matcher(raw).matches())
                .map(FeedService::canonicalTag)
                .distinct()
                .toList();
    }

    private static String canonicalTag(final String rawTag) {
        try {
            return TagNormalizer.normalize(rawTag);
        } catch (IllegalArgumentException error) {
            final CommunityException invalid = CommunityException.validationFailed(
                    "tag must not be blank after normalization");
            invalid.initCause(error);
            throw invalid;
        }
    }

    // A blank q means no text filter (HU-C2.3-T2).
    private static String blankToNull(final String query) {
        return query == null || BLANK.matcher(query).matches() ? null : query.strip();
    }
}
