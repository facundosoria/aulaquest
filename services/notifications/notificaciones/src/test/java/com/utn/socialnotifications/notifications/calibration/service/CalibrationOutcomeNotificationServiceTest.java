package com.utn.socialnotifications.notifications.calibration.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.calibration.model.CalibrationOutcome;
import com.utn.socialnotifications.notifications.calibration.model.CalibrationOutcomeProcessedEvent;
import com.utn.socialnotifications.notifications.calibration.repository.CalibrationOutcomeProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

class CalibrationOutcomeNotificationServiceTest {

    private static final String PRODUCER = "tema-07-llm-service";

    private final UUID courseId = UUID.randomUUID();
    private final UUID titularId = UUID.randomUUID();
    private final UUID organizationId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();

    private CourseIaCalibrationRepository courses;
    private UserNotificationRepository notifications;
    private UserNotificationService notificationService;
    private CalibrationOutcomeProcessedEventRepository processed;
    private CalibrationOutcomeNotificationService service;

    @BeforeEach
    void setUp() {
        courses = mock(CourseIaCalibrationRepository.class);
        notifications = mock(UserNotificationRepository.class);
        notificationService = mock(UserNotificationService.class);
        processed = mock(CalibrationOutcomeProcessedEventRepository.class);
        service = new CalibrationOutcomeNotificationService(courses, notifications, notificationService, processed);
        CourseIaCalibration course = mock(CourseIaCalibration.class);
        when(course.getTitularDocenteId()).thenReturn(titularId);
        when(courses.findById(courseId)).thenReturn(Optional.of(course));
        when(processed.existsById(any())).thenReturn(false);
    }

    @Test
    void aprobadaAvisaAlTitularConSuTextoYMarcaElEvento() {
        service.handle(envelope("CALIBRATION_APPROVED", 1, courseId, null));

        UserNotification saved = capturedNotification();
        assertEquals(titularId, saved.getUserId());
        assertEquals(organizationId, saved.getOrganizationId());
        assertEquals("CALIBRATION_APPROVED", saved.getNotificationType());
        assertEquals("Calibración aprobada", saved.getTitle());
        assertEquals(eventId, saved.getSourceEventId());
        assertNull(saved.getTargetUrl());
        verify(notificationService).publishReceived(saved);
        ArgumentCaptor<CalibrationOutcomeProcessedEvent> marked =
                ArgumentCaptor.forClass(CalibrationOutcomeProcessedEvent.class);
        verify(processed).save(marked.capture());
        assertEquals(eventId, marked.getValue().getEventId());
    }

    @ParameterizedTest
    @EnumSource(CalibrationOutcome.class)
    void cadaTipoGeneraSuTituloYSuTipoDeAviso(final CalibrationOutcome outcome) {
        Map<String, Object> payload = payload(courseId, outcome.courseScopedOnly() ? "COURSE" : null);

        service.handle(new EventEnvelope<>(eventId, outcome.eventType(), 1, Instant.now(), PRODUCER,
                organizationId, payload));

        UserNotification saved = capturedNotification();
        assertEquals(outcome.eventType(), saved.getNotificationType());
        assertEquals(outcome.title(), saved.getTitle());
        assertEquals(outcome.body(), saved.getBody());
        assertEquals(titularId, saved.getUserId());
    }

    @Test
    void fueraDeToleranciaTextoSinJergaInterna() {
        service.handle(envelope("CALIBRATION_OUT_OF_TOLERANCE", 1, courseId, null));

        UserNotification saved = capturedNotification();
        assertEquals("Calibración fuera de tolerancia", saved.getTitle());
        assertEquals("El evaluador de IA de tu curso se aparta demasiado de tus calificaciones de referencia. "
                + "Revisá los casos y volvé a calibrar desde la consola de calibración.", saved.getBody());
        for (CalibrationOutcome outcome : CalibrationOutcome.values()) {
            String text = outcome.title() + " " + outcome.body();
            assertFalse(text.contains("PAR-14"), outcome.name());
            assertFalse(text.contains("MAE"), outcome.name());
            assertFalse(text.contains("ancla"), outcome.name());
        }
    }

