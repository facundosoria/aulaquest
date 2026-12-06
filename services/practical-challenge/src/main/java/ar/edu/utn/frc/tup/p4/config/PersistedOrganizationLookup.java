package ar.edu.utn.frc.tup.p4.config;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the organization that owns an attempt, a challenge or a cohort from
 * the persisted rows. Outgoing service-token calls take the tenant selector
 * from here, never from the request, a default or a body, so scheduled work
 * and replays send the same owner as an interactive call.
 */
@Component
public class PersistedOrganizationLookup {

    /** Owner stamped on an attempt. */
    private static final String ATTEMPT_SQL = "SELECT organization_id FROM attempts WHERE attempt_id = ?";

    /** Owner stamped on a challenge. */
    private static final String CHALLENGE_SQL =
            "SELECT organization_id FROM practical_challenges WHERE practical_challenge_id = ?";

    /** Distinct owners stamped on the challenges of a cohort. */
    private static final String COHORT_CHALLENGE_SQL =
            "SELECT DISTINCT organization_id FROM practical_challenges WHERE course_cohort_id = ?";

    /** Distinct owners stamped on the attempts of a cohort. */
    private static final String COHORT_ATTEMPT_SQL =
            "SELECT DISTINCT organization_id FROM attempts WHERE course_cohort_id = ?";

    /** Local database access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the lookup.
     * @param jdbcTemplate local database access
     */
    public PersistedOrganizationLookup(JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbcTemplate;
    }

    /**
     * Finds the owner of an attempt.
     * @param attemptId persisted attempt id
     * @return the owner, or empty when the attempt or its owner is absent
     */
    public Optional<UUID> ofAttempt(String attemptId) {
        return find(ATTEMPT_SQL, attemptId);
    }

    /**
     * Finds the owner of an attempt that must agree with its challenge.
     * @param attemptId persisted attempt id
     * @param challengeId persisted challenge id
     * @return the shared owner, or empty when either is absent or they differ
     */
    public Optional<UUID> ofAttemptInChallenge(String attemptId, String challengeId) {
        Optional<UUID> attemptOwner = ofAttempt(attemptId);
        return attemptOwner.filter(owner -> ofChallenge(challengeId).filter(owner::equals).isPresent());
    }

    /**
     * Finds the owner of a challenge.
     * @param challengeId persisted challenge id
     * @return the owner, or empty when the challenge or its owner is absent
     */
    public Optional<UUID> ofChallenge(String challengeId) {
        return find(CHALLENGE_SQL, challengeId);
    }

    /**
     * Finds the single owner of a cohort from its persisted challenges, then attempts.
     * @param courseCohortId persisted cohort id
     * @return the owner, or empty when the cohort is unknown or its rows disagree
     */
    public Optional<UUID> ofCohort(String courseCohortId) {
        if (courseCohortId == null || courseCohortId.isBlank()) {
            return Optional.empty();
        }
        List<UUID> owners = jdbc.queryForList(COHORT_CHALLENGE_SQL, UUID.class, courseCohortId);
        if (owners.isEmpty()) {
            owners = jdbc.queryForList(COHORT_ATTEMPT_SQL, UUID.class, courseCohortId);
        }
        return owners.size() == 1 ? Optional.ofNullable(owners.get(0)) : Optional.empty();
    }

    private Optional<UUID> find(String sql, String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        List<UUID> owners = jdbc.queryForList(sql, UUID.class, id);
        return owners.size() == 1 ? Optional.ofNullable(owners.get(0)) : Optional.empty();
    }
}
