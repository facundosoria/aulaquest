package ar.edu.utn.frc.tup.p4.community.moderation.repositories;

import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentRevisionEntity;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository of the content revisions.
 */
@Repository
public interface ContentRevisionJpaRepository extends JpaRepository<ContentRevisionEntity, UUID> {

    /**
     * Pages the revisions of one piece of content, newest first.
     * @param cohortId cohort the content belongs to
     * @param targetType POST, ANSWER or COMMENT
     * @param targetId identifier of the content
     * @param pageable page and size
     * @return one page of revisions with the total
     */
    Page<ContentRevisionEntity> findByCohortIdAndTargetTypeAndTargetIdOrderByEditedAtDescIdAsc(
            UUID cohortId, String targetType, UUID targetId, Pageable pageable);
}
