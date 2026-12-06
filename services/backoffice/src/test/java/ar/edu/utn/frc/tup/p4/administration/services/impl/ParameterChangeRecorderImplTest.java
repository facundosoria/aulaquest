package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameter;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for ParameterChangeRecorderImpl (US-01 T4, contratos-kafka v8 section 4.10)")
class ParameterChangeRecorderImplTest {

    @Mock
    private OutboxMessageRepository outboxMessageRepository;

    private ObjectMapper objectMapper;

    private ParameterChangeRecorderImpl parameterChangeRecorder;

    private GlobalParameter savedParameter;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        parameterChangeRecorder = new ParameterChangeRecorderImpl(outboxMessageRepository, objectMapper);
        savedParameter = GlobalParameter.builder()
                .id(UUID.randomUUID())
                .paramKey("PAR-13")
                .value(5)
                .version(2)
                .parameterType("COURSE")
                .updatedBy("usr-admin-1")
                .build();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    @DisplayName("record should save one PENDING outbox row keyed by the parameter key")
    void record_cambioValido_guardaFilaPendienteConClaveDelParametro() {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        OutboxMessage row = captor.getValue();
        assertEquals(OutboxStatus.PENDING, row.getStatus());
        assertEquals("GlobalParameter", row.getAggregateType());
        assertEquals("PAR-13", row.getAggregateId());
        assertEquals("PAR-13", row.getParamKey());
        assertEquals("GLOBAL_CONFIGURATION_CHANGED", row.getEventType());
        assertNotNull(row.getCreatedAt());
        assertNull(row.getPublishedAt());
        assertNull(row.getId());
    }

