package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeHistoryService;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.services.ChallengeOriginPort;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * H-63 - Restaurar con los puntajes de una entrada del historial exige un snapshot que cubra todas las preguntas
 * de la version: si no, 422 y nada se compone (no se mezclan dos momentos).
 */
class BankContentComposerRestoreTest {

    private static final UUID ORGANIZATION = UUID.fromString("7c3b9e10-0000-4000-8000-000000000001");
    private static final UUID CHALLENGE = UUID.fromString("7c3b9e10-0000-4000-8000-000000000002");
    private static final UUID SOURCE = UUID.fromString("7c3b9e10-0000-4000-8000-000000000003");
    private static final String TEACHER = "42";
    private static final long ENTRY = 9L;

    private final ChallengeHistoryService history = mock(ChallengeHistoryService.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final ChallengeLifecycleService lifecycle = mock(ChallengeLifecycleService.class);
    private final ContentAccessGuard access = mock(ContentAccessGuard.class);
    private final BankContentComposer composer = new BankContentComposer(
            mock(ItemVersionRepository.class), mock(ItemRepository.class), mock(ItemAuditRepository.class), contents,
            mock(ChallengeOwnerRepository.class), mock(ContentPersistedNotifier.class), mock(WizardQuizRules.class),
            mock(CourseCohortBinding.class), mock(CourseBankGuard.class), history, access, lifecycle,
            mock(ChallengeOriginPort.class), mock(AttemptDrawnItemRepository.class));

    @Test
    @DisplayName("H-63: un snapshot que no trae todas las preguntas de la version es 422 y no compone nada")
    void aSnapshotThatMissesAnItemIsRejectedBeforeComposing() {
        final ContentEntity source = contentWithItems(11L, 12L);
        when(contents.findById(SOURCE)).thenReturn(Optional.of(source));
        when(contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE)).thenReturn(Optional.of(source));
        when(history.pointsAfter(ORGANIZATION, CHALLENGE, SOURCE, ENTRY))
                .thenReturn(Map.of(11L, new BigDecimal("50")));

        assertThatThrownBy(() -> composer.restore(ORGANIZATION, TEACHER, CHALLENGE, SOURCE, ENTRY))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_HISTORY_SNAPSHOT_INVALID);
                    assertThat(ex.getStatusCode().value()).isEqualTo(422);
                });
        verify(access).requireContentEditor(any(), eq(TEACHER));
    }

    private ContentEntity contentWithItems(final Long... itemVersionIds) {
        final ContentEntity source = mock(ContentEntity.class);
        when(source.getChallengeId()).thenReturn(CHALLENGE);
        when(source.getOrganizationId()).thenReturn(ORGANIZATION);
        final List<ContentItemEntity> items = Arrays.stream(itemVersionIds).map(id -> {
            final ItemVersionEntity version = mock(ItemVersionEntity.class);
            when(version.getId()).thenReturn(id);
            final ContentItemEntity item = mock(ContentItemEntity.class);
            when(item.getItemVersion()).thenReturn(version);
            return item;
        }).toList();
        when(source.getItems()).thenReturn(items);
        return source;
    }
}
