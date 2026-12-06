package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialRetired;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Transactional persistence boundary for the GitHub repair scheduler. */
@Service
public class GithubLinkRepairService {

    /** Failed attempts accepted before a row is left out of the repair batch. */
    public static final int MAX_REPAIR_ATTEMPTS = 3;

    /** Records the progress and the give-up of the repair job. */
    private static final Logger LOG = LoggerFactory.getLogger(GithubLinkRepairService.class);

    /** Content persistence. */
    private final CourseContentRepository contents;

    /** Pins repositories and saves their trees. */
    private final RepositorySnapshotService repositories;

    /** Tells the AI tutor about the repaired material. */
    private final CourseMaterialEvents materialEvents;

    /**
     * @param contentRepository content persistence
     * @param repositorySnapshots pins repositories and saves their trees
     * @param events tells the AI tutor about the repaired material
     */
    public GithubLinkRepairService(CourseContentRepository contentRepository,
                                   RepositorySnapshotService repositorySnapshots,
                                   CourseMaterialEvents events) {
        this.contents = contentRepository;
        this.repositories = repositorySnapshots;
        this.materialEvents = events;
    }

    /**
     * Converts one historical LINK and announces it after the transaction commits.
     * A previously announced link is retired first, so llm-service does not keep
     * the old version active while the repository waits for activation.
     *
     * @param contentId historical content identifier
     * @param snapshot resolved repository version and its tree
     */
    @Transactional
    public void convert(UUID contentId, RepositorySnapshot snapshot) {
        CourseContent content = requireContent(contentId);
        UUID actor = requireActor(content);
        CourseMaterialRetired retirement = materialEvents.retirement(content, actor);
        content.adoptRepository(snapshot.version(), actor);
        content.markGithubRepairAttempted();
        CourseContent saved = repositories.save(content, snapshot.entries(), RepositorySelection.all());
        CourseMaterialPublished publication = materialEvents.publication(saved);
        materialEvents.replaced(retirement, publication);
    }

    /**
     * Marks a link that is not a whole repository as handled, so it is not
     * retried forever: a {@code /blob/} or issue URL can never become a repo.
     * If it was announced, it is retired: llm-service cannot index that page.
     *
     * @param contentId historical content identifier
     */
    @Transactional
    public void markHandled(UUID contentId) {
        CourseContent content = requireContent(contentId);
        CourseMaterialRetired retirement = materialEvents.retirement(content, content.getCreatedUser());
        content.stopAnnouncing();
        content.markGithubRepairAttempted();
        contents.save(content);
        materialEvents.replaced(retirement, null);
        LOG.info("GitHub repair skipped content {}: it does not point to a repository", contentId);
    }

    /**
     * Republishes a historical repository that was previously sent as a LINK event.
     * The old version is retired first, for the same reason as a conversion. A
     * private repository is retired instead, since llm-service cannot read it.
     *
     * @param contentId historical content identifier
     */
    @Transactional
    public void republishPending(UUID contentId) {
        CourseContent content = requireContent(contentId);
        UUID actor = requireActor(content);
        CourseMaterialRetired retirement = materialEvents.retirement(content, actor);
        if (content.getRepository() == null || content.getRepository().isPrivate()) {
            content.stopAnnouncing();
            content.markGithubRepairAttempted();
            contents.save(content);
            materialEvents.replaced(retirement, null);
            LOG.info("Retired private stranded repository {}", contentId);
            return;
        }
        content.reannounce();
        content.markGithubRepairAttempted();
        CourseContent saved = contents.save(content);
        CourseMaterialPublished publication = materialEvents.publication(saved);
        materialEvents.replaced(retirement, publication);
    }

    /**
     * Marks a historical row as reviewed without changing what it publishes.
     * A URL the job cannot resolve on its own is left active for a person.
     *
     * @param contentId historical content identifier
     */
    @Transactional
    public void markNeedsReview(UUID contentId) {
        CourseContent content = requireContent(contentId);
        content.markGithubRepairAttempted();
        contents.save(content);
        LOG.warn("GitHub repair left content {} for manual review", contentId);
    }

    /**
     * Records one failed attempt. The row is left out once it reaches the limit,
     * so an unrecoverable candidate cannot monopolise every batch.
     *
     * @param contentId historical content identifier
     * @param failure why the repair failed
     */
    @Transactional
    public void recordFailure(UUID contentId, RuntimeException failure) {
        contents.findById(contentId).ifPresent(content -> {
            content.registerGithubRepairAttempt();
            if (content.getGithubRepairAttempts() >= MAX_REPAIR_ATTEMPTS) {
                content.markGithubRepairAttempted();
                LOG.error("GitHub repair gave up on content {} after {} attempts: {}",
                        contentId, content.getGithubRepairAttempts(), failure.getMessage());
            } else {
                LOG.warn("GitHub repair failed for content {} on attempt {}: {}",
                        contentId, content.getGithubRepairAttempts(), failure.getMessage());
            }
            contents.save(content);
        });
    }

    private CourseContent requireContent(UUID contentId) {
        return contents.findById(contentId)
                .orElseThrow(() -> new IllegalStateException("Historical content no longer exists: " + contentId));
    }

    private static UUID requireActor(CourseContent content) {
        if (content.getCreatedUser() == null) {
            throw new IllegalStateException("Historical GitHub content has no created_user.");
        }
        return content.getCreatedUser();
    }
}
