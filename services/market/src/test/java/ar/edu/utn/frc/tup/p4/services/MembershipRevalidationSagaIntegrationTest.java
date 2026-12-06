package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * US-8403 BDD scenarios: the purchase saga revalidates the membership right
 * before confirming the order, so a cohort that stopped being {@code ACTIVE}
 * or a student who stopped being enrolled is compensated instead of
 * confirmed.
 *
 * <ol>
 *   <li>A still-valid membership completes the purchase.</li>
 *   <li>A cohort downgraded/archived before confirmation compensates without
 *   confirming the order.</li>
 *   <li>A student who lost the validated enrollment compensates the
 *   same way.</li>
 *   <li>Cursos unavailable leaves the order in flight, to retry later.</li>
 *   <li>A repeated provisioning step is idempotent.</li>
 * </ol>
 */
@SpringBootTest
@DisplayName("US-8403: la saga revalida la membresía antes de confirmar la compra")
class MembershipRevalidationSagaIntegrationTest {

    private static final String VALID_COURSE_ID = "COURSE_8403_VALID";
    private static final String STUDENT_ID = "usr-student-8403";
    private static final String HOLD_ID = "hld-8403-1";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(10);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private OrderItemProvisionService orderItemProvisionService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    private Long persistLifeOrderAtHoldGranted(String courseId) {
        Long offerId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("tpl-8403-" + UUID.randomUUID())
                .itemType(ItemType.LIFE)
                .customName("Vida extra")
                .coinPrice(100)
                .livesGranted(1)
                .active(true)
                .deleted(false)
                .build()).getId();
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .itemType(ItemType.LIFE)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.HOLD_GRANTED)
                .holdId(HOLD_ID)
                .orderRef(UUID.randomUUID())
                .idempotencyKey("idemp-8403-" + UUID.randomUUID())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order).getId();
    }

    private List<OutboxEventEntity> outboxRows(Long orderId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .toList();
    }

    private boolean hasOutboxRow(Long orderId, String eventType) {
        return outboxRows(orderId).stream().anyMatch(row -> eventType.equals(row.getEventType()));
    }

    private OrderEntity reload(Long orderId) {
        return orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
    }

    @Test
    @DisplayName("BDD 1 - Dada una membresía vigente, cuando se confirma la compra, entonces la saga la completa")
    void bdd1_validMembership_confirmsThePurchase() {
        Long orderId = persistLifeOrderAtHoldGranted(VALID_COURSE_ID);

        orderItemProvisionService.requestProvision(orderId);

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            assertThat(reload(orderId).getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isTrue();
            assertThat(hasOutboxRow(orderId, "LIFE_PURCHASE_CONFIRMED")).isTrue();
        });
        assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isFalse();
    }

    @Test
    @DisplayName("Off-request - Dada una revalidación sin request HTTP, cuando se confirma, entonces Cursos se "
            + "consulta con la organización de la orden y la compra se completa")
    void offRequest_revalidationUsesTheOrderOrganization_andConfirms() {
        Long orderId = persistLifeOrderAtHoldGranted(VALID_COURSE_ID);

        orderItemProvisionService.requestProvision(orderId);

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(reload(orderId).getStatus()).isEqualTo(OrderStatus.CONFIRMED));
        verify(courseCohortClient, atLeastOnce()).findMembership(eq(TestOrganizations.ORG_A),
                eq(VALID_COURSE_ID), eq(STUDENT_ID));
        verify(courseCohortClient, atLeastOnce()).listStudentEnrollments(eq(TestOrganizations.ORG_A),
                eq(STUDENT_ID));
        assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isFalse();
    }

    @Test
    @DisplayName("BDD 2 - Dado un cohorte archivado antes de confirmar, cuando se confirma, entonces se compensa "
            + "sin confirmar la orden")
    void bdd2_archivedCohort_compensatesWithoutConfirming() {
        Long orderId = persistLifeOrderAtHoldGranted(CourseCohortClientStub.ARCHIVED_COURSE_ID);

        orderItemProvisionService.requestProvision(orderId);

        OrderEntity cancelled = reload(orderId);
        assertThat(cancelled.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.getCancellationReason())
                .isEqualTo(OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);
        assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isTrue();
        assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isFalse();
        assertThat(hasOutboxRow(orderId, "LIFE_PURCHASE_CONFIRMED")).isFalse();
    }

    @Test
    @DisplayName("BDD 3 - Dado un alumno que perdió la inscripción validada, cuando se confirma, entonces se "
            + "compensa sin confirmar la orden")
    void bdd3_studentNoLongerValidated_compensatesWithoutConfirming() {
        Long orderId = persistLifeOrderAtHoldGranted(VALID_COURSE_ID);
        when(courseCohortClient.listStudentEnrollments(eq(STUDENT_ID))).thenReturn(List.of());

        orderItemProvisionService.requestProvision(orderId);

        OrderEntity cancelled = reload(orderId);
        assertThat(cancelled.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.getCancellationReason())
                .isEqualTo(OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);
        assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isFalse();
        assertThat(hasOutboxRow(orderId, "LIFE_PURCHASE_CONFIRMED")).isFalse();
    }

    @Test
    @DisplayName("CA3 - Dado Cursos no disponible al revalidar, cuando se confirma, entonces la orden queda en "
            + "vuelo sin compensar ni confirmar")
    void cursosUnavailable_leavesOrderInFlight() {
        Long orderId = persistLifeOrderAtHoldGranted(VALID_COURSE_ID);
        when(courseCohortClient.listStudentEnrollments(eq(STUDENT_ID)))
                .thenThrow(new CourseServiceUnavailableException());

        assertThatThrownBy(() -> orderItemProvisionService.requestProvision(orderId))
                .isInstanceOf(CourseServiceUnavailableException.class);

        assertThat(reload(orderId).getStatus()).isEqualTo(OrderStatus.HOLD_GRANTED);
        assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isFalse();
        assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isFalse();
        assertThat(hasOutboxRow(orderId, "LIFE_PURCHASE_CONFIRMED")).isFalse();
    }

    @Test
    @DisplayName("CA3 - Dado un paso de aprovisionamiento repetido, entonces es idempotente y no duplica efectos")
    void repeatedProvision_isIdempotent() {
        Long orderId = persistLifeOrderAtHoldGranted(VALID_COURSE_ID);

        orderItemProvisionService.requestProvision(orderId);
        orderItemProvisionService.requestProvision(orderId);

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(reload(orderId).getStatus()).isEqualTo(OrderStatus.CONFIRMED));
        assertThat(outboxRows(orderId).stream()
                .filter(row -> "HOLD_CONFIRM_REQUESTED".equals(row.getEventType())).count()).isEqualTo(1);
        assertThat(outboxRows(orderId).stream()
                .filter(row -> "LIFE_PURCHASE_CONFIRMED".equals(row.getEventType())).count()).isEqualTo(1);
    }
}
