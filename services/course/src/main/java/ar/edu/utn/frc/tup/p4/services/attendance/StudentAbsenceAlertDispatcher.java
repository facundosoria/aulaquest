package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.StudentAbsenceAlert;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Sends STUDENT_ABSENCE_ALERT to notifications.events once the alert state is
 * committed. The alert is a courtesy: a send that fails after its retries is
 * logged and the professor still sees the student flagged in the attendance
 * history.
 */
@Component
public class StudentAbsenceAlertDispatcher {

    /** Infrastructure adapter that sends the envelope to a topic. */
    private final OutboxEventPublisher eventPublisher;

    /** Names the notifications topic. */
    private final KafkaIntegrationProperties properties;

    /**
     * Creates the dispatcher.
     * @param publisher integration event publisher
     * @param integrationProperties Kafka settings holding the notifications topic
     */
    public StudentAbsenceAlertDispatcher(OutboxEventPublisher publisher,
                                         KafkaIntegrationProperties integrationProperties) {
        this.eventPublisher = publisher;
        this.properties = integrationProperties;
    }

    /**
     * Publishes the alert after the commit, off the request thread.
     * @param payload alert addressed to one student
     */
    @EventListener
    public void dispatch(StudentAbsenceAlert payload) {
        EventEnvelope<StudentAbsenceAlert> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.STUDENT_ABSENCE_ALERT,
                CourseEventTypes.STUDENT_ABSENCE_ALERT_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forRecipient(payload.studentId());

        eventPublisher.publishTo(properties.getNotificationEventsTopic(), messageKey, event);
    }
}
