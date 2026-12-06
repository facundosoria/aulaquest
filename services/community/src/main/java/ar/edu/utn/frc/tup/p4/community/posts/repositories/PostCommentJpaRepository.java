package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.entities.PostCommentEntity;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for post comments.
 */
@Repository
public interface PostCommentJpaRepository extends JpaRepository<PostCommentEntity, UUID> {

    /**
     * Finds a comment by identifier with a pessimistic write lock.
     *
     * @param id unique identifier of the comment
     * @return an Optional with the entity if found
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM PostCommentEntity c WHERE c.id = :id")
    Optional<PostCommentEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Finds direct comments on the post (where answerId is null).
     *
     * @param postId post identifier
     * @return list of direct comments ordered by creation timestamp
     */
    @Query("SELECT c FROM PostCommentEntity c WHERE c.postId = :postId AND c.answerId IS NULL ORDER BY c.createdAt ASC")
    List<PostCommentEntity> findDirectCommentsByPostId(@Param("postId") UUID postId);

    /**
     * Finds child comments for answers belonging to the post.
     *
     * @param postId    post identifier
     * @param answerIds collection of answer identifiers
     * @return list of child comments ordered by creation timestamp
     */
    @Query("SELECT c FROM PostCommentEntity c WHERE c.postId = :postId AND c.answerId IN :answerIds "
            + "ORDER BY c.createdAt ASC")
    List<PostCommentEntity> findCommentsByPostIdAndAnswerIds(@Param("postId") UUID postId,
                                                            @Param("answerIds") Collection<UUID> answerIds);
}
