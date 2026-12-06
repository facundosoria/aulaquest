package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.tpi.roadmap.events.CourseCohortArchivedPayload;
import com.utn.tpi.roadmap.events.CoursesLifecycleEventListener;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.StudentEnrolledPayload;
import com.utn.tpi.roadmap.events.StudentUnenrolledPayload;
import com.utn.tpi.roadmap.services.CourseCohortSyncService;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.kafka.support.Acknowledgment;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Listener de ciclo de vida en texto plano (contratos-kafka v3, §7): lo
 * válido se aplica y confirma; lo malformado va a DLT.
 */
@ExtendWith(MockitoExtension.class)
class CoursesLifecycleEventListenerTest {

    /** Momento del hecho en el sobre de los eventos de prueba. */
    private static final Instant EVENT_TIME = Instant.parse("2026-09-24T12:00:00Z");

    /** Serializa fechas con offset para el payload. */
    private static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** Sincronización con Courses, simulada. */
    @Mock
    private CourseCohortSyncService syncService;

    /** Textos de log, simulados. */
    @Mock
    private MessageSource messages;

    /** Confirmación manual simulada. */
    private Acknowledgment ack;

    /** Escuchador bajo prueba. */
    private CoursesLifecycleEventListener listener;

    /**
     * Arma el escuchador con mapper y validador reales.
     */
    @BeforeEach
    void setUp() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        ack = mock(Acknowledgment.class);
        listener = new CoursesLifecycleEventListener(syncService, new ObjectMapper(), messages, validator);
    }

    /**
     * Arma un mensaje de 6 campos con el payload dado.
     * @param eventType tipo del evento
     * @param payloadNode payload ya serializado
     * @return el JSON del mensaje
     * @throws Exception si no se puede serializar
     */
    private static String envelopeJson(String eventType, Object payloadNode) throws Exception {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + eventType + "\","
                + "\"event_version\": 1,\"timestamp\":\"2026-09-24T12:00:00Z\","
                + "\"producer\":\"tema-02-cursos-matricula\","
                + "\"payload\":" + JSON.writeValueAsString(payloadNode) + "}";
    }

    /**
     * Alta de matrícula: se inscribe al estudiante en la cohorte.
     * @throws Exception si no se puede armar el JSON
     */
    @Test
    void studentEnrolledIsApplied() throws Exception {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentEnrolledPayload payload = new StudentEnrolledPayload(courseCohortId, studentId, Map.of());

        listener.onMessage(envelopeJson("STUDENT_ENROLLED", JSON.valueToTree(payload)), ack);

        verify(syncService).enrollStudent(courseCohortId, studentId, EVENT_TIME);
        verify(ack).acknowledge();
    }

    /**
     * Wire real de {@code STUDENT_ENROLLED}: los campos contractuales
     * ({@code courseCohortId}, {@code studentId}) se leen del JSON tal como los
     * emite Courses y el resto del payload no rompe la deserialización.
     */
    @Test
    void studentEnrolledWireContractIsMapped() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        String json = "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"STUDENT_ENROLLED\","
                + "\"event_version\":1,\"timestamp\":\"2026-09-24T12:00:00Z\","
                + "\"producer\":\"tema-02-cursos-matricula\",\"payload\":{"
                + "\"enrollment_id\":\"" + UUID.randomUUID() + "\","
                + "\"course_cohort_id\":\"" + courseCohortId + "\","
                + "\"student_id\":\"" + studentId + "\","
                + "\"validation_type\":\"VALIDATED\",\"enrolled_at\":\"2026-09-24T12:00:00Z\"}}";

        listener.onMessage(json, ack);

        verify(syncService).enrollStudent(courseCohortId, studentId, EVENT_TIME);
        verify(ack).acknowledge();
    }

    /**
     * Baja de matrícula: se desinscribe al estudiante de la cohorte.
     * @throws Exception si no se puede armar el JSON
     */
    @Test
    void studentUnenrolledIsApplied() throws Exception {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentUnenrolledPayload payload = new StudentUnenrolledPayload(courseCohortId, studentId, Map.of());

        listener.onMessage(envelopeJson("STUDENT_UNENROLLED", JSON.valueToTree(payload)), ack);

        verify(syncService).unenrollStudent(courseCohortId, studentId, EVENT_TIME);
        verify(ack).acknowledge();
    }

    /**
     * Archivado de cohorte: se archiva el roadmap correspondiente.
     * @throws Exception si no se puede armar el JSON
     */
    @Test
    void courseCohortArchivedIsApplied() throws Exception {
        UUID courseCohortId = UUID.randomUUID();
        CourseCohortArchivedPayload payload = new CourseCohortArchivedPayload(courseCohortId, Map.of());

        listener.onMessage(envelopeJson("COURSE_COHORT_ARCHIVED", JSON.valueToTree(payload)), ack);

        verify(syncService).archiveCohort(courseCohortId);
        verify(ack).acknowledge();
    }

    /**
     * {@code COURSE_COHORT_ACTIVATED} no tiene manejador: se ignora y confirma.
     * @throws Exception si no se puede armar el JSON
     */
    @Test
    void activatedEventTypeIsSkipped() throws Exception {
        when(messages.getMessage(eq("error.event.type-unknown"), any(), any(Locale.class)))
                .thenReturn("ignorado");

        assertDoesNotThrow(() -> listener.onMessage(
                envelopeJson("COURSE_COHORT_ACTIVATED", JSON.createObjectNode()), ack));

        verifyNoInteractions(syncService);
        verify(ack).acknowledge();
    }

    /**
     * Sobre sin eventVersion: va a DLT sin tocar la sincronización.
     */
    @Test
    void envelopeWithoutVersionGoesToDlt() {
        assertThrows(NonRetryableEventException.class,
                () -> listener.onMessage("{\"event_type\":\"STUDENT_ENROLLED\"}", ack));

        verifyNoInteractions(syncService);
        verify(ack, never()).acknowledge();
    }

    /**
     * Payload incompleto (sin {@code studentId}): va a DLT sin sincronizar.
     * @throws Exception si no se puede armar el JSON
     */
    @Test
    void incompletePayloadGoesToDlt() throws Exception {
        assertThrows(NonRetryableEventException.class, () -> listener.onMessage(
                envelopeJson("STUDENT_ENROLLED", JSON.createObjectNode()), ack));

        verifyNoInteractions(syncService);
        verify(ack, never()).acknowledge();
    }
}
