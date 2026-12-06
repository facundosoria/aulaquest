package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.MessageSource;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** B10: solo se consume el canal vigente; no hay compatibilidad ni cálculo de XP legado. */
class RoadmapEventListenerTest {

    private ProgressService progress;
    private Acknowledgment ack;
    private RoadmapEventListener listener;

    @BeforeEach
    void setUp() {
        progress = mock(ProgressService.class);
        ack = mock(Acknowledgment.class);
        listener = new RoadmapEventListener(progress, new ObjectMapper(), mock(MessageSource.class));
    }

    @Test
    void onlyCurrentChallengeChannelIsRegistered() {
        var bindings = Arrays.stream(RoadmapEventListener.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(KafkaListener.class)).toList();
        assertEquals(1, bindings.size());
        Method handler = bindings.get(0);
        assertEquals("onChallengeClosureEvent", handler.getName());
        assertArrayEquals(new String[]{"${app.kafka.topics.challenge-events}"},
                handler.getAnnotation(KafkaListener.class).topics());
        assertEquals("", handler.getAnnotation(KafkaListener.class).autoStartup());
    }

    @Test
    void productionConfigurationDoesNotDeclareRetiredTopicOrItsFlag() throws Exception {
        Properties config = new Properties();
        try (var input = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            config.load(input);
        }
        assertFalse(config.containsKey("app.kafka.topics.challenge-result"));
        assertFalse(config.containsKey("app.kafka.topics.challenge-result.enabled"));
        assertEquals("${KAFKA_TOPIC_CHALLENGE_EVENTS:challenges.events}",
                config.getProperty("app.kafka.topics.challenge-events"));
    }

    @Test
    void deploymentTemplatesOnlyExposeTheCurrentTopic() throws Exception {
        for (String file : new String[]{".env.example", "docker/docker-compose.yml"}) {
            String config = Files.readString(Path.of(file));
            assertFalse(config.contains("KAFKA_TOPIC_CHALLENGE_RESULT"), file);
            assertFalse(config.contains("challenges.results"), file);
            assertTrue(config.contains("KAFKA_TOPIC_CHALLENGE_EVENTS"), file);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ATTEMPT_CORRECTED", "ATTEMPT_CANCELED"})
    void retiredTypesOnCurrentChannelAreAcknowledgedWithoutEffects(String type) {
        listener.onChallengeClosureEvent(envelope(type, "tema-03-challenges-service", "{}"), ack);
        verify(ack).acknowledge();
        verifyNoInteractions(progress);
    }

    @Test
    void legacyProducerDoesNotBypassCurrentProducerFilter() {
        listener.onChallengeClosureEvent(envelope("CHALLENGE_COMPLETED", "challenges-service", "{}"), ack);
        verify(ack).acknowledge();
        verifyNoInteractions(progress);
    }

    @Test
    void retiredPayloadIsRejectedEvenWhenItsEnvelopeNamesCurrentProducer() {
        String oldPayload = """
                {"studentId":"10000000-0000-4000-8000-000000000001",
                 "courseId":"20000000-0000-4000-8000-000000000001",
                 "challengeId":"30000000-0000-4000-8000-000000000001",
                 "xp":250,"verdict":"PASSED","difficulty":"MEDIUM"}
                """;
        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(
                envelope("CHALLENGE_COMPLETED", "tema-03-challenges-service", oldPayload), ack));
        verifyNoInteractions(progress, ack);
    }

    @Test
    void missingMotorXpDoesNotFallBackToDifficultyOrBackoffice() {
        String missingXp = """
                {"id_user":"10000000-0000-4000-8000-000000000001",
                 "id_course":"20000000-0000-4000-8000-000000000001",
                 "challenge_id":"30000000-0000-4000-8000-000000000001",
                 "resources":{},"difficulty":"MEDIUM","result":{"status":"APPROVED"}}
                """;
        assertThrows(NonRetryableEventException.class, () -> listener.onChallengeClosureEvent(
                envelope("CHALLENGE_COMPLETED", "tema-03-challenges-service", missingXp), ack));
        verifyNoInteractions(progress, ack);
    }

    private String envelope(String type, String producer, String payload) {
        return """
                {"event_id":"40000000-0000-4000-8000-000000000001","event_type":"%s",
                 "event_version":1,"timestamp":"2026-10-27T12:00:00Z","producer":"%s","payload":%s}
                """.formatted(type, producer, payload);
    }
}
