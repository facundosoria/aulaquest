package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Publications of Practical challenges. */
public interface PublicationRepository extends JpaRepository<PublicationEntity, Long> {

    /**
     * Finds the publication an operation produced.
     * @param challengeId the challenge
     * @param operationId the idempotency key
     * @return the publication
     */
    Optional<PublicationEntity> findByChallengeIdAndOperationId(String challengeId, String operationId);

    /**
     * Finds the newest revision of a challenge.
     * @param challengeId the challenge
     * @return the publication with the highest revision number
     */
    Optional<PublicationEntity> findFirstByChallengeIdOrderByRevisionNumberDesc(String challengeId);

    /**
     * Lists every revision of a challenge, the oldest first.
     * @param challengeId the challenge
     * @return the publications
     */
    List<PublicationEntity> findByChallengeIdOrderByRevisionNumberAsc(String challengeId);
}
