package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdateKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventSink;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Recording the Git activity through the session event sink (GIT-008, CON-105). */
class SessionEventGitEvidenceAdapterTest {

    private static final UUID SESSION = UUID.randomUUID();

    private static final String OLD_SHA = "1111111111111111111111111111111111111111";

    private static final String NEW_SHA = "2222222222222222222222222222222222222222";

    private final SessionEventSink sink = mock(SessionEventSink.class);

    private final SessionEventGitEvidenceAdapter adapter = new SessionEventGitEvidenceAdapter(sink);

    @Test
    void reportsTheDurabilityOfTheSink() {
        when(sink.isDurable()).thenReturn(true);
        assertThat(adapter.isDurable()).isTrue();

        when(sink.isDurable()).thenReturn(false);
        assertThat(adapter.isDurable()).isFalse();
    }

    @Test
    void recordsTheFetch() {
        adapter.recordFetch(SESSION);

        verify(sink).append(SESSION, "GIT_FETCH", Map.of());
    }

    @Test
    void recordsEachAcceptedRefUpdateWithoutSecrets() {
        adapter.recordPushAccepted(SESSION, List.of(
                new RefUpdate("refs/heads/main", OLD_SHA, NEW_SHA, RefUpdateKind.UPDATE)), "SUBMIT", 123L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(sink).append(eq(SESSION), eq("GIT_PUSH_ACCEPTED"), payload.capture());
        assertThat(payload.getValue()).containsEntry("ref", "refs/heads/main")
                .containsEntry("oldSha", OLD_SHA).containsEntry("newSha", NEW_SHA)
                .containsEntry("kind", "UPDATE").containsEntry("clientTrigger", "SUBMIT")
                .containsEntry("packBytes", 123L);
        assertThat(payload.getValue().toString()).doesNotContain("token").doesNotContain("Basic");
    }

    @Test
    void omitsAMissingTriggerAndIgnoresAnEmptyPush() {
        adapter.recordPushAccepted(SESSION, List.of(
                new RefUpdate("refs/heads/x", OLD_SHA, NEW_SHA, RefUpdateKind.UPDATE)), null, 0L);
        adapter.recordPushAccepted(SESSION, List.<RefUpdate>of(), null, 0L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(sink).append(eq(SESSION), eq("GIT_PUSH_ACCEPTED"), payload.capture());
        assertThat(payload.getValue()).doesNotContainKey("clientTrigger");
    }

    @Test
    void recordsTheRejectionReason() {
        adapter.recordPushRejected(SESSION, "PACK_TOO_LARGE");

        verify(sink).append(SESSION, "GIT_PUSH_REJECTED", Map.of("reasonCode", "PACK_TOO_LARGE"));
        verify(sink, never()).append(eq(SESSION), eq("GIT_FETCH"), org.mockito.ArgumentMatchers.anyMap());
    }
}
