package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest.TelemetryEventRequest;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.models.TelemetryEventType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTelemetryEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTelemetryRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** HU113 CA2: valida idempotencia, límites y rendimiento del servicio de ingesta. */
@ExtendWith(MockitoExtension.class)
class AttemptTelemetryServiceTest {
    private static final String STUDENT_ID = "student-113";
    private static final Long ITEM_VERSION_ID = 812L;
    private static final Instant NOW = Instant.parse("2026-10-21T14:03:12Z");
    /** H-07: la ventana del servicio, 5 minutos hacia adelante. */
    private static final Duration MAX_CLIENT_AHEAD = Duration.ofMinutes(5);
    /** H-07: la ventana del servicio, 24 horas hacia atras. */
    private static final Duration MAX_CLIENT_BEHIND = Duration.ofHours(24);
    private static final UUID ATTEMPT_ID = UUID.fromString("01f0f000-0000-7000-8000-000000000011");
    @Mock private AttemptWriteGuard guard;
    @Mock private ContentRepository contents;
    @Mock private AttemptTelemetryEventRepository events;
    private AttemptTelemetryService service;

    @BeforeEach
    void setUp() {
        final Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new AttemptTelemetryService(new TelemetryPayloadValidator(), guard, contents, events,
                new AttemptTelemetryRateLimiter(fixedClock), JsonMapper.builder().build(), fixedClock);
        final DraftAttemptEntity draft = DraftAttemptEntity.builder().correctionDeadlineHours(72).contentId(UUID.randomUUID()).build();
        lenient().when(guard.lockOwnConcealed(any(), any())).thenReturn(draft);
        lenient().when(contents.findComposedVersionIds(any())).thenReturn(Set.of(ITEM_VERSION_ID));
    }

    @Test
    @DisplayName("HU113 CA2 · H-07: el reintento responde 202 sin contar como insertado lo que ya estaba guardado")
    void repeatedSequenceIsAcceptedIdempotently() {
        final TelemetryBatchRequest request = batch(paste(17, 50, false));
        when(events.insertBatch(anyList())).thenReturn(1, 0);

        assertThat(service.accept(STUDENT_ID, ATTEMPT_ID, request, -1L)).isEqualTo(1);
        assertThat(service.accept(STUDENT_ID, ATTEMPT_ID, request, -1L)).isZero();

        verify(events, times(2)).insertBatch(anyList());
    }

