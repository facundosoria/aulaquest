package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.llm.grading.GradingInferenceStatusEvent;
import ar.edu.utn.frc.tup.p4.llm.grading.GradingInferenceStatusEventParser;
import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;
import ar.edu.utn.frc.tup.p4.services.GradingInferenceWakeService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GradingInferenceStatusListenerTest {
    private static final UUID INFERENCE = UUID.randomUUID();
    @Mock
    private GradingInferenceStatusEventParser parser;
    @Mock
    private GradingInferenceWakeService wake;
    @Mock
    private Acknowledgment acknowledgment;

    private static ConsumerRecord<String, String> record() {
        return new ConsumerRecord<>("llm.events", 0, 0L, INFERENCE.toString(), "{}");
    }

    @Test
    void bringsTheLookupForwardAndAcknowledgesAfterwards() {
        when(parser.parse(INFERENCE.toString(), "{}")).thenReturn(Optional.of(
                new GradingInferenceStatusEvent(UUID.randomUUID(), INFERENCE, "COMPLETED", "attempt-1")));

        new GradingInferenceStatusListener(parser, wake).onEvent(record(), acknowledgment);

        verify(wake).wake(INFERENCE, "attempt-1");
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acknowledgesAnUnownedEventWithoutWakingAnything() {
        when(parser.parse(INFERENCE.toString(), "{}")).thenReturn(Optional.empty());

        new GradingInferenceStatusListener(parser, wake).onEvent(record(), acknowledgment);

        verifyNoInteractions(wake);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void doesNotAcknowledgeAnInvalidEventSoItIsRetriedAndDeadLettered() {
        when(parser.parse(INFERENCE.toString(), "{}")).thenThrow(new InvalidLlmEventException("invalid"));

        assertThatThrownBy(() -> new GradingInferenceStatusListener(parser, wake).onEvent(record(), acknowledgment))
                .isInstanceOf(InvalidLlmEventException.class);
        verify(acknowledgment, never()).acknowledge();
        verifyNoInteractions(wake);
    }
}
