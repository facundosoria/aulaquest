package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.services.content.GitHubHosts;
import ar.edu.utn.frc.tup.p4.services.content.GithubLinkRepairService;
import ar.edu.utn.frc.tup.p4.services.content.RepositorySelection;
import ar.edu.utn.frc.tup.p4.services.content.RepositorySnapshot;
import ar.edu.utn.frc.tup.p4.services.content.RepositorySnapshotService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

/** Repairs historical GitHub material in bounded batches while explicitly enabled. */
@Component
@ConditionalOnProperty(name = "app.repair.github-links.enabled", havingValue = "true")
public class GithubLinkRepairJob {

    /**
     * Rows processed per category and real run. Three GitHub reads per candidate
     * stay within half the anonymous hourly quota.
     */
    private static final int BATCH_SIZE = 10;

    /** Candidate rows read per page while a dry run only reports them. */
    private static final int DRY_RUN_PAGE_SIZE = 100;

    /** Index of the "tree" segment in /owner/repo/tree/ref. */
    private static final int TREE_SEGMENT_INDEX = 3;

    /** First segment after the ref; a path needs more segments. */
    private static final int PATH_START_SEGMENT = 5;

    /** Records the outcome of each run without stopping the rest of the batch. */
    private static final Logger LOG = LoggerFactory.getLogger(GithubLinkRepairJob.class);

    /** Content persistence. */
    private final CourseContentRepository contents;

    /** Resolves historical GitHub addresses. */
    private final RepositorySnapshotService repositories;

    /** Transactional persistence of the repairs. */
    private final GithubLinkRepairService repairService;

    /** Whether the job only reports what it would do. */
    private final boolean dryRun;

    /** Explicit historical cutoff; required to avoid touching new content. */
    private final String configuredCreatedBefore;

    /**
     * @param contentRepository content persistence
     * @param repositorySnapshots resolves historical GitHub addresses
     * @param repairTransactions transactional persistence of the repairs
     * @param repairDryRun whether the job only reports what it would do
     * @param repairCreatedBefore explicit historical cutoff
     */
    public GithubLinkRepairJob(CourseContentRepository contentRepository,
                               RepositorySnapshotService repositorySnapshots,
                               GithubLinkRepairService repairTransactions,
                               @Value("${app.repair.github-links.dry-run:true}") boolean repairDryRun,
                               @Value("${app.repair.github-links.created-before:}") String repairCreatedBefore) {
        this.contents = contentRepository;
        this.repositories = repositorySnapshots;
        this.repairService = repairTransactions;
        this.dryRun = repairDryRun;
        this.configuredCreatedBefore = repairCreatedBefore;
    }

    /**
     * Processes a bounded batch per real execution. A dry run lists every
     * candidate without calling GitHub, so the report covers the whole backlog.
     */
    @Scheduled(cron = "${app.repair.github-links.cron:0 0 3 * * *}")
    public void repair() {
        LocalDateTime cutoff = cutoff();
        if (cutoff == null) {
            LOG.warn("GitHub repair is enabled without a valid app.repair.github-links.created-before; "
                    + "no rows were processed");
            return;
        }
        // Repositories first: a converted link is already marked,
        // so it cannot be announced twice.
        Outcome strandedRepositories = dryRun
                ? republishRepositoriesDryRun(cutoff)
                : republishRepositories(contents.findRepositoriesForRepair(
                        cutoff, GithubLinkRepairService.MAX_REPAIR_ATTEMPTS, PageRequest.of(0, BATCH_SIZE)));
        Outcome links = dryRun
                ? repairLinksDryRun(cutoff)
                : repairLinks(contents.findGithubLinksForRepair(
                        cutoff, GithubLinkRepairService.MAX_REPAIR_ATTEMPTS, PageRequest.of(0, BATCH_SIZE)));
        LOG.info("GitHub repair finished: links={}, strandedRepositories={}, dryRun={}",
                links, strandedRepositories, dryRun);
    }

    private Outcome republishRepositoriesDryRun(LocalDateTime cutoff) {
        Outcome outcome = new Outcome();
        int page = 0;
        while (true) {
            List<CourseContent> candidates = contents.findRepositoriesForRepair(cutoff,
                    GithubLinkRepairService.MAX_REPAIR_ATTEMPTS, PageRequest.of(page, DRY_RUN_PAGE_SIZE));
            outcome.add(republishRepositories(candidates));
            if (candidates.size() < DRY_RUN_PAGE_SIZE) {
                return outcome;
            }
            page++;
        }
    }

    private Outcome repairLinksDryRun(LocalDateTime cutoff) {
        Outcome outcome = new Outcome();
        int page = 0;
        while (true) {
            List<CourseContent> candidates = contents.findGithubLinksForRepair(cutoff,
                    GithubLinkRepairService.MAX_REPAIR_ATTEMPTS, PageRequest.of(page, DRY_RUN_PAGE_SIZE));
            outcome.add(repairLinks(candidates));
            if (candidates.size() < DRY_RUN_PAGE_SIZE) {
                return outcome;
            }
            page++;
        }
    }

