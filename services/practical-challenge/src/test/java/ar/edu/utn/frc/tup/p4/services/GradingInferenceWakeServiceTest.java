package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingReviewContract;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GradingInferenceWakeServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-13T12:00:00Z");
    private static final String ATTEMPT = "attempt-1";
    private final LlmGradingInferenceJpaRepository inferences = mock(LlmGradingInferenceJpaRepository.class);
    private final GradingInferenceWakeService service =
            new GradingInferenceWakeService(inferences, Clock.fixed(NOW, ZoneOffset.UTC));

    private static LlmGradingInferenceEntity row(UUID id, int attemptNo) {
        LlmGradingInferenceEntity row = mock(LlmGradingInferenceEntity.class);
        when(row.getId()).thenReturn(id);
        when(row.getAttemptNo()).thenReturn(attemptNo);
        return row;
    }

    @Test
    void wakesTheRowOfAFirstCallThroughItsOwnIdentity() {
        UUID id = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        var rows = List.of(row(other, 1), row(id, 1));
        when(inferences.findAllByAttemptIdOrderById(ATTEMPT)).thenReturn(rows);
        when(inferences.wakeRecovery(id, NOW)).thenReturn(1);

        assertThat(service.wake(id, ATTEMPT)).isEqualTo(1);
        verify(inferences, never()).wakeRecovery(other, NOW);
    }

    @Test
    void wakesTheRowOfARetryThroughItsDerivedWireIdentity() {
        UUID id = UUID.randomUUID();
        var rows = List.of(row(id, 2));
        when(inferences.findAllByAttemptIdOrderById(ATTEMPT)).thenReturn(rows);
        when(inferences.wakeRecovery(id, NOW)).thenReturn(1);

        assertThat(service.wake(GradingWireRequest.wireInferenceId(id, 2), ATTEMPT)).isEqualTo(1);
        assertThat(service.wake(id, ATTEMPT)).isZero();
    }

    @Test
    void wakesTheCorrectionWhenItsSemanticReviewEnds() {
        UUID id = UUID.randomUUID();
        UUID review = UUID.nameUUIDFromBytes((id + ":" + GradingReviewContract.TEMPLATE)
                .getBytes(StandardCharsets.UTF_8));
        var rows = List.of(row(id, 1));
        when(inferences.findAllByAttemptIdOrderById(ATTEMPT)).thenReturn(rows);
        when(inferences.wakeRecovery(id, NOW)).thenReturn(1);

        assertThat(service.wake(review, ATTEMPT)).isEqualTo(1);
    }

    @Test
    void withoutAnAttemptReferenceOnlyTheLedgerIdentityIsLookedUp() {
        UUID id = UUID.randomUUID();
        var found = Optional.of(row(id, 1));
        when(inferences.findById(id)).thenReturn(found);
        when(inferences.wakeRecovery(id, NOW)).thenReturn(1);

        assertThat(service.wake(id, null)).isEqualTo(1);
        assertThat(service.wake(id, " ")).isEqualTo(1);
        verify(inferences, never()).findAllByAttemptIdOrderById(any());
    }

    @Test
    void anUnknownOrAlreadyFinishedInferenceChangesNothing() {
        UUID unknown = UUID.randomUUID();
        UUID finished = UUID.randomUUID();
        when(inferences.findById(unknown)).thenReturn(Optional.empty());
        var rows = List.of(row(finished, 1));
        when(inferences.findAllByAttemptIdOrderById(ATTEMPT)).thenReturn(rows);
        when(inferences.wakeRecovery(finished, NOW)).thenReturn(0);

        assertThat(service.wake(unknown, null)).isZero();
        assertThat(service.wake(finished, ATTEMPT)).isZero();
    }
}
