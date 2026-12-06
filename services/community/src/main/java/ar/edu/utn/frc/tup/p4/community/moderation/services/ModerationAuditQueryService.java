package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportSearchTerm;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationAuditPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ModerationAuditLogJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

/**
 * Reads the moderation history of a cohort. Who may read it is decided by the
 * D8 matrix through {@code VIEW_AUDIT}. Each entry carries the name of its
 * moderator, resolved once per page like the authors of the feed.
 */
// The constructor documents one @param per collaborator, past the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
@Service
public class ModerationAuditQueryService {

    /** Audit log repository. */
    private final ModerationAuditLogJpaRepository auditLogs;

    /** Cohort community repository, to tell a missing cohort from a forbidden one. */
    private final CohortCommunityJpaRepository communities;

    /** Cohort authorization guard. */
    private final CohortAccessGuard accessGuard;

    /** Names of the moderators, cached and never failing the listing. */
    private final UserDisplayNames displayNames;

    /** Resolves, in batch, the post and excerpt of the content each entry moderated. */
    private final ReportTargetSummaryService targetSummaries;

    /**
     * Constructs the service with its collaborators.
     *
     * @param pAuditLogs audit log repository
     * @param pCommunities cohort community repository
     * @param pAccessGuard cohort authorization guard
     * @param pDisplayNames names of the moderators
     * @param pTargetSummaries resolver of the moderated content
     */
    public ModerationAuditQueryService(final ModerationAuditLogJpaRepository pAuditLogs,
                                       final CohortCommunityJpaRepository pCommunities,
                                       final CohortAccessGuard pAccessGuard,
                                       final UserDisplayNames pDisplayNames,
                                       final ReportTargetSummaryService pTargetSummaries) {
        this.auditLogs = pAuditLogs;
        this.communities = pCommunities;
        this.accessGuard = pAccessGuard;
        this.displayNames = pDisplayNames;
        this.targetSummaries = pTargetSummaries;
    }

    /**
     * Lists one page of the history of a cohort, newest first.
     *
     * @param cohortId cohort whose history is read
     * @param request validated filters and pagination
     * @param caller gateway identity
     * @return the page and the total of entries matching the filters
     */
    public ModerationAuditPageResponse list(final UUID cohortId, final ModerationAuditListRequest request,
                                            final GatewayPrincipal caller) {
        if (communities.findByCohortId(cohortId).isEmpty()) {
            throw CommunityException.notFound("Comunidad no encontrada");
        }
        accessGuard.require(cohortId, caller, CohortPermission.VIEW_AUDIT);

        final Sort newestFirst = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"));
        final ReportSearchTerm term = ReportSearchTerm.parse(request.searchTerm());
        if (!term.isEmpty()) {
            return searched(cohortId, request, term, newestFirst);
        }
        final Page<ModerationAuditLogEntity> page = auditLogs.findAll(
                filters(cohortId, request), PageRequest.of(request.page(), request.size(), newestFirst));
        // One lookup for the whole page; an unresolved id reads as the fallback name.
        final Map<UUID, AuthorSummary> names = displayNames.resolve(page.getContent().stream()
                .map(ModerationAuditLogEntity::getModeratorUserId)
                .toList());
        final List<ModerationAuditItemResponse> items = toItems(page.getContent(), names);
        return new ModerationAuditPageResponse(items, request.page(), request.size(), page.getTotalElements());
    }

    // The names a term matches come from users-service, so the matches are
    // cut into pages here, like the reports tray, not by the query.
    private ModerationAuditPageResponse searched(final UUID cohortId, final ModerationAuditListRequest request,
                                                 final ReportSearchTerm term, final Sort newestFirst) {
        final List<ModerationAuditLogEntity> candidates = auditLogs.findAll(filters(cohortId, request), newestFirst);
        final Map<UUID, AuthorSummary> names = displayNames.resolve(candidates.stream()
                .map(ModerationAuditLogEntity::getModeratorUserId)
                .toList());
        final List<ModerationAuditLogEntity> matched = candidates.stream()
                .filter(entry -> ModerationAuditSearch.matches(entry,
                        nameOf(names, entry.getModeratorUserId()), term))
                .toList();
        final int from = Math.min(request.page() * request.size(), matched.size());
        final int to = Math.min(from + request.size(), matched.size());
        // The targets are resolved only for the entries of the page, not for every match.
        return new ModerationAuditPageResponse(toItems(matched.subList(from, to), names), request.page(),
                request.size(), matched.size());
    }

    // One batched lookup for the targets of the page. A target that is gone,
    // or is not content (a community), keeps both fields null.
    private List<ModerationAuditItemResponse> toItems(final List<ModerationAuditLogEntity> entries,
                                                      final Map<UUID, AuthorSummary> names) {
        final Map<String, ReportTargetSummaryService.TargetSnapshot> targets = entries.isEmpty()
                ? Map.of()
                : targetSummaries.resolveContent(entries.stream()
                        .map(entry -> new ReportTargetSummaryService.TargetRef(
                                entry.getTargetType(), entry.getTargetId()))
                        .toList());
        return entries.stream()
                .map(entry -> {
                    final ReportTargetSummaryService.TargetSnapshot target = targets.get(
                            ReportTargetSummaryService.targetKey(entry.getTargetType(), entry.getTargetId()));
                    return ModerationAuditItemResponse.from(entry, nameOf(names, entry.getModeratorUserId()),
                            target == null ? null : target.postId(),
                            target == null ? null : target.excerpt());
                })
                .toList();
    }

    private static String nameOf(final Map<UUID, AuthorSummary> names, final UUID userId) {
        return names.getOrDefault(userId, AuthorSummary.named(UserDisplayNames.FALLBACK)).displayName();
    }

    // Only the filters present in the request become predicates.
    private static Specification<ModerationAuditLogEntity> filters(final UUID cohortId,
                                                                   final ModerationAuditListRequest request) {
        return (root, query, builder) -> {
            final List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get("cohortId"), cohortId));
            if (request.action() != null) {
                predicates.add(builder.equal(root.get("action"), request.action()));
            }
            if (request.targetType() != null) {
                predicates.add(builder.equal(root.get("targetType"), request.targetType()));
            }
            if (request.moderatorUserId() != null) {
                predicates.add(builder.equal(root.get("moderatorUserId"), request.moderatorUserId()));
            }
            if (request.from() != null) {
                predicates.add(builder.greaterThanOrEqualTo(root.get("createdAt"), request.from()));
            }
            if (request.to() != null) {
                predicates.add(builder.lessThanOrEqualTo(root.get("createdAt"), request.to()));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
    }
}
