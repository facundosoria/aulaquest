package ar.edu.utn.frc.tup.p4.challenges.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.StaleVersionException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/** Snapshot persistence boundaries and stale-version translation. */
@ExtendWith(MockitoExtension.class)
class AcademicVersionsTest {
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID EDITOR_ID = UUID.randomUUID();
    private static final LocalDateTime NOW = LocalDateTime.of(2030, 2, 3, 4, 5);
    private static final AcademicDefinition DEFINITION = new AcademicDefinition("Graphs", "Traverse a graph",
            ChallengeDifficulty.ADVANCED, 3, 70, "content-1", LocalDateTime.of(2030, 3, 1, 12, 0),
            ChallengeSettings.defaults(), XpSemantics.FLAT);

    @Mock
    private ChallengeVersionRepository rows;
    private AcademicVersions versions;

    @BeforeEach
    void setUp() {
        versions = new AcademicVersions(rows);
    }

    @Test
    void initialPersistsACompleteVersionOneWithoutInventedChanges() {
        when(rows.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeVersionEntity saved = versions.initial(CHALLENGE_ID, DEFINITION, EDITOR_ID, NOW);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getChallengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(saved.getVersionNumber()).isEqualTo(1);
        assertThat(saved.getChangedFields()).isEmpty();
        assertThat(saved.getCreatedBy()).isEqualTo(EDITOR_ID);
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(AcademicVersions.definition(saved)).isEqualTo(DEFINITION);
    }

    @Test
    void persistsTheVersionedXpSemanticsMarker() {
        AcademicDefinition proportional = new AcademicDefinition(DEFINITION.title(), DEFINITION.description(),
                DEFINITION.difficulty(), DEFINITION.retries(), DEFINITION.approvalThreshold(),
                DEFINITION.contentReference(), DEFINITION.dueDate(), DEFINITION.settings(),
                XpSemantics.MAX_PROPORTIONAL);
        when(rows.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeVersionEntity saved = versions.initial(CHALLENGE_ID, proportional, EDITOR_ID, NOW);

        assertThat(saved.getXpSemantics()).isEqualTo(XpSemantics.MAX_PROPORTIONAL);
        assertThat(AcademicVersions.definition(saved).xpSemantics()).isEqualTo(XpSemantics.MAX_PROPORTIONAL);
    }

    @Test
    void historicalRowsWithoutMarkerReadAsFlat() {
        ChallengeVersionEntity historical = ChallengeVersionEntity.builder().challengeId(CHALLENGE_ID)
                .versionNumber(1).title("Historical").xpSemantics(null).build();

        assertThat(AcademicVersions.definition(historical).xpSemantics()).isEqualTo(XpSemantics.FLAT);
    }

    @Test
    void nextIncrementsExactlyOnceAndKeepsTheSuppliedChangeSet() {
        ChallengeVersionEntity previous = ChallengeVersionEntity.builder().challengeId(CHALLENGE_ID)
                .versionNumber(7).build();
        when(rows.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ChallengeVersionEntity saved = versions.next(previous, DEFINITION,
                EnumSet.of(VersionedField.TITLE, VersionedField.RETRIES), EDITOR_ID, NOW);

        assertThat(saved.getVersionNumber()).isEqualTo(8);
        assertThat(saved.getChangedFields()).containsExactlyInAnyOrder(VersionedField.TITLE, VersionedField.RETRIES);
        assertThat(AcademicVersions.definition(saved)).isEqualTo(DEFINITION);
    }

    @Test
    void nextTranslatesOnlyTheUniquenessRaceIntoAStaleVersion() {
        ChallengeVersionEntity previous = ChallengeVersionEntity.builder().challengeId(CHALLENGE_ID)
                .versionNumber(2).build();
        when(rows.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> versions.next(previous, DEFINITION, EnumSet.of(VersionedField.TITLE), EDITOR_ID, NOW))
                .isInstanceOf(StaleVersionException.class).hasCauseInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void numberedDoesNotSubstituteAnotherVersionWhenTheExactRowIsMissing() {
        when(rows.findByChallengeIdAndVersionNumber(CHALLENGE_ID, 4)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> versions.numbered(CHALLENGE_ID, 4))
                .isInstanceOf(ChallengeVersionNotFoundException.class);
    }

    @Test
    void overwriteMutatesTheExistingIdentityRatherThanCreatingASnapshot() {
        UUID versionId = UUID.randomUUID();
        ChallengeVersionEntity existing = ChallengeVersionEntity.builder().id(versionId).challengeId(CHALLENGE_ID)
                .versionNumber(1).title("old").build();
        when(rows.save(existing)).thenReturn(existing);

        assertThat(versions.overwrite(existing, DEFINITION)).isSameAs(existing);
        assertThat(existing.getId()).isEqualTo(versionId);
        assertThat(existing.getVersionNumber()).isEqualTo(1);
        assertThat(AcademicVersions.definition(existing)).isEqualTo(DEFINITION);
        ArgumentCaptor<ChallengeVersionEntity> saved = ArgumentCaptor.forClass(ChallengeVersionEntity.class);
        verify(rows).save(saved.capture());
        assertThat(saved.getValue()).isSameAs(existing);
    }

    @Test
    void advanceWritesTheDefinitionAndMovesTheNumberInPlaceWithoutASnapshot() {
        UUID versionId = UUID.randomUUID();
        ChallengeVersionEntity existing = ChallengeVersionEntity.builder().id(versionId).challengeId(CHALLENGE_ID)
                .versionNumber(1).title("old").build();
        when(rows.saveAndFlush(existing)).thenReturn(existing);

        ChallengeVersionEntity saved = versions.advance(existing, DEFINITION);

        // Same identity, advanced number: the row carries the new values and the new number.
        assertThat(saved).isSameAs(existing);
        assertThat(saved.getId()).isEqualTo(versionId);
        assertThat(saved.getVersionNumber()).isEqualTo(2);
        assertThat(saved.getTitle()).isEqualTo("Graphs");
        assertThat(AcademicVersions.definition(saved)).isEqualTo(DEFINITION);
        verify(rows).saveAndFlush(existing);
        verify(rows, never()).save(any());
    }

    @Test
    void advanceTranslatesTheUniquenessRaceIntoAStaleVersion() {
        ChallengeVersionEntity draft = ChallengeVersionEntity.builder().challengeId(CHALLENGE_ID)
                .versionNumber(1).build();
        when(rows.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> versions.advance(draft, DEFINITION))
                .isInstanceOf(StaleVersionException.class)
                .hasCauseInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("version 2");
    }
}
