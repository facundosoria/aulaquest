package ar.edu.utn.frc.tup.p4.community.agentnotes.repositories;

import ar.edu.utn.frc.tup.p4.community.agentnotes.entities.PostAgentNoteEntity;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for agent notes.
 */
@Repository
public interface PostAgentNoteJpaRepository extends JpaRepository<PostAgentNoteEntity, UUID>,
        PostAgentNoteRepositoryCustom {

    /**
     * Finds a note by identifier with a pessimistic write lock.
     *
     * @param id unique identifier of the note
     * @return an Optional with the entity if found
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT n FROM PostAgentNoteEntity n WHERE n.id = :id")
    Optional<PostAgentNoteEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Checks whether the completed note and its mentioning content are visible.
     * @param id note identifier
     * @return whether an ordinary reader can see the reply
     */
    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM post_agent_notes n
                JOIN posts p ON p.id = n.post_id
                WHERE n.id = :id AND NOT n.is_hidden AND NOT n.is_deleted
                  AND NOT p.is_deleted AND p.status <> 'HIDDEN'
                  AND (n.trigger_type <> 'ANSWER' OR EXISTS (
                      SELECT 1 FROM post_answers a WHERE a.id = n.trigger_id
                        AND NOT a.is_hidden AND NOT a.is_deleted))
                  AND (n.trigger_type <> 'COMMENT' OR EXISTS (
                      SELECT 1 FROM post_comments c WHERE c.id = n.trigger_id
                        AND NOT c.is_hidden AND NOT c.is_deleted))
                  AND (n.answer_id IS NULL OR EXISTS (
                      SELECT 1 FROM post_answers a WHERE a.id = n.answer_id
                        AND NOT a.is_hidden AND NOT a.is_deleted))
            )
            """, nativeQuery = true)
    boolean isReplyVisible(@Param("id") UUID id);

    /**
     * Lists the notes of a thread, oldest first.
     *
     * @param postId thread identifier
     * @return notes of the thread ordered by creation
     */
    List<PostAgentNoteEntity> findByPostIdOrderByCreatedAtAsc(UUID postId);

    /**
     * Marks FAILED the pending notes created before an instant.
     *
     * @param cutoff pending notes created before this instant fail
     * @param now timestamp of the update
     * @return number of notes marked FAILED
     */
    @Modifying
    @Query("UPDATE PostAgentNoteEntity n SET n.status = 'FAILED', n.updatedAt = :now "
            + "WHERE n.status = 'PENDING' AND n.createdAt < :cutoff")
    int failPendingCreatedBefore(@Param("cutoff") Instant cutoff, @Param("now") Instant now);

    /**
     * Counts a user's notes on a thread since an instant, rate-limited ones excluded.
     *
     * @param postId thread identifier
     * @param requestedByUserId user that mentioned
     * @param since lower bound of the creation timestamp
     * @return notes that count toward the limit
     */
    @Query("SELECT COUNT(n) FROM PostAgentNoteEntity n WHERE n.postId = :postId "
            + "AND n.requestedByUserId = :requestedByUserId AND n.createdAt > :since AND n.isRateLimited = false")
    long countRequestsInWindow(@Param("postId") UUID postId, @Param("requestedByUserId") UUID requestedByUserId,
                               @Param("since") Instant since);
}
