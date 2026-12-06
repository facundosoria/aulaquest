package ar.edu.utn.frc.tup.p4.community.challenges.services;

import ar.edu.utn.frc.tup.p4.community.challenges.repositories.ChallengeReleaseJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClientPort;
import ar.edu.utn.frc.tup.p4.community.integration.roadmap.ChallengeWindow;
import ar.edu.utn.frc.tup.p4.community.integration.roadmap.RoadmapClient;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Decides and records when a challenge is released in a cohort (D18): the {@code until} of its
 * opening window (tpi-roadmap) has passed and tpi-engine-challenge reports no open attempts.
 *
 * <p>A release is final. Once the pair is in {@code challenge_releases}, neither service is queried
 * again, and nothing is written on the read path: completions that arrive after the release get their
 * notice from {@link ChallengeReleaseNotificationJob}. Until then the evaluation is cached per pair for a few minutes; call
 * {@link #invalidate(UUID, UUID)} to force a new one (for example from a challenge event).</p>
 *
 * <p>Fail-closed: any failure (timeout, 5xx, 403, 404, malformed answer, database error) means "not
 * released", is logged as a warning and never reaches the caller. Failures are not cached. Nothing
 * is ever released because of an error.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChallengeReleaseService {

    /** Logger of the service. */
    private static final Logger LOG = LoggerFactory.getLogger(ChallengeReleaseService.class);

    /** Engine client, the source of the open attempts. */
    private final ChallengeClientPort challengeClient;

    /** Roadmap client, the source of the opening window. */
    private final RoadmapClient roadmapClient;

    /** Persistence of the releases. */
    private final ChallengeReleaseJpaRepository repository;

    /** Cohort communities, the source of the organization that owns each cohort. */
    private final CohortCommunityJpaRepository cohortCommunities;

    /** Atomic release and outbox writer, invoked after remote checks. */
    private final ChallengeReleaseRecorder recorder;

    /** Clock used to compare {@code until} and to stamp the release. */
    private final Clock clock;

    /** Outcome of the evaluation by cohort and challenge. */
    private final Cache<ReleaseKey, Boolean> evaluations;

    /**
     * Production constructor, on the system clock.
     *
     * @param pChallengeClient Engine client
     * @param pRoadmapClient Roadmap client
     * @param pRepository releases repository
     * @param pCohortCommunities cohort communities repository
     * @param pRecorder local release and notice writer
     * @param cacheTtl how long an evaluation is reused
     */
    @Autowired
    public ChallengeReleaseService(final ChallengeClientPort pChallengeClient,
            final RoadmapClient pRoadmapClient,
            final ChallengeReleaseJpaRepository pRepository,
            final CohortCommunityJpaRepository pCohortCommunities,
            final ChallengeReleaseRecorder pRecorder,
            @Value("${app.challenges.release-cache-ttl:3m}") final Duration cacheTtl) {
        this(pChallengeClient, pRoadmapClient, pRepository, pCohortCommunities, pRecorder, Clock.systemUTC(), cacheTtl);
    }

    /**
     * Constructor with an explicit clock, for tests.
     *
     * @param pChallengeClient Engine client
     * @param pRoadmapClient Roadmap client
     * @param pRepository releases repository
     * @param pCohortCommunities cohort communities repository
     * @param pClock clock
     * @param pRecorder local release and notice writer
     * @param cacheTtl how long an evaluation is reused
     */
    public ChallengeReleaseService(final ChallengeClientPort pChallengeClient,
            final RoadmapClient pRoadmapClient,
            final ChallengeReleaseJpaRepository pRepository,
            final CohortCommunityJpaRepository pCohortCommunities,
            final ChallengeReleaseRecorder pRecorder,
            final Clock pClock,
            final Duration cacheTtl) {
        this.challengeClient = pChallengeClient;
        this.roadmapClient = pRoadmapClient;
        this.repository = pRepository;
        this.cohortCommunities = pCohortCommunities;
        this.recorder = pRecorder;
        this.clock = pClock;
        this.evaluations = Caffeine.newBuilder().expireAfterWrite(cacheTtl).build();
    }

    /**
     * Tells whether the challenge is released in the cohort, recording the release the first time
     * it holds. Never throws: an error answers {@code false}.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     * @return true when the challenge is released in the cohort
     */
    public boolean isReleased(final UUID cohortId, final UUID challengeId) {
        try {
            return Boolean.TRUE.equals(evaluateCached(cohortId, challengeId));
        } catch (final RuntimeException ex) {
            LOG.warn("Release of challenge {} in cohort {} could not be evaluated, treated as not released: {}",
                    challengeId, cohortId, ex.getMessage());
            return false;
        }
    }

    /**
     * Forgets only the cached release evaluation of a pair, without invalidating the Roadmap window cache.
     * Used when an attempt changes (completed, expired, aborted) where the window has not changed.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     */
    public void invalidateEvaluation(final UUID cohortId, final UUID challengeId) {
        evaluations.invalidate(new ReleaseKey(cohortId, challengeId));
    }

    /**
     * Forgets the cached evaluation (and the cached Roadmap window) of a pair, so that the next
     * {@link #isReleased(UUID, UUID)} queries again. A recorded release is not affected.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     */
    public void invalidate(final UUID cohortId, final UUID challengeId) {
        invalidateEvaluation(cohortId, challengeId);
        roadmapClient.invalidate(cohortId, challengeId);
    }

    /**
     * Evaluates the release of several challenges of a cohort, recording each one
     * that is due. A failure is isolated to its challenge so later releases are
     * still evaluated. Never throws.
     *
     * @param cohortId course cohort id
     * @param challengeIds challenges to evaluate
     * @return true when every challenge was evaluated successfully, false when any evaluation failed
     */
    public boolean evaluateAll(final UUID cohortId, final Collection<UUID> challengeIds) {
        boolean completed = true;
        for (final UUID challengeId : challengeIds) {
            try {
                evaluateCached(cohortId, challengeId);
            } catch (final RuntimeException ex) {
                completed = false;
                LOG.warn("Release of challenge {} in cohort {} could not be evaluated: {}",
                        challengeId, cohortId, ex.getMessage());
            }
        }
        return completed;
    }

    /**
     * The {@code until} of the opening window of the challenge in the cohort.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     * @return the instant, or empty when it is null, unknown or Roadmap fails
     */
    public Optional<Instant> windowUntil(final UUID cohortId, final UUID challengeId) {
        try {
            return roadmapClient.findWindow(cohortId, challengeId, organizationOf(cohortId))
                    .map(ChallengeWindow::until)
                    .map(OffsetDateTime::toInstant);
        } catch (final RuntimeException ex) {
            LOG.warn("Window of challenge {} in cohort {} is unknown: {}", challengeId, cohortId, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * The {@code unlocks_at} the UI shows for a locked resolution: the window {@code until} while it
     * is still in the future. It is an estimate, because the release also needs no open attempts.
     * It does not check whether the pair is already released; ask only for locked resolutions.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     * @return the instant, or empty when there is no future {@code until}
     */
    public Optional<Instant> unlocksAt(final UUID cohortId, final UUID challengeId) {
        final Instant now = clock.instant();
        return windowUntil(cohortId, challengeId).filter(until -> until.isAfter(now));
    }

    private Boolean evaluateCached(final UUID cohortId, final UUID challengeId) {
        return evaluations.get(new ReleaseKey(cohortId, challengeId),
                key -> evaluate(key.cohortId(), key.challengeId()));
    }

    private boolean evaluate(final UUID cohortId, final UUID challengeId) {
        // Read path only: late completions are recovered by ChallengeReleaseNotificationJob, never from here.
        if (repository.existsByCohortIdAndChallengeId(cohortId, challengeId)) {
            return true;
        }
        final Instant now = clock.instant();
        final UUID organizationId = organizationOf(cohortId);
        final Optional<Instant> until = roadmapClient.findWindow(cohortId, challengeId, organizationId)
                .map(ChallengeWindow::until)
                .map(OffsetDateTime::toInstant);
        if (until.isEmpty() || until.get().isAfter(now)) {
            return false;
        }
        if (challengeClient.openAttemptCount(organizationId, cohortId, challengeId) != 0) {
            return false;
        }
        recorder.record(cohortId, challengeId, now);
        return true;
    }

    // The owner comes from the persisted community, never from the request; an unknown owner fails closed.
    private UUID organizationOf(final UUID cohortId) {
        return cohortCommunities.findByCohortId(cohortId)
                .map(CohortCommunityEntity::getOrganizationId)
                .orElseThrow(() -> new IllegalStateException("Cohort " + cohortId + " has no community"));
    }

    /**
     * Cache key of an evaluation.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     */
    private record ReleaseKey(UUID cohortId, UUID challengeId) {
    }
}
