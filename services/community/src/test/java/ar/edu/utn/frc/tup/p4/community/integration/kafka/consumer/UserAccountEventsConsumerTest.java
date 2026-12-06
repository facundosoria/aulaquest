package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.users.services.AccountDeactivationService;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.kafka.support.Acknowledgment;

class UserAccountEventsConsumerTest {

    private static final String TOPIC = "users.events";
    private static final String PRODUCER = "tema-01-users-service";
    private static final String DEACTIVATED = "ACCOUNT_DEACTIVATED";
    private static final UUID USER_ID = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID ADMIN_ID = UUID.fromString("9f8e7d6c-9999-4b5a-8c3d-000000000080");
    private static final Instant DEACTIVATED_AT = Instant.parse("2026-10-15T20:00:00Z");
    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private AccountDeactivationService accountDeactivationService;
    private Acknowledgment acknowledgment;
    private UserAccountEventsConsumer consumer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        processedEventRepository = mock(ProcessedEventRepository.class);
        accountDeactivationService = mock(AccountDeactivationService.class);
        acknowledgment = mock(Acknowledgment.class);
        consumer = new UserAccountEventsConsumer(
                objectMapper, processedEventRepository, accountDeactivationService, PRODUCER);
    }

    private static Map<String, Object> payload() {
        final Map<String, Object> body = new HashMap<>();
        body.put("user_id", USER_ID.toString());
        body.put("role", "STUDENT");
        body.put("deactivated_by", ADMIN_ID.toString());
        body.put("deactivated_at", DEACTIVATED_AT.toString());
        return body;
    }

    private String envelopeJson(final String eventType,
                                final Map<String, Object> body,
                                final String producer) throws Exception {
        final Envelope envelope = new Envelope(
                UUID.randomUUID().toString(),
                eventType,
                1,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                producer,
                objectMapper.valueToTree(body), TestOrganizations.ORGANIZATION_ID);
        return objectMapper.writeValueAsString(envelope);
    }

    private String platformEnvelopeJson(final String eventType) throws Exception {
        final Envelope envelope = new Envelope(
                UUID.randomUUID().toString(), eventType, 1, OffsetDateTime.now(ZoneOffset.UTC).toString(),
                PRODUCER, objectMapper.valueToTree(payload()), null);
        return objectMapper.writeValueAsString(envelope);
    }

    private String envelopeJson(final Map<String, Object> body) throws Exception {
        return envelopeJson(DEACTIVATED, body, PRODUCER);
    }

    @Test
    @DisplayName("ACCOUNT_DEACTIVATED da de baja al usuario en la comunidad con quien y cuando lo dio de baja")
    void deactivationIsAppliedAndAcknowledged() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID)))
                .thenReturn(true);

        consumer.handle(envelopeJson(payload()), TOPIC, acknowledgment);

        verify(accountDeactivationService).deactivate(USER_ID, ADMIN_ID, DEACTIVATED_AT);
        verify(processedEventRepository).markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Otro evento de users.events se confirma sin tocar la comunidad ni el deduplicador")
    void otherEventTypesAreAcknowledgedWithoutSideEffects() throws Exception {
        consumer.handle(envelopeJson("ROLE_CHANGED", payload(), PRODUCER), TOPIC, acknowledgment);

        verify(accountDeactivationService, never()).deactivate(any(), any(), any());
        verify(processedEventRepository, never()).exists(any(UUID.class), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("ACCOUNT_DEACTIVATED de una cuenta de plataforma (sin organization_id) revoca en todas las organizaciones")
    void platformAccountDeactivationRevokesEverywhere() throws Exception {
        consumer.handle(platformEnvelopeJson(DEACTIVATED), TOPIC, acknowledgment);

        verify(accountDeactivationService).deactivate(USER_ID, ADMIN_ID, DEACTIVATED_AT);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Otro evento sin organization_id se confirma sin fallar")
    void otherEventWithoutOrganizationIsSkipped() throws Exception {
        consumer.handle(platformEnvelopeJson("ROLE_CHANGED"), TOPIC, acknowledgment);

        verify(accountDeactivationService, never()).deactivate(any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un event_id ya procesado no vuelve a dar de baja ni a marcarse")
    void duplicatedEventIdIsNotReprocessed() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID))).thenReturn(true);

        consumer.handle(envelopeJson(payload()), TOPIC, acknowledgment);

        verify(accountDeactivationService, never()).deactivate(any(), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un evento de otro producer se descarta sin siquiera deduplicarlo")
    void eventFromAnotherProducerIsDiscarded() throws Exception {
        consumer.handle(envelopeJson(DEACTIVATED, payload(), "tema-OTRO-service"), TOPIC, acknowledgment);

        verify(accountDeactivationService, never()).deactivate(any(), any(), any());
        verify(processedEventRepository, never()).exists(any(UUID.class), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Si la baja falla, no se marca procesado y el reintento la aplica")
    void failedDeactivationIsRetried() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID)))
                .thenReturn(true);
        doThrow(new RuntimeException("Simulated database outage"))
                .when(accountDeactivationService).deactivate(any(), any(), any());
        final String record = envelopeJson(payload());

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .hasMessageContaining("Simulated database outage");

        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();

        reset(accountDeactivationService);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(accountDeactivationService).deactivate(USER_ID, ADMIN_ID, DEACTIVATED_AT);
        verify(acknowledgment).acknowledge();
    }

    @ParameterizedTest
    @ValueSource(strings = {"user_id", "deactivated_by", "deactivated_at"})
    @DisplayName("Sin un campo obligatorio va a la DLT y no confirma el offset")
    void missingFieldGoesToTheDeadLetterTopic(final String field) throws Exception {
        final Map<String, Object> body = payload();
        body.remove(field);
        final String json = envelopeJson(body);

        assertThatThrownBy(() -> consumer.handle(json, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(field);

        verify(accountDeactivationService, never()).deactivate(any(), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @ParameterizedTest
    @ValueSource(strings = {"user_id", "deactivated_by", "deactivated_at"})
    @DisplayName("Un campo obligatorio mal formado va a la DLT y no confirma el offset")
    void malformedFieldGoesToTheDeadLetterTopic(final String field) throws Exception {
        final Map<String, Object> body = payload();
        body.put(field, "no-es-valido");
        final String json = envelopeJson(body);

        assertThatThrownBy(() -> consumer.handle(json, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(field);

        verify(accountDeactivationService, never()).deactivate(any(), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }
}
