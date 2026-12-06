package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

/** Repository for one-shot VPCR submissions. */
public interface ReviewSubmissionJpaRepository extends Repository<ReviewSubmissionEntity, UUID> {
    /** Persists the initial one-shot submission.
     * @param submission initial submission
     * @return persisted submission
     */
    ReviewSubmissionEntity saveAndFlush(ReviewSubmissionEntity submission);

    /** Loads comments with the submission for serialization after the service
     * transaction.
     * @param attemptId attempt identifier
     * @return submission with comments
     */
    @Query("select distinct s from ReviewSubmissionEntity s left join fetch s.comments "
            + "where s.attemptId = :attemptId")
    Optional<ReviewSubmissionEntity> findByAttemptIdWithComments(@Param("attemptId") String attemptId);
}
