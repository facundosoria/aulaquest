package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseIdempotencyContext;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseIdempotencyServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.hibernate.exception.ConstraintViolationException;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PurchaseIdempotencyServiceTest {

    private static final String IDEMPOTENCY_KEY = "idem-key-1";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String OTHER_STUDENT_ID = "usr-student-002";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Long OFFER_ID = 7L;
    private static final String FINGERPRINT = "f".repeat(64);
    private static final String OTHER_FINGERPRINT = "a".repeat(64);

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private RequestFingerprintService requestFingerprintService;

    private PurchaseIdempotencyServiceImpl purchaseIdempotencyService;

    private PurchaseIdempotencyContext ctx;
    private Function<String, String> firstExecution;
    private Function<OrderEntity, String> replay;

    @BeforeEach
    void setUp() {
        purchaseIdempotencyService = new PurchaseIdempotencyServiceImpl(orderRepository, requestFingerprintService);
        ctx = new PurchaseIdempotencyContext(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID, COURSE_ID, OFFER_ID);
        firstExecution = fingerprint -> "created:" + fingerprint;
        replay = order -> "replayed:" + order.getId();

        when(requestFingerprintService.fingerprint(STUDENT_ID, COURSE_ID, OFFER_ID)).thenReturn(FINGERPRINT);
    }

    private DataIntegrityViolationException idempotencyKeyViolation() {
        ConstraintViolationException cve = new ConstraintViolationException(
                "duplicate key", new SQLException("duplicate"), "PUBLIC.UK_ORDERS_STUDENT_IDEMPOTENCY_KEY INDEX PUBLIC.X");
        return new DataIntegrityViolationException("could not execute statement", cve);
    }

    private DataIntegrityViolationException unrelatedConstraintViolation() {
        ConstraintViolationException cve = new ConstraintViolationException(
                "fk violation", new SQLException("fk"), "fk_some_other_constraint");
        return new DataIntegrityViolationException("could not execute statement", cve);
    }

    private DataIntegrityViolationException constraintViolationWithNoName() {
        ConstraintViolationException cve = new ConstraintViolationException(
                "constraint name unavailable", new SQLException("unknown"), null);
        return new DataIntegrityViolationException("could not execute statement", cve);
    }

    private OrderEntity buildOrder(String studentId, String fingerprint) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(99L)
                .courseId(COURSE_ID)
                .studentId(studentId)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey(IDEMPOTENCY_KEY)
                .requestFingerprint(fingerprint)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
    }

    @Test
    @DisplayName("Runs firstExecution once when the key is new")
    void executeOnce_shouldRunFirstExecutionOnce_whenKeyIsNew() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.empty());

        String result = purchaseIdempotencyService.executeOnce(ctx, firstExecution, replay);

        assertEquals("created:" + FINGERPRINT, result);
        verify(orderRepository, times(1)).findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID);
    }

    @Test
    @DisplayName("Replays when the existing order matches the same student and fingerprint")
    void executeOnce_shouldReplay_whenSameStudentAndSameFingerprint() {
        OrderEntity existing = buildOrder(STUDENT_ID, FINGERPRINT);
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.of(existing));

        String result = purchaseIdempotencyService.executeOnce(ctx, firstExecution, replay);

        assertEquals("replayed:99", result);
    }

    @Test
    @DisplayName("Throws conflict when the existing order has the same student but a different fingerprint")
    void executeOnce_shouldThrowConflict_whenSameStudentDifferentFingerprint() {
        OrderEntity existing = buildOrder(STUDENT_ID, OTHER_FINGERPRINT);
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.of(existing));

        assertThrows(IdempotencyKeyConflictException.class,
                () -> purchaseIdempotencyService.executeOnce(ctx, firstExecution, replay));
    }

    @Test
    @DisplayName("Runs firstExecution when the key was used by a different student (scoped per student)")
    void executeOnce_shouldRunFirstExecution_whenKeyUsedByDifferentStudent() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.empty());

        String result = purchaseIdempotencyService.executeOnce(ctx, firstExecution, replay);

        assertEquals("created:" + FINGERPRINT, result);
        verify(orderRepository, times(1)).findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID);
    }

    @Test
    @DisplayName("Throws conflict when the existing order has no recorded fingerprint")
    void executeOnce_shouldThrowConflict_whenStoredFingerprintIsNull() {
        OrderEntity existing = buildOrder(STUDENT_ID, null);
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.of(existing));

        assertThrows(IdempotencyKeyConflictException.class,
                () -> purchaseIdempotencyService.executeOnce(ctx, firstExecution, replay));
    }

    @Test
    @DisplayName("Replays when firstExecution loses the concurrent-insert race and the winner matches")
    void executeOnce_shouldReplay_whenConcurrentInsertLostTheRaceAndWinnerMatches() {
        OrderEntity winner = buildOrder(STUDENT_ID, FINGERPRINT);
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        Function<String, String> losingExecution = fingerprint -> {
            throw idempotencyKeyViolation();
        };

        String result = purchaseIdempotencyService.executeOnce(ctx, losingExecution, replay);

        assertEquals("replayed:99", result);
        verify(orderRepository, times(2)).findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID);
    }

    @Test
    @DisplayName("Throws conflict when firstExecution loses the race and the winner's content differs")
    void executeOnce_shouldThrowConflict_whenConcurrentInsertLostTheRaceAndWinnerDiffers() {
        OrderEntity winner = buildOrder(STUDENT_ID, OTHER_FINGERPRINT);
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        Function<String, String> losingExecution = fingerprint -> {
            throw idempotencyKeyViolation();
        };

        assertThrows(IdempotencyKeyConflictException.class,
                () -> purchaseIdempotencyService.executeOnce(ctx, losingExecution, replay));
    }

    @Test
    @DisplayName("Rethrows immediately, without re-reading, when the exception has no constraint-violation cause")
    void executeOnce_shouldRethrow_whenExceptionHasNoConstraintViolationCause() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.empty());
        DataIntegrityViolationException original = new DataIntegrityViolationException("no cause here");
        Function<String, String> failingExecution = fingerprint -> {
            throw original;
        };

        DataIntegrityViolationException thrown = assertThrows(DataIntegrityViolationException.class,
                () -> purchaseIdempotencyService.executeOnce(ctx, failingExecution, replay));

        assertEquals(original, thrown);
        verify(orderRepository, times(1)).findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID);
    }

    @Test
    @DisplayName("Rethrows immediately, without re-reading, when the violated constraint is unrelated to the key")
    void executeOnce_shouldRethrow_whenIntegrityViolationIsForAnUnrelatedConstraint() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.empty());
        DataIntegrityViolationException original = unrelatedConstraintViolation();
        Function<String, String> failingExecution = fingerprint -> {
            throw original;
        };

        DataIntegrityViolationException thrown = assertThrows(DataIntegrityViolationException.class,
                () -> purchaseIdempotencyService.executeOnce(ctx, failingExecution, replay));

        assertEquals(original, thrown);
        verify(orderRepository, times(1)).findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID);
    }

    @Test
    @DisplayName("Rethrows immediately when the constraint-violation cause carries no constraint name")
    void executeOnce_shouldRethrow_whenConstraintNameIsNull() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.empty());
        DataIntegrityViolationException original = constraintViolationWithNoName();
        Function<String, String> failingExecution = fingerprint -> {
            throw original;
        };

        DataIntegrityViolationException thrown = assertThrows(DataIntegrityViolationException.class,
                () -> purchaseIdempotencyService.executeOnce(ctx, failingExecution, replay));

        assertEquals(original, thrown);
        verify(orderRepository, times(1)).findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID);
    }

    @Test
    @DisplayName("Rethrows the original exception when it is an idempotency-key violation but the re-read finds nothing")
    void executeOnce_shouldRethrow_whenIdempotencyKeyViolationButReReadFindsNothing() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.empty());
        DataIntegrityViolationException original = idempotencyKeyViolation();
        Function<String, String> failingExecution = fingerprint -> {
            throw original;
        };

        DataIntegrityViolationException thrown = assertThrows(DataIntegrityViolationException.class,
                () -> purchaseIdempotencyService.executeOnce(ctx, failingExecution, replay));

        assertEquals(original, thrown);
        verify(orderRepository, times(2)).findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID);
    }

    @Test
    @DisplayName("Does not call replay when firstExecution succeeds")
    void executeOnce_shouldNotCallReplay_whenKeyIsNew() {
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A, IDEMPOTENCY_KEY, STUDENT_ID)).thenReturn(Optional.empty());
        Function<OrderEntity, String> failingReplay = order -> {
            throw new AssertionError("replay must not run when the key is new");
        };

        String result = purchaseIdempotencyService.executeOnce(ctx, firstExecution, failingReplay);

        assertEquals("created:" + FINGERPRINT, result);
    }
}
