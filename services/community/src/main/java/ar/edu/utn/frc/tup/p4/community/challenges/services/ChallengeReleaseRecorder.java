package ar.edu.utn.frc.tup.p4.community.challenges.services;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records a global D18 release and its notices in the same local transaction. */
@Service
public class ChallengeReleaseRecorder {

    /** Local, organization-scoped recipients and public resolution lookup. */
    private final JdbcTemplate jdbc;
    /** Transactional notice publisher. */
    private final CommunityActivityPublisher publisher;

    /**
     * Creates the local release writer.
     * @param pJdbc local database
     * @param pPublisher transactional notices
     */
    public ChallengeReleaseRecorder(final JdbcTemplate pJdbc, final CommunityActivityPublisher pPublisher) {
        this.jdbc = pJdbc;
        this.publisher = pPublisher;
    }

    /**
     * Records a global release once and notifies its completed students.
     * @param cohortId cohort whose resolutions become visible
     * @param challengeId challenge released for the entire cohort
     * @param releasedAt release time
     */
    @Transactional
    public void record(final UUID cohortId, final UUID challengeId, final Instant releasedAt) {
        // One statement: only a row inserted now is announceable. A pre-existing
        // row (recorded before the notices, or by a concurrent run) is untouched.
        jdbc.update("INSERT INTO challenge_releases (cohort_id, challenge_id, released_at, notifications_enabled) "
                + "VALUES (?, ?, ?, TRUE) ON CONFLICT DO NOTHING", cohortId, challengeId, Timestamp.from(releasedAt));
        reconcile(cohortId, challengeId);
    }

    /**
     * Delivers missing notices for a release without announcing historical releases.
     * @param cohortId released cohort
     * @param challengeId released challenge
     * @return number of new notices
     */
    @Transactional
    public int reconcile(final UUID cohortId, final UUID challengeId) {
        return announce(" AND r.cohort_id = ? AND r.challenge_id = ? ", cohortId, challengeId);
    }

    /**
     * Recovers completions received after a release or archive.
     * @return number of new notices
     */
    @Transactional
    public int reconcile() {
        jdbc.update("""
                INSERT INTO challenge_releases (cohort_id, challenge_id, released_at, notifications_enabled)
                SELECT DISTINCT c.cohort_id, cc.challenge_id, c.resolution_notifications_since, TRUE
                FROM cohort_communities c JOIN challenge_closures cc
                  ON cc.cohort_id = c.cohort_id AND cc.organization_id = c.organization_id
                WHERE c.status = 'READ_ONLY' AND c.resolution_notifications_since IS NOT NULL
                  AND cc.source_event_type = 'CHALLENGE_COMPLETED'
                ORDER BY c.cohort_id, cc.challenge_id
                ON CONFLICT DO NOTHING
                """);
        return announce("");
    }

    private int announce(final String scope, final Object... arguments) {
        final List<Delivery> due = jdbc.query("""
                INSERT INTO challenge_release_deliveries
                    (organization_id, cohort_id, challenge_id, recipient_user_id)
                SELECT DISTINCT c.organization_id, r.cohort_id, r.challenge_id, cc.user_id
                FROM challenge_releases r JOIN cohort_communities c ON c.cohort_id = r.cohort_id
                JOIN challenge_closures cc ON cc.cohort_id = r.cohort_id AND cc.challenge_id = r.challenge_id
                  AND cc.organization_id = c.organization_id
                WHERE r.notifications_enabled AND cc.source_event_type = 'CHALLENGE_COMPLETED'
                  AND NOT EXISTS (SELECT 1 FROM challenge_release_deliveries d
                    WHERE d.organization_id = c.organization_id AND d.cohort_id = r.cohort_id
                      AND d.challenge_id = r.challenge_id AND d.recipient_user_id = cc.user_id)
                """ + scope + """
                ORDER BY c.organization_id, r.cohort_id, r.challenge_id, cc.user_id
                ON CONFLICT DO NOTHING RETURNING cohort_id, challenge_id, recipient_user_id
                """, (rs, row) -> new Delivery(rs.getObject("cohort_id", UUID.class),
                        rs.getObject("challenge_id", UUID.class), rs.getObject("recipient_user_id", UUID.class)), arguments);
        // The destination depends only on (cohort, challenge): look it up once
        // per pair, not per recipient. Optional keeps "none" cacheable, because
        // computeIfAbsent never stores a null.
        final Map<ReleaseKey, Optional<UUID>> resolutions = new HashMap<>();
        due.forEach(delivery -> publisher.resolutionsReleased(delivery.cohortId(), delivery.challengeId(),
                delivery.recipientId(), resolutions.computeIfAbsent(
                        new ReleaseKey(delivery.cohortId(), delivery.challengeId()),
                        key -> Optional.ofNullable(publicResolution(key.cohortId(), key.challengeId()))).orElse(null)));
        return due.size();
    }

    private UUID publicResolution(final UUID cohortId, final UUID challengeId) {
        final List<UUID> posts = jdbc.queryForList("""
                SELECT id FROM posts WHERE cohort_id = ? AND challenge_id = ?
                  AND post_type = 'CHALLENGE_RESOLUTION' AND NOT is_deleted AND status <> 'HIDDEN'
                ORDER BY created_at, id LIMIT 1
                """, UUID.class, cohortId, challengeId);
        return posts.isEmpty() ? null : posts.getFirst();
    }

    /**
     * Identifies a released challenge inside one announcement batch.
     * @param cohortId cohort
     * @param challengeId challenge
     */
    private record ReleaseKey(UUID cohortId, UUID challengeId) { }

    /**
     * A claimed recipient for one globally released challenge.
     * @param cohortId cohort
     * @param challengeId challenge
     * @param recipientId completed student
     */
    private record Delivery(UUID cohortId, UUID challengeId, UUID recipientId) { }

    /**
     * Records the releases enabled by archiving a cohort, without remote checks.
     * @param cohortId archived cohort
     * @param releasedAt archive time
     */
    @Transactional
    public void archive(final UUID cohortId, final Instant releasedAt) {
        jdbc.update("UPDATE cohort_communities SET resolution_notifications_since = COALESCE(resolution_notifications_since, ?) "
                + "WHERE cohort_id = ?", Timestamp.from(releasedAt), cohortId);
        final List<UUID> challenges = jdbc.queryForList("""
                SELECT DISTINCT cc.challenge_id FROM challenge_closures cc
                JOIN cohort_communities c ON c.cohort_id = cc.cohort_id
                  AND c.organization_id = cc.organization_id
                WHERE cc.cohort_id = ? AND cc.source_event_type = 'CHALLENGE_COMPLETED'
                ORDER BY cc.challenge_id
                """, UUID.class, cohortId);
        challenges.forEach(challenge -> record(cohortId, challenge, releasedAt));
    }
}
