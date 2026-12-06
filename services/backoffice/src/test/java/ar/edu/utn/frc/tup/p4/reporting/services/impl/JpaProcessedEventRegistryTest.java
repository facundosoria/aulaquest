package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.events.PlatformEventTypes;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProcessedEvent;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProcessedEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JpaProcessedEventRegistryTest {

    private static final String EVENT_ID = "evt-1";
    private static final String EVENT_TYPE = "CHALLENGE_COMPLETED";
    private static final String SOURCE_TOPIC = "challenges.events";
    private static final String CONSUMER = "challenges-results-consumer";

    @Mock
    private ProcessedEventRepository processedEventRepository;

    @Captor
    private ArgumentCaptor<ProcessedEvent> processedEventCaptor;

    private JpaProcessedEventRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new JpaProcessedEventRegistry(processedEventRepository);
    }

    @Test
    @DisplayName("A brand new event is saved and accepted")
    void shouldProcess_newEvent_savesAndAccepts() {
        // GIVEN
        when(processedEventRepository.existsByOrganizationIdAndConsumerAndEventId(
                TestOrganizations.ORGANIZATION_ID, CONSUMER, EVENT_ID)).thenReturn(false);

        // WHEN
        boolean accepted = registry.shouldProcess(TestOrganizations.ORGANIZATION_ID, EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, CONSUMER);

        // THEN
        assertThat(accepted).isTrue();
        verify(processedEventRepository).save(processedEventCaptor.capture());
        ProcessedEvent saved = processedEventCaptor.getValue();
        assertThat(saved.getConsumer()).isEqualTo(CONSUMER);
        assertThat(saved.getEventId()).isEqualTo(EVENT_ID);
        assertThat(saved.getEventType()).isEqualTo(EVENT_TYPE);
        assertThat(saved.getSourceTopic()).isEqualTo(SOURCE_TOPIC);
        assertThat(saved.getOrganizationId()).isEqualTo(TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("An event already recorded for that consumer is discarded without saving")
    void shouldProcess_alreadyProcessed_discardsWithoutSaving() {
        // GIVEN
        when(processedEventRepository.existsByOrganizationIdAndConsumerAndEventId(
                TestOrganizations.ORGANIZATION_ID, CONSUMER, EVENT_ID)).thenReturn(true);

        // WHEN
        boolean accepted = registry.shouldProcess(TestOrganizations.ORGANIZATION_ID, EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, CONSUMER);

        // THEN
        assertThat(accepted).isFalse();
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("A unique-constraint race propagates so the consumer fails and the redelivery is deduplicated")
    void shouldProcess_uniqueConstraintRace_propagates() {
        // GIVEN
        when(processedEventRepository.existsByOrganizationIdAndConsumerAndEventId(
                TestOrganizations.ORGANIZATION_ID, CONSUMER, EVENT_ID)).thenReturn(false);
        when(processedEventRepository.save(any()))
                .thenThrow(new DataIntegrityViolationException("uk_processed_event_org_consumer_event"));

        // WHEN / THEN
        assertThatThrownBy(() -> registry.shouldProcess(TestOrganizations.ORGANIZATION_ID, EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, CONSUMER))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("A blank or null event id is never accepted, and never reaches the repository")
    void shouldProcess_blankEventId_neverAccepts() {
        assertThat(registry.shouldProcess(TestOrganizations.ORGANIZATION_ID, "", EVENT_TYPE, SOURCE_TOPIC, CONSUMER)).isFalse();
        assertThat(registry.shouldProcess(TestOrganizations.ORGANIZATION_ID, null, EVENT_TYPE, SOURCE_TOPIC, CONSUMER)).isFalse();
        verify(processedEventRepository, never()).existsByOrganizationIdAndConsumerAndEventId(any(), any(), any());
    }

    @Test
    @DisplayName("A blank or null consumer is never accepted, and never reaches the repository")
    void shouldProcess_blankConsumer_neverAccepts() {
        assertThat(registry.shouldProcess(TestOrganizations.ORGANIZATION_ID, EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, "")).isFalse();
        assertThat(registry.shouldProcess(TestOrganizations.ORGANIZATION_ID, EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, null)).isFalse();
        verify(processedEventRepository, never()).existsByOrganizationIdAndConsumerAndEventId(any(), any(), any());
    }

    @Test
    @DisplayName("The same event ID can be processed independently for two organizations")
    void shouldProcess_sameEventInDifferentOrganizations_isAcceptedSeparately() {
        // GIVEN
        UUID organizationA = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID organizationB = UUID.fromString("20000000-0000-4000-8000-000000000002");
        when(processedEventRepository.existsByOrganizationIdAndConsumerAndEventId(organizationA, CONSUMER, EVENT_ID))
                .thenReturn(false);
        when(processedEventRepository.existsByOrganizationIdAndConsumerAndEventId(organizationB, CONSUMER, EVENT_ID))
                .thenReturn(false);

        // WHEN
        boolean acceptedA = registry.shouldProcess(organizationA, EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, CONSUMER);
        boolean acceptedB = registry.shouldProcess(organizationB, EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, CONSUMER);

        // THEN
        assertThat(acceptedA).isTrue();
        assertThat(acceptedB).isTrue();
        verify(processedEventRepository, times(2)).save(processedEventCaptor.capture());
        assertThat(processedEventCaptor.getAllValues()).extracting(ProcessedEvent::getOrganizationId)
                .containsExactly(organizationA, organizationB);
    }

    @Test
    @DisplayName("An event without organization is rejected instead of being recorded under a default one")
    void shouldProcess_withoutOrganization_isRejected() {
        assertThatThrownBy(() -> registry.shouldProcess(null, EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, CONSUMER))
                .isInstanceOf(IllegalArgumentException.class);
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("A parameter catalogue declaration is recorded as a platform event, without organization")
    void shouldProcessPlatformEvent_catalogue_recordsWithoutOrganization() {
        // GIVEN
        when(processedEventRepository.existsByOrganizationIdIsNullAndConsumerAndEventId(CONSUMER, EVENT_ID))
                .thenReturn(false);

        // WHEN
        boolean accepted = registry.shouldProcessPlatformEvent(EVENT_ID,
                PlatformEventTypes.PARAMETER_CATALOG_DECLARED, SOURCE_TOPIC, CONSUMER);

        // THEN
        assertThat(accepted).isTrue();
        ArgumentCaptor<ProcessedEvent> saved = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processedEventRepository).save(saved.capture());
        assertThat(saved.getValue().getOrganizationId()).isNull();
    }

    @Test
    @DisplayName("A platform event already recorded is discarded without saving")
    void shouldProcessPlatformEvent_alreadyProcessed_discardsWithoutSaving() {
        when(processedEventRepository.existsByOrganizationIdIsNullAndConsumerAndEventId(CONSUMER, EVENT_ID))
                .thenReturn(true);

        assertThat(registry.shouldProcessPlatformEvent(EVENT_ID,
                PlatformEventTypes.PARAMETER_CATALOG_DECLARED, SOURCE_TOPIC, CONSUMER)).isFalse();
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("Only the parameter catalogue can be registered as a platform event")
    void shouldProcessPlatformEvent_otherEventType_isRejected() {
        assertThatThrownBy(() -> registry.shouldProcessPlatformEvent(EVENT_ID, EVENT_TYPE, SOURCE_TOPIC, CONSUMER))
                .isInstanceOf(IllegalArgumentException.class);
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("isProcessed delegates cleanly without inserting markers")
    void isProcessed_checksInputsAndDelegates() {
        // GIVEN
        when(processedEventRepository.existsByOrganizationIdAndConsumerAndEventId(
                TestOrganizations.ORGANIZATION_ID, CONSUMER, EVENT_ID)).thenReturn(true);

        // WHEN / THEN
        assertThat(registry.isProcessed(null, EVENT_ID, CONSUMER)).isFalse();
        assertThat(registry.isProcessed(TestOrganizations.ORGANIZATION_ID, " ", CONSUMER)).isFalse();
        assertThat(registry.isProcessed(TestOrganizations.ORGANIZATION_ID, EVENT_ID, "")).isFalse();
        assertThat(registry.isProcessed(TestOrganizations.ORGANIZATION_ID, EVENT_ID, CONSUMER)).isTrue();
        verify(processedEventRepository, never()).save(any());
    }
}
