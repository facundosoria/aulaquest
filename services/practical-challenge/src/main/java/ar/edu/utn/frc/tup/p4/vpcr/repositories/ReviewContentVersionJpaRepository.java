package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Repository for immutable VPCR content versions. */
public interface ReviewContentVersionJpaRepository extends JpaRepository<ReviewContentVersionEntity, UUID> {
    /** Finds a version by aggregate and number.
     * @param contentId aggregate identifier
     * @param versionNumber version number
     * @return matching version
     */
    Optional<ReviewContentVersionEntity> findByContentIdAndVersionNumber(UUID contentId, Integer versionNumber);
    /** Finds the newest version with a status.
     * @param contentId aggregate identifier
     * @param status lifecycle status
     * @return newest matching version
     */
    Optional<ReviewContentVersionEntity> findFirstByContentIdAndStatusOrderByVersionNumberDesc(UUID contentId, String status);
    /** Finds a version by identifier and status.
     * @param id version identifier
     * @param status lifecycle status
     * @return matching version
     */
    Optional<ReviewContentVersionEntity> findByIdAndStatus(UUID id, String status);
}
