package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsumedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.IssuedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SignatureChallengePort;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL adapter of {@link SignatureChallengePort} (S3-HU16, CON-209): the device proof
 * challenges live in {@code assessment_signature_challenges} (V51), so a challenge issued by one
 * replica can be consumed by any other. Consume-once is a single {@code DELETE ... RETURNING}: of two
 * parallel consumptions, on the same instance or on two, exactly one gets the row.
 *
 * <p>Issue and consume each commit in a transaction of their own, like the in-memory store acts at
 * once: a challenge is consumed for good even when the request that consumed it fails later. Expired
 * rows are deleted on a schedule, so the table only holds challenges still in their time to live.
 */
@Component
@ConditionalOnExpression(SharedSessionState.ENABLED)
@SuppressWarnings("PMD.CommentSize")
public class JdbcSignatureChallengeStore implements SignatureChallengePort {

    /** Stores a challenge just issued. */
    private static final String INSERT = "INSERT INTO assessment_signature_challenges "
            + "(challenge_id, session_id, attempt_id, challenge, expires_at) VALUES (?, ?, ?, ?, ?)";

    /** Takes a challenge out, whatever its expiry, and gives back what it was bound to. */
    private static final String DELETE_RETURNING = "DELETE FROM assessment_signature_challenges WHERE challenge_id = ? "
            + "RETURNING challenge_id, session_id, attempt_id, challenge, expires_at";

    /** Forgets the challenges that can no longer be consumed. */
    private static final String DELETE_EXPIRED = "DELETE FROM assessment_signature_challenges WHERE expires_at <= ?";

    /** Access to the shared tables. */
    private final JdbcTemplate jdbcTemplate;

    /** A transaction of its own per write, committed whatever the caller does next. */
    private final TransactionTemplate transactions;

    /** Clock of the scheduled clean-up. */
    private final Clock clock;

    /**
     * Creates the store.
     * @param jdbc access to the shared tables
     * @param transactionManager transactions of the application datasource
     * @param timeSource clock of the scheduled clean-up
     */
    public JdbcSignatureChallengeStore(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
            Clock timeSource) {
        this.jdbcTemplate = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = timeSource;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public IssuedSignatureChallenge issue(String sessionId, String attemptId, Instant now, Duration ttl) {
        String challengeId = UUID.randomUUID().toString();
        String challenge = SignatureChallengeValues.newValue();
        Instant expiresAt = now.plus(ttl);
        transactions.executeWithoutResult(status -> jdbcTemplate.update(INSERT, challengeId, sessionId,
                attemptId, challenge, Timestamp.from(expiresAt)));
        return new IssuedSignatureChallenge(challengeId, challenge, expiresAt);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<ConsumedSignatureChallenge> consume(String challengeId, Instant now) {
        if (challengeId == null || challengeId.isBlank()) {
            return Optional.empty();
        }
        List<ConsumedSignatureChallenge> removed = transactions.execute(status -> jdbcTemplate.query(DELETE_RETURNING,
                (row, index) -> new ConsumedSignatureChallenge(row.getString("challenge_id"),
                        row.getString("session_id"), row.getString("attempt_id"), row.getString("challenge"),
                        row.getTimestamp("expires_at").toInstant()),
                challengeId));
        if (removed == null || removed.isEmpty()) {
            return Optional.empty();
        }
        ConsumedSignatureChallenge consumed = removed.get(0);
        return now.isBefore(consumed.expiresAt()) ? Optional.of(consumed) : Optional.empty();
    }

    /**
     * Deletes the challenges whose time to live is over. Every replica runs it; the delete is
     * idempotent, so running it twice at once does no harm.
     * @return how many challenges were deleted
     */
    @Scheduled(fixedDelayString = "${app.assessment.git.challenge-ttl:PT60S}")
    public int deleteExpired() {
        Integer deleted = transactions.execute(status -> jdbcTemplate.update(DELETE_EXPIRED,
                Timestamp.from(clock.instant())));
        return deleted == null ? 0 : deleted;
    }
}
