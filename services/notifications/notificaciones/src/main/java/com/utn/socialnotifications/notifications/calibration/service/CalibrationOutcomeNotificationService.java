package com.utn.socialnotifications.notifications.calibration.service;

import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.notifications.calibration.model.CalibrationOutcome;
import com.utn.socialnotifications.notifications.calibration.model.CalibrationOutcomeProcessedEvent;
import com.utn.socialnotifications.notifications.calibration.repository.CalibrationOutcomeProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Convierte un resultado de calibración de llm-service en un aviso dentro de la plataforma para el
 * titular docente del curso.
 *
 * <p>Destinatario: el titular del curso según la proyección de cursos de este servicio. El evento no
 * trae a quién avisar, y el titular es quien responde por el curso; no se cambia llm-service para
 * esto.</p>
 *
 * <p>Idempotencia: cada evento se marca en su propia tabla con su {@code event_id}, así que una
 * reentrega no genera un segundo aviso. Un evento sin titular conocido no se marca: queda sin aviso y
 * no bloquea una entrega posterior.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CalibrationOutcomeNotificationService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CalibrationOutcomeNotificationService.class);

    /** Única versión del contrato del sobre que se acepta. */
    static final int SUPPORTED_EVENT_VERSION = 1;

    /** Campo del payload con el curso dueño de la corrida o de la activación. */
    static final String COURSE_ID_FIELD = "course_id";

    /** Campo del payload con el alcance de la activación. */
    static final String SCOPE_FIELD = "scope";

    /** Campo del payload con los desafíos del curso que tienen calibración propia. */
    static final String CHALLENGE_IDS_FIELD = "challenge_ids";

    /** Campo del payload con los docentes que calibraron los desafíos del curso. */
    static final String TEACHER_IDS_FIELD = "teacher_ids";

    /** Alcance de activación que sí interesa al docente. */
    static final String SCOPE_COURSE = "COURSE";

    /** Proyección de cursos con su titular docente. */
    private final CourseIaCalibrationRepository courses;

    /** Persistencia de las notificaciones por usuario. */
    private final UserNotificationRepository notifications;

    /** Actualiza el contador de no leídos y emite el evento en vivo. */
    private final UserNotificationService notificationService;

    /** Idempotencia propia de este consumidor. */
    private final CalibrationOutcomeProcessedEventRepository processedEvents;

    /**
     * Crea el servicio.
     *
     * @param courseCalibrations proyección de cursos con su titular docente.
     * @param userNotifications persistencia de las notificaciones.
     * @param userNotificationService contador de no leídos y evento en vivo.
     * @param processed idempotencia del consumidor.
     */
    public CalibrationOutcomeNotificationService(final CourseIaCalibrationRepository courseCalibrations,
                                                 final UserNotificationRepository userNotifications,
                                                 final UserNotificationService userNotificationService,
                                                 final CalibrationOutcomeProcessedEventRepository processed) {
        this.courses = Objects.requireNonNull(courseCalibrations, "courseCalibrations");
        this.notifications = Objects.requireNonNull(userNotifications, "userNotifications");
        this.notificationService = Objects.requireNonNull(userNotificationService, "userNotificationService");
        this.processedEvents = Objects.requireNonNull(processed, "processed");
    }

    /**
     * Procesa un evento de calibración y avisa al titular del curso cuando corresponde.
     *
     * <p>Los eventos que no son de calibración avisable, o que no cumplen el contrato, se descartan sin
     * aviso. Si el organization_id falta, la excepción llega al manejador de errores para que el evento
     * vaya a la cola de descartes.</p>
     *
     * @param envelope sobre ya leído de llm.events.
     */
    @Transactional
    public void handle(final EventEnvelope<?> envelope) {
        Optional<CalibrationOutcome> outcome = CalibrationOutcome.fromEventType(envelope.eventType());
        if (outcome.isEmpty()) {
            return;
        }
        if (envelope.eventId() == null) {
            LOGGER.warn("Descartando {} sin event_id", envelope.eventType());
            return;
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_EVENT_VERSION) {
            LOGGER.warn("Descartando {} con eventVersion no soportada: {}", envelope.eventType(),
                    envelope.eventVersion());
            return;
        }
        if (!(envelope.payload() instanceof Map<?, ?> payload)) {
            LOGGER.warn("Descartando {} {} sin payload de objeto", envelope.eventType(), envelope.eventId());
            return;
        }
        if (outcome.get().courseScopedOnly() && !SCOPE_COURSE.equals(payload.get(SCOPE_FIELD))) {
            return;
        }
        UUID courseId = courseId(payload);
        if (courseId == null) {
            LOGGER.warn("Descartando {} {} sin {} válido", envelope.eventType(), envelope.eventId(),
                    COURSE_ID_FIELD);
            return;
        }
        if (processedEvents.existsById(envelope.eventId())) {
            LOGGER.debug("Evento de calibración {} ya avisado", envelope.eventId());
            return;
        }
        Set<UUID> recipients = recipients(outcome.get(), courseId, payload);
        if (recipients.isEmpty()) {
            LOGGER.warn("Curso {} sin titular docente en la proyección ni docentes de desafío; no se avisa {}",
                    courseId, envelope.eventType());
            return;
        }
        UUID organizationId = EventOrganization.require(envelope.organizationId());
        Instant now = Instant.now();
        String body = bodyOf(outcome.get(), payload);
        for (UUID recipient : recipients) {
            UserNotification notification = UserNotification.forReference(
                    UUID.randomUUID(),
                    new NotificationOwner(recipient, organizationId),
                    new UserNotification.ReferencedContent(outcome.get().title(), body, null),
                    now,
                    new UserNotification.ReferenceSource(outcome.get().eventType(), null, envelope.eventId()));
            notifications.save(notification);
            notificationService.publishReceived(notification);
        }
        processedEvents.save(new CalibrationOutcomeProcessedEvent(envelope.eventId(), now));
    }

    /**
     * Quién recibe el aviso: el titular del curso y, si cambió el equipo de evaluación, los docentes que
     * calibraron los desafíos afectados. Sin repetir, para que nadie reciba el mismo aviso dos veces.
     *
     * @param outcome resultado que se avisa.
     * @param courseId curso del evento.
     * @param payload payload del evento.
     * @return los destinatarios, en orden estable; el titular primero.
     */
    private Set<UUID> recipients(final CalibrationOutcome outcome, final UUID courseId, final Map<?, ?> payload) {
        Set<UUID> recipients = new LinkedHashSet<>();
        titular(courseId).ifPresent(recipients::add);
        if (outcome == CalibrationOutcome.TEAM_CHANGED
                && payload.get(TEACHER_IDS_FIELD) instanceof Collection<?> teachers) {
            for (Object teacher : teachers) {
                teacherId(teacher).ifPresent(recipients::add);
            }
        }
        return recipients;
    }

    /**
     * Lee un docente del payload.
     *
     * @param value elemento de {@code teacher_ids}.
     * @return el docente, o vacío si no es un UUID válido.
     */
    private static Optional<UUID> teacherId(final Object value) {
        try {
            return value == null ? Optional.empty() : Optional.of(UUID.fromString(value.toString()));
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Elemento de {} no es un UUID válido: {}", TEACHER_IDS_FIELD, value);
            return Optional.empty();
        }
    }

    /**
     * Arma el cuerpo del aviso. Cuando cambió el equipo y el evento trae desafíos con calibración propia,
     * los menciona por cantidad: el docente no necesita identificadores.
     *
     * @param outcome resultado que se avisa.
     * @param payload payload del evento.
     * @return el cuerpo en español.
     */
    private static String bodyOf(final CalibrationOutcome outcome, final Map<?, ?> payload) {
        if (outcome != CalibrationOutcome.TEAM_CHANGED
                || !(payload.get(CHALLENGE_IDS_FIELD) instanceof Collection<?> challenges)
                || challenges.isEmpty()) {
            return outcome.body();
        }
        String scope = challenges.size() == 1
                ? "Esto alcanza a 1 desafío del curso que tiene su propia calibración."
                : "Esto alcanza a " + challenges.size() + " desafíos del curso que tienen su propia calibración.";
        return outcome.body() + " " + scope;
    }

    /**
     * Busca el titular docente del curso en la proyección.
     *
     * @param courseId curso del evento.
     * @return el titular, o vacío si el curso no está proyectado o no tiene titular.
     */
    private Optional<UUID> titular(final UUID courseId) {
        return courses.findById(courseId)
                .map(CourseIaCalibration::getTitularDocenteId);
    }

    /**
     * Lee el curso del payload.
     *
     * @param payload payload del evento.
     * @return el curso, o nulo si falta o no es un UUID.
     */
    private static UUID courseId(final Map<?, ?> payload) {
        Object value = payload.get(COURSE_ID_FIELD);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Campo {} no es un UUID válido: {}", COURSE_ID_FIELD, value);
            return null;
        }
    }
}
