package ar.edu.utn.frc.tup.p4.community.agentnotes.repositories;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Custom agent note operations on transactional JDBC.
 */
@Repository
public class PostAgentNoteRepositoryCustomImpl implements PostAgentNoteRepositoryCustom {

    /** Transaction-bound PostgreSQL access. */
    private final JdbcTemplate jdbc;

    /** Persistence context of the transaction, flushed before the insert. */
    private final EntityManager entityManager;

    /**
     * Constructs the custom repository implementation.
     *
     * @param template JDBC template
     * @param pEntityManager persistence context of the transaction
     */
    public PostAgentNoteRepositoryCustomImpl(final JdbcTemplate template, final EntityManager pEntityManager) {
        this.jdbc = template;
        this.entityManager = pEntityManager;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean insertPendingIfAbsent(final PostAgentNoteEntity note) {
        // The message that mentioned may still be only in the persistence context, and the
        // note's foreign keys need its row.
        entityManager.flush();
        final int inserted = jdbc.update(
                "INSERT INTO post_agent_notes (id, cohort_id, post_id, answer_id, comment_id, trigger_type, "
                        + "trigger_id, requested_by_user_id, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (trigger_id) WHERE status = 'PENDING' DO NOTHING",
                note.getId(), note.getCohortId(), note.getPostId(), note.getAnswerId(), note.getCommentId(),
                note.getTriggerType(), note.getTriggerId(), note.getRequestedByUserId(), note.getStatus(),
                OffsetDateTime.ofInstant(note.getCreatedAt(), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(note.getUpdatedAt(), ZoneOffset.UTC));
        return inserted > 0;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean insertRateLimitedIfAbsent(final PostAgentNoteEntity note) {
        entityManager.flush();
        final int inserted = jdbc.update(
                "INSERT INTO post_agent_notes (id, cohort_id, post_id, answer_id, comment_id, trigger_type, "
                        + "trigger_id, requested_by_user_id, status, is_rate_limited, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?, ?) "
                        + "ON CONFLICT (trigger_id) WHERE is_rate_limited DO NOTHING",
                note.getId(), note.getCohortId(), note.getPostId(), note.getAnswerId(), note.getCommentId(),
                note.getTriggerType(), note.getTriggerId(), note.getRequestedByUserId(), note.getStatus(),
                OffsetDateTime.ofInstant(note.getCreatedAt(), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(note.getUpdatedAt(), ZoneOffset.UTC));
        return inserted > 0;
    }
}
