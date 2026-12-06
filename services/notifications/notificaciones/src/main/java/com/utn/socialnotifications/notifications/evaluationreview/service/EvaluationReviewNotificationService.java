package com.utn.socialnotifications.notifications.evaluationreview.service;

import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.notifications.evaluationreview.model.EvaluationReviewPending;
import com.utn.socialnotifications.notifications.evaluationreview.model.EvaluationReviewProcessedEvent;
import com.utn.socialnotifications.notifications.evaluationreview.repository.EvaluationReviewPendingRepository;
import com.utn.socialnotifications.notifications.evaluationreview.repository.EvaluationReviewProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mantiene un único aviso no leído por (docente titular, desafío) con las notas de la IA que esperan su
 * revisión.
 *
 * <p>{@code SCORE_UNDER_REVIEW} registra el intento y crea el aviso o, si ya hay uno sin leer, le sube el
 * contador. {@code SCORE_CALCULATED} de un intento registrado lo quita y baja el contador; al llegar a
 * cero el aviso se marca como leído, con el descuento del contador de la campana y su evento. Un
 * {@code SCORE_CALCULATED} de un intento que no se registró no hace nada.</p>
 *
 * <p>Concurrencia: los eventos de un mismo grupo se serializan con un candado de transacción de
 * PostgreSQL; el índice único parcial de {@code V141} es la red de seguridad. Idempotencia: cada evento
 * queda marcado por su {@code event_id} y cada intento se cuenta una sola vez por su clave primaria.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.CouplingBetweenObjects"})
public class EvaluationReviewNotificationService {

    /** Tipo de notificación del aviso agrupado. */
    public static final String NOTIFICATION_TYPE = "EVALUATION_REVIEW_PENDING";

    /** Evento que deja una nota de la IA en revisión. */
    static final String UNDER_REVIEW_EVENT = "SCORE_UNDER_REVIEW";

    /** Evento que publica la nota de un intento. */
    static final String CALCULATED_EVENT = "SCORE_CALCULATED";

    /** Título del aviso. */
    static final String TITLE = "Notas de la IA para revisar";

    /** Única versión del contrato del sobre que se acepta. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Campo del payload con el intento. */
    private static final String ATTEMPT_ID_FIELD = "attempt_id";

    /** Campo del payload con la cohorte del curso. */
    private static final String COURSE_COHORT_ID_FIELD = "course_cohort_id";

    /** Campo del payload con el desafío, opcional. */
    private static final String CHALLENGE_ID_FIELD = "challenge_id";

    /** Prefijo del grupo cuando el evento no trae desafío. */
    private static final String COURSE_GROUP_PREFIX = "course-";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(EvaluationReviewNotificationService.class);

    /** Proyección de cursos con su titular docente. */
    private final CourseIaCalibrationRepository courses;

    /** Intentos pendientes ya contados. */
    private final EvaluationReviewPendingRepository pending;

    /** Persistencia de las notificaciones por usuario. */
    private final UserNotificationRepository notifications;

    /** Contador de no leídos y evento en vivo. */
    private final UserNotificationService notificationService;

    /** Idempotencia propia de este consumidor. */
    private final EvaluationReviewProcessedEventRepository processedEvents;

    /**
     * Crea el servicio.
     *
     * @param courseCalibrations proyección de cursos con su titular docente.
     * @param pendingAttempts intentos pendientes ya contados.
     * @param userNotifications persistencia de las notificaciones.
     * @param userNotificationService contador de no leídos y evento en vivo.
     * @param processed idempotencia del consumidor.
     */
    public EvaluationReviewNotificationService(final CourseIaCalibrationRepository courseCalibrations,
                                               final EvaluationReviewPendingRepository pendingAttempts,
                                               final UserNotificationRepository userNotifications,
                                               final UserNotificationService userNotificationService,
                                               final EvaluationReviewProcessedEventRepository processed) {
        this.courses = Objects.requireNonNull(courseCalibrations, "courseCalibrations");
        this.pending = Objects.requireNonNull(pendingAttempts, "pendingAttempts");
        this.notifications = Objects.requireNonNull(userNotifications, "userNotifications");
        this.notificationService = Objects.requireNonNull(userNotificationService, "userNotificationService");
        this.processedEvents = Objects.requireNonNull(processed, "processed");
    }

