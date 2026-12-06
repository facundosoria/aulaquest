package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.dto.ExternalGroupBroadcastRequested;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class ExternalGroupBroadcastPublisherTest {

    private ApplicationEventPublisher events;
    private ExternalGroupBroadcastPublisher publisher;

    @BeforeEach
    void setUp() {
        events = mock(ApplicationEventPublisher.class);
        ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
        publisher = new ExternalGroupBroadcastPublisher(mapper, events);
    }

    @Test
    void aNamedChannelIsRecordedAsAnApplicationEvent() {
        UUID courseId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID roomId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID organizationId = UUID.fromString("33333333-3333-4333-8333-333333333333");

        publisher.publish(organizationId, courseId, roomId, "hola", List.of("TELEGRAM"));

        ArgumentCaptor<ExternalGroupBroadcastRequested> requested =
                ArgumentCaptor.forClass(ExternalGroupBroadcastRequested.class);
        verify(events).publishEvent(requested.capture());
        assertEquals(courseId, requested.getValue().courseId());
        assertTrue(requested.getValue().envelopeJson().contains(ExternalGroupBroadcastPublisher.EVENT_TYPE));
        assertTrue(requested.getValue().envelopeJson().contains(roomId.toString()));
        assertTrue(requested.getValue().envelopeJson().contains(organizationId.toString()));
    }

    @Test
    void aRoomWithoutACoursePublishesNothing() {
        publisher.publish(null, UUID.randomUUID(), "hola", List.of("DISCORD"));

        verifyNoInteractions(events);
    }
}
