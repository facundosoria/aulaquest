package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreProcessor;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreRecord;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class LlmScoreListenerTest {

    @Mock
    private LlmScoreProcessor processor;
    @Mock
    private Acknowledgment acknowledgment;

    private LlmScoreListener listener;

    @BeforeEach
    void buildsTheListener() {
        listener = new LlmScoreListener(processor);
    }

    @Test
    void acknowledgesHandledEvents() {
        listener.onEvent(record("{}"), acknowledgment);

        verify(processor).process(scoreRecord("{}"));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void passesTheOrganizationHeaderToTheProcessor() {
        ConsumerRecord<String, String> withOrganization = record("{}");
        withOrganization.headers().add(new RecordHeader("organization_id",
                bytes("00000000-0000-4000-8000-000000000001")));

        listener.onEvent(withOrganization, acknowledgment);

        org.mockito.ArgumentCaptor<LlmScoreRecord> passed = org.mockito.ArgumentCaptor.forClass(LlmScoreRecord.class);
        verify(processor).process(passed.capture());
        org.assertj.core.api.Assertions.assertThat(passed.getValue().organizationId())
                .isEqualTo("00000000-0000-4000-8000-000000000001");
    }

    @Test
    void acknowledgesARecognizedScoreThatHasNoEffect() {
        when(processor.process(scoreRecord("{}"))).thenReturn(true);

        listener.onEvent(record("{}"), acknowledgment);

        verify(acknowledgment).acknowledge();
    }

    @Test
    void acknowledgesInvalidEventsSoTheyDoNotPoisonThePartition() {
        doThrow(new InvalidLlmEventException("invalid"))
                .when(processor).process(scoreRecord("invalid-json"));

        listener.onEvent(record("invalid-json"), acknowledgment);

        verify(acknowledgment).acknowledge();
    }

    @Test
    void leavesUnexpectedFailuresUnacknowledgedForContainerRetry() {
        doThrow(new IllegalStateException("database down"))
                .when(processor).process(scoreRecord("{}"));

        assertThatThrownBy(() -> listener.onEvent(record("{}"), acknowledgment))
                .isInstanceOf(IllegalStateException.class);
    }

    private ConsumerRecord<String, String> record(String body) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(
                "llm.events", 0, 0L, "attempt-1", body);
        record.headers().add(new RecordHeader(
                "eventId", bytes("ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581")));
        record.headers().add(new RecordHeader("eventType", bytes("SCORE_CALCULATED")));
        record.headers().add(new RecordHeader("traceparent", bytes(
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01")));
        record.headers().add(new RecordHeader("X-Request-Id", bytes("request-1")));
        return record;
    }

    private LlmScoreRecord scoreRecord(String body) {
        return new LlmScoreRecord("attempt-1", "ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581",
                "SCORE_CALCULATED",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                "request-1", null, body);
    }

    private byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
