package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;

/**
 * Unit test for {@link SagaCorrelationService.Correlation} (US-9472 T04,
 * bank-hold spec "Correlation carries the aggregate type"): the short
 * constructor keeps the {@code ORDER} aggregate, and a correlation never goes
 * without an aggregate type.
 */
class SagaCorrelationServiceTest {

    @Test
    @DisplayName("The order constructor builds an ORDER correlation with the order id and command type")
    void orderCorrelation_shouldUseOrderAggregate() {
        SagaCorrelationService.Correlation correlation =
                new SagaCorrelationService.Correlation(42L, "HOLD_CREATE_REQUESTED", ORG_A);

        assertThat(correlation.aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_ORDER);
        assertThat(correlation.aggregateId()).isEqualTo(42L);
        assertThat(correlation.commandType()).isEqualTo("HOLD_CREATE_REQUESTED");
    }

    @Test
    @DisplayName("A correlation without an aggregate type is rejected")
    void correlation_shouldRejectNullAggregateType() {
        assertThatThrownBy(() -> new SagaCorrelationService.Correlation(null, 42L, "HOLD_CREATE_REQUESTED", ORG_A))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("aggregateType");
    }
}
