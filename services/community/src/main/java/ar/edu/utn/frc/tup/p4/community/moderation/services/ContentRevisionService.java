package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ContentVersion;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionItemResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentRevisionEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentRevisionJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Keeps and reads the version history of posts, answers and comments. A
 * revision holds what the content said before an edit. Who may read the
 * history is decided by the D8 matrix through {@code VIEW_AUDIT}.
 */
@Service
public class ContentRevisionService {

    /** Revision repository. */
    private final ContentRevisionJpaRepository revisions;

    /** Cohort community repository, to tell a missing cohort from a forbidden one. */
    private final CohortCommunityJpaRepository communities;

    /** Cohort authorization guard. */
    private final CohortAccessGuard accessGuard;

    /**
     * Constructs the service with its collaborators.
     *
     * @param pRevisions revision repository
     * @param pCommunities cohort community repository
     * @param pAccessGuard cohort authorization guard
     */
    public ContentRevisionService(final ContentRevisionJpaRepository pRevisions,
                                  final CohortCommunityJpaRepository pCommunities,
                                  final CohortAccessGuard pAccessGuard) {
        this.revisions = pRevisions;
        this.communities = pCommunities;
        this.accessGuard = pAccessGuard;
    }

    /**
     * Records the state a piece of content had before an edit.
     * @param cohortId cohort the content belongs to
     * @param targetType kind of edited content
     * @param targetId identifier of the edited content
     * @param editorUserId user who made the edit
     * @param previous title and body before the edit
     */
    public void record(final UUID cohortId, final ReportTargetType targetType, final UUID targetId,
                       final UUID editorUserId, final ContentVersion previous) {
        // It joins the transaction of the edit, so no revision survives a failed edit.
        final ContentRevisionEntity revision = new ContentRevisionEntity();
        revision.setId(UUID.randomUUID());
        revision.setCohortId(cohortId);
        revision.setTargetType(targetType.name());
        revision.setTargetId(targetId);
        revision.setPreviousTitle(previous.title());
        revision.setPreviousContent(previous.content());
        revision.setPreviousContentFormat(previous.contentFormat() == null ? "MARKDOWN" : previous.contentFormat());
        revision.setEditorUserId(editorUserId);
        revision.setEditedAt(Instant.now());
        revisions.save(revision);
    }

    /**
     * Lists one page of the revisions of a piece of content, newest first.
     *
     * @param cohortId cohort the content belongs to
     * @param request which content and the page
     * @param caller gateway identity
     * @return the page and the total number of revisions
     */
    public ContentRevisionPageResponse list(final UUID cohortId, final ContentRevisionListRequest request,
                                            final GatewayPrincipal caller) {
        if (communities.findByCohortId(cohortId).isEmpty()) {
            throw CommunityException.notFound("Comunidad no encontrada");
        }
        accessGuard.require(cohortId, caller, CohortPermission.VIEW_AUDIT);

        final Page<ContentRevisionEntity> page = revisions
                .findByCohortIdAndTargetTypeAndTargetIdOrderByEditedAtDescIdAsc(cohortId, request.targetType(),
                        request.targetId(), PageRequest.of(request.page(), request.size()));
        final List<ContentRevisionItemResponse> items = page.getContent().stream()
                .map(ContentRevisionItemResponse::from)
                .toList();
        return new ContentRevisionPageResponse(items, request.page(), request.size(), page.getTotalElements());
    }
}
