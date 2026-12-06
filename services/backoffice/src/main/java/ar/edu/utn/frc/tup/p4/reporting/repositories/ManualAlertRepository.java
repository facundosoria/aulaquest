package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlert;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of manual alerts (#11865). Row level security limits every
 * query to the course scope the request resolved.
 */
@Repository
public interface ManualAlertRepository extends JpaRepository<ManualAlert, UUID>, JpaSpecificationExecutor<ManualAlert> {

    /**
     * Finds the alert an author stored with the given idempotency key.
     *
     * @param createdBy author of the alert
     * @param idempotencyKey client key of the request
     * @return the stored alert, or empty when not found or outside the scope
     */
    Optional<ManualAlert> findByCreatedByAndIdempotencyKey(String createdBy, String idempotencyKey);

    /** Loads tenant-scoped metadata before logical deletion.
     * @param id manual alert identifier
     * @param organizationId organization administered by the caller
     * @return visible alert, or empty when missing or outside the scope
     */
    Optional<ManualAlert> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /**
     * Lists the not removed alerts of one course of an organization, newest first.
     *
     * @param organizationId organization that owns the alerts
     * @param courseId course identifier
     * @return the alerts of the course, never null
     */
    List<ManualAlert> findByOrganizationIdAndCourseIdAndDeletedAtIsNullOrderByCreatedAtDesc(
            UUID organizationId, String courseId);

    /**
     * Lists every not removed alert of an organization, newest first.
     *
     * @param organizationId organization that owns the alerts
     * @return the visible alerts, never null
     */
    List<ManualAlert> findAllByOrganizationIdAndDeletedAtIsNullOrderByCreatedAtDesc(UUID organizationId);

    /**
     * Counts the listed (not removed) alerts of an organization.
     *
     * @param organizationId organization that owns the alerts
     * @return number of manual alerts of the organization still listed
     */
    long countByOrganizationIdAndDeletedAtIsNull(UUID organizationId);

    /**
     * Takes an alert out of the lists in one statement, keeping its record.
     *
     * @param id alert identifier
     * @param organizationId organization the caller administers
     * @param now removal instant
     * @return 1 when removed; 0 when missing, foreign or already removed
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE ManualAlert m SET m.deletedAt = :now "
            + "WHERE m.id = :id AND m.organizationId = :organizationId AND m.deletedAt IS NULL")
    int markDeleted(@Param("id") UUID id, @Param("organizationId") UUID organizationId,
                    @Param("now") OffsetDateTime now);

    /**
     * Inserts the alert unless its author already stored the same idempotency key.
     *
     * @param alert alert to persist
     * @return 1 if inserted, 0 if the key already existed
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO reporting.manual_alert "
            + "(id, idempotency_key, organization_id, course_id, title, message, recipients, notices_count, "
            + "created_by, created_at, request_hash) "
            + "VALUES (:#{#alert.id}, :#{#alert.idempotencyKey}, :#{#alert.organizationId}, :#{#alert.courseId}, "
            + ":#{#alert.title}, "
            + ":#{#alert.message}, :#{#alert.recipients.name()}, :#{#alert.noticesCount}, "
            + ":#{#alert.createdBy}, :#{#alert.createdAt}, :#{#alert.requestHash}) "
            + "ON CONFLICT (created_by, idempotency_key) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("alert") ManualAlert alert);
}