    /**
     * Procesa un evento de {@code llm.events}. Los de otro tipo, o que no cumplen el contrato, se descartan
     * sin efecto. Si el organization_id falta, la excepción llega al manejador de errores.
     *
     * @param envelope sobre ya leído.
     */
    @Transactional
    public void handle(final EventEnvelope<?> envelope) {
        String type = envelope.eventType();
        boolean underReview = UNDER_REVIEW_EVENT.equals(type);
        if (!underReview && !CALCULATED_EVENT.equals(type)) {
            return;
        }
        Optional<Map<?, ?>> payload = readablePayload(envelope);
        UUID attemptId = payload.map(fields -> uuid(fields, ATTEMPT_ID_FIELD, true)).orElse(null);
        if (attemptId == null || processedEvents.existsById(envelope.eventId())) {
            return;
        }
        if (underReview) {
            register(envelope, payload.get(), attemptId);
        } else {
            resolve(envelope, attemptId);
        }
    }

    /**
     * Valida el sobre y devuelve su payload.
     *
     * @param envelope sobre recibido.
     * @return el payload, o vacío si el evento no se puede procesar.
     */
    private static Optional<Map<?, ?>> readablePayload(final EventEnvelope<?> envelope) {
        if (envelope.eventId() == null) {
            LOGGER.warn("Descartando {} sin event_id", envelope.eventType());
            return Optional.empty();
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_EVENT_VERSION) {
            LOGGER.warn("Descartando {} con eventVersion no soportada: {}", envelope.eventType(),
                    envelope.eventVersion());
            return Optional.empty();
        }
        if (envelope.payload() instanceof Map<?, ?> payload) {
            return Optional.of(payload);
        }
        LOGGER.warn("Descartando {} {} sin payload de objeto", envelope.eventType(), envelope.eventId());
        return Optional.empty();
    }

    /**
     * Registra un intento en revisión y crea o actualiza el aviso de su grupo.
     *
     * @param envelope sobre del evento.
     * @param payload payload ya validado.
     * @param attemptId intento en revisión.
     */
    private void register(final EventEnvelope<?> envelope, final Map<?, ?> payload, final UUID attemptId) {
        UUID courseId = uuid(payload, COURSE_COHORT_ID_FIELD, true);
        if (courseId == null) {
            return;
        }
        Optional<UUID> teacher = courses.findById(courseId).map(CourseIaCalibration::getTitularDocenteId);
        if (teacher.isEmpty()) {
            LOGGER.warn("Curso {} sin titular docente en la proyección; no se avisa {}", courseId,
                    envelope.eventType());
            return;
        }
        UUID organizationId = EventOrganization.require(envelope.organizationId());
        UUID challengeId = uuid(payload, CHALLENGE_ID_FIELD, false);
        String key = challengeId == null ? COURSE_GROUP_PREFIX + courseId : challengeId.toString();
        Instant now = Instant.now();
        lock(teacher.get(), key);
        if (!pending.existsById(attemptId)) {
            pending.save(new EvaluationReviewPending(attemptId, organizationId, courseId, challengeId,
                    teacher.get(), key, now));
            long count = pending.countByTeacherIdAndReferenceKey(teacher.get(), key);
            Optional<UserNotification> unread = unread(teacher.get(), organizationId, key);
            if (unread.isPresent()) {
                refresh(unread.get(), pendingBody(count));
            } else {
                create(new NotificationOwner(teacher.get(), organizationId), key, envelope.eventId(),
                        new UserNotification.ReferencedContent(TITLE, pendingBody(count),
                                targetUrl(courseId, challengeId)));
            }
        }
        processedEvents.save(new EvaluationReviewProcessedEvent(envelope.eventId(), now));
    }

