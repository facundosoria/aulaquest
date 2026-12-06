package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository interface for managing purchase orders.
 */
@Repository
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface OrderRepository extends JpaRepository<OrderEntity, Long> {

    /**
     * Counts unsettled purchases before an unlimited offer becomes finite.
     *
     * @param offerId edited offer identifier
     * @param statuses in-flight saga states
     * @return number of unfinished purchases
     */
    long countByOfferIdAndStatusIn(Long offerId, Collection<OrderStatus> statuses);

    /**
     * Counts delivered purchases quarantined after a failed settlement.
     *
     * @param offerId edited offer identifier
     * @param status cancelled order status
     * @param reason quarantine cancellation reason
     * @return number of purchases requiring manual reconciliation
     */
    long countByOfferIdAndStatusAndCancellationReason(Long offerId, OrderStatus status, OrderCancellationReason reason);

    /**
     * Finds a single non-deleted order by id, for the asynchronous saga steps,
     * whose id comes from a row of the saga itself. A request never reads an
     * order through it: HTTP uses
     * {@link #findByOrganizationIdAndIdAndDeletedFalse(UUID, Long)}.
     *
     * @param id order identifier
     * @return the order if found and not deleted
     */
    Optional<OrderEntity> findByIdAndDeletedFalse(Long id);

    /**
     * Finds a single non-deleted order by id within an organization, for the
     * SSE progress-stream lookup. Ownership is checked separately by the
     * service (P6). An order of another organization is not found, the same as
     * a missing one.
     *
     * @param organizationId organization the order must belong to
     * @param id order identifier
     * @return the order if found in that organization and not deleted
     */
    Optional<OrderEntity> findByOrganizationIdAndIdAndDeletedFalse(UUID organizationId, Long id);

    /**
     * Finds the non-deleted orders a student placed in one course, ordered and
     * sliced by the supplied page request.
     *
     * @param organizationId organization the orders must belong to
     * @param studentId student identifier taken from the gateway identity header
     * @param courseId course cohort identifier the orders must belong to
     * @param pageable page request carrying the fixed createdAt-descending sort
     * @return one page of the student's orders in that course
     */
    Page<OrderEntity> findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(
            UUID organizationId, String studentId, String courseId, Pageable pageable);

    /**
     * Finds the non-deleted orders a student placed in one course whose
     * orderRef is one of the given ones, ordered and sliced by the supplied
     * page request (issue #437). A reference of another student, course or
     * organization matches nothing.
     *
     * @param organizationId organization the orders must belong to
     * @param studentId student identifier taken from the gateway identity header
     * @param courseId course cohort identifier the orders must belong to
     * @param orderRefs canonical UUID references of the orders, not empty
     * @param pageable page request carrying the fixed createdAt-descending sort
     * @return one page of the student's matching orders in that course
     */
    Page<OrderEntity> findByOrganizationIdAndStudentIdAndCourseIdAndOrderRefInAndDeletedFalse(
            UUID organizationId, String studentId, String courseId, Collection<UUID> orderRefs, Pageable pageable);

    /**
     * Finds a single non-deleted order scoped to its owner. A nonexistent id, an
     * order belonging to another student or organization, and a soft-deleted
     * row all resolve to an empty {@link Optional} — indistinguishable on
     * purpose (D5).
     *
     * @param organizationId organization the order must belong to
     * @param id order identifier
     * @param studentId student identifier the order must belong to
     * @return the order if found, owned by that student and not deleted
     */
    Optional<OrderEntity> findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(
            UUID organizationId, Long id, String studentId);

    /**
     * Finds a single non-deleted order scoped to its owner by canonical
     * orderRef UUID. A nonexistent UUID, an order belonging to another student
     * or organization, and a soft-deleted row all resolve to an empty
     * {@link Optional} — indistinguishable on purpose (D5).
     *
     * @param organizationId organization the order must belong to
     * @param orderRef canonical UUID reference of the order
     * @param studentId student identifier the order must belong to
     * @return the order if found, owned by that student and not deleted
     */
    Optional<OrderEntity> findByOrganizationIdAndOrderRefAndStudentIdAndDeletedFalse(
            UUID organizationId, UUID orderRef, String studentId);

    /**
     * Reads the course of a non-deleted order owned by the student, as a
     * scalar so no entity enters the persistence context before the row lock
     * of the cancellation.
     *
     * @param organizationId organization the order must belong to
     * @param id order identifier
     * @param studentId student identifier the order must belong to
     * @return the course of the order if found, owned by that student and not deleted
     */
    @Query("SELECT o.courseId FROM OrderEntity o WHERE o.id = :id AND o.organizationId = :organizationId "
            + "AND o.studentId = :studentId AND o.deleted = false")
    Optional<String> findCourseIdByIdAndStudentId(
            @Param("organizationId") UUID organizationId, @Param("id") Long id,
            @Param("studentId") String studentId);

    /**
     * Finds a single non-deleted order scoped to its owner with a pessimistic
     * write lock, guarding cancellation against concurrent saga transitions (US-9733).
     *
     * @param organizationId organization the order must belong to
     * @param id order identifier
     * @param studentId student identifier the order must belong to
     * @return the locked order if found, owned by that student and not deleted
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.id = :id AND o.organizationId = :organizationId "
            + "AND o.studentId = :studentId AND o.deleted = false")
    Optional<OrderEntity> findByIdAndStudentIdAndDeletedFalseForUpdate(
            @Param("organizationId") UUID organizationId, @Param("id") Long id,
            @Param("studentId") String studentId);

    /**
     * Finds the order that consumed the given idempotency key for a specific
     * student: an equality lookup on the columns carrying the
     * {@code uk_orders_student_idempotency_key} composite unique constraint.
     * Deleted orders are included on purpose: a consumed key stays consumed.
     *
     * @param organizationId organization the key is scoped to
     * @param idempotencyKey the client-supplied idempotency key
     * @param studentId the student identifier
     * @return the order that owns the key for that student, if any
     */
    Optional<OrderEntity> findByOrganizationIdAndIdempotencyKeyAndStudentId(
            UUID organizationId, String idempotencyKey, String studentId);

    /**
    /**
     * Finds the order carrying the given canonical {@code orderRef} UUID.
     *
     * @param orderRef canonical order reference UUID
     * @return the order carrying that reference, if any
     */
    Optional<OrderEntity> findByOrderRef(UUID orderRef);

    /**
     * Finds the order carrying the given Banco-issued {@code holdId}
     * (US-138 T07, HOLD_EXPIRED fix): the real Accounting contract fires
     * {@code HOLD_EXPIRED} with no {@code correlationId} at all, so it must
     * be correlated back to an order via the persisted {@code holdId}
     * instead of the usual {@code correlationId -> orderId} lookup.
     *
     * @param holdId Banco-issued hold identifier
     * @return the order carrying that {@code holdId}, if any
     */
    Optional<OrderEntity> findByHoldId(String holdId);

    /**
     * Finds a bounded, keyset-paged batch of {@code HOLD_GRANTED}, non-deleted
     * orders whose hold has lapsed (change 4, proposal §2): either
     * {@code holdExpiresAt} is set and in the past, or {@code holdExpiresAt}
     * is {@code null} (a legacy pre-expiry row) and {@code updatedAt} is
     * older than the caller-supplied legacy cutoff
     * ({@code now - defaultTtlSeconds}, configured by
     * {@code market.holds.direct-purchase.default-ttl-seconds}). Ordered ascending by
     * id so the reconciliation scheduler's cursor can round-robin the table
     * instead of starving orders past the first page.
     *
     * @param status expected order status, always {@code HOLD_GRANTED}
     * @param now current time in UTC, the zone {@code holdExpiresAt} is stored in
     * @param legacyCutoff current time in the application's zone (that of
     *     {@code updatedAt}) minus the fallback hold TTL, for the null-expiry fallback
     * @param afterId keyset cursor: only rows with {@code id > afterId} are returned
     * @param limit maximum number of rows to return in this page
     * @return the page of lapsed candidates, ordered ascending by id
     */
    @Query("""
        SELECT o FROM OrderEntity o
        WHERE o.status = :status AND o.deleted = false AND o.id > :afterId
          AND (o.holdExpiresAt < :now
               OR (o.holdExpiresAt IS NULL AND o.updatedAt < :legacyCutoff))
        ORDER BY o.id ASC""")
    List<OrderEntity> findLapsedGrantedHolds(@Param("status") OrderStatus status,
            @Param("now") LocalDateTime now, @Param("legacyCutoff") LocalDateTime legacyCutoff,
            @Param("afterId") Long afterId, Limit limit);

    /**
     * Finds a bounded, keyset-paged batch of {@code HOLD_REQUESTED}, non-deleted
     * orders whose hold request has timed out (US-10510): {@code updatedAt} is
     * older than the caller-supplied cutoff. Ordered ascending by id so the
     * timeout scheduler's cursor can round-robin the table instead of starving
     * orders past the first page.
     *
     * @param status expected order status, always {@code HOLD_REQUESTED}
     * @param updatedBefore cutoff timestamp in the clock's zone
     * @param afterId keyset cursor: only rows with {@code id > afterId} are returned
     * @param limit maximum number of rows to return in this page
     * @return the page of timed-out candidates, ordered ascending by id
     */
    @Query("""
        SELECT o FROM OrderEntity o
        WHERE o.status = :status AND o.deleted = false AND o.id > :afterId
          AND o.updatedAt < :updatedBefore
        ORDER BY o.id ASC""")
    List<OrderEntity> findTimedOutHoldRequests(@Param("status") OrderStatus status,
            @Param("updatedBefore") LocalDateTime updatedBefore,
            @Param("afterId") Long afterId, Limit limit);

    /**
     * Finds a keyset-paged batch of non-deleted direct purchases past their
     * confirmation deadline (US-7697 T03). {@code ITEM_PROVISION_REQUESTED}
     * and {@code ITEM_PROVISIONED} each have their own cutoffs: a set
     * {@code holdExpiresAt} (UTC) is compared with the expiry cutoff, and a
     * legacy {@code null} one falls back to {@code updatedAt} (clock zone).
     * {@code ITEM_PROVISIONED} orders with {@code membershipCheckPending = true}
     * are excluded because their confirm was never sent; the membership-check
     * worker owns them, including their deadline (Task #14242).
     * Ordered ascending by id for the scheduler's cursor.
     *
     * @param requestedHoldExpiresBefore expiry cutoff of a requested order
     * @param requestedUpdatedBefore legacy cutoff of a requested order
     * @param provisionedHoldExpiresBefore expiry cutoff of a provisioned order
     * @param provisionedUpdatedBefore legacy cutoff of a provisioned order
     * @param afterId keyset cursor: only rows with {@code id > afterId}
     * @param limit maximum number of rows to return in this page
     * @return the page of overdue orders, ordered ascending by id
     */
    @Query("""
        SELECT o FROM OrderEntity o
        WHERE o.deleted = false AND o.reviewReason IS NULL AND o.id > :afterId
          AND ((o.status = ar.edu.utn.frc.tup.p4.models.enums.OrderStatus.ITEM_PROVISION_REQUESTED
                AND (o.holdExpiresAt < :requestedHoldExpiresBefore
                     OR (o.holdExpiresAt IS NULL AND o.updatedAt < :requestedUpdatedBefore)))
            OR (o.status = ar.edu.utn.frc.tup.p4.models.enums.OrderStatus.ITEM_PROVISIONED
                AND o.membershipCheckPending = false
                AND (o.holdExpiresAt < :provisionedHoldExpiresBefore
                     OR (o.holdExpiresAt IS NULL AND o.updatedAt < :provisionedUpdatedBefore))))
        ORDER BY o.id ASC""")
    List<OrderEntity> findOverdueAwaitingConfirmation(
            @Param("requestedHoldExpiresBefore") LocalDateTime requestedHoldExpiresBefore,
            @Param("requestedUpdatedBefore") LocalDateTime requestedUpdatedBefore,
            @Param("provisionedHoldExpiresBefore") LocalDateTime provisionedHoldExpiresBefore,
            @Param("provisionedUpdatedBefore") LocalDateTime provisionedUpdatedBefore,
            @Param("afterId") Long afterId, Limit limit);

    /**
     * Atomically claims a provisioned order awaiting membership check
     * by clearing
     * {@code membershipCheckPending} and incrementing its version (Task #14242).
     * Returns 1 for the single caller that wins (atomic across threads
     * and instances),
     * or 0 when the order was already claimed, deleted, or in a different
     * status.
     *
     * @param id order identifier to claim
     * @return 1 when claimed, 0 otherwise
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE OrderEntity o
        SET o.membershipCheckPending = false, o.version = o.version + 1
        WHERE o.id = :id AND o.membershipCheckPending = true AND o.deleted = false
          AND o.status = ar.edu.utn.frc.tup.p4.models.enums.OrderStatus.ITEM_PROVISIONED""")
    int claimMembershipCheck(@Param("id") Long id);

    /**
     * Finds a keyset-paged page of order IDs pending membership revalidation
     * at {@code ITEM_PROVISIONED} (Task #14242).
     *
     * @param afterId keyset cursor: only rows with {@code id > afterId}
     * @param limit maximum number of IDs to return in this page
     * @return page of pending order IDs, ordered ascending by id
     */
    @Query("""
        SELECT o.id FROM OrderEntity o
        WHERE o.deleted = false AND o.reviewReason IS NULL AND o.membershipCheckPending = true
          AND o.status = ar.edu.utn.frc.tup.p4.models.enums.OrderStatus.ITEM_PROVISIONED
          AND o.id > :afterId
        ORDER BY o.id ASC""")
    List<Long> findPendingMembershipCheckIds(@Param("afterId") Long afterId, Limit limit);

    /**
     * Groups the closed orders of a course by offer, status and cancellation
     * reason, counting them and adding their applied price. Deleted orders and
     * orders outside the window are left out. Runs in the database, so a course
     * with many orders is not loaded into memory.
     *
     * @param organizationId organization the orders must belong to
     * @param courseId course cohort identifier
     * @param statuses closed statuses to include
     * @param fromInclusive first instant of the window
     * @param toExclusive first instant after the window
     * @return one row per offer, status and cancellation reason
     */
    @Query("""
            SELECT o.offerId AS offerId,
                   o.status AS status,
                   o.cancellationReason AS cancellationReason,
                   COUNT(o) AS orders,
                   SUM(o.appliedPrice) AS coins
            FROM OrderEntity o
            WHERE o.organizationId = :organizationId
              AND o.courseId = :courseId
              AND o.orderKind = ar.edu.utn.frc.tup.p4.models.enums.OrderKind.DIRECT
              AND o.deleted = false
              AND o.status IN :statuses
              AND o.createdAt >= :fromInclusive
              AND o.createdAt < :toExclusive
            GROUP BY o.offerId, o.status, o.cancellationReason
            """)
    List<OrderSalesView> summarizeSales(
            @Param("organizationId") UUID organizationId,
            @Param("courseId") String courseId,
            @Param("statuses") List<OrderStatus> statuses,
            @Param("fromInclusive") LocalDateTime fromInclusive,
            @Param("toExclusive") LocalDateTime toExclusive
    );

    /**
     * Groups the closed orders of every course by course, offer, status and
     * cancellation reason, with the same filters as {@link #summarizeSales} (issue
     * #272). Each course's rows are exactly the rows that {@link #summarizeSales}
     * returns for it, so the platform total is the sum of the per-course totals in the
     * caller's organization. Runs in the database, in one query.
     *
     * @param organizationId organization whose courses are summarized
     * @param statuses closed statuses to include
     * @param fromInclusive first instant of the window
     * @param toExclusive first instant after the window
     * @return one row per course, offer, status and cancellation reason
     */
    @Query("""
            SELECT o.courseId AS courseId,
                   o.offerId AS offerId,
                   o.status AS status,
                   o.cancellationReason AS cancellationReason,
                   COUNT(o) AS orders,
                   SUM(o.appliedPrice) AS coins
            FROM OrderEntity o
            WHERE o.orderKind = ar.edu.utn.frc.tup.p4.models.enums.OrderKind.DIRECT
              AND o.organizationId = :organizationId
              AND o.deleted = false
              AND o.status IN :statuses
              AND o.createdAt >= :fromInclusive
              AND o.createdAt < :toExclusive
            GROUP BY o.courseId, o.offerId, o.status, o.cancellationReason
            """)
    List<PlatformOrderSalesView> summarizePlatformSales(
            @Param("organizationId") UUID organizationId,
            @Param("statuses") List<OrderStatus> statuses,
            @Param("fromInclusive") LocalDateTime fromInclusive,
            @Param("toExclusive") LocalDateTime toExclusive
    );

    /**
     * Sums the lives granted by the student's orders of the given item type
     * still in flight in the course (US-6268 T02 review): orders already
     * charged or about to be, whose lives Accounting has not credited yet, so
     * {@code currentLives} does not count them. An offer without
     * {@code livesGranted} counts as one life.
     *
     * @param organizationId organization the orders must belong to
     * @param studentId student identifier
     * @param courseId course cohort identifier
     * @param itemType always {@code LIFE}
     * @param statuses the non-terminal statuses to count
     * @return the lives in flight, {@code 0} when there are none
     */
    @Query("""
        SELECT COALESCE(SUM(COALESCE(f.livesGranted, 1)), 0)
        FROM OrderEntity o, CourseCatalogOfferEntity f
        WHERE f.id = o.offerId AND o.organizationId = :organizationId AND o.studentId = :studentId
          AND o.courseId = :courseId
          AND o.itemType = :itemType AND o.status IN :statuses AND o.deleted = false""")
    long sumLivesInFlight(@Param("organizationId") UUID organizationId, @Param("studentId") String studentId,
            @Param("courseId") String courseId,
            @Param("itemType") ItemType itemType, @Param("statuses") Collection<OrderStatus> statuses);

    /**
     * Persists the {@code orderRef} of a legacy order created before the
     * column existed (US-6268 T03 review). {@code order_ref} is
     * {@code updatable = false}, so setting it on the managed entity is never
     * written; this explicit update is, and only while it is still null, so an
     * existing reference is never overwritten.
     *
     * @param id internal order identifier
     * @param orderRef the reference to assign
     * @return {@code 1} when assigned, {@code 0} when the order already had one
     */
    @Modifying
    @Query("UPDATE OrderEntity o SET o.orderRef = :orderRef WHERE o.id = :id AND o.orderRef IS NULL")
    int assignMissingOrderRef(@Param("id") Long id, @Param("orderRef") UUID orderRef);

    /**
     * Counts, per chest, the student's orders of those chests in the given
     * statuses created from {@code since} on (US-12004 T03 / Task #12018).
     * The period start is never {@code null} here: PostgreSQL cannot type a
     * parameter compared only with {@code IS NULL} (issue 303), so the count
     * without a start is {@link #countChestPurchasesEver}. A direct order
     * never has a {@code chestId} ({@code chk_orders_kind_consistency}).
     *
     * @param organizationId organization the orders must belong to
     * @param chestIds chests to count, not empty
     * @param studentId student whose orders are counted
     * @param statuses statuses that consume quota
     * @param since inclusive start of the period
     * @return one row per chest with at least one order; chests without
     *         orders are absent
     */
    @Query("""
        SELECT o.chestId AS chestId, COUNT(o) AS purchases FROM OrderEntity o
        WHERE o.organizationId = :organizationId AND o.chestId IN :chestIds AND o.studentId = :studentId
          AND o.deleted = false AND o.status IN :statuses
          AND o.createdAt >= :since
        GROUP BY o.chestId""")
    List<ChestPurchaseCountView> countChestPurchasesSince(
            @Param("organizationId") UUID organizationId,
            @Param("chestIds") Collection<Long> chestIds,
            @Param("studentId") String studentId,
            @Param("statuses") Collection<OrderStatus> statuses,
            @Param("since") LocalDateTime since);

    /**
     * Counts, per chest, all the student's orders of those chests in the
     * given statuses, with no period start (US-12004 T03 / Task #12018).
     *
     * @param organizationId organization the orders must belong to
     * @param chestIds chests to count, not empty
     * @param studentId student whose orders are counted
     * @param statuses statuses that consume quota
     * @return one row per chest with at least one order; chests without
     *         orders are absent
     */
    @Query("""
        SELECT o.chestId AS chestId, COUNT(o) AS purchases FROM OrderEntity o
        WHERE o.organizationId = :organizationId AND o.chestId IN :chestIds AND o.studentId = :studentId
          AND o.deleted = false AND o.status IN :statuses
        GROUP BY o.chestId""")
    List<ChestPurchaseCountView> countChestPurchasesEver(
            @Param("organizationId") UUID organizationId,
            @Param("chestIds") Collection<Long> chestIds,
            @Param("studentId") String studentId,
            @Param("statuses") Collection<OrderStatus> statuses);

    /**
     * Lists the confirmed, not deleted orders of a course created inside a
     * window, direct and chest purchases alike, for the course sales history.
     * The window has the same bounds as {@link #summarizeSales}.
     *
     * @param organizationId organization the orders must belong to
     * @param courseId course cohort identifier
     * @param fromInclusive first instant of the window
     * @param toExclusive first instant after the window
     * @return the confirmed orders of the window, in no particular order
     */
    @Query("""
            SELECT o FROM OrderEntity o
            WHERE o.organizationId = :organizationId
              AND o.courseId = :courseId
              AND o.deleted = false
              AND o.status = ar.edu.utn.frc.tup.p4.models.enums.OrderStatus.CONFIRMED
              AND o.createdAt >= :fromInclusive
              AND o.createdAt < :toExclusive
            """)
    List<OrderEntity> findConfirmedInWindow(
            @Param("organizationId") UUID organizationId,
            @Param("courseId") String courseId,
            @Param("fromInclusive") LocalDateTime fromInclusive,
            @Param("toExclusive") LocalDateTime toExclusive);

    /**
     * Lists the confirmed, not deleted orders of a course created inside a
     * window whose orderRef is one of the given ones, for the course sales
     * history filtered by {@code order_ref} (issue #437). Same bounds as
     * {@link #findConfirmedInWindow}; reads only the requested rows through
     * the unique {@code order_ref} index instead of the whole window.
     *
     * @param organizationId organization the orders must belong to
     * @param courseId course cohort identifier
     * @param fromInclusive first instant of the window
     * @param toExclusive first instant after the window
     * @param orderRefs canonical references of the orders, not empty
     * @return the matching confirmed orders, in no particular order
     */
    @Query("""
            SELECT o FROM OrderEntity o
            WHERE o.organizationId = :organizationId
              AND o.courseId = :courseId
              AND o.deleted = false
              AND o.status = ar.edu.utn.frc.tup.p4.models.enums.OrderStatus.CONFIRMED
              AND o.createdAt >= :fromInclusive
              AND o.createdAt < :toExclusive
              AND o.orderRef IN :orderRefs
            """)
    List<OrderEntity> findConfirmedInWindowByOrderRefIn(
            @Param("organizationId") UUID organizationId,
            @Param("courseId") String courseId,
            @Param("fromInclusive") LocalDateTime fromInclusive,
            @Param("toExclusive") LocalDateTime toExclusive,
            @Param("orderRefs") Collection<UUID> orderRefs);

    /**
     * Robot skin templates the student has in orders with any of the given
     * statuses, in any course of the organization. The template is resolved
     * by joining {@code offer_id} with the offer (also a withdrawn one),
     * because the order does not store it. Read only.
     *
     * @param organizationId organization of the student
     * @param studentId student
     * @param statuses order statuses to consider
     * @param templateIds skin templates to look for
     * @return templates found, without repeats
     */
    @Query("""
        SELECT DISTINCT offer.templateId FROM OrderEntity o, CourseCatalogOfferEntity offer
        WHERE offer.id = o.offerId
          AND o.organizationId = :organizationId AND offer.organizationId = :organizationId
          AND o.studentId = :studentId AND o.deleted = false
          AND o.status IN :statuses
          AND o.itemType = ar.edu.utn.frc.tup.p4.models.enums.ItemType.ROBOT_SKIN
          AND offer.templateId IN :templateIds""")
    List<String> findRobotSkinTemplateIds(@Param("organizationId") UUID organizationId,
            @Param("studentId") String studentId, @Param("statuses") Collection<OrderStatus> statuses,
            @Param("templateIds") Collection<String> templateIds);
}
