package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.StudentUnenrolledDto;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Kafka-only consumer for {@code courses.events} (US-9476 T02,
 * DEC-029 D24). Registered only under the {@code kafka} transport.
 *
 * <p>Consumes from {@code market.messaging.topics.courses-events} using
 * a dedicated consumer group. Whitelists {@code COURSE_COHORT_ARCHIVED} and
 * {@code STUDENT_UNENROLLED} (US-8398 T03), parsing each payload by its
 * {@code event_type}; all other event types are ignored with a debug log.</p>
 *
 * <p>Malformed envelopes throw
 * {@link ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException} and go
 * directly to {@code courses.events.DLT}; tenant events without an organization
 * are retried and then dead-lettered by KafkaConfig.</p>
 */
@Component
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
@RequiredArgsConstructor
public class CoursesEventsKafkaListener {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CoursesEventsKafkaListener.class);

    /**
     * Shared envelope parser.
     */
    private final SagaEventParser sagaEventParser;

    /**
     * Transport-agnostic handler for courses events.
     */
    private final CoursesEventHandler coursesEventHandler;

    /**
     * Consumes one raw message from {@code courses.events}.
     *
     * @param message raw JSON message body
     */
    public void onMessage(String message) {
        onMessage(message, null);
    }

    /**
     * Consumes one raw message from {@code courses.events}, including its tenant
     * header.
     *
     * @param message raw JSON message body
     * @param organizationHeader Kafka {@code organization_id} header, when present
     */
    @KafkaListener(topics = "${market.messaging.topics.courses-events}",
            groupId = "${market.messaging.courses-events.group-id:market-service-courses-events}")
    public void onMessage(String message,
            @Header(name = "organization_id", required = false) byte[] organizationHeader) {
        String eventType = sagaEventParser.eventTypeOf(message);
        if (!CoursesEventHandler.consumes(eventType)) {
            LOGGER.debug("Ignoring unhandled event on courses topic: eventType={}", eventType);
            return;
        }
        if (CoursesEventHandler.EVENT_TYPE_STUDENT_UNENROLLED.equals(eventType)) {
            EventEnvelope<StudentUnenrolledDto> envelope =
                    sagaEventParser.parse(message, StudentUnenrolledDto.class, organizationHeader);
            coursesEventHandler.handleStudentUnenrolled(envelope);
            return;
        }
        EventEnvelope<CourseCohortArchivedDto> envelope =
                sagaEventParser.parse(message, CourseCohortArchivedDto.class, organizationHeader);
        coursesEventHandler.handle(envelope);
    }
}
