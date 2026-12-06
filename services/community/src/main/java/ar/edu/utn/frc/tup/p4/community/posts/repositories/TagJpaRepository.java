package ar.edu.utn.frc.tup.p4.community.posts.repositories;

import ar.edu.utn.frc.tup.p4.community.posts.entities.TagEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for community tags.
 */
@Repository
public interface TagJpaRepository extends JpaRepository<TagEntity, UUID> {

    /**
     * Finds all tags associated with a specific post.
     *
     * @param postId unique identifier of the post
     * @return list of associated tags
     */
    @Query(value = "SELECT t.* FROM tags t INNER JOIN post_tags pt ON t.id = pt.tag_id "
            + "WHERE pt.post_id = :postId ORDER BY t.name ASC", nativeQuery = true)
    List<TagEntity> findByPostId(@Param("postId") UUID postId);
}
