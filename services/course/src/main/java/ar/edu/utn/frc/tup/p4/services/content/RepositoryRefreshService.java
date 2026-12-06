package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Commits a resolved repository refresh after GitHub I/O. */
@Service
public class RepositoryRefreshService {

    /** Content persistence. */
    private final CourseContentRepository contents;

    /** Pins repositories and replaces their trees. */
    private final RepositorySnapshotService repositories;

    /** Tells the AI tutor about the refreshed material. */
    private final CourseMaterialEvents materialEvents;

    /**
     * @param contentRepository content persistence
     * @param repositorySnapshots pins repositories and replaces their trees
     * @param events tells the AI tutor about the refreshed material
     */
    public RepositoryRefreshService(CourseContentRepository contentRepository,
                                    RepositorySnapshotService repositorySnapshots,
                                    CourseMaterialEvents events) {
        this.contents = contentRepository;
        this.repositories = repositorySnapshots;
        this.materialEvents = events;
    }

    /**
     * Persists one refresh; the optimistic lock rejects concurrent refreshes.
     *
     * @param content detached version read before the remote resolution
     * @param latest resolved repository snapshot
     * @param actor user requesting the refresh
     * @return the saved content
     */
    @Transactional
    public CourseContent apply(CourseContent content, RepositorySnapshot latest, UUID actor) {
        RepositoryVersion previous = content.getRepository();
        boolean wasPublic = !previous.isPrivate();
        boolean isPublic = !latest.version().isPrivate();
        boolean commitChanged = !previous.commitSha().equalsIgnoreCase(latest.version().commitSha());
        boolean retryFailed = wasPublic && content.isIndexingFailed();
        if (wasPublic == isPublic && !commitChanged && !retryFailed) {
            return content;
        }
        // A new version replaces the old one in llm-service only when the old
        // version is retired first; otherwise the new document stays inactive.
        CourseMaterialRetired retirement = materialEvents.retirement(content, actor);
        if (wasPublic && !isPublic) {
            content.stopAnnouncing();
        } else if (!isPublic && content.isIndexingFailed()) {
            content.stopAnnouncing();
        }
        CourseContent saved = repositories.repin(content, latest, actor);
        if (!isPublic) {
            materialEvents.replaced(retirement, null);
            return saved;
        }
        // repin() only bumps the version for a new commit; the same commit needs
        // a new version too, or a late answer for the old one would be taken as current.
        if (!commitChanged) {
            saved.reannounce();
        } else {
            saved.announce();
        }
        CourseMaterialPublished publication = materialEvents.publication(saved);
        materialEvents.replaced(retirement, publication);
        return saved;
    }

    // Replaces the selection and announces the new version in one transaction,
    // so a failed announcement cannot leave a saved selection with no event.
    // A private repository is updated but never announced.
    /**
     * @param content content whose selection changes
     * @param snapshot the same commit with the newly selected tree
     * @param selection the new selection
     * @param actor user changing it
     * @return the saved content
     */
    @Transactional
    public CourseContent applySelection(CourseContent content, RepositorySnapshot snapshot,
                                        RepositorySelection selection, UUID actor) {
        if (content.getRepository() == null || content.getRepository().isPrivate()) {
            return repositories.reselect(content, snapshot, selection, actor);
        }
        // Saving the same selection would retire and reindex the material for
        // no reason; an unannounced or failed repository is still allowed to try again.
        if (content.isAnnounced() && !content.isIndexingFailed()
                && repositories.selectionOf(content.getId()).equals(selection)) {
            return content;
        }
        CourseMaterialRetired retirement = materialEvents.retirement(content, actor);
        CourseContent saved = repositories.reselect(content, snapshot, selection, actor);
        saved.reannounce();
        CourseMaterialPublished publication = materialEvents.publication(saved);
        materialEvents.replaced(retirement, publication);
        return saved;
    }
}
