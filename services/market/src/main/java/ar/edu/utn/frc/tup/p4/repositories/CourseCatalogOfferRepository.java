package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;

/**
 * Repository interface for managing course catalog offerings.
 */
@Repository
public interface CourseCatalogOfferRepository extends JpaRepository<CourseCatalogOfferEntity, Long>,
        JpaSpecificationExecutor<CourseCatalogOfferEntity> {

    /** Shared query parameter name for the owning course. */
    String COURSE_ID_PARAM = "courseId";

    /** Shared query parameter name for the owning organization. */
    String ORGANIZATION_ID_PARAM = "organizationId";

    /**
     * Compatibility lookup including legacy deleted offers.
     * Callers treat those historical rows as inactive. An offer of another
     * organization is not found, the same as a missing one.
     *
     * @param organizationId organization the offer must belong to
     * @param id offer unique identifier
     * @return optional containing the offer, including inactive history, if found
     */
    @Query("SELECT offer FROM CourseCatalogOfferEntity offer "
            + "WHERE offer.id = :id AND offer.organizationId = :organizationId")
    Optional<CourseCatalogOfferEntity> findIncludingLegacyById(
            @Param(ORGANIZATION_ID_PARAM) UUID organizationId, @Param("id") Long id);

    /**
     * Finds all active and non-deleted offers for a given course cohort.
     *
     * @param organizationId organization the offers must belong to
     * @param courseId course cohort identifier
     * @param now instant used to exclude expired publications; rows with the
     *     final-expiry marker are always excluded (Task #9331)
     * @return list of active offers
     */
    @Query("""
            SELECT offer FROM CourseCatalogOfferEntity offer
            WHERE offer.organizationId = :organizationId
              AND offer.courseId = :courseId
              AND offer.active = true
              AND offer.deleted = false
              AND offer.publicationExpiredAt IS NULL
              AND (offer.publicationExpiresAt IS NULL OR offer.publicationExpiresAt > :now)
            """)
    List<CourseCatalogOfferEntity> findPublishedByCourseId(
            @Param(ORGANIZATION_ID_PARAM) UUID organizationId,
            @Param(COURSE_ID_PARAM) String courseId,
            @Param("now") LocalDateTime now
    );

    /**
     * Finds active and non-deleted offers for a course filtered by item type.
     *
     * @param organizationId organization the offers must belong to
     * @param courseId course cohort identifier
     * @param itemType category of item to filter
     * @param now instant used to exclude expired publications; rows with the
     *     final-expiry marker are always excluded (Task #9331)
     * @return filtered list of active offers
     */
    @Query("""
            SELECT offer FROM CourseCatalogOfferEntity offer
            WHERE offer.organizationId = :organizationId
              AND offer.courseId = :courseId
              AND offer.itemType = :itemType
              AND offer.active = true
              AND offer.deleted = false
              AND offer.publicationExpiredAt IS NULL
              AND (offer.publicationExpiresAt IS NULL OR offer.publicationExpiresAt > :now)
            """)
    List<CourseCatalogOfferEntity> findPublishedByCourseIdAndItemType(
            @Param(ORGANIZATION_ID_PARAM) UUID organizationId,
            @Param(COURSE_ID_PARAM) String courseId,
            @Param("itemType") ItemType itemType,
            @Param("now") LocalDateTime now
    );

    /**
     * Finds all offers for management, including legacy deleted rows.
     * Historical deleted rows are displayed as inactive.
     *
     * @param organizationId organization the offers must belong to
     * @param courseId course cohort identifier
     * @return list of all course offers
     */
    @Query("SELECT offer FROM CourseCatalogOfferEntity offer WHERE offer.organizationId = :organizationId "
            + "AND offer.courseId = :courseId "
            + "ORDER BY CASE WHEN offer.deleted = true THEN false ELSE offer.active END DESC, offer.id ASC")
    List<CourseCatalogOfferEntity> findForManagementByCourseId(
            @Param(ORGANIZATION_ID_PARAM) UUID organizationId, @Param(COURSE_ID_PARAM) String courseId);

    /**
     * Finds all offers filtered by item type, including legacy inactive rows.
     *
     * @param organizationId organization the offers must belong to
     * @param courseId course cohort identifier
     * @param itemType category of item to filter
     * @return filtered list of course offers
     */
    @Query("SELECT offer FROM CourseCatalogOfferEntity offer WHERE offer.organizationId = :organizationId "
            + "AND offer.courseId = :courseId AND offer.itemType = :itemType "
            + "ORDER BY CASE WHEN offer.deleted = true THEN false ELSE offer.active END DESC, offer.id ASC")
    List<CourseCatalogOfferEntity> findForManagementByCourseIdAndItemType(
            @Param(ORGANIZATION_ID_PARAM) UUID organizationId,
            @Param(COURSE_ID_PARAM) String courseId, @Param("itemType") ItemType itemType);

    /**
     * Compatibility course lookup including legacy deleted offers.
     * A mismatched organization or course, or a nonexistent id, resolves to an
     * empty result.
     *
     * @param organizationId organization the offer must belong to
     * @param id offer identifier
     * @param courseId course cohort identifier the offer must belong to
     * @return the offer if found within that organization and course
     */
    @Query("SELECT offer FROM CourseCatalogOfferEntity offer WHERE offer.id = :id "
            + "AND offer.organizationId = :organizationId AND offer.courseId = :courseId")
    Optional<CourseCatalogOfferEntity> findIncludingLegacyByIdAndCourseId(
            @Param(ORGANIZATION_ID_PARAM) UUID organizationId,
            @Param("id") Long id, @Param(COURSE_ID_PARAM) String courseId);

    /**
     * Finds the offers with the given ids within a course in one read,
     * including inactive, expired and deleted rows; callers decide which ones
     * they accept (chest prizes, Task #12008). Offers of other courses or
     * organizations never come back.
     *
     * @param organizationId organization the offers must belong to
     * @param ids offer identifiers
     * @param courseId course cohort identifier the offers must belong to
     * @return the matching offers of the course, in no particular order
     */
    List<CourseCatalogOfferEntity> findByOrganizationIdAndIdInAndCourseId(
            UUID organizationId, Collection<Long> ids, String courseId);

    /**
     * Serializes edits and purchases on one offer, including unlimited offers.
     * Intentionally waits using the database lock policy (no portable JPA timeout):
     * stock-mode changes observe committed reservations before recomputing counters.
     *
     * @param organizationId organization the offer must belong to
     * @param id offer identifier
     * @param courseId owning course
     * @return locked offer if it belongs to the organization and the course
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT offer FROM CourseCatalogOfferEntity offer WHERE offer.id = :id "
            + "AND offer.organizationId = :organizationId AND offer.courseId = :courseId")
    Optional<CourseCatalogOfferEntity> findForUpdate(@Param(ORGANIZATION_ID_PARAM) UUID organizationId,
            @Param("id") Long id, @Param(COURSE_ID_PARAM) String courseId);

    /**
     * Records a confirmed sale atomically without releasing its reserved unit.
     * Flushes the order first so competing confirmations fail optimistic locking.
     *
     * @param id purchased offer identifier
     * @return number of updated offers
     */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE CourseCatalogOfferEntity offer SET offer.unitsSold = COALESCE(offer.unitsSold, 0) + 1 "
            + "WHERE offer.id = :id")
    int incrementUnitsSold(@Param("id") Long id);

    /**
     * Checks if an offer exists for a course and template identifier.
     *
     * @param courseId course cohort identifier
     * @param templateId template identifier
     * @return true if an offer exists, false otherwise
     */
    boolean existsByCourseIdAndTemplateId(String courseId, String templateId);

    /**
     * Aggregates the catalog of several course cohorts in one grouped query.
     * Legacy deleted offers count as inactive; courses without offers are absent.
     *
     * @param organizationId organization the offers must belong to
     * @param courseIds course cohort identifiers to summarize
     * @param now reference time to tell published offers from expired ones;
     *     a final-expiry marker counts as inactive (Task #9331)
     * @return one summary row per course that has offers
     */
    @Query("""
            SELECT offer.courseId AS courseId,
                   SUM(CASE WHEN offer.active = true AND offer.deleted = false
                             AND offer.publicationExpiredAt IS NULL
                             AND (offer.publicationExpiresAt IS NULL OR offer.publicationExpiresAt > :now)
                            THEN 1 ELSE 0 END) AS activeOffers,
                   SUM(CASE WHEN offer.active = true AND offer.deleted = false
                             AND offer.publicationExpiredAt IS NULL
                             AND (offer.publicationExpiresAt IS NULL OR offer.publicationExpiresAt > :now)
                            THEN 0 ELSE 1 END) AS inactiveOffers,
                   MAX(offer.updatedAt) AS lastUpdatedAt
            FROM CourseCatalogOfferEntity offer
            WHERE offer.organizationId = :organizationId AND offer.courseId IN :courseIds
            GROUP BY offer.courseId
            """)
    List<CourseCatalogSummaryView> summarizeByCourseIds(
            @Param(ORGANIZATION_ID_PARAM) UUID organizationId,
            @Param("courseIds") Collection<String> courseIds,
            @Param("now") LocalDateTime now
    );

    /**
     * Atomically reserves one unit of stock for a finite-stock offer
     * (`sdd-verify` gap closure, US-138 T03 DoD). The {@code availableStock > 0}
     * guard makes this safe under concurrency: at most one of two racing
     * callers on the same offer with {@code availableStock == 1} affects a
     * row. Runs inside the caller's already-open transaction (TX1).
     *
     * @param id offer identifier
     * @return the number of rows affected: {@code 1} on success, {@code 0}
     *     when the offer had no available stock left
     */
    @Modifying
    @Query("UPDATE CourseCatalogOfferEntity o SET o.availableStock = o.availableStock - 1 "
            + "WHERE o.id = :id AND o.availableStock > 0")
    int decrementAvailableStock(@Param("id") Long id);

    /**
     * Atomically releases one previously reserved unit of stock back to a
     * finite-stock offer. The sold-aware capacity guard rejects releases when
     * no reserved capacity remains or a counter is null. The caller still
     * guarantees per-order reservation ownership and idempotence. Runs inside
     * the caller's already-open transaction (TX3).
     *
     * @param id offer identifier
     * @return the number of rows affected
     */
    @Modifying
    @Query("UPDATE CourseCatalogOfferEntity o SET o.availableStock = o.availableStock + 1 "
            + "WHERE o.id = :id AND o.availableStock + o.unitsSold < o.totalStock")
    int incrementAvailableStock(@Param("id") Long id);

    /**
     * Robot skin templates the course already has as an offer, including
     * withdrawn ones: the unique index does not look at the status.
     *
     * @param organizationId organization of the course
     * @param courseId course
     * @return templates with a skin offer in the course
     */
    @Query("SELECT offer.templateId FROM CourseCatalogOfferEntity offer "
            + "WHERE offer.organizationId = :organizationId AND offer.courseId = :courseId "
            + "AND offer.itemType = ar.edu.utn.frc.tup.p4.models.enums.ItemType.ROBOT_SKIN")
    List<String> findRobotSkinTemplateIdsByCourse(@Param(ORGANIZATION_ID_PARAM) UUID organizationId,
            @Param(COURSE_ID_PARAM) String courseId);
}
