package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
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
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas de integración para la revalidación asíncrona de membresía al recibir
 * {@code ITEM_CREDITED} (Task #14242, GitHub #358).
 */
@SpringBootTest
@DisplayName("Task #14242: revalidación de membresía en Cursos fuera del listener de ITEM_CREDITED")
class ItemCreditedMembershipCheckIntegrationTest {

    private static final String VALID_COURSE_ID = "COURSE_14242_VALID";
    private static final String STUDENT_ID = "usr-student-14242";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(10);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private OrderItemProvisionService orderItemProvisionService;

    @Autowired
    private PurchaseMembershipCheckService purchaseMembershipCheckService;

    @Autowired
    private AccountingItemCreditedEventHandler itemCreditedHandler;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private List<String> recordedThreads;

    @BeforeEach
    void setUp() {
        recordedThreads = new CopyOnWriteArrayList<>();
        installRecordingStub(recordedThreads);
    }

    private void installRecordingStub(List<String> threadSink) {
        CourseCohortClientStub.install(courseCohortClient);

        Mockito.lenient().when(courseCohortClient.findMembership(
                        ArgumentMatchers.any(UUID.class),
                        ArgumentMatchers.any(),
                        ArgumentMatchers.any()))
                .thenAnswer(invocation -> {
                    threadSink.add(Thread.currentThread().getName());
                    return courseCohortClient.findMembership(
                            (String) invocation.getArgument(1),
                            (String) invocation.getArgument(2));
                });

        Mockito.lenient().when(courseCohortClient.listStudentEnrollments(
                        ArgumentMatchers.any(UUID.class),
                        ArgumentMatchers.any()))
                .thenAnswer(invocation -> {
                    threadSink.add(Thread.currentThread().getName());
                    return courseCohortClient.listStudentEnrollments((String) invocation.getArgument(1));
                });
    }

    private Long persistShieldOrder(String courseId, String studentId, LocalDateTime holdExpiresAt) {
        return persistShieldOrder(courseId, studentId, holdExpiresAt, LocalDateTime.now());
    }

    private Long persistShieldOrder(String courseId, String studentId, LocalDateTime holdExpiresAt,
            LocalDateTime grantTime) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("tpl-shield-" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Escudo protector")
                .coinPrice(150)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();

        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .studentId(studentId)
                .offerId(offerId)
                .itemType(ItemType.SHIELD)
                .appliedPrice(new BigDecimal("150.00"))
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdId("hld-14242-" + UUID.randomUUID())
                .orderRef(UUID.randomUUID())
                .holdExpiresAt(holdExpiresAt)
                .idempotencyKey("idemp-14242-" + UUID.randomUUID())
                .deleted(false)
                .createdAt(grantTime)
                .updatedAt(grantTime)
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
    @DisplayName("Listener no llama a Cursos: la consulta HTTP ocurre en un hilo del pool membership-check-*")
    void listenerNoLlamaACursos_ejecucionOcurreEnWorkerAsincrono() throws Exception {
        // Given: orden en ITEM_PROVISION_REQUESTED con deadline futuro
        LocalDateTime futureExpiry = LocalDateTime.now(ZoneOffset.UTC).plusHours(2);
        Long orderId = persistShieldOrder(VALID_COURSE_ID, STUDENT_ID, futureExpiry);
        String testThreadName = Thread.currentThread().getName();

        CountDownLatch cursosBlockLatch = new CountDownLatch(1);
        CountDownLatch cursosReachedLatch = new CountDownLatch(1);
        CompletableFuture<Void> handleFuture = null;

        try {
            Mockito.doAnswer(invocation -> {
                recordedThreads.add(Thread.currentThread().getName());
                cursosReachedLatch.countDown();
                try {
                    boolean unblocked = cursosBlockLatch.await(10, TimeUnit.SECONDS);
                    if (!unblocked) {
                        throw new IllegalStateException("Timeout esperando liberación de cursosBlockLatch en test stub");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return courseCohortClient.findMembership(
                        (String) invocation.getArgument(1),
                        (String) invocation.getArgument(2));
            }).when(courseCohortClient).findMembership(
                    ArgumentMatchers.any(UUID.class),
                    ArgumentMatchers.any(),
                    ArgumentMatchers.any());

            EventEnvelope<ItemCreditedPayloadDto> envelope = EventEnvelope.of(
                    AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED,
                    "accounting-service",
                    new ItemCreditedPayloadDto(
                            STUDENT_ID,
                            VALID_COURSE_ID,
                            "inst-test-" + UUID.randomUUID(),
                            "Escudo protector",
                            ItemType.SHIELD,
                            String.valueOf(orderId)
                    )
            ).withOrganization(TestOrganizations.ORG_A);

            // When: el listener procesa handle(envelope) en un hilo propio del test
            handleFuture = CompletableFuture.runAsync(() -> itemCreditedHandler.handle(envelope));

            // Assert: handle() retorna dentro de un tiempo acotado mientras Cursos aún está bloqueado
            handleFuture.get(5, TimeUnit.SECONDS);
            assertThat(cursosReachedLatch.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(cursosBlockLatch.getCount()).isEqualTo(1L);

            // Liberar Cursos
            cursosBlockLatch.countDown();

            // Then: la orden eventualmente se confirma y se emite HOLD_CONFIRM_REQUESTED
            await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
                assertThat(reload(orderId).getStatus()).isEqualTo(OrderStatus.CONFIRMED);
                assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isTrue();
            });

            // Y solo entonces asegurar que cada hilo registrado empieza con 'membership-check-'
            assertThat(recordedThreads).isNotEmpty();
            assertThat(recordedThreads).allSatisfy(threadName -> {
                assertThat(threadName).startsWith("membership-check-");
                assertThat(threadName).isNotEqualTo(testThreadName);
            });
        } finally {
            cursosBlockLatch.countDown();
            if (handleFuture != null) {
                handleFuture.cancel(true);
            }
        }
    }

    @Test
    @DisplayName("Válida se confirma: genera evento outbox HOLD_CONFIRM_REQUESTED, limpia el flag pending y no libera hold")
    void valida_seConfirmaExitosamente() {
        // Given: orden en ITEM_PROVISION_REQUESTED con membresía válida y deadline holgado
        LocalDateTime futureExpiry = LocalDateTime.now(ZoneOffset.UTC).plusHours(2);
        Long orderId = persistShieldOrder(VALID_COURSE_ID, STUDENT_ID, futureExpiry);

        // When: se acredita el ítem
        orderItemProvisionService.applyItemCredited(orderId);

        // Then: la orden se confirma, limpia membershipCheckPending y emite confirmación
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            assertThat(reload(orderId).getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(reload(orderId).isMembershipCheckPending()).isFalse();
            assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isTrue();
        });
        assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isFalse();
    }

    @Test
    @DisplayName("No válida por cohorte archivado: hace rollback MEMBERSHIP_NO_LONGER_VALID y solicita liberar hold")
    void noValidaPorCohorteArchivado_haceRollback() {
        // Given: cohorte en estado ARCHIVED
        LocalDateTime futureExpiry = LocalDateTime.now(ZoneOffset.UTC).plusHours(2);
        Long orderId = persistShieldOrder(CourseCohortClientStub.ARCHIVED_COURSE_ID, STUDENT_ID, futureExpiry);

        // When: se acredita el ítem
        orderItemProvisionService.applyItemCredited(orderId);

        // Then: la orden se cancela con MEMBERSHIP_NO_LONGER_VALID y emite HOLD_RELEASE_REQUESTED
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity order = reload(orderId);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);
            assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isTrue();
            assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isFalse();
        });
    }

    @Test
    @DisplayName("No válida por alumno sin matrícula validada: hace rollback MEMBERSHIP_NO_LONGER_VALID")
    void noValidaPorAlumnoSinMatricula_haceRollback() {
        // Given: cohorte activo pero alumno sin inscripciones validadas en Cursos
        LocalDateTime futureExpiry = LocalDateTime.now(ZoneOffset.UTC).plusHours(2);
        Long orderId = persistShieldOrder(VALID_COURSE_ID, STUDENT_ID, futureExpiry);
        when(courseCohortClient.listStudentEnrollments(any(UUID.class), eq(STUDENT_ID))).thenReturn(List.of());
        when(courseCohortClient.listStudentEnrollments(eq(STUDENT_ID))).thenReturn(List.of());

        // When: se acredita el ítem
        orderItemProvisionService.applyItemCredited(orderId);

        // Then: se cancela con MEMBERSHIP_NO_LONGER_VALID
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity order = reload(orderId);
            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);
            assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isTrue();
            assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isFalse();
        });
    }

    @Test
    @DisplayName("Cursos no disponible: retiene estado ITEM_PROVISIONED con pending y confirma luego con processPending()")
    void cursosNoDisponible_mantienePendingYConfirmaPosteriormenteConSweep() throws InterruptedException {
        // Given: switch de disponibilidad de Cursos y latch de finalización del intento inicial
        AtomicBoolean cursosAvailable = new AtomicBoolean(false);
        CountDownLatch failureSignal = new CountDownLatch(1);

        Mockito.doAnswer(invocation -> {
            if (!cursosAvailable.get()) {
                failureSignal.countDown();
                throw new CourseServiceUnavailableException();
            }
            recordedThreads.add(Thread.currentThread().getName());
            return courseCohortClient.findMembership(
                    (String) invocation.getArgument(1),
                    (String) invocation.getArgument(2));
        }).when(courseCohortClient).findMembership(
                ArgumentMatchers.any(UUID.class),
                ArgumentMatchers.any(),
                ArgumentMatchers.any());

        LocalDateTime futureExpiry = LocalDateTime.now(ZoneOffset.UTC).plusHours(2);
        Long orderId = persistShieldOrder(VALID_COURSE_ID, STUDENT_ID, futureExpiry);

        // When: se ejecuta applyItemCredited
        orderItemProvisionService.applyItemCredited(orderId);

        // Then: espera que el worker asíncrono intente revalidar y falle
        assertThat(failureSignal.await(5, TimeUnit.SECONDS)).isTrue();

        // Verifica que la orden permanezca en ITEM_PROVISIONED con flag pending y sin confirm/release
        await().during(Duration.ofMillis(200)).atMost(Duration.ofMillis(500)).untilAsserted(() -> {
            OrderEntity inFlight = reload(orderId);
            assertThat(inFlight.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
            assertThat(inFlight.isMembershipCheckPending()).isTrue();
            assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isFalse();
            assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isFalse();
        });

        // When: Cursos vuelve a estar disponible y el job o sweep ejecuta processPending()
        cursosAvailable.set(true);
        purchaseMembershipCheckService.processPending();

        // Then: la orden queda confirmada
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity confirmed = reload(orderId);
            assertThat(confirmed.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(confirmed.isMembershipCheckPending()).isFalse();
            assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isTrue();
        });
        assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isFalse();
    }

    @Test
    @DisplayName("Deadline excedido: orden con holdExpiresAt dentro del margen hace rollback sin consultar Cursos")
    void deadlineExcedido_haceRollbackSinLlamarACursos() {
        // Given: orden cuyo hold expira dentro del margen de 90 segundos de un hold de 300 segundos
        LocalDateTime insideMargin = LocalDateTime.now(ZoneOffset.UTC).plusSeconds(30);
        LocalDateTime grantTime = LocalDateTime.now().minusSeconds(270);
        Long orderId = persistShieldOrder(VALID_COURSE_ID, STUDENT_ID, insideMargin, grantTime);

        // When: llega ITEM_CREDITED
        orderItemProvisionService.applyItemCredited(orderId);

        // Then: rollback inmediato con CONFIRMATION_DEADLINE_EXCEEDED y Cursos nunca invocado
        OrderEntity rolledBack = reload(orderId);
        assertThat(rolledBack.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(rolledBack.getCancellationReason())
                .isEqualTo(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        assertThat(rolledBack.isMembershipCheckPending()).isFalse();
        assertThat(hasOutboxRow(orderId, "HOLD_RELEASE_REQUESTED")).isTrue();
        assertThat(hasOutboxRow(orderId, "HOLD_CONFIRM_REQUESTED")).isFalse();
        assertThat(recordedThreads).isEmpty();
        verifyNoInteractions(courseCohortClient);
    }
}
