package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.PktLineRefUpdateParser;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdateKind;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Head reconciliation from an accepted push (GIT-009, GIT-014). */
class AttemptGitHeadAdapterTest {

    private static final String ATTEMPT = "attempt-1";

    private static final String OLD_SHA = "1111111111111111111111111111111111111111";

    private static final String NEW_SHA = "2222222222222222222222222222222222222222";

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final AttemptGitHeadAdapter adapter = new AttemptGitHeadAdapter(attempts);

    private AttemptEntity attempt() {
        return AttemptEntity.builder().repositoryUrl("https://github.com/org/repo").build();
    }

    @Test
    void updatesTheHeadFromTheDeliveryBranch() {
        AttemptEntity attempt = attempt();
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));

        adapter.reconcileHead(ATTEMPT, List.of(
                new RefUpdate("refs/heads/main", OLD_SHA, NEW_SHA, RefUpdateKind.UPDATE)));

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attempts).save(saved.capture());
        assertThat(saved.getValue().getHeadSha()).isEqualTo(NEW_SHA);
        verify(attempts, never()).findById(any());
    }

    @Test
    void ignoresAnotherBranchADeletionAndAnEmptyPush() {
        adapter.reconcileHead(ATTEMPT, List.of(
                new RefUpdate("refs/heads/other", OLD_SHA, NEW_SHA, RefUpdateKind.UPDATE)));
        adapter.reconcileHead(ATTEMPT, List.of(
                new RefUpdate("refs/heads/main", NEW_SHA, PktLineRefUpdateParser.ZERO_SHA, RefUpdateKind.DELETE)));
        adapter.reconcileHead(ATTEMPT, List.of());

        verify(attempts, never()).save(any());
        verify(attempts, never()).findById(any());
    }

    @Test
    void doesNothingWhenTheAttemptIsMissing() {
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.empty());

        adapter.reconcileHead(ATTEMPT, List.of(
                new RefUpdate("refs/heads/main", OLD_SHA, NEW_SHA, RefUpdateKind.UPDATE)));

        verify(attempts, never()).save(any());
    }
}
