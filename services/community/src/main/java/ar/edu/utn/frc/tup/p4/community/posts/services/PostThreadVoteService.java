package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.posts.entities.AnswerVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.AnswerVoteJpaRepository;
import ar.edu.utn.frc.tup.p4.community.posts.repositories.PostVoteJpaRepository;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Resolves active user votes for a post and its answers in batch.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class PostThreadVoteService {

    /** Post vote JPA repository. */
    private final PostVoteJpaRepository postVoteJpaRepository;

    /** Answer vote JPA repository. */
    private final AnswerVoteJpaRepository answerVoteJpaRepository;

    /**
     * Constructs PostThreadVoteService with vote repositories.
     *
     * @param pPostVoteRepo post vote repository
     * @param pAnswerVoteRepo answer vote repository
     */
    public PostThreadVoteService(final PostVoteJpaRepository pPostVoteRepo,
                                 final AnswerVoteJpaRepository pAnswerVoteRepo) {
        this.postVoteJpaRepository = pPostVoteRepo;
        this.answerVoteJpaRepository = pAnswerVoteRepo;
    }

    /**
     * Resolves the authenticated user's active vote on a post.
     *
     * @param postId post identifier
     * @param userId user identifier, or null
     * @return 1, -1, or 0 if no vote
     */
    public int getPostVote(final UUID postId, final UUID userId) {
        if (userId == null) {
            return 0;
        }
        return postVoteJpaRepository.findByPostIdAndUserId(postId, userId)
                .map(PostVoteEntity::getVoteValue)
                .map(Short::intValue)
                .orElse(0);
    }

    /**
     * Resolves active votes across multiple answers in a single batch query.
     *
     * @param userId user identifier, or null
     * @param answerIds collection of answer identifiers
     * @return map of answer identifier to vote value (1, -1)
     */
    public Map<UUID, Integer> getAnswerVotes(final UUID userId, final Collection<UUID> answerIds) {
        if (userId == null || answerIds == null || answerIds.isEmpty()) {
            return Map.of();
        }
        return answerVoteJpaRepository.findByUserIdAndAnswerIdIn(userId, answerIds).stream()
                .collect(Collectors.toMap(
                        AnswerVoteEntity::getAnswerId,
                        e -> Integer.valueOf(e.getVoteValue()),
                        (existing, replacement) -> existing
                ));
    }
}