    @Test
    @DisplayName("record should serialize an envelope with exactly the six fields of contratos-kafka v8")
    void record_cambioValido_serializaEnvelopeDeSeisCampos() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode envelope = objectMapper.readTree(captor.getValue().getPayload());
        Set<String> fieldNames = new HashSet<>();
        envelope.fieldNames().forEachRemaining(fieldNames::add);
        assertEquals(
                Set.of("event_id", "event_type", "event_version", "timestamp", "producer", "organization_id",
                        "payload"), fieldNames);
        assertEquals("GLOBAL_CONFIGURATION_CHANGED", envelope.get("event_type").asText());
        assertEquals(1, envelope.get("event_version").asInt());
        assertTrue(envelope.get("event_version").isInt());
        assertEquals("tema-12-backoffice-service", envelope.get("producer").asText());
        assertTrue(envelope.get("organization_id").isNull());
        assertNotNull(UUID.fromString(envelope.get("event_id").asText()));
        assertNotNull(Instant.parse(envelope.get("timestamp").asText()));
    }

    @Test
    @DisplayName("record organization change includes the organization in its envelope and row")
    void record_organizationChange_includesTenantMetadata() throws JsonProcessingException {
        // GIVEN
        UUID organizationId = UUID.fromString("10000000-0000-4000-8000-000000000001");
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3, organizationId);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        OutboxMessage row = captor.getValue();
        assertEquals(organizationId, row.getOrganizationId());
        assertEquals(organizationId.toString(), objectMapper.readTree(row.getPayload())
                .get("organization_id").asText());
    }

    @Test
    @DisplayName("record should publish the fields of contratos-kafka v8 section 4.10 plus value, version and parameter_type, nothing else")
    void record_validChange_publishesSection410FieldsPlusValueVersionAndParameterType() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        Set<String> fieldNames = new HashSet<>();
        payload.fieldNames().forEachRemaining(fieldNames::add);
        assertEquals(Set.of("param_key", "value", "version", "parameter_type", "old_value", "new_value", "changed_by",
                        "changed_at"),
                fieldNames);
    }

    @Test
    @DisplayName("record should send the parameter type of the saved parameter in the payload")
    void record_courseParameter_sendsParameterTypeInPayload() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode envelope = objectMapper.readTree(captor.getValue().getPayload());
        assertEquals("COURSE", envelope.get("payload").get("parameter_type").asText());
        assertEquals(1, envelope.get("event_version").asInt());
    }

    @Test
    @DisplayName("record should send a null parameter_type when the parameter has no type yet")
    void record_parameterWithoutType_sendsNullParameterType() throws JsonProcessingException {
        // GIVEN
        savedParameter.setParameterType(null);
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertTrue(payload.has("parameter_type"));
        assertTrue(payload.get("parameter_type").isNull());
    }

    @Test
    @DisplayName("record should send the version of the saved parameter as a JSON integer")
    void record_cambioValido_enviaVersionDelParametroGuardado() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertTrue(payload.get("version").isInt());
        assertEquals(2, payload.get("version").asInt());
    }

    @Test
    @DisplayName("record should send a scalar value as JSON, not as text")
    void record_valorEscalar_enviaValueComoJson() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertTrue(payload.get("value").isInt());
        assertEquals(5, payload.get("value").asInt());
    }

    @Test
    @DisplayName("record should send a composite value as a JSON object, not as text")
    void record_valorCompuesto_enviaValueComoObjetoJson() throws JsonProcessingException {
        // GIVEN
        savedParameter.setValue(Map.of("initial_lives", 3, "max_lives", 5));
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode value = objectMapper.readTree(captor.getValue().getPayload()).get("payload").get("value");
        assertTrue(value.isObject());
        assertEquals(3, value.get("initial_lives").asInt());
        assertEquals(5, value.get("max_lives").asInt());
    }

    @Test
    @DisplayName("record should send an array value as a JSON array, not as text")
    void record_valorLista_enviaValueComoArrayJson() throws JsonProcessingException {
        // GIVEN
        savedParameter.setValue(List.of("frc.utn.edu.ar", "utn.edu.ar"));
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, null);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertTrue(payload.get("value").isArray());
        assertEquals("frc.utn.edu.ar", payload.get("value").get(0).asText());
        assertEquals("utn.edu.ar", payload.get("value").get(1).asText());
        assertEquals("[\"frc.utn.edu.ar\",\"utn.edu.ar\"]", payload.get("new_value").asText());
    }

    @Test
    @DisplayName("record should send the parameter key, the old and new values as strings and the changer")
    void record_cambioValido_incluyeClaveValoresYAutor() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertEquals("PAR-13", payload.get("param_key").asText());
        assertEquals("3", payload.get("old_value").asText());
        assertEquals("5", payload.get("new_value").asText());
        assertTrue(payload.get("new_value").isTextual());
        assertEquals("usr-admin-1", payload.get("changed_by").asText());
    }

    @Test
    @DisplayName("record should send changed_at as an ISO-8601 UTC instant")
    void record_cambioValido_changedAtEsInstanteIso() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertNotNull(Instant.parse(payload.get("changed_at").asText()));
    }

    @Test
    @DisplayName("record should send changed_at equal to the updatedAt kept in the history")
    void record_cambioValido_changedAtUsaUpdatedAtDelHistorial() throws JsonProcessingException {
        // GIVEN
        savedParameter.setUpdatedAt(LocalDateTime.of(2026, 10, 8, 12, 0));
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertEquals("2026-10-08T12:00:00Z", payload.get("changed_at").asText());
    }

    @Test
    @DisplayName("record should send old_value as JSON null when there was no previous value")
    void record_sinValorPrevio_serializaOldValueNulo() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, null);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertTrue(payload.has("old_value"));
        assertTrue(payload.get("old_value").isNull());
    }

    @Test
    @DisplayName("record should send a text value as is, without extra quotes")
    void record_valorTexto_enviaTextoSinComillasExtra() throws JsonProcessingException {
        // GIVEN
        savedParameter.setValue("FACIL");
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, "MEDIO");

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertEquals("MEDIO", payload.get("old_value").asText());
        assertEquals("FACIL", payload.get("new_value").asText());
    }

    @Test
    @DisplayName("record should send a composite value as its JSON text inside the string field")
    void record_valorCompuesto_enviaJsonComoTexto() throws JsonProcessingException {
        // GIVEN
        savedParameter.setValue(Map.of("MEDIO", 250));
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertTrue(payload.get("new_value").isTextual());
        assertEquals("{\"MEDIO\":250}", payload.get("new_value").asText());
    }

    @Test
    @DisplayName("record should send a composite previous value as JSON text in old_value")
    void record_valorPrevioCompuesto_enviaOldValueComoJsonTexto() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, Map.of("MEDIO", 250));

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        JsonNode payload = objectMapper.readTree(captor.getValue().getPayload()).get("payload");
        assertTrue(payload.get("old_value").isTextual());
        assertEquals("{\"MEDIO\":250}", payload.get("old_value").asText());
    }

    @Test
    @DisplayName("record should generate a different eventId for every change")
    void record_dosCambios_generaEventIdsDistintos() throws JsonProcessingException {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);
        parameterChangeRecorder.record(savedParameter, 4);

        // THEN
        verify(outboxMessageRepository, times(2)).save(captor.capture());
        List<OutboxMessage> rows = captor.getAllValues();
        String firstEventId = objectMapper.readTree(rows.get(0).getPayload()).get("event_id").asText();
        String secondEventId = objectMapper.readTree(rows.get(1).getPayload()).get("event_id").asText();
        assertNotEquals(firstEventId, secondEventId);
    }

    @Test
    @DisplayName("record should store the requestId and traceparent of the MDC in the outbox row (US-02 T11)")
    void record_conTrazaEnMdc_guardaRequestIdYTraceparentEnLaFila() {
        // GIVEN
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, "req-123");
        MDC.put(GatewayAuthenticationFilter.MDC_TRACEPARENT, traceparent);
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        assertEquals("req-123", captor.getValue().getRequestId());
        assertEquals(traceparent, captor.getValue().getTraceparent());
    }

    @Test
    @DisplayName("record should store only the requestId when the MDC has no traceparent (US-02 T11)")
    void record_mdcSoloConRequestId_guardaRequestIdYTraceparentNulo() {
        // GIVEN
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, "req-123");
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        assertEquals("req-123", captor.getValue().getRequestId());
        assertNull(captor.getValue().getTraceparent());
    }

    @Test
    @DisplayName("record should leave the trace columns null when the MDC has no trace (US-02 T11)")
    void record_sinTrazaEnMdc_dejaColumnasDeTrazaNulas() {
        // GIVEN
        ArgumentCaptor<OutboxMessage> captor = ArgumentCaptor.forClass(OutboxMessage.class);

        // WHEN
        parameterChangeRecorder.record(savedParameter, 3);

        // THEN
        verify(outboxMessageRepository).save(captor.capture());
        assertNull(captor.getValue().getRequestId());
        assertNull(captor.getValue().getTraceparent());
    }

    @Test
    @DisplayName("record should throw IllegalArgumentException when the saved parameter is null")
    void record_parametroNulo_lanzaIllegalArgumentException() {
        // WHEN & THEN
        assertThrows(IllegalArgumentException.class, () -> parameterChangeRecorder.record(null, 3));
        verify(outboxMessageRepository, never()).save(any(OutboxMessage.class));
    }

    @Test
    @DisplayName("record should throw IllegalStateException and save nothing when the envelope cannot be serialized")
    void record_fallaSerializacion_lanzaIllegalStateExceptionYNoGuarda() throws JsonProcessingException {
        // GIVEN
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("boom") { });
        ParameterChangeRecorderImpl failingRecorder =
                new ParameterChangeRecorderImpl(outboxMessageRepository, failingMapper);

        // WHEN & THEN
        assertThrows(IllegalStateException.class, () -> failingRecorder.record(savedParameter, 3));
        verify(outboxMessageRepository, never()).save(any(OutboxMessage.class));
    }
}
