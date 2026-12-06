package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationDispatcher;
import ar.edu.utn.frc.tup.p4.llm.authoring.AuthoringStatusEvent;
import ar.edu.utn.frc.tup.p4.llm.authoring.AuthoringStatusEventParser;
import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthoringStatusListenerTest {

    private static final UUID REQUEST = UUID.randomUUID();
    private static final UUID COHORT = UUID.randomUUID();
    private static final UUID CHALLENGE = UUID.randomUUID();

    @Mock
    private AuthoringStatusEventParser parser;
    @Mock
    private AuthoringOperationDispatcher dispatcher;
    @Mock
    private Acknowledgment acknowledgment;

    @Test
    void settlesTheOperationAndAcknowledgesAfterwards() {
        when(parser.parse(any())).thenReturn(Optional.of(new AuthoringStatusEvent(UUID.randomUUID(),
                UUID.randomUUID(), REQUEST, COHORT, CHALLENGE, "READY", null)));

        new AuthoringStatusListener(parser, dispatcher).onEvent(record(), acknowledgment);

        verify(dispatcher).onRemoteStatus(REQUEST.toString(), COHORT.toString(), CHALLENGE.toString(), "READY",
                null);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acknowledgesAnUnownedEventWithoutTouchingTheDispatcher() {
        when(parser.parse(any())).thenReturn(Optional.empty());

        new AuthoringStatusListener(parser, dispatcher).onEvent(record(), acknowledgment);

        verifyNoInteractions(dispatcher);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void doesNotAcknowledgeAnInvalidEventSoItIsRetriedAndDeadLettered() {
        when(parser.parse(any())).thenThrow(new InvalidLlmEventException("invalid"));

        assertThatThrownBy(() -> new AuthoringStatusListener(parser, dispatcher).onEvent(record(), acknowledgment))
                .isInstanceOf(InvalidLlmEventException.class);

        verify(acknowledgment, never()).acknowledge();
        verifyNoInteractions(dispatcher);
    }

    private static ConsumerRecord<String, String> record() {
        ConsumerRecord<String, String> record = new ConsumerRecord<>("llm.events", 0, 0L, REQUEST.toString(), "{}");
        record.headers().add(new RecordHeader("eventType", "AUTHORING_CHANGESET_READY"
                .getBytes(StandardCharsets.UTF_8)));
        return record;
    }
}
