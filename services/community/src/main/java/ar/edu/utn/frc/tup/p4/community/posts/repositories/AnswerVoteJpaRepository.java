package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.entities.AnswerVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.AnswerVoteId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for answer_votes table.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface AnswerVoteJpaRepository extends JpaRepository<AnswerVoteEntity, AnswerVoteId> {

    /**
     * Finds a vote by answer and user identifiers.
     *
     * @param answerId answer identifier
     * @param userId user identifier
     * @return optional containing the vote if present
     */
    Optional<AnswerVoteEntity> findByAnswerIdAndUserId(UUID answerId, UUID userId);

    /**
     * Finds active votes for a user across answer identifiers in one query.
     *
     * @param userId user identifier
     * @param answerIds collection of answer identifiers
     * @return list of active vote entities
     */
    List<AnswerVoteEntity> findByUserIdAndAnswerIdIn(UUID userId, Collection<UUID> answerIds);
}
