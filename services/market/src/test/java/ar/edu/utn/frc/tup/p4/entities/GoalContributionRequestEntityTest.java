package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("GoalContributionRequestEntity unit tests")
class GoalContributionRequestEntityTest {

    @Test
    @DisplayName("builder, getters, setters, and constraint constant match specification")
    void builderGettersAndConstraintConstantMatchSpec() {
        assertEquals("uk_goal_contribution_request_student_idempotency_key",
                GoalContributionRequestEntity.IDEMPOTENCY_KEY_CONSTRAINT);
        assertEquals(OrderEntity.PRICE_PRECISION,
                GoalContributionRequestEntity.PRICE_PRECISION);
        assertEquals(OrderEntity.PRICE_SCALE,
                GoalContributionRequestEntity.PRICE_SCALE);

        LocalDateTime createdAt = LocalDateTime.of(2026, 4, 15, 14, 30);
        String fingerprint = "a".repeat(GoalContributionRequestEntity.FINGERPRINT_LENGTH);
        BigDecimal requested = new BigDecimal("500.00");
        BigDecimal effective = new BigDecimal("200.00");

        GoalContributionRequestEntity request = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(19L)
                .goalId(7L)
                .studentId("student-101")
                .idempotencyKey("idem-key-001")
                .requestFingerprint(fingerprint)
                .contributionId(33L)
                .requestedAmount(requested)
                .effectiveAmount(effective)
                .createdAt(createdAt)
                .build();

        assertEquals(19L, request.getId());
        assertEquals(7L, request.getGoalId());
        assertEquals("student-101", request.getStudentId());
        assertEquals("idem-key-001", request.getIdempotencyKey());
        assertEquals(fingerprint, request.getRequestFingerprint());
        assertEquals(33L, request.getContributionId());
        assertEquals(requested, request.getRequestedAmount());
        assertEquals(effective, request.getEffectiveAmount());
        assertEquals(createdAt, request.getCreatedAt());
    }

    @Test
    @DisplayName("effective amount must be positive; requested amount is non-negative")
    void amountSettersAndValidationEnforceContributionBounds() {
        GoalContributionRequestEntity request = new GoalContributionRequestEntity();

        request.setEffectiveAmount(new BigDecimal("150.5"));
        assertEquals(new BigDecimal("150.50"), request.getEffectiveAmount());
        assertThrows(IllegalArgumentException.class, () -> request.setEffectiveAmount(null));
        assertThrows(IllegalArgumentException.class, () -> request.setEffectiveAmount(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> request.setEffectiveAmount(new BigDecimal("0.001")));
        assertThrows(IllegalArgumentException.class,
                () -> request.setEffectiveAmount(new BigDecimal("-0.01")));
        assertEquals(new BigDecimal("150.50"), request.getEffectiveAmount());

        request.setRequestedAmount(null);
        assertNull(request.getRequestedAmount());
        request.setRequestedAmount(new BigDecimal("250"));
        assertEquals(new BigDecimal("250.00"), request.getRequestedAmount());
        assertThrows(IllegalArgumentException.class,
                () -> request.setRequestedAmount(new BigDecimal("-1.00")));
        assertEquals(new BigDecimal("250.00"), request.getRequestedAmount());

        request.validateAmountInvariants();

        GoalContributionRequestEntity nullEffective = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .requestedAmount(new BigDecimal("100.00"))
                .build();
        assertThrows(IllegalArgumentException.class, nullEffective::validateAmountInvariants);

        GoalContributionRequestEntity negativeEffective = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .effectiveAmount(new BigDecimal("-10.00"))
                .build();
        assertThrows(IllegalArgumentException.class, negativeEffective::validateAmountInvariants);

        GoalContributionRequestEntity zeroEffective = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .effectiveAmount(BigDecimal.ZERO)
                .build();
        assertThrows(IllegalArgumentException.class, zeroEffective::validateAmountInvariants);

        GoalContributionRequestEntity negativeRequested = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .effectiveAmount(new BigDecimal("100.00"))
                .requestedAmount(new BigDecimal("-5.00"))
                .build();
        assertThrows(IllegalArgumentException.class, negativeRequested::validateAmountInvariants);
    }

    @Test
    @DisplayName("prePersist initializes createdAt with microsecond precision and validates amounts")
    void prePersistInitializesCreatedAtAndValidatesAmounts() {
        GoalContributionRequestEntity request = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .effectiveAmount(new BigDecimal("100.0"))
                .requestedAmount(new BigDecimal("150.0"))
                .build();

        request.prePersist();

        assertNotNull(request.getCreatedAt());
        assertEquals(0, request.getCreatedAt().getNano() % 1_000);
        assertEquals(new BigDecimal("100.00"), request.getEffectiveAmount());
        assertEquals(new BigDecimal("150.00"), request.getRequestedAmount());

        LocalDateTime explicitCreated = LocalDateTime.of(2026, 5, 1, 8, 0);
        GoalContributionRequestEntity withExplicitCreated = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .createdAt(explicitCreated)
                .build();
        assertThrows(IllegalArgumentException.class, withExplicitCreated::prePersist);
        assertEquals(explicitCreated, withExplicitCreated.getCreatedAt());

        GoalContributionRequestEntity invalid = GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .effectiveAmount(new BigDecimal("-1.00"))
                .build();
        assertThrows(IllegalArgumentException.class, invalid::prePersist);
    }
}
