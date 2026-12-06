package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobSummaryProjection;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportJob;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link ExportJob} entities.
 */
@Repository
public interface ExportJobRepository extends JpaRepository<ExportJob, UUID> {

    /**
     * Finds a job owned by one organization.
     *
     * @param id job UUID
     * @param organizationId organization UUID
     * @return the job when it belongs to the organization
     */
    Optional<ExportJob> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /**
     * Retrieves metadata only when the job belongs to the current organization.
     *
     * @param id job UUID
     * @param organizationId organization UUID
     * @return metadata projection or empty for a missing or foreign job
     */
    @Query("SELECT j.id AS id, j.requesterId AS requesterId, j.requesterRole AS requesterRole, "
            + "j.courseId AS courseId, j.exportType AS exportType, j.format AS format, "
            + "j.status AS status, j.fileName AS fileName, j.errorMessage AS errorMessage, "
            + "j.downloadUrl AS downloadUrl, j.expiresAt AS expiresAt, j.createdAt AS createdAt, "
            + "j.completedAt AS completedAt FROM ExportJob j "
            + "WHERE j.id = :id AND j.organizationId = :organizationId")
    Optional<ExportJobSummaryProjection> findSummaryByIdAndOrganizationId(
            @Param("id") UUID id, @Param("organizationId") UUID organizationId);

    /**
     * Updates job status directly without loading entity.
     *
     * @param id the export job UUID
     * @param status new status
     * @return number of updated rows
     */
    @Modifying
    @Query("UPDATE ExportJob j SET j.status = :status WHERE j.id = :id")
    int updateStatus(@Param("id") UUID id, @Param("status") ExportStatus status);

    /**
     * Purges expired job content and marks it as EXPIRED. It commits in its
     * own transaction: the 410 thrown afterwards must not undo the purge.
     *
     * @param id the export job UUID
     * @return number of updated rows
     */
    @Modifying
    @Transactional
    @Query("UPDATE ExportJob j SET j.status = 'EXPIRED', j.fileContent = null WHERE j.id = :id")
    int purgeExpiredJobContent(@Param("id") UUID id);

    /**
     * Purges the content of every expired job and marks it EXPIRED, in bulk.
     *
     * @param status the status of jobs to purge
     * @param cutoff the expiration cutoff instant
     * @return number of modified rows
     */
    @Modifying
    @Query("UPDATE ExportJob j SET j.status = 'EXPIRED', j.fileContent = null "
            + "WHERE j.status = :status AND j.expiresAt < :cutoff")
    int purgeAllExpiredJobs(@Param("status") ExportStatus status, @Param("cutoff") OffsetDateTime cutoff);
}
