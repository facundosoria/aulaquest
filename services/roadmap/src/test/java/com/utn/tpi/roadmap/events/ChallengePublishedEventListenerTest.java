package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.services.ChallengePublicationService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * {@code CHALLENGE_PUBLISHED} del Motor en {@code challenges.events} marca como publicados los
 * nodos del desafío, sin pasar por el progreso.
 */
@ExtendWith(MockitoExtension.class)
class ChallengePublishedEventListenerTest {

    private static final UUID CHALLENGE = UUID.fromString("3f2504e0-4f89-11d3-9a0c-0305e82c3301");

    private static final UUID ORGANIZATION = UUID.fromString("187be988-ad24-43b7-851e-d3a95bd75e22");

    @Mock
    private ProgressService progressService;

    @Mock
    private ChallengePublicationService publication;

    @Mock
    private MessageSource messages;

    private Acknowledgment ack;

    private RoadmapEventListener listener;

    @BeforeEach
    void setUp() {
        ack = mock(Acknowledgment.class);
        listener = new RoadmapEventListener(progressService, new ObjectMapper(), messages);
        ReflectionTestUtils.setField(listener, "challengePublication", publication);
        lenient().when(messages.getMessage(any(), any(), any(Locale.class))).thenReturn("log");
    }

    private static String publishedJson(String producer, String payload) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "CHALLENGE_PUBLISHED",
                  "event_version": 1,
                  "timestamp": "2026-11-17T15:00:00Z",
                  "producer": "%s",
                  "payload": %s
                }
                """.formatted(UUID.randomUUID(), producer, payload);
    }

    private static String payload() {
        return """
                {
                  "challenge_id": "%s",
                  "organization_id": "%s",
                  "published_at": "2026-11-17T15:00:00Z"
                }
                """.formatted(CHALLENGE, ORGANIZATION);
    }

    @Test
    @DisplayName("la publicación marca los nodos del desafío y confirma el offset")
    void publishedChallengeMarksItsNodes() {
        listener.onChallengeClosureEvent(publishedJson("tema-03-challenges-service", payload()), ack);

        verify(publication).markPublished(CHALLENGE);
        verifyNoInteractions(progressService);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("sin challenge_id el evento es inválido y va a la DLT, sin marcar nada")
    void publishedWithoutChallengeIsRejected() {
        String json = publishedJson("tema-03-challenges-service", "{\"published_at\": \"2026-11-17T15:00:00Z\"}");

        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json, ack));
        verifyNoInteractions(publication);
    }

    @Test
    @DisplayName("una publicación con published_at inválido va a la DLT")
    void publishedWithInvalidTimestampIsRejected() {
        String json = publishedJson("tema-03-challenges-service",
                "{\"challenge_id\": \"" + CHALLENGE + "\", \"published_at\": \"ayer\"}");

        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(json, ack));
        verifyNoInteractions(publication);
    }

    @Test
    @DisplayName("con el constructor de tests, sin el servicio, falla con un error claro y no con un NPE")
    void publishedWithoutServiceFailsClearly() {
        RoadmapEventListener withoutService = new RoadmapEventListener(progressService, new ObjectMapper(), messages);
        String json = publishedJson("tema-03-challenges-service", payload());

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> withoutService.onChallengeClosureEvent(json, ack));
        assertTrue(error.getMessage().contains("ChallengePublicationService"));
    }

    @Test
    @DisplayName("el mismo event_type de otro productor del topic se ignora")
    void publishedFromAnotherProducerIsIgnored() {
        listener.onChallengeClosureEvent(publishedJson("tema-05-practical-service", payload()), ack);

        verifyNoInteractions(publication);
        verify(ack).acknowledge();
    }

    @Test
    @DisplayName("la política de organización lo consume: exige organization_id en el sobre")
    void organizationPolicyConsumesTheEvent() {
        String withoutOrganization = publishedJson("tema-03-challenges-service", payload());
        String withOrganization = withoutOrganization.replaceFirst("\"event_version\"",
                "\"organization_id\": \"" + ORGANIZATION + "\", \"event_version\"");
        OrganizationEventPolicy policy = new OrganizationEventPolicy();

        assertThrows(IllegalStateException.class, () -> policy.organizationFor(EventParser.parse(withoutOrganization)));
        assertEquals(ORGANIZATION, policy.organizationFor(EventParser.parse(withOrganization)));
    }
}
