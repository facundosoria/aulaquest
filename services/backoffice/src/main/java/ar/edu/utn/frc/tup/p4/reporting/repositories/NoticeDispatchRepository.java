package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.NoticeDispatch;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of manual notices (S3-31).
 */
@Repository
public interface NoticeDispatchRepository extends JpaRepository<NoticeDispatch, UUID> {

    /**
     * Finds the notice an organization stored with the given idempotency key.
     * @param organizationId organization that owns the notice
     * @param idempotencyKey client key of the request
     * @return the stored notice, or empty when not found
     */
    Optional<NoticeDispatch> findByOrganizationIdAndIdempotencyKey(UUID organizationId, String idempotencyKey);

    /**
     * Inserts notice ignoring unique constraint conflict.
     * @param notice notice entity to persist
     * @return 1 if inserted, 0 if skipped due to conflict
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO reporting.notice_dispatch "
            + "(id, organization_id, idempotency_key, course_id, student_id, reason, requested_by, created_at) "
            + "VALUES (:#{#notice.id}, :#{#notice.organizationId}, :#{#notice.idempotencyKey}, :#{#notice.courseId}, "
            + ":#{#notice.studentId}, :#{#notice.reason}, :#{#notice.requestedBy}, :#{#notice.createdAt}) "
            + "ON CONFLICT (organization_id, idempotency_key) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("notice") NoticeDispatch notice);
}
