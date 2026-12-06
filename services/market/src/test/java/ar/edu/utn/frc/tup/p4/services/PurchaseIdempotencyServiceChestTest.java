package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseIdempotencyContext;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseTarget;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ConcurrentPurchaseKeyException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseIdempotencyServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.Function;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Chest purchases through the shared idempotency service (US-12004 T04 / Task #12019).
 */
@ExtendWith(MockitoExtension.class)
class PurchaseIdempotencyServiceChestTest {

    private static final String KEY = "chest-key-1";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Long CHEST_ID = 7L;
    private static final String CHEST_FINGERPRINT = "c".repeat(64);
    private static final String OTHER_FINGERPRINT = "a".repeat(64);

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private RequestFingerprintService fingerprints;

    private PurchaseIdempotencyServiceImpl service;

    private PurchaseIdempotencyContext ctx;

    private final Function<OrderEntity, String> replay = order -> "replayed:" + order.getId();

    @BeforeEach
    void setUp() {
        service = new PurchaseIdempotencyServiceImpl(orderRepository, fingerprints);
        ctx = new PurchaseIdempotencyContext(ORG_A, KEY, STUDENT_ID, COURSE_ID, PurchaseTarget.chest(CHEST_ID));
        lenient().when(fingerprints.fingerprintChest(STUDENT_ID, COURSE_ID, CHEST_ID)).thenReturn(CHEST_FINGERPRINT);
    }

    private static OrderEntity order(String fingerprint) {
        return OrderEntity.builder().id(99L).organizationId(ORG_A).courseId(COURSE_ID).studentId(STUDENT_ID)
                .orderKind(OrderKind.CHEST).chestId(CHEST_ID).appliedPrice(new BigDecimal("10.00"))
                .status(OrderStatus.CREATED).idempotencyKey(KEY).requestFingerprint(fingerprint)
                .deleted(false).build();
    }

    @Test
    @DisplayName("A chest target uses the chest fingerprint, never the offer one")
    void chestTarget_should_useTheChestFingerprint() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT_ID)).thenReturn(Optional.empty());

        String result = service.executeOnce(ctx, fingerprint -> "created:" + fingerprint, replay);

        assertEquals("created:" + CHEST_FINGERPRINT, result);
        verify(fingerprints, never()).fingerprint(anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("The target of a context built from an offer id is a DIRECT offer")
    void offerConstructor_should_buildADirectTarget() {
        PurchaseIdempotencyContext direct = new PurchaseIdempotencyContext(ORG_A, KEY, STUDENT_ID, COURSE_ID, 5L);

        assertThat(direct.target()).isEqualTo(PurchaseTarget.offer(5L));
        assertThat(direct.target().kind()).isEqualTo(OrderKind.DIRECT);
        assertThat(PurchaseTarget.chest(CHEST_ID).kind()).isEqualTo(OrderKind.CHEST);
    }

    @Test
    @DisplayName("Same key and same chest replays the stored order")
    void sameKeySameChest_should_replay() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT_ID))
                .thenReturn(Optional.of(order(CHEST_FINGERPRINT)));

        assertEquals("replayed:99", service.executeOnce(ctx, fingerprint -> "created", replay));
    }

    @Test
    @DisplayName("A key used before for an offer conflicts with a chest")
    void keyUsedForAnOffer_should_conflict() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT_ID))
                .thenReturn(Optional.of(order(OTHER_FINGERPRINT)));

        assertThrows(IdempotencyKeyConflictException.class,
                () -> service.executeOnce(ctx, fingerprint -> "created", replay));
    }

    @Test
    @DisplayName("A key found under the chest lock re-reads and replays the winner")
    void concurrentKeyUnderTheLock_should_replayTheWinner() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(order(CHEST_FINGERPRINT)));

        String result = service.executeOnce(ctx, fingerprint -> {
            throw new ConcurrentPurchaseKeyException(KEY);
        }, replay);

        assertEquals("replayed:99", result);
    }

    @Test
    @DisplayName("A key found under the chest lock with other content conflicts")
    void concurrentKeyUnderTheLock_withOtherContent_should_conflict() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(order(OTHER_FINGERPRINT)));

        assertThrows(IdempotencyKeyConflictException.class, () -> service.executeOnce(ctx, fingerprint -> {
            throw new ConcurrentPurchaseKeyException(KEY);
        }, replay));
    }

    @Test
    @DisplayName("A key signalled under the lock but gone on re-read is rethrown")
    void concurrentKeyGoneOnReRead_should_rethrow() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT_ID)).thenReturn(Optional.empty());
        ConcurrentPurchaseKeyException signal = new ConcurrentPurchaseKeyException(KEY);

        ConcurrentPurchaseKeyException thrown = assertThrows(ConcurrentPurchaseKeyException.class,
                () -> service.executeOnce(ctx, fingerprint -> {
                    throw signal;
                }, replay));

        assertThat(thrown).isSameAs(signal);
        verify(fingerprints, never()).fingerprintContribution(any(), any(), any(), any());
    }
}
