package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.task.TaskExecutor;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Integration proof of design KD2's core guarantee, now spanning the full
 * S1-S3 scope (design Testing Strategy: "202 before any result"). Since S3
 * (D1, Phase 15), {@code MockBankHoldClient} is also a loopback dispatched
 * through the shared {@code sagaLoopbackExecutor}, so — unlike the S1/S2
 * snapshot of this test — the order stays at {@code HOLD_REQUESTED} with its
 * hold-request outbox row unprocessed right after {@code createOrder}
 * returns: no saga step beyond the first outbox write has run yet. Every
 * later step — the hold grant, provisioning, confirmation, and the eventual
 * {@code PURCHASE_CONFIRMED} outbox delivery — stays gated behind this same
 * executor until the test releases it, complementing the unit-level
 * {@code LoopbackDispatcherTest}.
 */
@SpringBootTest(properties = "spring.main.allow-bean-definition-overriding=true")
@DisplayName("US-138 T07: PURCHASE_CONFIRMED outbox delivery is dispatched only after commit, off the calling thread")
class OutboxLoopbackDeliveryIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    private static final String COURSE_ID = "COURSE_PROG4_2026";

    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private GatedTaskExecutor gatedTaskExecutor;

    /**
     * Test-only {@code sagaLoopbackExecutor} override: submissions run on a
     * background thread (never the calling thread, matching KD2) but block
     * on a latch until the test releases it.
     */
    @TestConfiguration
    static class GatedExecutorConfig {

        /**
         * Replaces the production {@code sagaLoopbackExecutor} bean with a
         * gated stand-in for this test class only.
         *
         * @return the gated executor
         */
        @Bean(name = "sagaLoopbackExecutor")
        @Primary
        GatedTaskExecutor gatedTaskExecutor() {
            return new GatedTaskExecutor();
        }
    }

    /**
     * A {@link TaskExecutor} that always offloads to a background thread
     * (so {@code execute} never blocks the caller, and delivery never runs
     * on the calling thread) but holds every submitted task behind a latch
     * until {@link #release()} is called.
     */
    static class GatedTaskExecutor implements TaskExecutor {

        private final CountDownLatch gate = new CountDownLatch(1);
        private final ExecutorService delegate = Executors.newSingleThreadExecutor();

        @Override
        public void execute(Runnable task) {
            delegate.execute(() -> {
                try {
                    gate.await(AWAIT_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                }
                task.run();
            });
        }

        /**
         * Releases every gated delivery.
         */
        void release() {
            gate.countDown();
        }
    }

    private Long persistOfferId() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .active(true)
                .deleted(false)
                .build();
        return offerRepository.save(offer).getId();
    }

    @Test
    @DisplayName("createOrder: the order stays at HOLD_REQUESTED with its hold-request outbox row unprocessed "
            + "right after createOrder returns, then CONFIRMED and the PURCHASE_CONFIRMED outbox row only after "
            + "the gated loopback executor is released")
    void createOrder_shouldGateProvisioningAndOutboxDelivery_untilExecutorReleased() {
        Long offerId = persistOfferId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-loopback-gate-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "usr-student-001", request);
        Long orderId = Long.valueOf(response.getOrderId());

        // S3 scope: the Accounting leg is now also asynchronous (D1), so the order stays at
        // HOLD_REQUESTED by the time createOrder returns, with the hold-request outbox row
        // written atomically in the same transaction (D1) but not yet delivered.
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.HOLD_REQUESTED);

        List<OutboxEventEntity> holdRows = outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId())
                        && "HOLD_CREATE_REQUESTED".equals(row.getEventType()))
                .toList();
        assertThat(holdRows).hasSize(1);
        assertThat(holdRows.get(0).isProcessed()).isFalse();

        gatedTaskExecutor.release();

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity confirmed = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
            assertThat(confirmed.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        });

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            List<OutboxEventEntity> confirmedRows = outboxEventRepository.findAll().stream()
                    .filter(row -> orderId.equals(row.getAggregateId())
                            && "PURCHASE_CONFIRMED".equals(row.getEventType()))
                    .toList();
            assertThat(confirmedRows).hasSize(1);
            assertThat(confirmedRows.get(0).isProcessed()).isTrue();
        });
    }
}
