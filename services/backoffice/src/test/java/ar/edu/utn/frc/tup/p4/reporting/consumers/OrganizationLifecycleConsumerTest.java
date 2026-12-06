package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;

@ExtendWith(MockitoExtension.class)
class OrganizationLifecycleConsumerTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final Instant OCCURRED_AT = Instant.parse("2026-10-18T12:00:00Z");

    @Mock
    private OrganizationStatusRepository repository;

    @Mock
    private GlobalParameterService globalParameterService;

    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    private OrganizationLifecycleConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new OrganizationLifecycleConsumer(new ObjectMapper().findAndRegisterModules(), repository,
                globalParameterService, deadLetterPublisher);
    }

    @Test
    void onOrganizationEvent_validSuspension_persistsSuspendedStatus() {
        // GIVEN
        ConsumerRecord<String, String> record = record(ORGANIZATION_ID.toString(),
                "tema-01-users-service", ORGANIZATION_ID.toString(), "SUSPENDED");

        // WHEN
        consumer.onOrganizationEvent(record);

        // THEN
        verify(repository).apply(ORGANIZATION_ID, "SUSPENDED", OCCURRED_AT);
    }

    @Test
    void onOrganizationEvent_mismatchedPayload_doesNotChangeStatus() {
        // GIVEN
        ConsumerRecord<String, String> record = record(ORGANIZATION_ID.toString(),
                "tema-01-users-service", UUID.randomUUID().toString(), "SUSPENDED");

        // WHEN
        consumer.onOrganizationEvent(record);

        // THEN
        verify(repository, never()).apply(ORGANIZATION_ID, "SUSPENDED", OCCURRED_AT);
    }

    @Test
    void onOrganizationEvent_otherProducer_doesNotChangeStatus() {
        // GIVEN
        ConsumerRecord<String, String> record = record(ORGANIZATION_ID.toString(),
                "other-producer", ORGANIZATION_ID.toString(), "SUSPENDED");

        // WHEN
        consumer.onOrganizationEvent(record);

        // THEN
        verify(repository, never()).apply(ORGANIZATION_ID, "SUSPENDED", OCCURRED_AT);
    }

    @Test
    void onOrganizationEvent_mismatchedHeader_doesNotChangeStatus() {
        // GIVEN
        ConsumerRecord<String, String> record = record(ORGANIZATION_ID.toString(),
                "tema-01-users-service", ORGANIZATION_ID.toString(), "SUSPENDED");
        record.headers().add("organization_id", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));

        // WHEN
        consumer.onOrganizationEvent(record);

        // THEN
        verify(repository, never()).apply(ORGANIZATION_ID, "SUSPENDED", OCCURRED_AT);
    }

    @Test
    void onOrganizationEvent_createdWithEmptyDomains_seedsOrganizationDomains() {
        // GIVEN
        ConsumerRecord<String, String> record = createdRecord("[]");

        // WHEN
        consumer.onOrganizationEvent(record);

        // THEN
        verify(globalParameterService).initializeOrganizationDomains(ORGANIZATION_ID, List.of());
        verify(repository).apply(ORGANIZATION_ID, "ACTIVE", OCCURRED_AT);
    }

    @Test
    void onOrganizationEvent_duplicateCreatedEventDelegatesIdempotentInitialization() {
        // GIVEN
        ConsumerRecord<String, String> record = createdRecord("[\"frc.utn.edu.ar\"]");

        // WHEN
        consumer.onOrganizationEvent(record);
        consumer.onOrganizationEvent(record);

        // THEN
        verify(globalParameterService, times(2)).initializeOrganizationDomains(
                ORGANIZATION_ID, List.of("frc.utn.edu.ar"));
    }

    @Test
    void onOrganizationEvent_createdWithoutDomains_activatesOrganizationWithoutSeeding() {
        // GIVEN
        String json = "{\"event_id\":\"" + UUID.randomUUID() + "\","
                + "\"event_type\":\"ORGANIZATION_CREATED\",\"event_version\":1,"
                + "\"timestamp\":\"" + OCCURRED_AT + "\",\"producer\":\"tema-01-users-service\","
                + "\"organization_id\":\"" + ORGANIZATION_ID + "\",\"payload\":{"
                + "\"organization_id\":\"" + ORGANIZATION_ID + "\",\"status\":\"ACTIVE\"}}";
        ConsumerRecord<String, String> record = new ConsumerRecord<>("users.events", 0, 1L,
                ORGANIZATION_ID.toString(), json);

        // WHEN
        consumer.onOrganizationEvent(record);

        // THEN the organization is active (its ingestion is accepted) and PAR-26 stays unrestricted
        verify(repository).apply(ORGANIZATION_ID, "ACTIVE", OCCURRED_AT);
        verify(globalParameterService, never()).initializeOrganizationDomains(any(), anyList());
        verify(deadLetterPublisher, never()).publish(any(), any(), any(), any());
    }

    @Test
    void onOrganizationEvent_createdWithDomainsNotAnArray_activatesOrganizationAndSendsRecordToDeadLetterTopic() {
        // GIVEN
        ConsumerRecord<String, String> record = createdRecord("\"frc.utn.edu.ar\"");

        // WHEN
        consumer.onOrganizationEvent(record);

        // THEN
        verify(repository).apply(ORGANIZATION_ID, "ACTIVE", OCCURRED_AT);
        verify(deadLetterPublisher).publish("users.events", ORGANIZATION_ID.toString(), record.value(),
                "allowed email domains must be an array");
        verify(globalParameterService, never()).initializeOrganizationDomains(any(), anyList());
    }

    @Test
    void onOrganizationEvent_createdWithInvalidDomain_activatesOrganizationAndSendsRecordToDeadLetterTopic() {
        // GIVEN
        ConsumerRecord<String, String> record = createdRecord("[\"Not A Domain\"]");
        doThrow(new InvalidParameterValueException("PAR-26 must be a list of email domains"))
                .when(globalParameterService).validateOrganizationDomains(List.of("Not A Domain"));

        // WHEN
        consumer.onOrganizationEvent(record);

        // THEN
        verify(repository).apply(ORGANIZATION_ID, "ACTIVE", OCCURRED_AT);
        verify(deadLetterPublisher).publish("users.events", ORGANIZATION_ID.toString(), record.value(),
                "allowed email domains violate PAR-26 rules");
        verify(globalParameterService, never()).initializeOrganizationDomains(any(), anyList());
    }

    private ConsumerRecord<String, String> createdRecord(String domains) {
        String json = "{\"event_id\":\"" + UUID.randomUUID() + "\","
                + "\"event_type\":\"ORGANIZATION_CREATED\",\"event_version\":1,"
                + "\"timestamp\":\"" + OCCURRED_AT + "\",\"producer\":\"tema-01-users-service\","
                + "\"organization_id\":\"" + ORGANIZATION_ID + "\",\"payload\":{"
                + "\"organization_id\":\"" + ORGANIZATION_ID + "\",\"status\":\"ACTIVE\","
                + "\"allowedEmailDomains\":" + domains + "}}";
        return new ConsumerRecord<>("users.events", 0, 1L, ORGANIZATION_ID.toString(), json);
    }

    private ConsumerRecord<String, String> record(String key, String producer, String payloadOrganization,
                                                   String status) {
        String json = "{" + "\"event_id\":\"" + UUID.randomUUID() + "\","
                + "\"event_type\":\"ORGANIZATION_SUSPENDED\",\"event_version\":1,"
                + "\"timestamp\":\"" + OCCURRED_AT + "\",\"producer\":\"" + producer + "\","
                + "\"organization_id\":\"" + ORGANIZATION_ID + "\",\"payload\":{"
                + "\"organization_id\":\"" + payloadOrganization + "\",\"status\":\"" + status + "\"}}";
        return new ConsumerRecord<>("users.events", 0, 1L, key, json);
    }
}