    @Test
    void derivaAvisaRecalibrarYAclaraElSesgoDeLaMuestra() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_DRIFT_DETECTED", 1, Instant.now(), PRODUCER,
                organizationId, Map.of(COURSE, courseId.toString(), "calibration_run_id",
                        UUID.randomUUID().toString(), "mean_final_distance", 7.5)));

        UserNotification saved = capturedNotification();
        assertEquals(titularId, saved.getUserId());
        assertEquals("CALIBRATION_DRIFT_DETECTED", saved.getNotificationType());
        assertEquals("Conviene recalibrar el evaluador de IA", saved.getTitle());
        assertTrue(saved.getBody().contains("notas dudosas y apelaciones"));
        assertTrue(saved.getBody().contains("sigue activo"));
        assertEquals(eventId, saved.getSourceEventId());
        verify(notificationService).publishReceived(saved);
    }

    @Test
    void cambioDeEquipoAvisaAlTitularYMencionaLaCantidadDeDesafios() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_TEAM_CHANGED", 1, Instant.now(), PRODUCER,
                organizationId, Map.of(COURSE, courseId.toString(), "function", "EVALUATOR_B",
                        "challenge_ids", List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString()))));

        UserNotification saved = capturedNotification();
        assertEquals(titularId, saved.getUserId());
        assertEquals("CALIBRATION_TEAM_CHANGED", saved.getNotificationType());
        assertEquals("Cambió el equipo de evaluación: conviene recalibrar", saved.getTitle());
        assertTrue(saved.getBody().endsWith("Esto alcanza a 2 desafíos del curso que tienen su propia calibración."));
        assertFalse(saved.getBody().contains("EVALUATOR_B"));
        verify(notificationService).publishReceived(saved);
    }

    @Test
    void cambioDeEquipoConUnSoloDesafioLoDiceEnSingular() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_TEAM_CHANGED", 1, Instant.now(), PRODUCER,
                organizationId, Map.of(COURSE, courseId.toString(), "function", "EVALUATOR_ARBITER",
                        "challenge_ids", List.of(UUID.randomUUID().toString()))));

        assertTrue(capturedNotification().getBody()
                .endsWith("Esto alcanza a 1 desafío del curso que tiene su propia calibración."));
    }

    @Test
    void cambioDeEquipoSinDesafiosNoAgregaNadaAlTexto() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_TEAM_CHANGED", 1, Instant.now(), PRODUCER,
                organizationId, Map.of(COURSE, courseId.toString(), "function", "EVALUATOR_B",
                        "challenge_ids", List.of())));

        assertEquals(CalibrationOutcome.TEAM_CHANGED.body(), capturedNotification().getBody());
    }

    private List<UserNotification> capturedNotifications(final int expected) {
        ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications, org.mockito.Mockito.times(expected)).save(captor.capture());
        return captor.getAllValues();
    }

    private void teamChanged(final Object teacherIds) {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_TEAM_CHANGED", 1, Instant.now(), PRODUCER,
                organizationId, Map.of(COURSE, courseId.toString(), "function", "EVALUATOR_B",
                        "challenge_ids", List.of(UUID.randomUUID().toString()), "teacher_ids", teacherIds)));
    }

    @Test
    void cambioDeEquipoAvisaTambienALosDocentesDeLosDesafios() {
        UUID teacher = UUID.randomUUID();

        teamChanged(List.of(teacher.toString()));

        List<UserNotification> saved = capturedNotifications(2);
        assertEquals(List.of(titularId, teacher), saved.stream().map(UserNotification::getUserId).toList());
        assertEquals(saved.get(0).getBody(), saved.get(1).getBody());
        verify(notificationService).publishReceived(saved.get(0));
        verify(notificationService).publishReceived(saved.get(1));
        verify(processed).save(any(CalibrationOutcomeProcessedEvent.class));
    }

    @Test
    void elTitularQueTambienCalibroUnDesafioRecibeUnSoloAviso() {
        teamChanged(List.of(titularId.toString(), titularId.toString()));

        assertEquals(titularId, capturedNotification().getUserId());
    }

    @Test
    void cambioDeEquipoSinTitularProyectadoAvisaIgualALosDocentesDeLosDesafios() {
        UUID teacher = UUID.randomUUID();
        when(courses.findById(courseId)).thenReturn(Optional.empty());

        teamChanged(List.of(teacher.toString()));

        assertEquals(teacher, capturedNotification().getUserId());
    }

    @Test
    void unDocenteQueNoEsUnUuidSeIgnoraYNoRompeElAviso() {
        teamChanged(List.of("no-es-un-uuid"));

        assertEquals(titularId, capturedNotification().getUserId());
    }

    @Test
    void losDocentesDeDesafioSoloImportanAlCambiarElEquipo() {
        UUID teacher = UUID.randomUUID();
        Map<String, Object> payload = new java.util.HashMap<>(payload(courseId, null));
        payload.put("teacher_ids", List.of(teacher.toString()));

        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_APPROVED", 1, Instant.now(), PRODUCER,
                organizationId, payload));

        assertEquals(titularId, capturedNotification().getUserId());
    }

    @Test
    void derivaReentregadaNoAvisaDeNuevo() {
        when(processed.existsById(eventId)).thenReturn(true);

        service.handle(envelope("CALIBRATION_DRIFT_DETECTED", 1, courseId, null));

        verify(notifications, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test
    void falloTecnicoAvisaSinExponerElCodigoDeFalla() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_RUN_FAILED", 1, Instant.now(), PRODUCER,
                organizationId, Map.of(COURSE, courseId.toString(), "reason", "PROVIDER_RATE_LIMIT")));

        UserNotification saved = capturedNotification();
        assertEquals("La calibración no pudo completarse", saved.getTitle());
        assertFalse(saved.getBody().contains("PROVIDER_RATE_LIMIT"));
    }

    @Test
    void activacionDePlataformaNoAvisa() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_ACTIVATED", 1, Instant.now(), PRODUCER,
                organizationId, payload(courseId, "PLATFORM")));

        verifyNoInteractions(notifications, notificationService, processed);
    }

    @Test
    void suspensionDePlataformaNoAvisa() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_SUSPENDED", 1, Instant.now(), PRODUCER,
                organizationId, payload(courseId, "PLATFORM")));

        verifyNoInteractions(notifications, notificationService, processed);
    }

    @Test
    void activacionDeCursoAvisa() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_ACTIVATED", 1, Instant.now(), PRODUCER,
                organizationId, payload(courseId, "COURSE")));

        assertEquals("Evaluador de IA activado", capturedNotification().getTitle());
    }

    @Test
    void tipoAjenoNoAvisa() {
        service.handle(envelope("AGENT_MENTION_RESOLVED", 1, courseId, null));

        verifyNoInteractions(notifications, notificationService, processed, courses);
    }

    @Test
    void versionDeSobreNoSoportadaNoAvisa() {
        service.handle(envelope("CALIBRATION_APPROVED", 2, courseId, null));

        verifyNoInteractions(notifications, notificationService, processed);
    }

    @Test
    void eventoSinIdNoAvisa() {
        service.handle(new EventEnvelope<>(null, "CALIBRATION_APPROVED", 1, Instant.now(), PRODUCER,
                organizationId, payload(courseId, null)));

        verifyNoInteractions(notifications, notificationService, processed);
    }

    @Test
    void payloadQueNoEsObjetoNoAvisa() {
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_APPROVED", 1, Instant.now(), PRODUCER,
                organizationId, "texto"));

        verifyNoInteractions(notifications, notificationService, processed);
    }

    @Test
    void cursoAusenteOInvalidoNoAvisa() {
        service.handle(envelope("CALIBRATION_APPROVED", 1, null, null));
        service.handle(new EventEnvelope<>(eventId, "CALIBRATION_APPROVED", 1, Instant.now(), PRODUCER,
                organizationId, Map.of(COURSE, "no-es-uuid")));

        verifyNoInteractions(notifications, notificationService, processed);
    }

    @Test
    void reentregaDelMismoEventoNoGeneraOtroAviso() {
        when(processed.existsById(eventId)).thenReturn(true);

        service.handle(envelope("CALIBRATION_APPROVED", 1, courseId, null));

        verify(notifications, never()).save(any());
        verify(notificationService, never()).publishReceived(any());
        verify(processed, never()).save(any());
    }

    @Test
    void cursoSinProyeccionNoSeMarcaParaQueUnaEntregaPosteriorSiAvise() {
        UUID otherCourse = UUID.randomUUID();
        when(courses.findById(otherCourse)).thenReturn(Optional.empty());

        service.handle(envelope("CALIBRATION_APPROVED", 1, otherCourse, null));

        verifyNoInteractions(notifications, notificationService);
        verify(processed, never()).save(any());
    }

    @Test
    void cursoSinTitularNoAvisaNiMarca() {
        UUID sinTitular = UUID.randomUUID();
        CourseIaCalibration course = mock(CourseIaCalibration.class);
        when(course.getTitularDocenteId()).thenReturn(null);
        when(courses.findById(sinTitular)).thenReturn(Optional.of(course));

        service.handle(envelope("CALIBRATION_APPROVED", 1, sinTitular, null));

        verifyNoInteractions(notifications, notificationService);
        verify(processed, never()).save(any());
    }

    @Test
    void sinOrganizacionFallaParaQueLoAtiendaLaColaDeDescartes() {
        assertThrows(MissingEventOrganizationException.class,
                () -> service.handle(new EventEnvelope<>(eventId, "CALIBRATION_APPROVED", 1, Instant.now(),
                        PRODUCER, null, payload(courseId, null))));

        verify(notifications, never()).save(any());
        verify(processed, never()).save(any());
    }

    private static final String COURSE = "course_id";

    private EventEnvelope<Map<String, Object>> envelope(final String type, final int version,
                                                        final UUID course, final String scope) {
        return new EventEnvelope<>(eventId, type, version, Instant.now(), PRODUCER, organizationId,
                payload(course, scope));
    }

    private static Map<String, Object> payload(final UUID course, final String scope) {
        Map<String, Object> payload = new java.util.HashMap<>();
        if (course != null) {
            payload.put(COURSE, course.toString());
        }
        if (scope != null) {
            payload.put("scope", scope);
        }
        return payload;
    }

    private UserNotification capturedNotification() {
        ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications).save(captor.capture());
        return captor.getValue();
    }
}
