package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** A6: el consumidor exige el contrato canonico y no acepta un productor ajeno. */
class ChallengeArchivedHandlerTest {
    private final ChallengeLifecycleService lifecycle = mock(ChallengeLifecycleService.class);
    private final ProcessedEventRepository processed = mock(ProcessedEventRepository.class);
    private final ChallengeArchivedHandler handler = new ChallengeArchivedHandler(JsonMapper.builder().build(),
            lifecycle, processed, Clock.systemUTC(), new EventOrganizationCheck());
    private final UUID event = UUID.randomUUID();
    private final UUID challenge = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final Instant at = Instant.parse("2026-10-27T12:00:00Z");

    @Test
    @DisplayName("A6: sobre canonico delega la baja con el actor y la fecha originales")
    void canonicalEventIsApplied() {
        handler.handle(envelope("tema-03-challenges-service", "1"), null);
        verify(lifecycle).deactivate(TestOrganizations.PRIMARY, challenge, actor.toString(), at);
        verify(processed).saveAndFlush(any());
    }

    @Test
    @DisplayName("A6: productor ajeno, version invalida y JSON roto no producen escrituras")
    void invalidEnvelopeDoesNotWrite() {
        handler.handle(envelope("otro-servicio", "1"), null);
        handler.handle(envelope("tema-03-challenges-service", "2"), null);
        handler.handle(envelope("tema-03-challenges-service", "1.5"), null);
        handler.handle("{", null);
        verifyNoInteractions(lifecycle, processed);
    }

    @Test
    @DisplayName("A6: un archivado del Motor con challenge_id o archived_at ilegibles va a la DLT sin reintentos")
    void unreadableArchiveGoesToTheDeadLetterTopic() {
        final String canonical = envelope("tema-03-challenges-service", "1");
        assertThatThrownBy(() -> handler.handle(canonical.replace(challenge.toString(), "no-es-uuid"), null))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> handler.handle(canonical.replace("\"archived_at\":\"" + at, "\"archived_at\":\"ayer"),
                null)).isInstanceOf(InvalidEventException.class);
        verifyNoInteractions(lifecycle, processed);
    }

    @Test
    @DisplayName("A6: un event_id ya procesado no vuelve a ejecutar la baja")
    void processedEventIsIgnored() {
        when(processed.existsById(new ProcessedEventEntity.Key(TestOrganizations.PRIMARY, event))).thenReturn(true);
        handler.handle(envelope("tema-03-challenges-service", "1"), null);
        verifyNoInteractions(lifecycle);
    }

    @Test
    @DisplayName("HU112: un sobre canonico sin organizacion se rechaza para que vaya a la DLT")
    void eventWithoutOrganizationIsRejected() {
        assertThatThrownBy(() -> handler.handle(envelope("tema-03-challenges-service", "1")
                .replace(",\"organization_id\":\"%s\"".formatted(TestOrganizations.PRIMARY), ""), null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(lifecycle, processed);
    }

    @Test
    @DisplayName("HU112: el header y el sobre tienen que coincidir")
    void headerAndEnvelopeMustAgree() {
        assertThatThrownBy(() -> handler.handle(envelope("tema-03-challenges-service", "1"),
                TestOrganizations.OTHER.toString())).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(lifecycle, processed);
    }

    private String envelope(final String producer, final String version) {
        return """
                {"event_id":"%s","event_type":"CHALLENGE_ARCHIVED","event_version":%s,"organization_id":"%s",
                 "timestamp":"%s","producer":"%s","payload":{"challenge_id":"%s",
                 "archived_at":"%s","performed_by_user_id":"%s"}}
                """.formatted(event, version, TestOrganizations.PRIMARY, at, producer, challenge, at, actor);
    }
}
