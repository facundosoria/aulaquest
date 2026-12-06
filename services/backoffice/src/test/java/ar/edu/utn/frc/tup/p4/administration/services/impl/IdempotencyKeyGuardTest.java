package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.IdempotencyKey;
import ar.edu.utn.frc.tup.p4.administration.repositories.IdempotencyKeyRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for IdempotencyKeyGuard (US-01 T12)")
class IdempotencyKeyGuardTest {

    @Mock
    private IdempotencyKeyRepository idempotencyKeyRepository;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private IdempotencyKeyGuard idempotencyKeyGuard;

    @Test
    @DisplayName("findCached should return the response when the key exists and has not expired (TTL 24h)")
    void findCached_claveVigente_devuelveRespuestaDeserializada() throws Exception {
        // GIVEN: a key used 1 hour ago (within the 24h TTL)
        String idempotencyKey = "uuid-idem-1";
        ParameterResponseDto respuestaOriginal = ParameterResponseDto.builder()
                .key("PAR-13").value(99).version(7).build();
        IdempotencyKey entrada = IdempotencyKey.builder()
                .id(idempotencyKey)
                .paramKey("PAR-13")
                .responseBody(new ObjectMapper().writeValueAsString(respuestaOriginal))
                .createdAt(LocalDateTime.now().minusHours(1))
                .build();
        when(idempotencyKeyRepository.findById(idempotencyKey)).thenReturn(Optional.of(entrada));

        // WHEN
        Optional<ParameterResponseDto> result = idempotencyKeyGuard.findCached(idempotencyKey);

        // THEN
        assertTrue(result.isPresent());
        assertEquals(99, result.get().getValue());
        assertEquals(7, result.get().getVersion());
    }

    @Test
    @DisplayName("findCached still reads a response cached with the camelCase names before the snake_case wire")
    void findCached_responseCachedBeforeSnakeCase_keepsValueTypeAndUpdatedAt() {
        // GIVEN: a body cached by the previous version, within the TTL
        IdempotencyKeyGuard guard = new IdempotencyKeyGuard(idempotencyKeyRepository,
                JsonMapper.builder().findAndAddModules().build());
        IdempotencyKey entrada = IdempotencyKey.builder()
                .id("uuid-idem-legacy")
                .paramKey("PAR-13")
                .responseBody("{\"key\":\"PAR-13\",\"value\":3,\"version\":2,"
                        + "\"valueType\":\"INTEGER\",\"updatedAt\":\"2026-09-01T10:00:00\"}")
                .createdAt(LocalDateTime.now().minusHours(1))
                .build();
        when(idempotencyKeyRepository.findById("uuid-idem-legacy")).thenReturn(Optional.of(entrada));

        // WHEN
        Optional<ParameterResponseDto> result = guard.findCached("uuid-idem-legacy");

        // THEN
        assertTrue(result.isPresent());
        assertEquals("INTEGER", result.get().getValueType());
        assertEquals(LocalDateTime.of(2026, 9, 1, 10, 0), result.get().getUpdatedAt());
    }

    @Test
    @DisplayName("remember caches the response with the snake_case names of the HTTP wire")
    void remember_responseWithValueType_cachesSnakeCaseNames() {
        // GIVEN
        ParameterResponseDto response = ParameterResponseDto.builder()
                .key("PAR-13").value(8).version(2).valueType("INTEGER").build();

        // WHEN
        idempotencyKeyGuard.remember("uuid-idem-snake", "PAR-13", response);

        // THEN
        ArgumentCaptor<IdempotencyKey> captor = ArgumentCaptor.forClass(IdempotencyKey.class);
        verify(idempotencyKeyRepository).save(captor.capture());
        String body = captor.getValue().getResponseBody();
        assertTrue(body.contains("\"value_type\":\"INTEGER\""));
        assertFalse(body.contains("valueType"));
    }

