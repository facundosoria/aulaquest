package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.entities.PostVoteEntity;
import ar.edu.utn.frc.tup.p4.community.posts.entities.PostVoteId;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for post_votes table.
 */
@Repository
public interface PostVoteJpaRepository extends JpaRepository<PostVoteEntity, PostVoteId> {

    /**
     * Finds a vote by post and user identifiers.
     *
     * @param postId post identifier
     * @param userId user identifier
     * @return optional containing the vote if present
     */
    Optional<PostVoteEntity> findByPostIdAndUserId(UUID postId, UUID userId);
}
