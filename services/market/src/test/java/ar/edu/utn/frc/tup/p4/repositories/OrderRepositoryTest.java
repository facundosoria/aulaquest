package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.data.domain.Limit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
class OrderRepositoryTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String COURSE_ID_OTHER = "COURSE_ALGO1_2026";
    private static final String STUDENT_ID_A = "STUDENT_501";
    private static final String STUDENT_ID_B = "STUDENT_502";
    private static final String SAMPLE_FINGERPRINT = "a".repeat(64);

    /** "Now" of the findOverdueAwaitingConfirmation cases, in UTC. */
    private static final LocalDateTime OVERDUE_NOW = LocalDateTime.of(2026, 10, 5, 15, 0);

    private static final Pageable FIRST_PAGE =
            PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private TestEntityManager entityManager;

    private CourseCatalogOfferEntity buildOffer(Integer coinPrice) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("TEMPLATE_1")
                .itemType(ItemType.LIFE)
                .customName("Vida extra")
                .coinPrice(coinPrice)
                .build();
    }

    private OrderEntity buildOrder(String studentId, String idempotencyKey) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(studentId)
                .offerId(1L)
                .appliedPrice(new BigDecimal("10"))
                .status(OrderStatus.CREATED)
                .idempotencyKey(idempotencyKey)
                .build();
    }

    private OrderEntity buildOrder(String studentId, String courseId, String idempotencyKey, boolean deleted) {
        OrderEntity order = buildOrder(studentId, idempotencyKey);
        order.setCourseId(courseId);
        order.setDeleted(deleted);
        return order;
    }

    private OrderEntity persistOrderCreatedAt(String studentId, String idempotencyKey, LocalDateTime createdAt) {
        OrderEntity order = buildOrder(studentId, idempotencyKey);
        order.setCreatedAt(createdAt);
        order.setUpdatedAt(createdAt);
        return orderRepository.saveAndFlush(order);
    }

    private OrderEntity buildGrantedOrder(String idempotencyKey, LocalDateTime holdExpiresAt,
            LocalDateTime updatedAt, boolean deleted) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID_A)
                .offerId(1L)
                .appliedPrice(new BigDecimal("10"))
                .status(OrderStatus.HOLD_GRANTED)
                .holdId("hld-" + idempotencyKey)
                .holdExpiresAt(holdExpiresAt)
                .idempotencyKey(idempotencyKey)
                .updatedAt(updatedAt)
                .deleted(deleted)
                .build();
    }

    @Test
    @DisplayName("Persists and rehydrates every field, including nullable holdId and stockReservationId")
    void save_shouldPersistAndRehydrateEveryField_whenAllFieldsAreProvided() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-a");
        order.setHoldId(null);
        order.setStockReservationId(null);

        OrderEntity saved = orderRepository.saveAndFlush(order);
        OrderEntity reloaded = orderRepository.findById(saved.getId()).orElseThrow();

        assertNotNull(reloaded.getId());
        assertEquals(COURSE_ID, reloaded.getCourseId());
        assertEquals(STUDENT_ID_A, reloaded.getStudentId());
        assertEquals(1L, reloaded.getOfferId());
        assertEquals(OrderStatus.CREATED, reloaded.getStatus());
        assertEquals("idem-key-a", reloaded.getIdempotencyKey());
        assertNull(reloaded.getHoldId());
        assertNull(reloaded.getStockReservationId());
        assertNotNull(reloaded.getCreatedAt());
        assertNotNull(reloaded.getUpdatedAt());
    }

    @Test
    @DisplayName("deleted defaults to false and survives a logical-delete update without removing the row")
    void save_shouldDefaultDeletedFalseAndSurviveLogicalDelete_whenOrderIsUpdated() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-b");

        OrderEntity saved = orderRepository.saveAndFlush(order);
        assertFalse(orderRepository.findById(saved.getId()).orElseThrow().getDeleted());

        saved.setDeleted(true);
        orderRepository.saveAndFlush(saved);

        OrderEntity reloaded = orderRepository.findById(saved.getId()).orElseThrow();
        assertTrue(reloaded.getDeleted());
    }

    @Test
    @DisplayName("appliedPrice rehydrates at scale 2 and matches the original via compareTo")
    void save_shouldNormalizeAppliedPriceToScaleTwo_whenReloaded() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-c");
        order.setAppliedPrice(new BigDecimal("10"));

        OrderEntity saved = orderRepository.saveAndFlush(order);
        OrderEntity reloaded = orderRepository.findById(saved.getId()).orElseThrow();

        assertEquals(2, reloaded.getAppliedPrice().scale());
        assertEquals(0, new BigDecimal("10.00").compareTo(reloaded.getAppliedPrice()));
    }

    @Test
    @DisplayName("A second order reusing an idempotencyKey by the same student is rejected by the unique constraint")
    void saveAndFlush_shouldThrowDataIntegrityViolation_whenIdempotencyKeyIsReusedBySameStudent() {
        orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "shared-idem-key"));

        assertThrows(DataIntegrityViolationException.class,
                () -> orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "shared-idem-key")));
    }

    @Test
    @DisplayName("A second order reusing an idempotencyKey by another student succeeds under the composite constraint")
    void saveAndFlush_shouldSucceed_whenIdempotencyKeyIsReusedByDifferentStudent() {
        orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "shared-idem-key-diff"));
        OrderEntity second = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_B, "shared-idem-key-diff"));

        assertNotNull(second.getId());
    }

    @Test
    @DisplayName("A second order reusing an orderRef is rejected by the unique constraint")
    void saveAndFlush_shouldThrowDataIntegrityViolation_whenOrderRefIsReused() {
        UUID sharedRef = UUID.randomUUID();
        OrderEntity first = buildOrder(STUDENT_ID_A, "idem-key-ref-a");
        first.setOrderRef(sharedRef);
        orderRepository.saveAndFlush(first);

        OrderEntity second = buildOrder(STUDENT_ID_B, "idem-key-ref-b");
        second.setOrderRef(sharedRef);

        assertThrows(DataIntegrityViolationException.class,
                () -> orderRepository.saveAndFlush(second));
    }

    @Test
    @DisplayName("orderRef is immutable: updates to persisted entity do not change orderRef in database")
    void saveAndFlush_shouldNotUpdateOrderRef_whenEntityIsUpdated() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-immutable-ref");
        OrderEntity saved = orderRepository.saveAndFlush(order);
        UUID originalRef = saved.getOrderRef();
        assertNotNull(originalRef);

        saved.setOrderRef(UUID.randomUUID());
        orderRepository.saveAndFlush(saved);
        entityManager.clear();

        OrderEntity reloaded = orderRepository.findById(saved.getId()).orElseThrow();
        assertEquals(originalRef, reloaded.getOrderRef());
    }

    @Test
    @DisplayName("findByOrderRef returns the order when the reference matches")
    void findByOrderRef_shouldReturnOrder_whenOrderRefMatches() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-ref-c");
        OrderEntity saved = orderRepository.saveAndFlush(order);

        assertNotNull(saved.getOrderRef());
        Optional<OrderEntity> found = orderRepository.findByOrderRef(saved.getOrderRef());

        assertTrue(found.isPresent());
        assertEquals(saved.getId(), found.get().getId());
    }

    @Test
    @DisplayName("findByOrderRef returns empty when orderRef does not exist")
    void findByOrderRef_shouldReturnEmpty_whenOrderRefDoesNotExist() {
        Optional<OrderEntity> found = orderRepository.findByOrderRef(UUID.randomUUID());

        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("the idempotency key lookup returns the order, including its requestFingerprint")
    void findByIdempotencyKey_shouldReturnOrderWithFingerprint_whenKeyExists() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-with-fingerprint");
        order.setRequestFingerprint(SAMPLE_FINGERPRINT);
        orderRepository.saveAndFlush(order);

        Optional<OrderEntity> found = orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(
                TestOrganizations.ORG_A, "idem-key-with-fingerprint", STUDENT_ID_A);

        assertTrue(found.isPresent());
        assertEquals(SAMPLE_FINGERPRINT, found.get().getRequestFingerprint());
    }

    @Test
    @DisplayName("the idempotency key lookup returns empty when the key is unknown")
    void findByIdempotencyKey_shouldReturnEmpty_whenKeyIsUnknown() {
        Optional<OrderEntity> found = orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(
                TestOrganizations.ORG_A, "unknown-key", STUDENT_ID_A);

        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("the idempotency key lookup still returns a soft-deleted order: a consumed key stays consumed")
    void findByIdempotencyKey_shouldReturnOrder_whenOrderIsSoftDeleted() {
        OrderEntity order = buildOrder(STUDENT_ID_A, COURSE_ID, "idem-key-deleted", true);
        orderRepository.saveAndFlush(order);

        Optional<OrderEntity> found = orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(
                TestOrganizations.ORG_A, "idem-key-deleted", STUDENT_ID_A);

        assertTrue(found.isPresent());
        assertTrue(found.get().getDeleted());
    }

    @Test
    @DisplayName("the same student and idempotency key coexist in two organizations, each seeing only its own")
    void idempotencyKey_shouldBeScopedByOrganization() {
        OrderEntity inA = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "idem-key-two-orgs"));
        OrderEntity inB = buildOrder(STUDENT_ID_A, "idem-key-two-orgs");
        inB.setOrganizationId(TestOrganizations.ORG_B);
        inB = orderRepository.saveAndFlush(inB);

        assertEquals(inA.getId(), orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(
                TestOrganizations.ORG_A, "idem-key-two-orgs", STUDENT_ID_A).orElseThrow().getId());
        assertEquals(inB.getId(), orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(
                TestOrganizations.ORG_B, "idem-key-two-orgs", STUDENT_ID_A).orElseThrow().getId());
    }

    @Test
    @DisplayName("an order of another organization is not found by id, by orderRef or in the student's page")
    void finders_shouldNotFindAnOrderOfAnotherOrganization() {
        OrderEntity order = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "idem-key-foreign"));

        assertTrue(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(
                TestOrganizations.ORG_B, order.getId(), STUDENT_ID_A).isEmpty());
        assertTrue(orderRepository.findByOrganizationIdAndOrderRefAndStudentIdAndDeletedFalse(
                TestOrganizations.ORG_B, order.getOrderRef(), STUDENT_ID_A).isEmpty());
        assertTrue(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(
                TestOrganizations.ORG_B, order.getId()).isEmpty());
        assertTrue(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(
                TestOrganizations.ORG_B, STUDENT_ID_A, order.getCourseId(),
                org.springframework.data.domain.Pageable.unpaged()).isEmpty());
        assertTrue(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(
                TestOrganizations.ORG_A, order.getId()).isPresent());
    }

    @Test
    @DisplayName("findByIdempotencyKeyAndStudentId returns the order when key and student match")
    void findByIdempotencyKeyAndStudentId_shouldReturnOrder_whenKeyAndStudentMatch() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-scoped");
        order.setRequestFingerprint(SAMPLE_FINGERPRINT);
        orderRepository.saveAndFlush(order);

        Optional<OrderEntity> found =
                orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, "idem-key-scoped", STUDENT_ID_A);

        assertTrue(found.isPresent());
        assertEquals(SAMPLE_FINGERPRINT, found.get().getRequestFingerprint());
    }

    @Test
    @DisplayName("findByIdempotencyKeyAndStudentId returns empty when key belongs to another student")
    void findByIdempotencyKeyAndStudentId_shouldReturnEmpty_whenKeyBelongsToAnotherStudent() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-scoped");
        orderRepository.saveAndFlush(order);

        Optional<OrderEntity> found =
                orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, "idem-key-scoped", STUDENT_ID_B);

        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("findByIdempotencyKeyAndStudentId returns soft-deleted order for the matching student")
    void findByIdempotencyKeyAndStudentId_shouldReturnOrder_whenSoftDeletedAndStudentMatches() {
        OrderEntity order = buildOrder(STUDENT_ID_A, COURSE_ID, "idem-key-scoped-del", true);
        orderRepository.saveAndFlush(order);

        Optional<OrderEntity> found =
                orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, "idem-key-scoped-del", STUDENT_ID_A);

        assertTrue(found.isPresent());
        assertTrue(found.get().getDeleted());
    }

    @Test
    @DisplayName("An order persists successfully when requestFingerprint is null")
    void save_shouldPersistOrder_whenRequestFingerprintIsNull() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-no-fingerprint");
        order.setRequestFingerprint(null);

        OrderEntity saved = orderRepository.saveAndFlush(order);
        OrderEntity reloaded = orderRepository.findById(saved.getId()).orElseThrow();

        assertNull(reloaded.getRequestFingerprint());
    }

    @Test
    @DisplayName("createdAt and updatedAt are assigned automatically at creation")
    void save_shouldAssignCreatedAtAndUpdatedAt_whenOrderIsNew() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-d");

        LocalDateTime before = LocalDateTime.now().minusSeconds(1);
        OrderEntity saved = orderRepository.saveAndFlush(order);

        assertTrue(saved.getCreatedAt().isAfter(before));
        assertTrue(saved.getUpdatedAt().isAfter(before));
    }

    @Test
    @DisplayName("appliedPrice snapshot is immune to a later price change on the referenced offer (RF-CFG-06)")
    void save_shouldKeepAppliedPriceUnchanged_whenReferencedOfferPriceChangesAfterOrderCreation() {
        CourseCatalogOfferEntity offer = offerRepository.saveAndFlush(buildOffer(1000));
        OrderEntity order = buildOrder(STUDENT_ID_A, "idem-key-e");
        order.setOfferId(offer.getId());
        order.setAppliedPrice(BigDecimal.valueOf(offer.getCoinPrice()));
        Long orderId = orderRepository.saveAndFlush(order).getId();

        offer.setCoinPrice(500);
        offerRepository.saveAndFlush(offer);

        OrderEntity reloadedOrder = orderRepository.findById(orderId).orElseThrow();
        CourseCatalogOfferEntity reloadedOffer = offerRepository.findById(offer.getId()).orElseThrow();

        assertEquals(0, new BigDecimal("1000.00").compareTo(reloadedOrder.getAppliedPrice()));
        assertEquals(500, reloadedOffer.getCoinPrice());
    }

    @Test
    @DisplayName("Listing returns only the caller's non-deleted orders of the requested course")
    void findByStudentIdAndCourseIdAndDeletedFalse_shouldReturnOnlyOwnLiveOrdersOfThatCourse_whenOtherRowsExist() {
        OrderEntity own = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, COURSE_ID, "idem-own", false));
        orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, COURSE_ID_OTHER, "idem-other-course", false));
        orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, COURSE_ID, "idem-own-deleted", true));
        orderRepository.saveAndFlush(buildOrder(STUDENT_ID_B, COURSE_ID, "idem-foreign", false));

        Page<OrderEntity> page =
                orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID_A, COURSE_ID, FIRST_PAGE);

        assertEquals(1, page.getTotalElements());
        assertEquals(own.getId(), page.getContent().get(0).getId());
    }

    @Test
    @DisplayName("Listing orders the page by createdAt descending")
    void findByStudentIdAndCourseIdAndDeletedFalse_shouldReturnNewestFirst_whenOrdersWereCreatedOnDifferentDates() {
        LocalDateTime base = LocalDateTime.now().minusDays(10);
        OrderEntity oldest = persistOrderCreatedAt(STUDENT_ID_A, "idem-oldest", base);
        OrderEntity newest = persistOrderCreatedAt(STUDENT_ID_A, "idem-newest", base.plusDays(5));
        OrderEntity middle = persistOrderCreatedAt(STUDENT_ID_A, "idem-middle", base.plusDays(2));

        Page<OrderEntity> page =
                orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID_A, COURSE_ID, FIRST_PAGE);

        List<Long> ids = page.getContent().stream().map(OrderEntity::getId).toList();
        assertEquals(List.of(newest.getId(), middle.getId(), oldest.getId()), ids);
    }

    @Test
    @DisplayName("Listing reports totalElements and totalPages for a 37-row history at size 20")
    void findByStudentIdAndCourseIdAndDeletedFalse_shouldReportPaginationMetadata_whenHistoryExceedsOnePage() {
        for (int i = 0; i < 37; i++) {
            orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "idem-page-" + i));
        }

        Page<OrderEntity> page =
                orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID_A, COURSE_ID, FIRST_PAGE);

        assertEquals(20, page.getContent().size());
        assertEquals(37, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
        assertEquals(0, page.getNumber());
    }

    @Test
    @DisplayName("Listing returns an empty page when the student has no purchases in that course")
    void findByStudentIdAndCourseIdAndDeletedFalse_shouldReturnEmptyPage_whenStudentHasNoOrders() {
        Page<OrderEntity> page =
                orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID_A, COURSE_ID, FIRST_PAGE);

        assertTrue(page.getContent().isEmpty());
        assertEquals(0, page.getTotalElements());
    }

    @Test
    @DisplayName("Listing by orderRefs returns only the caller's live orders of that course among them (#437)")
    void findByOrderRefIn_shouldReturnOnlyOwnLiveOrdersOfThatCourse_whenForeignRefsAreRequested() {
        OrderEntity first = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, COURSE_ID, "idem-ref-1", false));
        OrderEntity second = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, COURSE_ID, "idem-ref-2", false));
        orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, COURSE_ID, "idem-ref-unasked", false));
        OrderEntity otherCourse = orderRepository.saveAndFlush(
                buildOrder(STUDENT_ID_A, COURSE_ID_OTHER, "idem-ref-other-course", false));
        OrderEntity deleted = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, COURSE_ID, "idem-ref-deleted", true));
        OrderEntity foreign = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_B, COURSE_ID, "idem-ref-foreign", false));

        Page<OrderEntity> page = orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndOrderRefInAndDeletedFalse(
                TestOrganizations.ORG_A, STUDENT_ID_A, COURSE_ID,
                List.of(first.getOrderRef(), second.getOrderRef(), otherCourse.getOrderRef(), deleted.getOrderRef(),
                        foreign.getOrderRef(), UUID.randomUUID()),
                FIRST_PAGE);

        assertEquals(2, page.getTotalElements());
        assertEquals(Set.of(first.getId(), second.getId()),
                page.getContent().stream().map(OrderEntity::getId).collect(Collectors.toSet()));
    }

    @Test
    @DisplayName("Sales history by orderRefs keeps only the confirmed live orders of the course in the window (#437)")
    void findConfirmedInWindowByOrderRefIn_shouldKeepOnlyConfirmedLiveOrdersOfTheCourseInTheWindow() {
        LocalDateTime inside = LocalDateTime.of(2026, 10, 15, 12, 0);
        OrderEntity confirmed = persistConfirmed(STUDENT_ID_A, COURSE_ID, "idem-sales-ok", inside, false);
        OrderEntity otherStudent = persistConfirmed(STUDENT_ID_B, COURSE_ID, "idem-sales-b", inside, false);
        persistConfirmed(STUDENT_ID_A, COURSE_ID, "idem-sales-unasked", inside, false);
        OrderEntity otherCourse = persistConfirmed(STUDENT_ID_A, COURSE_ID_OTHER, "idem-sales-course", inside, false);
        OrderEntity deleted = persistConfirmed(STUDENT_ID_A, COURSE_ID, "idem-sales-deleted", inside, true);
        OrderEntity outside = persistConfirmed(STUDENT_ID_A, COURSE_ID, "idem-sales-outside",
                inside.plusMonths(1), false);
        OrderEntity pending = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "idem-sales-pending"));

        List<OrderEntity> rows = orderRepository.findConfirmedInWindowByOrderRefIn(TestOrganizations.ORG_A,
                COURSE_ID, LocalDateTime.of(2026, 10, 1, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0),
                List.of(confirmed.getOrderRef(), otherStudent.getOrderRef(), otherCourse.getOrderRef(),
                        deleted.getOrderRef(), outside.getOrderRef(), pending.getOrderRef()));

        assertEquals(Set.of(confirmed.getId(), otherStudent.getId()),
                rows.stream().map(OrderEntity::getId).collect(Collectors.toSet()));
    }

    private OrderEntity persistConfirmed(String studentId, String courseId, String idempotencyKey,
            LocalDateTime createdAt, boolean deleted) {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .studentId(studentId)
                .offerId(1L)
                .appliedPrice(new BigDecimal("10"))
                .status(OrderStatus.CONFIRMED)
                .idempotencyKey(idempotencyKey)
                .deleted(deleted)
                .build();
        order.setCreatedAt(createdAt);
        order.setUpdatedAt(createdAt);
        return orderRepository.saveAndFlush(order);
    }

    @Test
    @DisplayName("Detail resolves when the order is owned by the caller and not deleted")
    void findByIdAndStudentIdAndDeletedFalse_shouldReturnOrder_whenOwnedAndNotDeleted() {
        OrderEntity own = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "idem-detail-own"));

        Optional<OrderEntity> found = orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, own.getId(), STUDENT_ID_A);

        assertTrue(found.isPresent());
        assertEquals(own.getId(), found.orElseThrow().getId());
    }

    @Test
    @DisplayName("Detail is empty for an order belonging to another student")
    void findByIdAndStudentIdAndDeletedFalse_shouldReturnEmpty_whenOrderBelongsToAnotherStudent() {
        OrderEntity foreign = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_B, "idem-detail-foreign"));

        Optional<OrderEntity> found =
                orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, foreign.getId(), STUDENT_ID_A);

        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("Detail is empty for an identifier matching no order")
    void findByIdAndStudentIdAndDeletedFalse_shouldReturnEmpty_whenOrderDoesNotExist() {
        Optional<OrderEntity> found = orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 9999L, STUDENT_ID_A);

        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("Detail is empty for the caller's own soft-deleted order")
    void findByIdAndStudentIdAndDeletedFalse_shouldReturnEmpty_whenOwnOrderIsSoftDeleted() {
        OrderEntity deleted =
                orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, COURSE_ID, "idem-detail-deleted", true));

        Optional<OrderEntity> found =
                orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, deleted.getId(), STUDENT_ID_A);

        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("version starts at 0, increments on update, and rejects a stale concurrent write")
    void version_shouldStartAtZeroAndIncrementOnUpdate_andRejectAStaleWrite() {
        OrderEntity saved = orderRepository.saveAndFlush(buildOrder(STUDENT_ID_A, "idem-version"));
        assertEquals(0L, saved.getVersion());

        saved.setCourseId(COURSE_ID_OTHER);
        OrderEntity updated = orderRepository.saveAndFlush(saved);
        assertEquals(1L, updated.getVersion());

        entityManager.clear();
        OrderEntity copyA = orderRepository.findById(updated.getId()).orElseThrow();
        entityManager.clear();
        OrderEntity copyB = orderRepository.findById(updated.getId()).orElseThrow();
        entityManager.clear();

        copyA.setCourseId(COURSE_ID);
        orderRepository.saveAndFlush(copyA);

        copyB.setCourseId(COURSE_ID_OTHER);
        assertThrows(ObjectOptimisticLockingFailureException.class, () -> orderRepository.saveAndFlush(copyB));
    }

    @Test
    @DisplayName("findLapsedGrantedHolds selects a HOLD_GRANTED order whose holdExpiresAt is in the past")
    void findLapsedGrantedHolds_shouldSelectOrder_whenHoldExpiresAtIsInThePast() {
        LocalDateTime now = LocalDateTime.now();
        OrderEntity order = orderRepository.saveAndFlush(
                buildGrantedOrder("idem-lapsed-1", now.minusSeconds(1), now, false));

        List<OrderEntity> candidates = orderRepository.findLapsedGrantedHolds(
                OrderStatus.HOLD_GRANTED, now, now.minusSeconds(300), 0L, Limit.of(50));

        assertEquals(1, candidates.size());
        assertEquals(order.getId(), candidates.get(0).getId());
    }

    @Test
    @DisplayName("findLapsedGrantedHolds excludes a HOLD_GRANTED order whose holdExpiresAt is in the future")
    void findLapsedGrantedHolds_shouldExcludeOrder_whenHoldExpiresAtIsInTheFuture() {
        LocalDateTime now = LocalDateTime.now();
        orderRepository.saveAndFlush(buildGrantedOrder("idem-future-1", now.plusMinutes(5), now, false));

        List<OrderEntity> candidates = orderRepository.findLapsedGrantedHolds(
                OrderStatus.HOLD_GRANTED, now, now.minusSeconds(300), 0L, Limit.of(50));

        assertTrue(candidates.isEmpty());
    }

    @Test
    @DisplayName("findLapsedGrantedHolds compares holdExpiresAt against now in UTC (US-5219 T02)")
    void findLapsedGrantedHolds_shouldSelectByUtcExpiry_whenNowIsUtc() {
        LocalDateTime nowUtc = LocalDateTime.of(2026, 10, 5, 15, 0);
        LocalDateTime legacyCutoffLocal = LocalDateTime.of(2026, 10, 5, 11, 55);
        LocalDateTime updatedAtLocal = LocalDateTime.of(2026, 10, 5, 12, 0);
        OrderEntity lapsed = orderRepository.saveAndFlush(
                buildGrantedOrder("idem-utc-lapsed", nowUtc.minusMinutes(1), updatedAtLocal, false));
        orderRepository.saveAndFlush(
                buildGrantedOrder("idem-utc-pending", nowUtc.plusMinutes(1), updatedAtLocal, false));

        List<OrderEntity> candidates = orderRepository.findLapsedGrantedHolds(
                OrderStatus.HOLD_GRANTED, nowUtc, legacyCutoffLocal, 0L, Limit.of(50));

        assertEquals(1, candidates.size());
        assertEquals(lapsed.getId(), candidates.get(0).getId());
    }

    @Test
    @DisplayName("findLapsedGrantedHolds selects a legacy order with a null holdExpiresAt past the TTL fallback")
    void findLapsedGrantedHolds_shouldSelectOrder_whenExpiryIsNullAndUpdatedAtPastTtl() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime legacyCutoff = now.minusSeconds(300);
        OrderEntity order = orderRepository.saveAndFlush(
                buildGrantedOrder("idem-legacy-1", null, now.minusSeconds(301), false));

        List<OrderEntity> candidates = orderRepository.findLapsedGrantedHolds(
                OrderStatus.HOLD_GRANTED, now, legacyCutoff, 0L, Limit.of(50));

        assertEquals(1, candidates.size());
        assertEquals(order.getId(), candidates.get(0).getId());
    }

    @Test
    @DisplayName("findLapsedGrantedHolds excludes a legacy order with a null holdExpiresAt still within its TTL")
    void findLapsedGrantedHolds_shouldExcludeOrder_whenExpiryIsNullAndWithinTtl() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime legacyCutoff = now.minusSeconds(300);
        orderRepository.saveAndFlush(buildGrantedOrder("idem-legacy-fresh", null, now.minusSeconds(10), false));

        List<OrderEntity> candidates = orderRepository.findLapsedGrantedHolds(
                OrderStatus.HOLD_GRANTED, now, legacyCutoff, 0L, Limit.of(50));

        assertTrue(candidates.isEmpty());
    }

    @Test
    @DisplayName("findLapsedGrantedHolds excludes other statuses and soft-deleted rows")
    void findLapsedGrantedHolds_shouldExcludeOtherStatusesAndDeletedRows() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime legacyCutoff = now.minusSeconds(300);

        OrderEntity holdRequested = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID_A)
                .offerId(1L)
                .appliedPrice(new BigDecimal("10"))
                .status(OrderStatus.HOLD_REQUESTED)
                .idempotencyKey("idem-other-1")
                .updatedAt(now)
                .deleted(false)
                .build();
        orderRepository.saveAndFlush(holdRequested);

        OrderEntity itemProvisionRequested = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID_A)
                .offerId(1L)
                .appliedPrice(new BigDecimal("10"))
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdExpiresAt(now.minusSeconds(1))
                .idempotencyKey("idem-other-2")
                .updatedAt(now)
                .deleted(false)
                .build();
        orderRepository.saveAndFlush(itemProvisionRequested);

        orderRepository.saveAndFlush(buildGrantedOrder("idem-other-3", now.minusSeconds(1), now, true));

        List<OrderEntity> candidates = orderRepository.findLapsedGrantedHolds(
                OrderStatus.HOLD_GRANTED, now, legacyCutoff, 0L, Limit.of(50));

        assertTrue(candidates.isEmpty());
    }

    @Test
    @DisplayName("findLapsedGrantedHolds honors afterId and Limit, ordered ascending by id")
    void findLapsedGrantedHolds_shouldHonorAfterIdAndLimit_orderedById() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime legacyCutoff = now.minusSeconds(300);
        OrderEntity first = orderRepository.saveAndFlush(buildGrantedOrder("idem-page-1", now.minusSeconds(1), now, false));
        OrderEntity second = orderRepository.saveAndFlush(buildGrantedOrder("idem-page-2", now.minusSeconds(1), now, false));
        orderRepository.saveAndFlush(buildGrantedOrder("idem-page-3", now.minusSeconds(1), now, false));

        List<OrderEntity> candidates = orderRepository.findLapsedGrantedHolds(
                OrderStatus.HOLD_GRANTED, now, legacyCutoff, first.getId(), Limit.of(1));

        assertEquals(1, candidates.size());
        assertEquals(second.getId(), candidates.get(0).getId());
    }

    // ---- US-10510: findTimedOutHoldRequests ----

    private OrderEntity buildRequestedOrder(String idempotencyKey, LocalDateTime updatedAt, boolean deleted) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID_A)
                .offerId(1L)
                .appliedPrice(new BigDecimal("10"))
                .status(OrderStatus.HOLD_REQUESTED)
                .idempotencyKey(idempotencyKey)
                .updatedAt(updatedAt)
                .deleted(deleted)
                .build();
    }

    @Test
    @DisplayName("findTimedOutHoldRequests selects a HOLD_REQUESTED order whose updatedAt is before the cutoff")
    void findTimedOutHoldRequests_shouldSelectOrder_whenUpdatedAtIsBeforeCutoff() {
        LocalDateTime cutoff = LocalDateTime.now();
        OrderEntity timedOut = orderRepository.saveAndFlush(
                buildRequestedOrder("idem-to-1", cutoff.minusSeconds(1), false));

        List<OrderEntity> candidates = orderRepository.findTimedOutHoldRequests(
                OrderStatus.HOLD_REQUESTED, cutoff, 0L, Limit.of(50));

        assertEquals(1, candidates.size());
        assertEquals(timedOut.getId(), candidates.get(0).getId());
    }

    @Test
    @DisplayName("findTimedOutHoldRequests excludes a HOLD_REQUESTED order whose updatedAt is after the cutoff")
    void findTimedOutHoldRequests_shouldExcludeOrder_whenUpdatedAtIsAfterCutoff() {
        LocalDateTime cutoff = LocalDateTime.now();
        orderRepository.saveAndFlush(buildRequestedOrder("idem-fresh-1", cutoff.plusMinutes(5), false));

        List<OrderEntity> candidates = orderRepository.findTimedOutHoldRequests(
                OrderStatus.HOLD_REQUESTED, cutoff, 0L, Limit.of(50));

        assertTrue(candidates.isEmpty());
    }

    @Test
    @DisplayName("findTimedOutHoldRequests excludes other statuses and soft-deleted rows")
    void findTimedOutHoldRequests_shouldExcludeOtherStatusesAndDeletedRows() {
        LocalDateTime cutoff = LocalDateTime.now();
        LocalDateTime old = cutoff.minusSeconds(300);

        orderRepository.saveAndFlush(buildGrantedOrder("idem-other-granted", old, old, false));
        orderRepository.saveAndFlush(buildRequestedOrder("idem-other-deleted", old, true));

        List<OrderEntity> candidates = orderRepository.findTimedOutHoldRequests(
                OrderStatus.HOLD_REQUESTED, cutoff, 0L, Limit.of(50));

        assertTrue(candidates.isEmpty());
    }

    @Test
    @DisplayName("findTimedOutHoldRequests honors afterId and Limit, ordered ascending by id")
    void findTimedOutHoldRequests_shouldHonorAfterIdAndLimit_orderedById() {
        LocalDateTime cutoff = LocalDateTime.now();
        LocalDateTime old = cutoff.minusSeconds(10);

        OrderEntity first = orderRepository.saveAndFlush(buildRequestedOrder("idem-to-page-1", old, false));
        OrderEntity second = orderRepository.saveAndFlush(buildRequestedOrder("idem-to-page-2", old, false));
        orderRepository.saveAndFlush(buildRequestedOrder("idem-to-page-3", old, false));

        List<OrderEntity> candidates = orderRepository.findTimedOutHoldRequests(
                OrderStatus.HOLD_REQUESTED, cutoff, first.getId(), Limit.of(1));

        assertEquals(1, candidates.size());
        assertEquals(second.getId(), candidates.get(0).getId());
    }

    // ---- US-7697 T03: findOverdueAwaitingConfirmation (now 15:00 UTC, margin 90 s) ----

    private OrderEntity buildAwaitingOrder(String idempotencyKey, OrderStatus status,
            LocalDateTime holdExpiresAt, LocalDateTime updatedAt, boolean deleted) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID_A)
                .offerId(1L)
                .appliedPrice(new BigDecimal("10"))
                .status(status)
                .holdId("hld-" + idempotencyKey)
                .holdExpiresAt(holdExpiresAt)
                .idempotencyKey(idempotencyKey)
                .updatedAt(updatedAt)
                .deleted(deleted)
                .build();
    }

    /**
     * Runs the query with the cutoffs of a 90 s margin at {@link #OVERDUE_NOW}:
     * requested at now + 90 s and now - 210 s, provisioned at now and now - 300 s.
     */
    private List<OrderEntity> findOverdue(Long afterId, int limit) {
        return orderRepository.findOverdueAwaitingConfirmation(
                OVERDUE_NOW.plusSeconds(90), OVERDUE_NOW.minusSeconds(210),
                OVERDUE_NOW, OVERDUE_NOW.minusSeconds(300), afterId, Limit.of(limit));
    }

    private List<Long> idsOf(List<OrderEntity> orders) {
        return orders.stream().map(OrderEntity::getId).toList();
    }

    @Test
    @DisplayName("findOverdueAwaitingConfirmation selects ITEM_PROVISION_REQUESTED inside the margin, not before it")
    void findOverdueAwaitingConfirmation_shouldSelectRequested_onlyOncePastHoldExpiryMinusMargin() {
        OrderEntity insideMargin = orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-req-in",
                OrderStatus.ITEM_PROVISION_REQUESTED, OVERDUE_NOW.plusSeconds(60), OVERDUE_NOW, false));
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-req-early",
                OrderStatus.ITEM_PROVISION_REQUESTED, OVERDUE_NOW.plusSeconds(120), OVERDUE_NOW, false));

        assertEquals(List.of(insideMargin.getId()), idsOf(findOverdue(0L, 50)));
    }

    @Test
    @DisplayName("findOverdueAwaitingConfirmation selects ITEM_PROVISIONED past holdExpiresAt, not inside the margin (Q4)")
    void findOverdueAwaitingConfirmation_shouldSelectProvisioned_onlyOncePastHoldExpiry() {
        OrderEntity expired = orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-prov-exp",
                OrderStatus.ITEM_PROVISIONED, OVERDUE_NOW.minusSeconds(1), OVERDUE_NOW, false));
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-prov-margin",
                OrderStatus.ITEM_PROVISIONED, OVERDUE_NOW.plusSeconds(60), OVERDUE_NOW, false));

        assertEquals(List.of(expired.getId()), idsOf(findOverdue(0L, 50)));
    }

    @Test
    @DisplayName("findOverdueAwaitingConfirmation applies each status's updatedAt fallback to a null holdExpiresAt")
    void findOverdueAwaitingConfirmation_shouldApplyLegacyFallbackPerStatus_whenHoldExpiresAtIsNull() {
        OrderEntity requestedOld = orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-leg-req-old",
                OrderStatus.ITEM_PROVISION_REQUESTED, null, OVERDUE_NOW.minusSeconds(240), false));
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-leg-req-new",
                OrderStatus.ITEM_PROVISION_REQUESTED, null, OVERDUE_NOW.minusSeconds(180), false));
        OrderEntity provisionedOld = orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-leg-prov-old",
                OrderStatus.ITEM_PROVISIONED, null, OVERDUE_NOW.minusSeconds(360), false));
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-leg-prov-new",
                OrderStatus.ITEM_PROVISIONED, null, OVERDUE_NOW.minusSeconds(240), false));

        assertEquals(List.of(requestedOld.getId(), provisionedOld.getId()), idsOf(findOverdue(0L, 50)));
    }

    @Test
    @DisplayName("findOverdueAwaitingConfirmation excludes other statuses and soft-deleted rows")
    void findOverdueAwaitingConfirmation_shouldExcludeOtherStatusesAndDeletedRows() {
        LocalDateTime lapsed = OVERDUE_NOW.minusSeconds(600);
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-granted",
                OrderStatus.HOLD_GRANTED, lapsed, lapsed, false));
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-confirmed",
                OrderStatus.CONFIRMED, lapsed, lapsed, false));
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-cancelled",
                OrderStatus.CANCELLED, lapsed, lapsed, false));
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-del-req",
                OrderStatus.ITEM_PROVISION_REQUESTED, lapsed, lapsed, true));
        orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-del-prov",
                OrderStatus.ITEM_PROVISIONED, lapsed, lapsed, true));

        assertTrue(findOverdue(0L, 50).isEmpty());
    }

    @Test
    @DisplayName("findOverdueAwaitingConfirmation honors afterId and Limit, ordered ascending by id")
    void findOverdueAwaitingConfirmation_shouldHonorAfterIdAndLimit_orderedById() {
        LocalDateTime lapsed = OVERDUE_NOW.minusSeconds(1);
        OrderEntity first = orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-page-1",
                OrderStatus.ITEM_PROVISIONED, lapsed, OVERDUE_NOW, false));
        OrderEntity second = orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-page-2",
                OrderStatus.ITEM_PROVISION_REQUESTED, lapsed, OVERDUE_NOW, false));
        OrderEntity third = orderRepository.saveAndFlush(buildAwaitingOrder("idem-od-page-3",
                OrderStatus.ITEM_PROVISIONED, lapsed, OVERDUE_NOW, false));

        assertEquals(List.of(first.getId(), second.getId(), third.getId()), idsOf(findOverdue(0L, 50)));
        assertEquals(List.of(second.getId()), idsOf(findOverdue(first.getId(), 1)));
    }

    @Test
    @DisplayName("sumLivesInFlight sums livesGranted of the student's non-terminal LIFE orders in the course (US-6268 T02)")
    void sumLivesInFlight_countsOnlyInFlightLifeOrdersOfStudentAndCourse() {
        CourseCatalogOfferEntity twoLives = buildOffer(100);
        twoLives.setLivesGranted(2);
        Long twoLivesId = offerRepository.saveAndFlush(twoLives).getId();
        CourseCatalogOfferEntity noLives = buildOffer(100);
        noLives.setLivesGranted(null);
        Long noLivesId = offerRepository.saveAndFlush(noLives).getId();

        persistLifeOrder(STUDENT_ID_A, COURSE_ID, twoLivesId, OrderStatus.HOLD_REQUESTED, ItemType.LIFE, false);
        persistLifeOrder(STUDENT_ID_A, COURSE_ID, noLivesId, OrderStatus.ITEM_PROVISIONED, ItemType.LIFE, false);
        persistLifeOrder(STUDENT_ID_A, COURSE_ID, twoLivesId, OrderStatus.CONFIRMED, ItemType.LIFE, false);
        persistLifeOrder(STUDENT_ID_A, COURSE_ID, twoLivesId, OrderStatus.HOLD_REQUESTED, ItemType.LIFE, true);
        persistLifeOrder(STUDENT_ID_A, COURSE_ID, twoLivesId, OrderStatus.HOLD_REQUESTED, ItemType.SHIELD, false);
        persistLifeOrder(STUDENT_ID_B, COURSE_ID, twoLivesId, OrderStatus.HOLD_REQUESTED, ItemType.LIFE, false);
        persistLifeOrder(STUDENT_ID_A, COURSE_ID_OTHER, twoLivesId, OrderStatus.HOLD_REQUESTED, ItemType.LIFE, false);

        long inFlight = orderRepository.sumLivesInFlight(TestOrganizations.ORG_A, STUDENT_ID_A, COURSE_ID, ItemType.LIFE,
                java.util.EnumSet.of(OrderStatus.CREATED, OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED,
                        OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.ITEM_PROVISIONED));

        assertEquals(3L, inFlight, "2 lives in HOLD_REQUESTED + 1 (null livesGranted counts as one) in ITEM_PROVISIONED");
        assertEquals(0L, orderRepository.sumLivesInFlight(TestOrganizations.ORG_A, "nobody", COURSE_ID, ItemType.LIFE,
                java.util.EnumSet.of(OrderStatus.CREATED)));
    }

    @Test
    @DisplayName("sumLivesInFlight excludes orders in EXPIRED status (US-10510)")
    void sumLivesInFlight_shouldExcludeExpiredOrders() {
        CourseCatalogOfferEntity offer = buildOffer(100);
        offer.setLivesGranted(2);
        Long offerId = offerRepository.saveAndFlush(offer).getId();

        persistLifeOrder(STUDENT_ID_A, COURSE_ID, offerId, OrderStatus.EXPIRED, ItemType.LIFE, false);

        long inFlight = orderRepository.sumLivesInFlight(TestOrganizations.ORG_A, STUDENT_ID_A, COURSE_ID, ItemType.LIFE,
                java.util.EnumSet.of(OrderStatus.CREATED, OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED,
                        OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.ITEM_PROVISIONED));

        assertEquals(0L, inFlight, "An expired order must not count towards lives in flight");
    }

    private void persistLifeOrder(String studentId, String courseId, Long offerId, OrderStatus status,
            ItemType itemType, boolean deleted) {
        OrderEntity order = buildOrder(studentId, courseId, "inflight-" + UUID.randomUUID(), deleted);
        order.setOfferId(offerId);
        order.setItemType(itemType);
        orderRepository.saveAndFlush(order);
        entityManager.getEntityManager()
                .createQuery("UPDATE OrderEntity o SET o.status = :status WHERE o.id = :id")
                .setParameter("status", status).setParameter("id", order.getId()).executeUpdate();
    }

    @Test
    @DisplayName("review-marked orders are excluded from subsequent deadline scans")
    void findOverdueAwaitingConfirmation_shouldSkipReviewMarkedOrders() {
        OrderEntity marked = buildAwaitingOrder("review-marked", OrderStatus.ITEM_PROVISIONED,
                OVERDUE_NOW.minusSeconds(601), OVERDUE_NOW.minusSeconds(1000), false);
        marked.markForReview(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        orderRepository.saveAndFlush(marked);

        assertEquals(0, findOverdue(0L, 50).size());
        assertEquals(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED,
                orderRepository.findById(marked.getId()).orElseThrow().getReviewReason());
    }

    @Test
    @DisplayName("findByOrderRefAndStudentIdAndDeletedFalse returns active order")
    void findByOrderRefAndStudentIdAndDeletedFalse_shouldReturnActiveOrder() {
        OrderEntity order = buildOrder(STUDENT_ID_A, "key-order-ref-1");
        orderRepository.saveAndFlush(order);

        Optional<OrderEntity> found = orderRepository
                .findByOrganizationIdAndOrderRefAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 
                        order.getOrderRef(), STUDENT_ID_A);

        assertTrue(found.isPresent());
        assertEquals(order.getId(), found.get().getId());

        Optional<OrderEntity> otherStudent = orderRepository
                .findByOrganizationIdAndOrderRefAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 
                        order.getOrderRef(), STUDENT_ID_B);
        assertFalse(otherStudent.isPresent());

        order.setDeleted(true);
        orderRepository.saveAndFlush(order);
        Optional<OrderEntity> deletedOrder = orderRepository
                .findByOrganizationIdAndOrderRefAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 
                        order.getOrderRef(), STUDENT_ID_A);
        assertFalse(deletedOrder.isPresent());
    }

    // ---- Task #14242: claimMembershipCheck, findPendingMembershipCheckIds & exclusion from findOverdueAwaitingConfirmation ----

    @Test
    @DisplayName("claimMembershipCheck retorna 1 luego 0 para el mismo ID y 0 cuando no está en ITEM_PROVISIONED")
    void claimMembershipCheck_debeRetornarUnoLuegoCero_yCeroParaEstadoDistintoAItemProvisioned() {
        // Given: orden provisionada con membershipCheckPending = true
        OrderEntity order = buildAwaitingOrder("key-claim-1", OrderStatus.ITEM_PROVISIONED, null, null, false);
        order.markMembershipCheckPending();
        orderRepository.saveAndFlush(order);

        // When: primer claim sobre la orden pendiente
        int firstClaim = orderRepository.claimMembershipCheck(order.getId());

        // Then: retorna 1 y limpia el flag
        assertEquals(1, firstClaim);

        // When: segundo claim concurrente sobre la misma orden ya reclamada
        int secondClaim = orderRepository.claimMembershipCheck(order.getId());

        // Then: retorna 0
        assertEquals(0, secondClaim);

        // Given: orden en estado distinto (p. ej. ITEM_PROVISION_REQUESTED) con pending
        OrderEntity notProvisioned = buildAwaitingOrder("key-claim-2", OrderStatus.ITEM_PROVISION_REQUESTED, null, null, false);
        notProvisioned.markMembershipCheckPending();
        orderRepository.saveAndFlush(notProvisioned);

        // When & Then: claim retorna 0 porque el estado no es ITEM_PROVISIONED
        assertEquals(0, orderRepository.claimMembershipCheck(notProvisioned.getId()));
    }

    @Test
    @DisplayName("findPendingMembershipCheckIds solo retorna órdenes pendientes en ITEM_PROVISIONED, no eliminadas ni bajo revisión, ordenadas y posteriores al cursor")
    void findPendingMembershipCheckIds_debeFiltrarYOrdenarPorIdDespuesDelCursor() {
        // Given: varias órdenes con distintas combinaciones de estado
        OrderEntity valid1 = buildAwaitingOrder("key-pending-1", OrderStatus.ITEM_PROVISIONED, null, null, false);
        valid1.markMembershipCheckPending();
        orderRepository.saveAndFlush(valid1);

        OrderEntity notPending = buildAwaitingOrder("key-pending-2", OrderStatus.ITEM_PROVISIONED, null, null, false);
        orderRepository.saveAndFlush(notPending);

        OrderEntity deleted = buildAwaitingOrder("key-pending-3", OrderStatus.ITEM_PROVISIONED, null, null, true);
        deleted.markMembershipCheckPending();
        orderRepository.saveAndFlush(deleted);

        OrderEntity underReview = buildAwaitingOrder("key-pending-4", OrderStatus.ITEM_PROVISIONED, null, null, false);
        underReview.markMembershipCheckPending();
        underReview.markForReview(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        orderRepository.saveAndFlush(underReview);

        OrderEntity wrongStatus = buildAwaitingOrder("key-pending-5", OrderStatus.ITEM_PROVISION_REQUESTED, null, null, false);
        wrongStatus.markMembershipCheckPending();
        orderRepository.saveAndFlush(wrongStatus);

        OrderEntity valid2 = buildAwaitingOrder("key-pending-6", OrderStatus.ITEM_PROVISIONED, null, null, false);
        valid2.markMembershipCheckPending();
        orderRepository.saveAndFlush(valid2);

        // When: búsqueda desde cursor 0
        List<Long> firstPage = orderRepository.findPendingMembershipCheckIds(0L, Limit.of(10));

        // Then: solo incluye valid1 y valid2 en orden ascendente
        assertEquals(List.of(valid1.getId(), valid2.getId()), firstPage);

        // When: búsqueda usando el cursor de valid1
        List<Long> secondPage = orderRepository.findPendingMembershipCheckIds(valid1.getId(), Limit.of(10));

        // Then: solo incluye valid2
        assertEquals(List.of(valid2.getId()), secondPage);
    }

    @Test
    @DisplayName("findOverdueAwaitingConfirmation excluye órdenes ITEM_PROVISIONED con membershipCheckPending = true pero incluye las no pendientes")
    void findOverdueAwaitingConfirmation_debeExcluirOrdenesProvisionedConMembershipCheckPending() {
        // Given: dos órdenes en ITEM_PROVISIONED vencidas (holdExpiresAt < provisionedHoldExpiresBefore)
        LocalDateTime lapsed = OVERDUE_NOW.minusSeconds(10);

        OrderEntity pending = buildAwaitingOrder("idem-pending-prov", OrderStatus.ITEM_PROVISIONED,
                lapsed, OVERDUE_NOW, false);
        pending.markMembershipCheckPending();
        orderRepository.saveAndFlush(pending);

        OrderEntity notPending = buildAwaitingOrder("idem-not-pending-prov", OrderStatus.ITEM_PROVISIONED,
                lapsed, OVERDUE_NOW, false);
        orderRepository.saveAndFlush(notPending);

        // When: se buscan órdenes vencidas pendientes de confirmación
        List<Long> overdueIds = idsOf(findOverdue(0L, 50));

        // Then: la orden con membershipCheckPending = true es excluida; la no pendiente sí es devuelta
        assertFalse(overdueIds.contains(pending.getId()), "La orden con check pendiente debe ser excluida del sweep de confirmación vencida");
        assertTrue(overdueIds.contains(notPending.getId()), "La orden provisionada regular vencida debe ser incluida");
    }
}