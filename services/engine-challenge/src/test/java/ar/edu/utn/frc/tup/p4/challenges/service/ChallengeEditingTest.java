package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.StaleVersionException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests covering {@link ChallengeEditing} draft overwrite semantics,
 * published snapshot versioning, optimistic concurrency, and marketplace withdrawal.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class ChallengeEditingTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-10-14T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @Mock
    private ChallengeRepository challenges;
    @Mock
    private AcademicVersions versions;
    @Mock
    private ChallengeAccess access;
    @Mock
    private DefinitionValidation validation;

    @Captor
    private ArgumentCaptor<AcademicDefinition> definitionCaptor;
    @Captor
    private ArgumentCaptor<ChallengeEntity> challengeCaptor;
    @Captor
    private ArgumentCaptor<Set<VersionedField>> changedCaptor;

    private ChallengeEditing service;

    private UUID challengeId;
    private UUID authorId;
    private CurrentUser editor;

    @BeforeEach
    void setUp() {
        service = new ChallengeEditing(challenges, versions, access, validation);
        service.setClock(CLOCK);
        challengeId = UUID.randomUUID();
        authorId = UUID.randomUUID();
        editor = new CurrentUser(authorId, false, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("Update rejects stale base version with StaleVersionException even if proposed edit is identical")
    void updateRejectsStaleBaseVersion() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(3)
                .type(ChallengeType.THEORETICAL)
                .build();

        when(access.editable(challengeId, editor)).thenReturn(challenge);

        ChallengeUpdateRequest request = buildUpdateRequest("New Title", 2);

        assertThatThrownBy(() -> service.update(challengeId, request, editor))
                .isInstanceOf(StaleVersionException.class)
                .hasMessageContaining("La edición se hizo sobre la versión 2 pero la vigente es la 3");

        verifyNoInteractions(validation);
        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("Update with identical fields is a no-op that does not overwrite snapshot or save challenge")
    void updateNoOpWhenProposedDefinitionMatchesCurrent() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity currentVersion = buildVersionEntity(challengeId, 1, "Title", "Desc", "ref-100", dueDate);
        ChallengeSettings settings = ChallengeSettings.defaults();

        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);

        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "Title", "Desc", "BASIC", 2, 60, dueDate, null, null, 1);

        when(validation.settings(null, settings, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.dueDate(dueDate, dueDate, LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC)))
                .thenReturn(dueDate);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);

        ChallengeResponse response = service.update(challengeId, request, editor);

        assertThat(response).isNotNull();
        assertThat(response.title()).isEqualTo("Title");
        verify(versions, never()).overwrite(any(), any());
        verify(versions, never()).next(any(), any(), any(), any(), any());
        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("Editing a historical challenge preserves its flat XP semantics unless explicitly changed")
    void updatePreservesHistoricalXpSemanticsWhenRequestOmitsMarker() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        ChallengeEntity challenge = ChallengeEntity.builder()
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .createdAt(LocalDateTime.now())
                .build();
        ChallengeVersionEntity currentVersion = buildVersionEntity(
                challengeId, 1, "Title", "Desc", "content-1", dueDate);
        currentVersion.setXp(200);
        currentVersion.setXpSemantics(null);
        ChallengeSettings settings = withXp(200);
        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "Title", "Desc", "BASIC", 2, 60, dueDate, null, null, 1);

        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);
        when(validation.settings(null, AcademicVersions.definition(currentVersion).settings(),
                ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.dueDate(dueDate, dueDate, LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC)))
                .thenReturn(dueDate);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);
        service.update(challengeId, request, editor);

        verify(versions, never()).next(any(), any(), any(), any(), any());
        assertThat(AcademicVersions.definition(currentVersion).xpSemantics()).isEqualTo(XpSemantics.FLAT);
    }

    private static ChallengeSettings withXp(int xp) {
        ChallengeSettings defaults = ChallengeSettings.defaults();
        return new ChallengeSettings(defaults.latePolicy(), defaults.latePenaltyPercent(),
                defaults.timeLimitMinutes(), defaults.onTimeLimit(), defaults.cooldownMinutes(),
                defaults.gradingMode(), defaults.maxScore(), defaults.thresholdInclusive(),
                defaults.scoreRounding(), defaults.countedAttempt(),
                defaults.coins(), xp, defaults.qualityVariationEnabled(), defaults.aiAdjustmentEnabled(),
                defaults.itemsAllowed(), defaults.allowedItemEffects(), defaults.maxItemsPerAttempt(),
                defaults.llmAllowed(), defaults.llmComplexity(), null, defaults.resultsVisibility(),
                defaults.correctionRelease());
    }

    @Test
    @DisplayName("Moving a draft opening date clears its pending retry")
    void movingDraftOpeningDateClearsRetry() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime oldOpening = LocalDateTime.of(2026, 10, 20, 10, 0);
        LocalDateTime newOpening = oldOpening.plusDays(1);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .opensAt(oldOpening)
                .openingRetryAt(oldOpening.plusHours(1))
                .build();
        ChallengeVersionEntity currentVersion = buildVersionEntity(
                challengeId, 1, "Title", "Desc", "ref-100", dueDate);
        ChallengeSettings settings = ChallengeSettings.defaults();
        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "Title", "Desc", "BASIC", 2, 60, dueDate, newOpening, null, 1);

        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);
        when(validation.settings(null, settings, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.dueDate(dueDate, dueDate, LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC)))
                .thenReturn(dueDate);
        when(validation.opensAt(newOpening, dueDate, LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC)))
                .thenReturn(newOpening);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);
        ChallengeVersionEntity advancedVersion =
                buildVersionEntity(challengeId, 2, "Title", "Desc", "ref-100", dueDate);
        when(versions.advance(eq(currentVersion), any())).thenReturn(advancedVersion);

        service.update(challengeId, request, editor);

        assertThat(challenge.getOpensAt()).isEqualTo(newOpening);
        assertThat(challenge.getOpeningRetryAt()).isNull();
        // The single snapshot renumbers so a stale editor gets 409; no version row is created.
        assertThat(challenge.getCurrentVersion()).isEqualTo(2);
        verify(versions, never()).next(any(), any(), any(), any(), any());
        verify(challenges, atLeastOnce()).save(challenge);
    }

    @Test
    @DisplayName("Rejects adding an opening date to a published challenge that is already open")
    void rejectsSchedulingPublishedChallengeThatIsAlreadyOpen() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime newOpening = LocalDateTime.of(2026, 10, 20, 10, 0);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .build();
        ChallengeVersionEntity currentVersion = buildVersionEntity(
                challengeId, 1, "Title", "Desc", "ref-100", dueDate);
        ChallengeSettings settings = ChallengeSettings.defaults();
        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "Title", "Desc", "BASIC", 2, 60, dueDate, newOpening, null, 1);

        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);
        when(validation.settings(null, settings, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.dueDate(dueDate, dueDate, LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC)))
                .thenReturn(dueDate);
        when(validation.opensAt(newOpening, dueDate, LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC)))
                .thenReturn(newOpening);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);

        assertThatThrownBy(() -> service.update(challengeId, request, editor))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("opensAt cannot be set on a challenge that is already open");

        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("Update on DRAFT renumbers the single snapshot in place so current_version moves")
    void updateDraftRenumbersSingleSnapshotInPlace() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity currentVersion = buildVersionEntity(challengeId, 1, "Old Title", "Desc", null, dueDate);
        ChallengeVersionEntity advancedVersion = buildVersionEntity(challengeId, 2, "New Title", "Desc", null, dueDate);
        ChallengeSettings settings = ChallengeSettings.defaults();

        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);

        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "New Title", "Desc", "BASIC", 2, 60, dueDate, null, null, 1);

        when(validation.settings(null, settings, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.dueDate(dueDate, dueDate, LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC)))
                .thenReturn(dueDate);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);
        when(versions.advance(eq(currentVersion), definitionCaptor.capture())).thenReturn(advancedVersion);

        ChallengeResponse response = service.update(challengeId, request, editor);

        assertThat(response.title()).isEqualTo("New Title");
        // current_version must move: a stale editor holding base_version 1 is rejected from now on.
        assertThat(challenge.getCurrentVersion()).isEqualTo(2);
        assertThat(challenge.getUpdatedAt()).isNotNull();

        AcademicDefinition savedDef = definitionCaptor.getValue();
        assertThat(savedDef.title()).isEqualTo("New Title");
        assertThat(savedDef.contentReference()).isNull(); // Preserved null content reference

        verify(versions, never()).next(any(), any(), any(), any(), any());
        verify(versions, never()).overwrite(any(), any());
        verify(challenges).save(challenge);
    }

    @Test
    @DisplayName("An opening-only draft edit renumbers too, so current_version still moves")
    void openingOnlyDraftEditRenumbersTheSingleSnapshot() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime opensAt = LocalDateTime.of(2026, 11, 30, 0, 0);
        LocalDateTime now = LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity currentVersion = buildVersionEntity(challengeId, 1, "Old Title", "Desc", null, dueDate);
        ChallengeVersionEntity advancedVersion = buildVersionEntity(challengeId, 2, "Old Title", "Desc", null, dueDate);
        ChallengeSettings settings = ChallengeSettings.defaults();

        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);
        when(validation.settings(null, settings, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.dueDate(dueDate, dueDate, now)).thenReturn(dueDate);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);
        when(validation.opensAt(opensAt, dueDate, now)).thenReturn(opensAt);
        when(versions.advance(eq(currentVersion), any())).thenReturn(advancedVersion);

        // The body equals the current version: only the opening moves, so no academic field
        // changes and apply returns without renumbering by itself.
        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "Old Title", "Desc", "BASIC", 2, 60, dueDate, opensAt, null, 1);

        ChallengeResponse response = service.update(challengeId, request, editor);

        assertThat(challenge.getOpensAt()).isEqualTo(opensAt);
        assertThat(challenge.getCurrentVersion()).isEqualTo(2);
        assertThat(response.currentVersion()).isEqualTo(2);
        verify(versions, never()).next(any(), any(), any(), any(), any());
        verify(versions, never()).overwrite(any(), any());
        verify(challenges, atLeastOnce()).save(challenge);
    }

    @Test
    @DisplayName("A stale editor gets409 after an opening-only edit renumbered the draft")
    void staleEditorIsRejectedAfterAnOpeningOnlyEdit() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime opensAt = LocalDateTime.of(2026, 11, 30, 0, 0);
        LocalDateTime now = LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity currentVersion = buildVersionEntity(challengeId, 1, "Old Title", "Desc", null, dueDate);
        ChallengeVersionEntity advancedVersion = buildVersionEntity(challengeId, 2, "Old Title", "Desc", null, dueDate);
        ChallengeSettings settings = ChallengeSettings.defaults();

        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);
        when(validation.settings(null, settings, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.dueDate(dueDate, dueDate, now)).thenReturn(dueDate);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);
        when(validation.opensAt(opensAt, dueDate, now)).thenReturn(opensAt);
        when(versions.advance(eq(currentVersion), any())).thenReturn(advancedVersion);

        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "Old Title", "Desc", "BASIC", 2, 60, dueDate, opensAt, null, 1);
        service.update(challengeId, request, editor);
        assertThat(challenge.getCurrentVersion()).isEqualTo(2);

        // The same editor retries with the base it still holds: the draft already renumbered.
        assertThatThrownBy(() -> service.update(challengeId, request, editor))
                .isInstanceOf(StaleVersionException.class);
    }

    @Test
    @DisplayName("Update on PUBLISHED challenge creates next historical snapshot and increments current version")
    void updatePublishedCreatesNextVersionSnapshot() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.THEORETICAL)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity currentVersion = buildVersionEntity(challengeId, 1, "Title v1", "Desc", "content-1", dueDate);
        LocalDateTime newDueDate = dueDate.plusDays(1);
        ChallengeVersionEntity nextVersion = buildVersionEntity(
                challengeId, 2, "Title v2", "Desc", "content-1", newDueDate);
        ChallengeSettings settings = ChallengeSettings.defaults();

        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);

        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "Title v2", "Desc", "BASIC", 2, 60, newDueDate, null, null, 1);

        when(validation.settings(null, settings, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.dueDate(newDueDate, dueDate, LocalDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC)))
                .thenReturn(newDueDate);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);
        when(versions.next(eq(currentVersion), definitionCaptor.capture(), any(), eq(authorId), any(LocalDateTime.class)))
                .thenReturn(nextVersion);

        ChallengeResponse response = service.update(challengeId, request, editor);

        assertThat(response.title()).isEqualTo("Title v2");
        assertThat(challenge.getCurrentVersion()).isEqualTo(2);
        assertThat(challenge.getUpdatedAt()).isNotNull();

        AcademicDefinition savedDef = definitionCaptor.getValue();
        assertThat(savedDef.title()).isEqualTo("Title v2");
        assertThat(savedDef.contentReference()).isEqualTo("content-1"); // Preserved content reference
        assertThat(savedDef.dueDate()).isEqualTo(newDueDate);

        verify(versions, never()).overwrite(any(), any());
        verify(challenges).save(challenge);
    }

    @Test
    @DisplayName("Update cannot switch the AI back on for the IDE tutorial")
    void updateKeepsTheAiOffForTheIdeTutorial() {
        LocalDateTime dueDate = LocalDateTime.of(2026, 12, 1, 0, 0);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .type(ChallengeType.PRACTICAL)
                .ideTutorial(true)
                .createdAt(LocalDateTime.now())
                .build();
        ChallengeVersionEntity currentVersion = buildVersionEntity(challengeId, 1, "Title v1", "Desc", "c-1", dueDate);
        ChallengeVersionEntity nextVersion = buildVersionEntity(
                challengeId, 2, "Title v2", "Desc", "c-1", dueDate.plusDays(1));
        ChallengeSettings aiOn = ChallengeSettings.defaults();
        when(access.editable(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(currentVersion);
        ChallengeUpdateRequest request = new ChallengeUpdateRequest(
                "Title v2", "Desc", "BASIC", 2, 60, dueDate.plusDays(1), null, null, 1);
        when(validation.settings(any(), any(), eq(ChallengeType.PRACTICAL))).thenReturn(aiOn);
        when(validation.dueDate(any(), any(), any())).thenReturn(dueDate.plusDays(1));
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(eq(60), any(ChallengeSettings.class))).thenReturn(60);
        when(versions.next(eq(currentVersion), definitionCaptor.capture(), any(), eq(authorId),
                any(LocalDateTime.class))).thenReturn(nextVersion);

        service.update(challengeId, request, editor);

        ChallengeSettings saved = definitionCaptor.getValue().settings();
        assertThat(saved.llmAllowed()).isFalse();
        assertThat(saved.tutorMode()).isNull();
        assertThat(saved.aiAdjustmentEnabled()).isFalse();
    }

    @Test
    @DisplayName("ConfirmContent rejects non-DRAFT challenge with IllegalStateException")
    void confirmContentRejectsNonDraftChallenge() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.PUBLISHED)
                .type(ChallengeType.THEORETICAL)
                .build();

        assertThatThrownBy(() -> service.confirmContent(challenge))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("First content requires a draft challenge");

        verifyNoInteractions(versions);
        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("ConfirmContent for theoretical challenge is idempotent when contentReference already exists")
    void confirmContentTheoreticalIdempotentWhenAlreadyPresent() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.DRAFT)
                .type(ChallengeType.THEORETICAL)
                .build();

        ChallengeVersionEntity currentVersion = buildVersionEntity(challengeId, 1, "Title", "Desc", "already-set-ref", null);
        when(versions.current(challenge)).thenReturn(currentVersion);

        service.confirmContent(challenge);

        verify(versions, never()).overwrite(any(), any());
        verify(versions, never()).next(any(), any(), any(), any(), any());
        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("ConfirmContent for theoretical draft attaches challenge ID when contentReference was null")
    void confirmContentTheoreticalAttachesChallengeId() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.DRAFT)
                .type(ChallengeType.THEORETICAL)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity currentVersion = buildVersionEntity(challengeId, 1, "Title", "Desc", null, null);
        ChallengeVersionEntity overwrittenVersion = buildVersionEntity(
                challengeId, 1, "Title", "Desc", challengeId.toString(), null);

        when(versions.current(challenge)).thenReturn(currentVersion);
        when(versions.overwrite(eq(currentVersion), definitionCaptor.capture())).thenReturn(overwrittenVersion);

        service.confirmContent(challenge);

        assertThat(definitionCaptor.getValue().contentReference()).isEqualTo(challengeId.toString());
        verify(challenges).save(challenge);
    }

    @Test
    @DisplayName("ConfirmContent for practical draft attaches challenge ID regardless of prior content reference")
    void confirmContentPracticalAttachesChallengeId() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .status(ChallengeStatus.DRAFT)
                .type(ChallengeType.PRACTICAL)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity currentVersion = buildVersionEntity(
                challengeId, 1, "Practical Title", "Desc", "old-ref", null);
        ChallengeVersionEntity overwrittenVersion = buildVersionEntity(
                challengeId, 1, "Practical Title", "Desc", challengeId.toString(), null);

        when(versions.current(challenge)).thenReturn(currentVersion);
        when(versions.overwrite(eq(currentVersion), definitionCaptor.capture())).thenReturn(overwrittenVersion);

        service.confirmContent(challenge);

        assertThat(definitionCaptor.getValue().contentReference()).isEqualTo(challengeId.toString());
        verify(challenges).save(challenge);
    }

    @Test
    @DisplayName("SetClock ignores null clock and preserves existing configuration")
    void setClockIgnoresNull() {
        service.setClock(null);
        // Does not throw NPE, clock remains functional
        ChallengeUpdateRequest request = buildUpdateRequest("Title", 1);
        when(access.editable(challengeId, editor)).thenThrow(new ChallengeNotFoundException(challengeId));

        assertThatThrownBy(() -> service.update(challengeId, request, editor))
                .isInstanceOf(ChallengeNotFoundException.class);
    }

    private ChallengeUpdateRequest buildUpdateRequest(String title, int baseVersion) {
        return new ChallengeUpdateRequest(title, "Description", "BASIC", 3, 70, null, null, null, baseVersion);
    }

    private ChallengeVersionEntity buildVersionEntity(
            UUID challenge, int versionNumber, String title, String description, String contentReference, LocalDateTime dueDate) {
        return ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challenge)
                .versionNumber(versionNumber)
                .title(title)
                .description(description)
                .difficulty(ChallengeDifficulty.BASIC)
                                .retries(2)
                .approvalThreshold(60)
                .dueDate(dueDate)
                .contentReference(contentReference)
                .createdBy(authorId)
                .createdAt(LocalDateTime.now())
                .build();
    }
}
