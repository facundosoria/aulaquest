package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.entities.PostEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spring Data JPA repository for post entities.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface PostJpaRepository extends JpaRepository<PostEntity, UUID>, PostRepositoryCustom {

    /**
     * Finds a post by its unique identifier.
     *
     * @param id unique identifier of the post
     * @return an Optional with the entity if found
     */
    @Override
    Optional<PostEntity> findById(UUID id);

    /**
     * Finds a post by identifier with a pessimistic write lock.
     *
     * @param id unique identifier of the post
     * @return an Optional with the entity if found
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PostEntity p WHERE p.id = :id")
    Optional<PostEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Tells whether the forum of a thread is archived, holding that forum row until the transaction ends so
     * the write serializes with the update that archives it. Call it inside the write transaction.
     *
     * @param postId unique identifier of the thread
     * @return whether the forum is archived, empty if the post does not exist
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "SELECT f.is_archived FROM posts p JOIN forums f ON f.id = p.forum_id "
            + "WHERE p.id = :postId FOR SHARE OF f", nativeQuery = true)
    Optional<Boolean> lockForumArchived(@Param("postId") UUID postId);

    /**
     * Tells whether the forum of a thread is archived, without locking it.
     *
     * @param postId unique identifier of the thread
     * @return whether the forum is archived, empty if the post does not exist
     */
    @Query(value = "SELECT f.is_archived FROM posts p JOIN forums f ON f.id = p.forum_id WHERE p.id = :postId",
            nativeQuery = true)
    Optional<Boolean> findForumArchived(@Param("postId") UUID postId);
}
