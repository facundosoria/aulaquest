package com.utn.socialnotifications.chat.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.dto.EventEnvelope;
import com.utn.socialnotifications.chat.dto.ExternalGroupBroadcastPayload;
import com.utn.socialnotifications.chat.dto.ExternalGroupBroadcastRequested;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Asks notifications to record one course-group broadcast. It is not fanned
 * out per member, and it never talks to the broker.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ExternalGroupBroadcastPublisher {

    /** Event type consumed by notifications. */
    public static final String EVENT_TYPE = "EXTERNAL_GROUP_BROADCAST";

    /** Producer name used in the envelope. */
    private static final String PRODUCER = "tema-11-chat";

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Hands the envelope to the outbox recorder. */
    private final ApplicationEventPublisher events;

    /**
     * Creates the publisher.
     *
     * @param mapper JSON mapper.
     * @param eventPublisher application events.
     */
    public ExternalGroupBroadcastPublisher(final ObjectMapper mapper,
                                           final ApplicationEventPublisher eventPublisher) {
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.events = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
    }

    /**
     * Records one broadcast when the room belongs to a course and a channel was named.
     *
     * @param courseId course identifier. Null skips the publish.
     * @param roomId chat room.
     * @param body message text.
     * @param channels TELEGRAM and DISCORD.
     */
    public void publish(final UUID courseId, final UUID roomId, final String body, final List<String> channels) {
        publish(null, courseId, roomId, body, channels);
    }

    /**
     * Records a broadcast with the owning course organization.
     *
     * @param organizationId organization that owns the course.
     * @param courseId course identifier. Null skips the publish.
     * @param roomId chat room.
     * @param body message text.
     * @param channels TELEGRAM and DISCORD.
     */
    public void publish(final UUID organizationId, final UUID courseId, final UUID roomId,
                        final String body, final List<String> channels) {
        if (courseId == null || channels == null || channels.isEmpty()) {
            return;
        }
        ExternalGroupBroadcastPayload payload = new ExternalGroupBroadcastPayload(courseId, roomId, body, channels);
        EventEnvelope<ExternalGroupBroadcastPayload> envelope =
                EventEnvelope.create(EVENT_TYPE, PRODUCER, organizationId, payload);
        try {
            String json = objectMapper.writeValueAsString(envelope);
            events.publishEvent(new ExternalGroupBroadcastRequested(envelope.eventId(), courseId, json));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialize external group broadcast", ex);
        }
    }
}
