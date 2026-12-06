package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Prueba unitaria (sin base ni broker) de la lectura tolerante del payload de {@code ATTEMPT_EXPIRED}. */
class AttemptExpiredHandlerTest {

    private static final Instant NOW = Instant.parse("2026-09-26T15:00:05Z");

    private final EvaluationService evaluations = mock(EvaluationService.class);
    private final ProcessedEventRepository processed = mock(ProcessedEventRepository.class);
    private final DraftAttemptRepository drafts = mock(DraftAttemptRepository.class);
    private final AttemptExpiredHandler handler = new AttemptExpiredHandler(
            JsonMapper.builder().build(), new PlatformEventProperties(), evaluations, processed, drafts,
            new EventOrganizationCheck(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID eventId = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();

    @BeforeEach
    void knownAttempt() {
        when(drafts.findOrganizationIdByDeliveryId(attemptId)).thenReturn(Optional.of(TestOrganizations.PRIMARY));
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: un on_time_limit valido y un expired_at valido llegan tal cual al cierre")
    void passesAValidOnTimeLimitAndExpiredAt() {
        when(evaluations.expire(attemptId, OnTimeLimit.CLOSE, Instant.parse("2026-09-26T14:59:00Z"))).thenReturn(true);

        final boolean closed = handler.handle(expired("\"CLOSE\"", "\"2026-09-26T14:59:00Z\""));

        assertThat(closed).isTrue();
        verify(evaluations).expire(attemptId, OnTimeLimit.CLOSE, Instant.parse("2026-09-26T14:59:00Z"));
        verify(processed).saveAndFlush(any(ProcessedEventEntity.class));
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: un on_time_limit que el enum no conoce vale el de la apertura (null)")
    void anUnknownOnTimeLimitFallsBackToNull() {
        when(evaluations.expire(attemptId, null, null)).thenReturn(true);

        final boolean closed = handler.handle(expired("\"NOPE\"", "null"));

        assertThat(closed).isTrue();
        verify(evaluations).expire(attemptId, null, null);
    }

    @Test
    @DisplayName("HU107-CA1 · HU102: un expired_at que no es una fecha vale el plazo de la apertura (null)")
    void anInvalidExpiredAtFallsBackToNull() {
        when(evaluations.expire(attemptId, OnTimeLimit.SUBMIT, null)).thenReturn(true);

        final boolean closed = handler.handle(expired("\"SUBMIT\"", "\"ayer\""));

        assertThat(closed).isTrue();
        verify(evaluations).expire(attemptId, OnTimeLimit.SUBMIT, null);
    }

    @Test
    @DisplayName("HU107-CA1 · HU66: si otro consumidor ya guardo el eventId, se devuelve el resultado del cierre sin propagar")
    void aConcurrentConsumerDoesNotMakeTheHandlerFail() {
        when(evaluations.expire(attemptId, null, null)).thenReturn(true);
        when(processed.saveAndFlush(any(ProcessedEventEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        final boolean closed = handler.handle(expired("null", "null"));

        assertThat(closed).isTrue();
        verify(evaluations).expire(attemptId, null, null);
        verify(processed).saveAndFlush(any(ProcessedEventEntity.class));
    }

    private String expired(final String onTimeLimit, final String expiredAt) {
        return """
                {"event_id": "%s", "organization_id": "%s", "event_type": "ATTEMPT_EXPIRED", "event_version": 1,
                 "timestamp": "2026-09-26T15:00:00Z", "producer": "tema-03-challenges-service",
                 "payload": {"id_attempt": "%s", "on_time_limit": %s, "expired_at": %s}}
                """.formatted(eventId, TestOrganizations.PRIMARY, attemptId, onTimeLimit, expiredAt);
    }
}
