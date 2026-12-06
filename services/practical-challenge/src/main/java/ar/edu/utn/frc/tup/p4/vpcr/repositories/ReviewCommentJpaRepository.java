package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import org.springframework.data.repository.Repository;
import java.util.List;
import java.util.UUID;

/** Repository for VPCR submission comments. */
public interface ReviewCommentJpaRepository extends Repository<ReviewCommentEntity, UUID> {
    /** Persists the comments belonging to the initial submission.
     * @param comments comments to persist
     * @return persisted comments
     */
    List<ReviewCommentEntity> saveAll(Iterable<ReviewCommentEntity> comments);
}
