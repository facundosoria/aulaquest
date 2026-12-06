package ar.edu.utn.frc.tup.p4.community.agentnotes.services;

import ar.edu.utn.frc.tup.p4.community.agentnotes.repositories.PostAgentNoteJpaRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves to {@code FAILED} the agent notes that are still {@code PENDING} after the timeout,
 * because llm-service is down or its answer was lost (D19). Without it the thread would show
 * the note as pending forever and the unique pending index would keep the message from calling
 * the agent again. A single UPDATE is safe with several replicas, and an answer that arrives
 * later is ignored like any answer for a completed note.
 */
@Component
@ConditionalOnProperty(name = "app.agent-notes.expiration.enabled", havingValue = "true", matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class AgentNoteExpirationJob {

    /** Logger of the job. */
    private static final Logger LOG = LoggerFactory.getLogger(AgentNoteExpirationJob.class);

    /** Agent note repository. */
    private final PostAgentNoteJpaRepository notes;

    /** Clock used to decide which notes waited too long. */
    private final Clock clock;

    /** How long a note may stay pending. */
    private final Duration timeout;

    /**
     * Constructs the job with the system clock.
     *
     * @param pNotes agent note repository
     * @param pTimeout how long a note may stay pending
     */
    @Autowired
    public AgentNoteExpirationJob(final PostAgentNoteJpaRepository pNotes,
                                  @Value("${app.agent-notes.pending-timeout:10m}") final Duration pTimeout) {
        this(pNotes, Clock.systemUTC(), pTimeout);
    }

    /**
     * Constructor with an explicit clock, for tests.
     *
     * @param pNotes agent note repository
     * @param pClock clock
     * @param pTimeout how long a note may stay pending
     */
    public AgentNoteExpirationJob(final PostAgentNoteJpaRepository pNotes, final Clock pClock,
                                  final Duration pTimeout) {
        this.notes = pNotes;
        this.clock = pClock;
        this.timeout = pTimeout;
    }

    /**
     * Fails every note that has been pending for longer than the timeout.
     */
    @Scheduled(fixedDelayString = "${app.agent-notes.expiration.fixed-delay:60000}")
    @Transactional
    public void expirePending() {
        final Instant now = Instant.now(clock);
        final int expired = notes.failPendingCreatedBefore(now.minus(timeout), now);
        if (expired > 0) {
            LOG.warn("{} agent notes got no answer from llm-service within {} and were marked FAILED",
                    expired, timeout);
        }
    }
}
