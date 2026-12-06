package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertBreach;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/** Course-scoped observation windows, serialized before alert creation. */
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface AlertBreachRepository extends JpaRepository<AlertBreach, UUID> {
    /**
     * Starts a window once; concurrent evaluations retain the original start.
     * @param organizationId organization of the observed threshold
     * @param thresholdId observed threshold
     * @param courseId course or platform
     * @param observedAt first observation
     * @param configurationAt threshold configuration version
     */
    @Modifying
    @Query(value = """
            INSERT INTO reporting.alert_breach
                (id, organization_id, threshold_id, course_id, breach_since, threshold_updated_at)
            VALUES (gen_random_uuid(), :organizationId, :thresholdId, :courseId, :observedAt, :configurationAt)
            ON CONFLICT (threshold_id, course_id) DO NOTHING
            """, nativeQuery = true)
    void start(@Param("organizationId") UUID organizationId, @Param("thresholdId") UUID thresholdId,
               @Param("courseId") String courseId, @Param("observedAt") OffsetDateTime observedAt,
               @Param("configurationAt") OffsetDateTime configurationAt);

    /**
     * Locks one window until the surrounding evaluation transaction completes.
     * A null course is derived as {@code course_id IS NULL}, as in the delete.
     * @param thresholdId threshold identity
     * @param courseId course or null
     * @return existing observation window
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from AlertBreach b where b.thresholdId = :thresholdId "
            + "and ((:courseId is null and b.courseId is null) or b.courseId = :courseId)")
    Optional<AlertBreach> findByThresholdIdAndCourseId(
            @Param("thresholdId") UUID thresholdId,
            @Param("courseId") String courseId);

    /**
     * Clears a recovered observation window.
     * @param thresholdId threshold identity
     * @param courseId recovered course or null
     */
    @Modifying
    @Query("delete from AlertBreach b where b.thresholdId = :thresholdId "
            + "and ((:courseId is null and b.courseId is null) or b.courseId = :courseId)")
    void deleteByThresholdIdAndCourseId(
            @Param("thresholdId") UUID thresholdId,
            @Param("courseId") String courseId);

    /**
     * Invalidates all windows when a threshold is edited or disabled.
     * @param thresholdId threshold identity
     */
    @Modifying
    @Query("delete from AlertBreach b where b.thresholdId = :thresholdId")
    void resetThreshold(@Param("thresholdId") UUID thresholdId);
}