    /**
     * Quita un intento resuelto del aviso de su grupo.
     *
     * @param envelope sobre del evento.
     * @param attemptId intento con nota publicada.
     */
    private void resolve(final EventEnvelope<?> envelope, final UUID attemptId) {
        Optional<EvaluationReviewPending> registered = pending.findById(attemptId);
        if (registered.isEmpty()) {
            return;
        }
        EvaluationReviewPending attempt = registered.get();
        lock(attempt.getTeacherId(), attempt.getReferenceKey());
        pending.delete(attempt);
        long remaining = pending.countByTeacherIdAndReferenceKey(attempt.getTeacherId(), attempt.getReferenceKey());
        Optional<UserNotification> unread = unread(attempt.getTeacherId(), attempt.getOrganizationId(),
                attempt.getReferenceKey());
        if (unread.isPresent()) {
            if (remaining > 0) {
                refresh(unread.get(), pendingBody(remaining));
            } else {
                close(unread.get());
            }
        }
        processedEvents.save(new EvaluationReviewProcessedEvent(envelope.eventId(), Instant.now()));
    }

    /**
     * Crea el aviso del grupo y lo publica.
     *
     * @param owner docente y organización.
     * @param key grupo del aviso.
     * @param eventId evento que lo origina.
     * @param content texto y enlace.
     */
    private void create(final NotificationOwner owner, final String key, final UUID eventId,
                        final UserNotification.ReferencedContent content) {
        UserNotification notification = UserNotification.forReference(UUID.randomUUID(), owner, content,
                Instant.now(), new UserNotification.ReferenceSource(NOTIFICATION_TYPE, key, eventId));
        notifications.save(notification);
        notificationService.publishReceived(notification);
    }

    /**
     * Cambia el texto de un aviso sin leer y avisa a la campana, sin tocar el contador.
     *
     * @param notification aviso sin leer.
     * @param body nuevo cuerpo.
     */
    private void refresh(final UserNotification notification, final String body) {
        notification.updateContent(TITLE, body);
        notifications.save(notification);
        notificationService.publishUpdated(notification);
    }

    /**
     * Deja el texto final del aviso y lo marca como leído, con descuento del contador y su evento.
     *
     * @param notification aviso sin leer.
     */
    private void close(final UserNotification notification) {
        notification.updateContent(TITLE, "Ya no quedan notas de la IA para revisar en un desafío del curso.");
        notifications.save(notification);
        notificationService.markAsRead(notification.getUserId(), notification.getOrganizationId(),
                notification.getId());
    }

    private Optional<UserNotification> unread(final UUID teacher, final UUID organizationId, final String key) {
        return notifications.findUnreadByReference(teacher, organizationId, NOTIFICATION_TYPE, key);
    }

    private void lock(final UUID teacher, final String key) {
        pending.lockGroup(teacher + "|" + key);
    }

    /**
     * Texto del aviso. El nombre del desafío no viaja en el evento, así que el texto no lo menciona.
     *
     * @param count notas pendientes del grupo.
     * @return cuerpo del aviso.
     */
    private static String pendingBody(final long count) {
        String notes = count == 1 ? "1 nota de la IA" : count + " notas de la IA";
        return "Tenés " + notes + " para revisar en un desafío del curso.";
    }

    /**
     * Enlace a la cola de entregas del curso, filtrada por desafío cuando se conoce.
     *
     * @param courseId cohorte del curso.
     * @param challengeId desafío, o nulo.
     * @return ruta del front.
     */
    private static String targetUrl(final UUID courseId, final UUID challengeId) {
        String base = "/courses/" + courseId + "/review-queue";
        return challengeId == null ? base : base + "?challengeId=" + challengeId;
    }

    /**
     * Lee un UUID del payload.
     *
     * @param payload payload del evento.
     * @param field nombre del campo.
     * @param required si su ausencia hace descartar el evento (con log).
     * @return el UUID, o nulo si falta o no es válido.
     */
    private static UUID uuid(final Map<?, ?> payload, final String field, final boolean required) {
        Object value = payload.get(field);
        if (value == null) {
            if (required) {
                LOGGER.warn("Descartando evento sin {} válido", field);
            }
            return null;
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Campo {} no es un UUID válido: {}", field, value);
            return null;
        }
    }
}
