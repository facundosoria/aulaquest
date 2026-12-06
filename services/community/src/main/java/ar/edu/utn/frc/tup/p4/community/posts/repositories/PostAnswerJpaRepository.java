package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.entities.PostAnswerEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for post answers.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface PostAnswerJpaRepository extends JpaRepository<PostAnswerEntity, UUID>, PostAnswerRepositoryCustom {

    /**
     * Finds answers of a post in strict deterministic business order:
     * isAccepted DESC, isTeacherValidated DESC, score DESC, createdAt ASC, id ASC.
     *
     * @param postId unique identifier of the post
     * @param pageable pagination details
     * @return page of ordered post answers
     */
    @Query("SELECT a FROM PostAnswerEntity a WHERE a.postId = :postId "
            + "ORDER BY a.isAccepted DESC, a.isTeacherValidated DESC, a.score DESC, a.createdAt ASC, a.id ASC")
    Page<PostAnswerEntity> findAnswersByPostId(@Param("postId") UUID postId, Pageable pageable);

    /**
     * Finds an answer by identifier with a pessimistic write lock.
     *
     * @param id unique identifier of the answer
     * @return an Optional with the entity if found
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM PostAnswerEntity a WHERE a.id = :id")
    Optional<PostAnswerEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Finds the post identifier of an active (non-deleted) answer by its identifier.
     *
     * @param id unique identifier of the answer
     * @return an Optional containing the post identifier if found and not deleted
     */
    @Query("SELECT a.postId FROM PostAnswerEntity a WHERE a.id = :id AND a.isDeleted = false")
    Optional<UUID> findPostIdById(@Param("id") UUID id);

    /**
     * Finds the currently accepted answer for a post, if one exists.
     *
     * @param postId unique identifier of the post
     * @return an Optional containing the accepted answer if present
     */
    Optional<PostAnswerEntity> findByPostIdAndIsAcceptedTrue(UUID postId);
}

