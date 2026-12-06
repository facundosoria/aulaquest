package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.model.WellbeingStateChange;
import com.utn.socialnotifications.bienestar.repository.WellbeingStateChangeRepository;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Announces a state change through the in-process notification pipeline.
 *
 * <p>It only fires for running courses, at most once per week, student and course. The event id
 * comes from the change row, so a retry after a crash deduplicates inside the pipeline instead of
 * ringing the bell twice.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingStateChangeNotifier {

    /** Event type registered in the trigger catalog and the template catalog. */
    public static final String EVENT_TYPE = "WELLBEING_STATE_CHANGED";

    /** Producer string of this service. */
    private static final String PRODUCER = "tema-11-social-notifications";

    /** Placeholder of the course name inside the texts. */
    private static final String COURSE_MARKER = "{curso}";

    // Open question with the courses group: no contract exposes the display name of a course yet,
    // so the notification says "your course". When the name arrives, only this constant changes.
    /** Name used while the course display name has no source. */
    private static final String COURSE_NAME = "tu curso";

    /** No-op acknowledgment for an event that never traveled through Kafka. */
    private static final Acknowledgment NO_OP_ACKNOWLEDGMENT = WellbeingStateChangeNotifier::acknowledgeInProcess;

    /** In-process pipeline. */
    private final NotificationService notificationService;

    /** Configuration source for the weekly cap and the zone. */
    private final WellbeingConfigService configService;

    /** Change history, used to count the notifications of the week. */
    private final WellbeingStateChangeRepository stateChangeRepository;

    /** Course state. */
    private final CourseProjectionRepository courseProjectionRepository;

    /** Clock. */
    private final Clock clock;

    /** Spring event publisher — dispatches the notification after the outer transaction commits. */
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Carries the notification envelope across the transaction boundary.
     *
     * @param changeId state change the notification belongs to.
     * @param envelope ready-to-dispatch event envelope.
     * @param allowedTypes allowed event types set passed to {@link NotificationService#processEvent}.
     */
    record NotificationDispatchEvent(Long changeId,
                                     EventEnvelope<Map<String, Object>> envelope,
                                     Set<String> allowedTypes) {
    }

    /**
     * Creates the notifier.
     *
     * @param notifications in-process pipeline.
     * @param wellbeingConfigService configuration source.
     * @param stateChanges change history.
     * @param courseProjections course state.
     * @param serviceClock clock.
     * @param publisher Spring application event publisher.
     */
    public WellbeingStateChangeNotifier(final NotificationService notifications,
                                        final WellbeingConfigService wellbeingConfigService,
                                        final WellbeingStateChangeRepository stateChanges,
                                        final CourseProjectionRepository courseProjections,
                                        final Clock serviceClock,
                                        final ApplicationEventPublisher publisher) {
        this.notificationService = Objects.requireNonNull(notifications, "notifications must not be null");
        this.configService = Objects.requireNonNull(wellbeingConfigService,
                "wellbeingConfigService must not be null");
        this.stateChangeRepository = Objects.requireNonNull(stateChanges, "stateChanges must not be null");
        this.courseProjectionRepository = Objects.requireNonNull(courseProjections,
                "courseProjections must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
        this.eventPublisher = Objects.requireNonNull(publisher, "publisher must not be null");
    }

    /**
     * Announces a change when the course is running and the weekly cap allows it.
     *
     * @param change recorded transition.
     * @return true when the notification was dispatched.
     */
    @Transactional
    public boolean notifyChange(final WellbeingStateChange change) {
        final CourseProjection projection = courseProjectionRepository.findById(change.getCourseId())
                .orElse(null);
        if (projection == null || !projection.getStatus().isActive()) {
            return false;
        }
        final WellbeingParams params = configService.currentParams();
        final ZoneId zone = ZoneId.of(params.zoneId());
        final Instant weekStart = clock.instant().atZone(zone).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .atStartOfDay(zone)
                .toInstant();
        final long notifiedThisWeek = stateChangeRepository
                .countByStudentIdAndCourseIdAndNotifiedTrueAndOccurredAtAfter(
                        change.getStudentId(), change.getCourseId(), weekStart);
        if (notifiedThisWeek >= params.messageRules().maxNotificationsPerWeek()) {
            return false;
        }
        final String resolvedCourseName = courseName(projection);
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("student_id", change.getStudentId().toString());
        payload.put("course_id", change.getCourseId().toString());
        payload.put("course_name", resolvedCourseName);
        payload.put("score", change.getScore());
        payload.put("previous_state", change.getPreviousState() == null ? null : change.getPreviousState().name());
        payload.put("new_state", change.getNewState().name());
        payload.put("mensaje", text(change.getPreviousState(), change.getNewState(), resolvedCourseName));
        final EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                change.getNotificationEventId(), EVENT_TYPE, 1, clock.instant(), PRODUCER,
                projection.getOrganizationId(), payload);
        eventPublisher.publishEvent(new NotificationDispatchEvent(change.getId(), envelope, Set.of(EVENT_TYPE)));
        return true;
    }

    /**
     * Dispatches the notification after the transaction that produced it commits successfully,
     * and marks the state-change row as notified only once delivery succeeds.
     *
     * <p>Running in a fresh transaction ({@code REQUIRES_NEW}) ensures the notified flag update
     * is independent: if {@code processEvent} throws, the flag stays {@code false} and the weekly
     * cap does not consume the slot for a notification that was never delivered.</p>
     *
     * @param event dispatch event carrying the ready envelope and the change row id.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void dispatchAfterCommit(final NotificationDispatchEvent event) {
        notificationService.processEvent(event.envelope(), NO_OP_ACKNOWLEDGMENT, event.allowedTypes());
        stateChangeRepository.findById(event.changeId()).ifPresent(change -> {
            change.markNotified();
            stateChangeRepository.save(change);
        });
    }

    /**
     * Visible name of the course, or the generic fallback while Cursos does not send one.
     *
     * @param projection stored course.
     * @return name used inside the notification text.
     */
    private static String courseName(final CourseProjection projection) {
        if (projection.getDisplayName() == null || projection.getDisplayName().isBlank()) {
            return COURSE_NAME;
        }
        return projection.getDisplayName();
    }

    /**
     * Resolves the text of a transition.
     *
     * @param from previous state.
     * @param to new state.
     * @param courseName visible course name.
     * @return notification text with the course name resolved.
     */
    private static String text(final WellbeingState from, final WellbeingState to, final String courseName) {
        final String text;
        if (to == WellbeingState.FELIZ) {
            text = "¡Llegaste a Feliz en {curso}! Seguí con ese ritmo.";
        } else if (to == WellbeingState.TRISTE) {
            text = "Tu estado en {curso} bajó. Entrá a tu perfil y mirá por dónde retomar.";
        } else if (from == WellbeingState.FELIZ) {
            text = "Tu estado en {curso} bajó a Neutro. Mirá qué podés mejorar desde tu perfil.";
        } else if (from == WellbeingState.TRISTE) {
            text = "¡Mejoraste! Pasaste de Triste a Neutro en {curso}.";
        } else {
            text = "Tu estado en {curso} cambió.";
        }
        return text.replace(COURSE_MARKER, courseName);
    }

    /**
     * Acknowledges an in-process event. There is no Kafka offset to commit.
     */
    private static void acknowledgeInProcess() {
        // In-process path.
    }
}