    @Test
    @DisplayName("H-07 - un client_ts mas de 5 minutos adelante del servidor se rechaza y no se guarda")
    void rejectsAClientTimestampFarInTheFuture() {
        final TelemetryBatchRequest request = batch(eventAt(1, NOW.plus(MAX_CLIENT_AHEAD).plusSeconds(1)));

        assertThatThrownBy(() -> service.accept(STUDENT_ID, ATTEMPT_ID, request, -1L))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).startsWith("client_ts: fuera de la ventana");
                });
        verify(events, never()).insertBatch(anyList());
    }

    @Test
    @DisplayName("H-07 - un client_ts unos minutos adelante, dentro de la ventana, se acepta")
    void acceptsAClientTimestampAFewMinutesAhead() {
        when(events.insertBatch(anyList())).thenReturn(1);

        assertThat(service.accept(STUDENT_ID, ATTEMPT_ID,
                batch(eventAt(1, NOW.plusSeconds(4 * 60))), -1L)).isEqualTo(1);
    }

    @Test
    @DisplayName("H-07 - un client_ts mas de 24 horas atras del servidor se rechaza y no se guarda")
    void rejectsAClientTimestampTooFarInThePast() {
        final TelemetryBatchRequest request = batch(eventAt(1, NOW.minus(MAX_CLIENT_BEHIND).minusSeconds(1)));

        assertThatThrownBy(() -> service.accept(STUDENT_ID, ATTEMPT_ID, request, -1L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(events, never()).insertBatch(anyList());
    }

    @Test
    @DisplayName("H-07 - una secuencia repetida dentro del lote con otro contenido responde 400 y no guarda nada")
    void rejectsASequenceRepeatedWithOtherContent() {
        final TelemetryBatchRequest request = new TelemetryBatchRequest(List.of(window(1), paste(1, 50, false)));

        assertThatThrownBy(() -> service.accept(STUDENT_ID, ATTEMPT_ID, request, -1L))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).startsWith("seq: la secuencia 1 se repite");
                });
        verify(events, never()).insertBatch(anyList());
    }

    @Test
    @DisplayName("H-07 - una secuencia repetida dentro del lote con el mismo contenido es un reenvio y se acepta una vez")
    void aResentEventInsideTheSameBatchIsInsertedOnce() {
        final TelemetryBatchRequest request = new TelemetryBatchRequest(List.of(window(1), window(1)));
        when(events.insertBatch(anyList())).thenReturn(1);

        assertThat(service.accept(STUDENT_ID, ATTEMPT_ID, request, -1L)).isEqualTo(1);
    }

    @Test
    @DisplayName("HU113 CA2: rechaza con 400 una versión de pregunta que no integra el contenido")
    void rejectsQuestionVersionOutsideTheAttemptContent() {
        when(contents.findComposedVersionIds(any())).thenReturn(Set.of(ITEM_VERSION_ID + 1));

        assertThatThrownBy(() -> service.accept(STUDENT_ID, ATTEMPT_ID, batch(paste(1, 50, false)), -1L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(events, never()).insertBatch(anyList());
    }

    @Test
    @DisplayName("HU113 CA2: rechaza con 413 un lote de 201 eventos")
    void rejectsMoreThanTwoHundredEvents() {
        final List<TelemetryEventRequest> largeBatch = new ArrayList<>();
        for (int index = 0; index <= 200; index++) {
            largeBatch.add(window(index));
        }

        assertThatThrownBy(() -> service.accept(STUDENT_ID, ATTEMPT_ID,
                new TelemetryBatchRequest(largeBatch), -1L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE));
    }

    @Test
    @DisplayName("HU113 CA2: rechaza con 413 un cuerpo que supera 256 KB")
    void rejectsMoreThanTwoHundredFiftySixKilobytes() {
        final List<TelemetryEventRequest> largeBatch = new ArrayList<>();
        final String text = "x".repeat(10_000);
        for (int index = 0; index < 27; index++) {
            largeBatch.add(new TelemetryEventRequest((long) index, TelemetryEventType.ANSWER_SNAPSHOT, NOW.toString(),
                    ITEM_VERSION_ID, JsonMapper.builder().build().readTree("{\"text\":\"" + text + "\"}")));
        }

        assertThatThrownBy(() -> service.accept(STUDENT_ID, ATTEMPT_ID,
                new TelemetryBatchRequest(largeBatch), -1L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE));
    }

    @Test
    @DisplayName("HU113 CA2: rechaza el cuerpo HTTP si Content-Length supera 256 KB")
    void rejectsOversizedRawBody() {
        assertThatThrownBy(() -> service.accept(STUDENT_ID, ATTEMPT_ID, batch(window(1)),
                AttemptTelemetryService.MAX_BATCH_BYTES + 1L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE));
    }

    @Test
    @DisplayName("HU113 CA2: validar 200 eventos, sin base, deja margen en el p95 de 80 ms")
    void validatingTwoHundredEventsLeavesRoomInTheP95Budget() {
        final List<TelemetryEventRequest> batch = new ArrayList<>();
        for (int index = 0; index < 200; index++) {
            batch.add(paste(index, 1, false));
        }
        final long[] durations = new long[20];
        for (int sample = 0; sample < durations.length; sample++) {
            final long started = System.nanoTime();
            service.accept(STUDENT_ID, UUID.randomUUID(), new TelemetryBatchRequest(batch), -1L);
            durations[sample] = System.nanoTime() - started;
        }
        Arrays.sort(durations);

        assertThat(durations[18] / 1_000_000.0).isLessThan(80.0);
    }

    @Test
    @DisplayName("HU113 CA2: limita el lote 31 por minuto con estado 429")
    void rateLimitsTheThirtyFirstBatch() {
        for (int index = 0; index < 30; index++) {
            service.accept(STUDENT_ID, ATTEMPT_ID, batch(window(index)), -1L);
        }

        assertThatThrownBy(() -> service.accept(STUDENT_ID, ATTEMPT_ID, batch(window(31)), -1L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
    }

    private TelemetryBatchRequest batch(final TelemetryEventRequest event) {
        return new TelemetryBatchRequest(List.of(event));
    }

    private TelemetryEventRequest paste(final long sequence, final int length, final boolean internal) {
        return new TelemetryEventRequest(sequence, TelemetryEventType.PASTE, NOW.toString(), ITEM_VERSION_ID,
                JsonMapper.builder().build().readTree("{\"length\":" + length + ",\"internal\":" + internal + "}"));
    }

    private TelemetryEventRequest window(final long sequence) {
        return new TelemetryEventRequest(sequence, TelemetryEventType.WINDOW_BLUR, NOW.toString(), null,
                JsonMapper.builder().build().readTree("{}"));
    }

    /** H-07: un evento de foco de ventana fechado en el instante dado. */
    private TelemetryEventRequest eventAt(final long sequence, final Instant clientTs) {
        return new TelemetryEventRequest(sequence, TelemetryEventType.WINDOW_BLUR, clientTs.toString(), null,
                JsonMapper.builder().build().readTree("{}"));
    }
}
