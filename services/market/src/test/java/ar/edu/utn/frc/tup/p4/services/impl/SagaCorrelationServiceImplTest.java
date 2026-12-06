package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.SagaCorrelationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;

/**
 * Unit tests for {@link SagaCorrelationServiceImpl} (US-138 T07 KD10, US-9472
 * T04; bank-hold spec "Correlation carries the aggregate type"): a
 * {@code correlation_id} resolves through its originating outbox row to that
 * row's aggregate type, aggregate id and command type.
 */
@ExtendWith(MockitoExtension.class)
class SagaCorrelationServiceImplTest {

    private static final UUID COMMAND_EVENT_ID = UUID.fromString("7b0f6f4e-3c1a-4d8e-9a51-1f2e3d4c5b6a");

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @InjectMocks
    private SagaCorrelationServiceImpl service;

    private void stubRow(String aggregateType, Long aggregateId, String eventType) {
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(COMMAND_EVENT_ID)
                .aggregateType(aggregateType)
                .aggregateId(aggregateId)
                .eventType(eventType)
                .build();
        when(outboxEventRepository.findById(COMMAND_EVENT_ID)).thenReturn(Optional.of(row));
    }

    @Test
    @DisplayName("resolve: an order command row resolves to an ORDER correlation")
    void resolve_shouldReturnOrderCorrelation_forOrderRow() {
        stubRow(OutboxEventEntity.AGGREGATE_ORDER, 7L, "HOLD_CREATE_REQUESTED");

        SagaCorrelationService.Correlation correlation = service.resolve(COMMAND_EVENT_ID.toString());

        assertThat(correlation).isEqualTo(new SagaCorrelationService.Correlation(
                OutboxEventEntity.AGGREGATE_ORDER, 7L, "HOLD_CREATE_REQUESTED", ORG_A));
    }

    @Test
    @DisplayName("resolve: a goal contribution command row resolves to a GOAL_CONTRIBUTION correlation")
    void resolve_shouldReturnGoalContributionCorrelation_forContributionRow() {
        stubRow(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, 42L, "HOLD_INCREASE_REQUESTED");

        SagaCorrelationService.Correlation correlation = service.resolve(COMMAND_EVENT_ID.toString());

        assertThat(correlation).isEqualTo(new SagaCorrelationService.Correlation(
                OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, 42L, "HOLD_INCREASE_REQUESTED", ORG_A));
    }

    @Test
    @DisplayName("resolve: a correlation id matching no outbox row resolves to null")
    void resolve_shouldReturnNull_whenNoRowMatches() {
        when(outboxEventRepository.findById(COMMAND_EVENT_ID)).thenReturn(Optional.empty());

        assertThat(service.resolve(COMMAND_EVENT_ID.toString())).isNull();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"evt-1234", ""})
    @DisplayName("resolve: a null or non-UUID correlation id resolves to null without querying the outbox")
    void resolve_shouldReturnNull_forNullOrMalformedId(String correlationId) {
        assertThat(service.resolve(correlationId)).isNull();
        verifyNoInteractions(outboxEventRepository);
    }
}