    private Outcome repairLinks(List<CourseContent> candidates) {
        Outcome outcome = new Outcome();
        for (CourseContent content : candidates) {
            // A /blob/ or issue URL is not a repository: retrying it can never work.
            if (!GitHubHosts.isRepository(content.getExternalUrl())) {
                outcome.skipped++;
                LOG.info("Skipping GitHub LINK {}: it does not point to a repository", content.getId());
                if (!dryRun) {
                    markHandled(content.getId());
                }
                continue;
            }
            if (dryRun) {
                outcome.processed++;
                LOG.info("Would convert GitHub LINK {}", content.getId());
                continue;
            }
            try {
                RepositorySnapshot snapshot = repositories.resolve(content.getExternalUrl(), null,
                        RepositorySelection.all());
                repairService.convert(content.getId(), snapshot);
                outcome.processed++;
            } catch (RuntimeException failure) {
                handleLinkFailure(content, failure, outcome);
            }
        }
        return outcome;
    }

    private void handleLinkFailure(CourseContent content, RuntimeException failure, Outcome outcome) {
        if (!isPermanent(failure)) {
            outcome.failed++;
            LOG.warn("Could not repair GitHub LINK {}", content.getId(), failure);
            recordFailure(content.getId(), failure);
            return;
        }
        outcome.skipped++;
        if (hasPathAfterRef(content.getExternalUrl())) {
            // A folder URL can be a valid material the job cannot convert on
            // its own: leave it active for a person.
            LOG.warn("GitHub LINK {} has a path after its ref and needs review",
                    content.getId(), failure);
            markNeedsReview(content.getId());
            return;
        }
        // A deleted repository or a branch that no longer exists cannot be
        // repaired by retrying: retire it.
        LOG.warn("GitHub LINK {} cannot be repaired and will not be retried",
                content.getId(), failure);
        markHandled(content.getId());
    }

    private Outcome republishRepositories(List<CourseContent> candidates) {
        Outcome outcome = new Outcome();
        for (CourseContent content : candidates) {
            try {
                if (dryRun) {
                    if (content.getRepository() == null) {
                        LOG.info("Would retire GitHub repository {} with no resolved version", content.getId());
                    } else if (content.getRepository().isPrivate()) {
                        LOG.info("Would retire private GitHub repository {}", content.getId());
                    } else {
                        LOG.info("Would republish pending GitHub repository {}", content.getId());
                    }
                } else {
                    repairService.republishPending(content.getId());
                }
                outcome.processed++;
            } catch (RuntimeException failure) {
                outcome.failed++;
                LOG.warn("Could not republish GitHub repository {}", content.getId(), failure);
                recordFailure(content.getId(), failure);
            }
        }
        return outcome;
    }

    private void recordFailure(UUID contentId, RuntimeException failure) {
        if (dryRun) {
            return;
        }
        try {
            repairService.recordFailure(contentId, failure);
        } catch (RuntimeException persistenceFailure) {
            LOG.error("Could not record the repair failure of content {}", contentId, persistenceFailure);
        }
    }

    /**
     * Tells a GitHub answer that no retry can repair (deleted repository, gone
     * ref) apart from a transient one (rate limit, GitHub down).
     *
     * @param failure what resolving the historical link threw
     * @return true when the row must be retired instead of retried
     */
    private static boolean isPermanent(RuntimeException failure) {
        if (!(failure instanceof CourseException courseFailure)) {
            return false;
        }
        return switch (courseFailure.getCode()) {
            case COURSE_REPOSITORY_NOT_FOUND, COURSE_REPOSITORY_REF_NOT_FOUND, COURSE_REPOSITORY_URL_INVALID -> true;
            default -> false;
        };
    }

    private void markHandled(UUID contentId) {
        try {
            repairService.markHandled(contentId);
        } catch (RuntimeException persistenceFailure) {
            LOG.error("Could not mark content {} as handled", contentId, persistenceFailure);
        }
    }

    private void markNeedsReview(UUID contentId) {
        try {
            repairService.markNeedsReview(contentId);
        } catch (RuntimeException persistenceFailure) {
            LOG.error("Could not mark content {} for review", contentId, persistenceFailure);
        }
    }

    // /owner/repo/tree/<ref>/<path> is not a ref the job can resolve blindly.
    private static boolean hasPathAfterRef(String rawUrl) {
        if (rawUrl == null) {
            return false;
        }
        try {
            String path = new URI(rawUrl).getPath();
            if (path == null) {
                return false;
            }
            String[] segments = path.split("/", -1);
            return segments.length > PATH_START_SEGMENT
                    && "tree".equals(segments[TREE_SEGMENT_INDEX]);
        } catch (URISyntaxException invalid) {
            return false;
        }
    }

    private LocalDateTime cutoff() {
        if (configuredCreatedBefore == null || configuredCreatedBefore.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(configuredCreatedBefore);
        } catch (DateTimeParseException invalid) {
            LOG.error("Invalid app.repair.github-links.created-before value: {}", configuredCreatedBefore);
            return null;
        }
    }

    /** Counters of one repair pass. */
    private static final class Outcome {

        /** Candidates handled without an exception. */
        private int processed;

        /** Candidates that threw. */
        private int failed;

        /** Candidates that are not repositories and were marked as handled. */
        private int skipped;

        private void add(Outcome other) {
            processed += other.processed;
            failed += other.failed;
            skipped += other.skipped;
        }

        @Override
        public String toString() {
            return "processed=" + processed + ", failed=" + failed + ", skipped=" + skipped;
        }
    }
}
