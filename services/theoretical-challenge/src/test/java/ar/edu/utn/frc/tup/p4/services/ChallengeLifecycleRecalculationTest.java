package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** CUE-02 - No se archiva un desafio con recalculos sin terminar, ni por consulta ni bajo el lock de la baja. */
class ChallengeLifecycleRecalculationTest {

    private static final UUID CHALLENGE = UUID.fromString("00000000-0000-0000-0000-00000000c002");
    private static final Instant NOW = Instant.parse("2026-11-04T12:00:00Z");
    private static final String ACTOR = "motor";

    private final ChallengeOwnerRepository owners = mock(ChallengeOwnerRepository.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final ChallengeHistoryService history = mock(ChallengeHistoryService.class);
    private final EvaluationRevisionRepository revisions = mock(EvaluationRevisionRepository.class);
    private final ChallengeLifecycleService lifecycle = new ChallengeLifecycleService(owners, contents,
            mock(ContentAccessGuard.class), history, revisions);

    @Test
    @DisplayName("CUE-02 - un recalculo pendiente es el unico impedimento y la consulta no permite archivar")
    void pendingRecalculationBlocksTheCheck() {
        when(revisions.countUnfinishedByChallengeId(CHALLENGE)).thenReturn(1L);

        assertThat(lifecycle.checkForEngine(CHALLENGE)).satisfies(check -> {
            assertThat(check.allowed()).isFalse();
            assertThat(check.reasons()).containsExactly(ChallengeLifecycleService.PENDING_RECALCULATIONS);
        });
    }

    @Test
    @DisplayName("CUE-02 - sin recalculos pendientes la consulta no agrega el motivo")
    void noPendingRecalculationAllowsTheCheck() {
        assertThat(lifecycle.checkForEngine(CHALLENGE).allowed()).isTrue();
    }

    @Test
    @DisplayName("CUE-02 - la baja revalida bajo el lock: con un recalculo pendiente da 409 y no archiva")
    void deactivationRevalidatesUnderTheLock() {
        final ChallengeOwnerEntity owner = owner();
        when(revisions.countUnfinishedByChallengeId(CHALLENGE)).thenReturn(2L);

        assertThatThrownBy(() -> lifecycle.deactivate(TestOrganizations.PRIMARY, CHALLENGE, ACTOR, NOW))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).contains(ChallengeLifecycleService.PENDING_RECALCULATIONS);
                });
        assertThat(owner.getDeactivatedAt()).isNull();
        verify(owners, never()).save(any());
        verifyNoInteractions(history);
    }

    @Test
    @DisplayName("CUE-02 - sin recalculos pendientes la baja archiva el desafio")
    void deactivationWithoutPendingWorkArchives() {
        final ChallengeOwnerEntity owner = owner();

        lifecycle.deactivate(TestOrganizations.PRIMARY, CHALLENGE, ACTOR, NOW);

        assertThat(owner.getDeactivatedAt()).isEqualTo(NOW);
        verify(owners).save(owner);
    }

    @Test
    @DisplayName("CUE-02 - repetir una baja ya aplicada es idempotente aunque haya recalculos pendientes")
    void repeatedDeactivationIsIdempotent() {
        final ChallengeOwnerEntity owner = owner();
        owner.setDeactivatedAt(NOW.minusSeconds(60));

        lifecycle.deactivate(TestOrganizations.PRIMARY, CHALLENGE, ACTOR, NOW);

        assertThat(owner.getDeactivatedAt()).isEqualTo(NOW.minusSeconds(60));
        verifyNoInteractions(revisions);
        verify(owners, never()).save(any());
    }

    private ChallengeOwnerEntity owner() {
        final ChallengeOwnerEntity owner = new ChallengeOwnerEntity(CHALLENGE, TestOrganizations.PRIMARY, "teacher",
                NOW.minusSeconds(3600));
        when(owners.findLockedByChallengeId(CHALLENGE)).thenReturn(Optional.of(owner));
        return owner;
    }
}
