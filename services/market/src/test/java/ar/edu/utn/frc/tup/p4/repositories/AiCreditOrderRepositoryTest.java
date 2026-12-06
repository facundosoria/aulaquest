package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Persistence tests for {@link AiCreditOrderRepository} on JPA/H2.
 */
@DataJpaTest
class AiCreditOrderRepositoryTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "STUDENT_101";

    @Autowired
    private AiCreditOrderRepository repository;

    private AiCreditOrderEntity buildSampleOrder(UUID llmOrderId, String sourceId) {
        return AiCreditOrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .llmOrderId(llmOrderId)
                .sourceType(AiCreditSourceType.ORDER)
                .sourceId(sourceId)
                .offerRef("1")
                .capacityPoolId(UUID.randomUUID())
                .creditsQuantity(50)
                .reservationId(UUID.randomUUID())
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .deliveryStatus(AiCreditDeliveryStatus.PENDING)
                .holdId("hld-sample-001")
                .attempts(0)
                .nextAttemptAt(LocalDateTime.now().minusMinutes(1))
                .build();
    }

    @Test
    @DisplayName("Guarda y recupera una orden por su llmOrderId")
    void saveAndFindByLlmOrderId() {
        UUID llmOrderId = UUID.randomUUID();
        AiCreditOrderEntity entity = buildSampleOrder(llmOrderId, "101");
        repository.saveAndFlush(entity);

        Optional<AiCreditOrderEntity> found = repository.findByLlmOrderId(llmOrderId);

        assertThat(found).isPresent();
        assertThat(found.get().getCreditsQuantity()).isEqualTo(50);
        assertThat(found.get().getReservationStatus()).isEqualTo(AiCreditReservationStatus.RESERVED);
        assertThat(found.get().getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
        assertThat(found.get().getCreatedAt()).isNotNull();
        assertThat(found.get().getUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("Recupera por organizationId y llmOrderId respetando el aislamiento de tenant")
    void findByOrganizationIdAndLlmOrderId_respectsIsolation() {
        UUID llmOrderId = UUID.randomUUID();
        AiCreditOrderEntity entity = buildSampleOrder(llmOrderId, "102");
        repository.saveAndFlush(entity);

        Optional<AiCreditOrderEntity> found = repository.findByOrganizationIdAndLlmOrderId(TestOrganizations.ORG_A, llmOrderId);
        assertThat(found).isPresent();

        Optional<AiCreditOrderEntity> otherOrg = repository.findByOrganizationIdAndLlmOrderId(TestOrganizations.ORG_B, llmOrderId);
        assertThat(otherOrg).isEmpty();
    }

    @Test
    @DisplayName("Recupera por organizationId, sourceType y sourceId")
    void findByOrganizationIdAndSourceTypeAndSourceId() {
        UUID llmOrderId = UUID.randomUUID();
        AiCreditOrderEntity entity = buildSampleOrder(llmOrderId, "order-999");
        repository.saveAndFlush(entity);

        Optional<AiCreditOrderEntity> found = repository.findByOrganizationIdAndSourceTypeAndSourceId(
                TestOrganizations.ORG_A, AiCreditSourceType.ORDER, "order-999");

        assertThat(found).isPresent();
        assertThat(found.get().getLlmOrderId()).isEqualTo(llmOrderId);

        Optional<AiCreditOrderEntity> notFound = repository.findByOrganizationIdAndSourceTypeAndSourceId(
                TestOrganizations.ORG_A, AiCreditSourceType.AUCTION, "order-999");
        assertThat(notFound).isEmpty();
    }

    @Test
    @DisplayName("Recupera órdenes pendientes de reintento con nextAttemptAt anterior o igual al umbral")
    void findByDeliveryStatusAndNextAttemptAtLessThanEqual() {
        UUID id1 = UUID.randomUUID();
        AiCreditOrderEntity eligible = buildSampleOrder(id1, "201");
        eligible.setNextAttemptAt(LocalDateTime.now().minusMinutes(5));

        UUID id2 = UUID.randomUUID();
        AiCreditOrderEntity future = buildSampleOrder(id2, "202");
        future.setNextAttemptAt(LocalDateTime.now().plusMinutes(10));

        UUID id3 = UUID.randomUUID();
        AiCreditOrderEntity delivered = buildSampleOrder(id3, "203");
        delivered.setDeliveryStatus(AiCreditDeliveryStatus.DELIVERED);
        delivered.setNextAttemptAt(LocalDateTime.now().minusMinutes(5));

        repository.saveAllAndFlush(List.of(eligible, future, delivered));

        List<AiCreditOrderEntity> retryList = repository.findByDeliveryStatusAndNextAttemptAtLessThanEqual(
                AiCreditDeliveryStatus.PENDING, LocalDateTime.now());

        assertThat(retryList).extracting(AiCreditOrderEntity::getLlmOrderId)
                .contains(id1)
                .doesNotContain(id2, id3);
    }

    @Test
    @DisplayName("Recupera cancelaciones pendientes con nextAttemptAt anterior o igual al umbral")
    void findByReservationStatusAndDeliveryStatusAndNextAttemptAtLessThanEqual() {
        UUID id1 = UUID.randomUUID();
        AiCreditOrderEntity eligibleCancel = buildSampleOrder(id1, "301");
        eligibleCancel.setReservationStatus(AiCreditReservationStatus.RESERVED);
        eligibleCancel.setDeliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED);
        eligibleCancel.setNextAttemptAt(LocalDateTime.now().minusMinutes(5));

        UUID id2 = UUID.randomUUID();
        AiCreditOrderEntity waitingHold = buildSampleOrder(id2, "302");
        waitingHold.setReservationStatus(AiCreditReservationStatus.RESERVED);
        waitingHold.setDeliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED);
        waitingHold.setNextAttemptAt(null);

        UUID id3 = UUID.randomUUID();
        AiCreditOrderEntity futureCancel = buildSampleOrder(id3, "303");
        futureCancel.setReservationStatus(AiCreditReservationStatus.RESERVED);
        futureCancel.setDeliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED);
        futureCancel.setNextAttemptAt(LocalDateTime.now().plusMinutes(10));

        UUID id4 = UUID.randomUUID();
        AiCreditOrderEntity cancelled = buildSampleOrder(id4, "304");
        cancelled.setReservationStatus(AiCreditReservationStatus.CANCELLED);
        cancelled.setDeliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED);
        cancelled.setNextAttemptAt(LocalDateTime.now().minusMinutes(5));

        repository.saveAllAndFlush(List.of(eligibleCancel, waitingHold, futureCancel, cancelled));

        List<AiCreditOrderEntity> retryList = repository
                .findByReservationStatusAndDeliveryStatusAndNextAttemptAtLessThanEqual(
                        AiCreditReservationStatus.RESERVED,
                        AiCreditDeliveryStatus.NOT_REQUESTED,
                        LocalDateTime.now());

        assertThat(retryList).extracting(AiCreditOrderEntity::getLlmOrderId)
                .contains(id1)
                .doesNotContain(id2, id3, id4);
    }
}
