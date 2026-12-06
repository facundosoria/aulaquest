package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Assessment identity mapping; durable replay is exercised against the database. */
class AssessmentTutorServiceTest {
    private final TutorMessageService messages = mock(TutorMessageService.class);
    private final AssessmentTutorService service = new AssessmentTutorService(messages);
    private final SessionPrincipal principal = new SessionPrincipal(UUID.randomUUID(), "attempt", "student",
            "key", "public-key", Set.of());
    private final UUID requestId = UUID.randomUUID();
    private final TutorMessage response = new TutorMessage("Try a small example", TutorState.COMPLETED, "conversation");

    @Test
    void delegatesRetriesWithTheSameTrustedIdentityAndStableKey() {
        when(messages.sendMessage(any(TutorInteractionRequest.class))).thenReturn(response);
        assertThat(service.send(principal, requestId, "  Help  ")).isEqualTo(response);
        assertThat(service.send(principal, requestId, "Help")).isEqualTo(response);
        ArgumentCaptor<TutorInteractionRequest> requests = ArgumentCaptor.forClass(TutorInteractionRequest.class);
        verify(messages, times(2)).sendMessage(requests.capture());
        UUID stable = UUID.nameUUIDFromBytes((principal.sessionId() + ":" + requestId).getBytes(StandardCharsets.UTF_8));
        var expected = new TutorInteractionRequest("attempt", "student", "Help", stable, principal.sessionId(), requestId);
        assertThat(requests.getAllValues()).containsExactly(expected, expected);
    }

    @Test
    void scopesTheSameClientIdentifierByAssessmentSession() {
        when(messages.sendMessage(any(TutorInteractionRequest.class))).thenReturn(response);
        service.send(principal, requestId, "Help");
        var other = new SessionPrincipal(UUID.randomUUID(), "attempt", "student", "key", "public-key", Set.of());
        service.send(other, requestId, "Help");
        ArgumentCaptor<TutorInteractionRequest> requests = ArgumentCaptor.forClass(TutorInteractionRequest.class);
        verify(messages, times(2)).sendMessage(requests.capture());
        assertThat(requests.getAllValues().get(0).upstreamKey())
                .isNotEqualTo(requests.getAllValues().get(1).upstreamKey());
    }

    @Test
    void forwardsTheSelectedMaterialWithoutChangingTheStableKey() {
        when(messages.sendMessage(any(TutorInteractionRequest.class))).thenReturn(response);
        service.send(principal, requestId, "Help", java.util.List.of("doc-1"));
        service.send(principal, requestId, "Help");
        ArgumentCaptor<TutorInteractionRequest> requests = ArgumentCaptor.forClass(TutorInteractionRequest.class);
        verify(messages, times(2)).sendMessage(requests.capture());
        assertThat(requests.getAllValues().get(0).documentIds()).containsExactly("doc-1");
        assertThat(requests.getAllValues().get(1).documentIds()).isNull();
        assertThat(requests.getAllValues().get(0).upstreamKey())
                .isEqualTo(requests.getAllValues().get(1).upstreamKey());
    }
}
