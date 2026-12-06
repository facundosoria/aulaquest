package ar.edu.utn.frc.tup.p4.llm.score;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorAiProperties;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LlmNoChatTerminalTest {

    private static final UUID ATTEMPT_ID = UUID.fromString("8be1f600-32c8-4526-8a9f-8f16982bc33c");
    private static final KafkaCorrelationContext.Correlation CORRELATION =
            new KafkaCorrelationContext.Correlation("trace", "request");

    @Mock
    private LlmScoreProcessor processor;

    private MotorAiProperties properties;
    private LlmNoChatTerminal terminal;

    @BeforeEach
    void buildsTheTerminal() {
        properties = new MotorAiProperties();
        terminal = new LlmNoChatTerminal(properties, processor);
    }

    @Test
    void doesNothingUntilBothRolloutGatesAreOpen() {
        assertThat(terminal.derive(ATTEMPT_ID, CORRELATION)).isFalse();

        properties.setEnabled(true);
        assertThat(terminal.derive(ATTEMPT_ID, CORRELATION)).isFalse();

        properties.setEnabled(false);
        properties.setNoChatTerminalEnabled(true);
        assertThat(terminal.derive(ATTEMPT_ID, CORRELATION)).isFalse();

        verifyNoInteractions(processor);
    }

    @Test
    void storesTheResultWhenMotorDeliveryAndTheNoChatGateAreEnabled() {
        properties.setEnabled(true);
        properties.setNoChatTerminalEnabled(true);
        when(processor.applyNoChat(ATTEMPT_ID, CORRELATION)).thenReturn(true);

        assertThat(terminal.derive(ATTEMPT_ID, CORRELATION)).isTrue();

        verify(processor).applyNoChat(ATTEMPT_ID, CORRELATION);
    }

    @Test
    void reportsThatNothingWasStoredWhenTheResultAlreadyExists() {
        properties.setEnabled(true);
        properties.setNoChatTerminalEnabled(true);
        when(processor.applyNoChat(ATTEMPT_ID, CORRELATION)).thenReturn(false);

        assertThat(terminal.derive(ATTEMPT_ID, CORRELATION)).isFalse();
    }

    @Test
    void readsTheIdentityFromTheAttemptEntity() {
        properties.setEnabled(true);
        properties.setNoChatTerminalEnabled(true);
        when(processor.applyNoChat(ATTEMPT_ID, CORRELATION)).thenReturn(true);

        assertThat(terminal.derive(AttemptEntity.builder().id(ATTEMPT_ID.toString()).build(), CORRELATION)).isTrue();
    }

    @Test
    void theNoChatGateIsClosedByDefault() {
        assertThat(new MotorAiProperties().isNoChatTerminalEnabled()).isFalse();
    }
}