    @Test
    @DisplayName("findCached should return empty when the key has expired (more than 24h)")
    void findCached_claveVencida_devuelveVacio() throws Exception {
        // GIVEN: a key used 25 hours ago (past the 24h TTL)
        String idempotencyKey = "uuid-idem-2";
        ParameterResponseDto respuestaVieja = ParameterResponseDto.builder()
                .key("PAR-13").value(1).version(1).build();
        IdempotencyKey entrada = IdempotencyKey.builder()
                .id(idempotencyKey)
                .paramKey("PAR-13")
                .responseBody(new ObjectMapper().writeValueAsString(respuestaVieja))
                .createdAt(LocalDateTime.now().minusHours(25))
                .build();
        when(idempotencyKeyRepository.findById(idempotencyKey)).thenReturn(Optional.of(entrada));

        // WHEN
        Optional<ParameterResponseDto> result = idempotencyKeyGuard.findCached(idempotencyKey);

        // THEN
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("findCached should return empty when the key does not exist")
    void findCached_claveInexistente_devuelveVacio() {
        // GIVEN
        String idempotencyKey = "uuid-idem-inexistente";
        when(idempotencyKeyRepository.findById(idempotencyKey)).thenReturn(Optional.empty());

        // WHEN
        Optional<ParameterResponseDto> result = idempotencyKeyGuard.findCached(idempotencyKey);

        // THEN
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("remember should save the key with its paramKey and serialized response")
    void remember_guardaEntradaConIdParamKeyYRespuestaSerializada() {
        // GIVEN
        String idempotencyKey = "uuid-idem-nueva";
        String paramKey = "PAR-13";
        ParameterResponseDto response = ParameterResponseDto.builder()
                .key(paramKey).value(8).version(2).build();

        // WHEN
        idempotencyKeyGuard.remember(idempotencyKey, paramKey, response);

        // THEN
        ArgumentCaptor<IdempotencyKey> captor = ArgumentCaptor.forClass(IdempotencyKey.class);
        verify(idempotencyKeyRepository).save(captor.capture());
        IdempotencyKey guardada = captor.getValue();
        assertEquals(idempotencyKey, guardada.getId());
        assertEquals(paramKey, guardada.getParamKey());
        assertNotNull(guardada.getCreatedAt());
        assertTrue(guardada.getResponseBody().contains("\"value\":8"));
    }

    @Test
    @DisplayName("Organization idempotency keys are isolated by tenant")
    void remember_sameKeyInDifferentOrganizations_storesDistinctKeys() {
        // GIVEN
        UUID firstOrganization = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID secondOrganization = UUID.fromString("20000000-0000-4000-8000-000000000002");
        ParameterResponseDto response = ParameterResponseDto.builder().key("PAR-13").value(8).version(2).build();

        // WHEN
        idempotencyKeyGuard.remember("same-key", "PAR-13", response, firstOrganization);
        idempotencyKeyGuard.remember("same-key", "PAR-13", response, secondOrganization);

        // THEN
        ArgumentCaptor<IdempotencyKey> captor = ArgumentCaptor.forClass(IdempotencyKey.class);
        verify(idempotencyKeyRepository, times(2)).save(captor.capture());
        assertNotEquals(captor.getAllValues().getFirst().getId(), captor.getAllValues().getLast().getId());
        assertTrue(captor.getAllValues().stream().allMatch(entry -> entry.getId().length() == 64));
    }

    @Test
    @DisplayName("remember wraps a serialization failure into an IllegalStateException")
    void remember_serializationFails_throwsIllegalStateException() throws Exception {
        // GIVEN an ObjectMapper that cannot serialize the response
        doThrow(new JsonProcessingException("boom") {
        }).when(objectMapper).writeValueAsString(any());
        ParameterResponseDto response = ParameterResponseDto.builder().key("PAR-13").value(8).build();

        // WHEN the response is cached
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> idempotencyKeyGuard.remember("uuid-idem-fail", "PAR-13", response));

        // THEN the serialization failure is wrapped
        assertEquals("Could not serialize the response for the Idempotency-Key", exception.getMessage());
    }

    @Test
    @DisplayName("findCached wraps an unreadable cached body into an IllegalStateException")
    void findCached_unreadableBody_throwsIllegalStateException() throws Exception {
        // GIVEN a live key whose cached body cannot be parsed
        IdempotencyKey input = IdempotencyKey.builder()
                .id("uuid-idem-bad")
                .paramKey("PAR-13")
                .responseBody("{not-json")
                .createdAt(LocalDateTime.now().minusHours(1))
                .build();
        when(idempotencyKeyRepository.findById("uuid-idem-bad")).thenReturn(Optional.of(input));
        doThrow(new JsonProcessingException("boom") {
        }).when(objectMapper).readValue(anyString(), eq(ParameterResponseDto.class));

        // WHEN the cached response is read
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> idempotencyKeyGuard.findCached("uuid-idem-bad"));

        // THEN the parsing failure is wrapped
        assertEquals("Could not read the cached response of the Idempotency-Key", exception.getMessage());
    }
}
