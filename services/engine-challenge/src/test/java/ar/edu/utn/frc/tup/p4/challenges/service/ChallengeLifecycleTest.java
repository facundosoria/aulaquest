package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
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
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidStateTransitionException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalArchiveException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

/**
 * Unit tests covering {@link ChallengeLifecycle} draft creation, publication preconditions,
 * state transition validation, and marketplace sharing withdrawal upon archival.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class ChallengeLifecycleTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-14T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    @Mock
    private ChallengeRepository challenges;
    @Mock
    private AcademicVersions versions;
    @Mock
    private ContentConfirmation content;
    @Mock
    private DefinitionValidation validation;
    @Mock
    private GatewayPracticalChallengeClient practicalAuthoring;
    @Mock
    private ChallengeDraftTransactions draftTransactions;
    @Mock
    private ChallengeCreationIdempotencyService idempotencyService;
    @Mock
    private ChallengeAccess access;
    @Mock
    private ChallengeArchivedOutbox archivedOutbox;
    @Mock
    private ChallengePublishedOutbox publishedOutbox;
    @Mock
    private CourseAccessClient courseAccess;
    @Mock
    private PublicationRevisionGate publicationRevision;

    @Mock
    private GatewayTheoreticalChallengeClient theoretical;

    @Captor
    private ArgumentCaptor<AcademicDefinition> definitionCaptor;

    private ChallengeLifecycle service;

    private UUID authorId;
    private UUID challengeId;
    private CurrentUser editor;

    @BeforeEach
    void setUp() {
        ChallengePublicationTransactions transactions = new ChallengePublicationTransactions(challenges, versions,
                content, access, archivedOutbox, publishedOutbox, theoretical, publicationRevision, CLOCK);
        service = new ChallengeLifecycle(challenges, versions, validation, practicalAuthoring, CLOCK,
                draftTransactions, idempotencyService, courseAccess, transactions);
        authorId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        editor = new CurrentUser(authorId, false, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("Creates draft challenge and its initial version snapshot with validated academic definition")
    void createDraftSuccessfully() {
        ChallengeSettingsBody settingsBody = new ChallengeSettingsBody(
                null, null, null, null, null, null, 100, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
        LocalDateTime now = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Algoritmos 1", "Consigna inicial", "THEORETICAL", "BASIC", 3, 70, settingsBody, null, null, null);

        ChallengeSettings settings = ChallengeSettings.defaults();
        when(validation.type("THEORETICAL")).thenReturn(ChallengeType.THEORETICAL);
        when(validation.settings(settingsBody, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.xpSemantics(settingsBody, null, settings)).thenReturn(XpSemantics.FLAT);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(3)).thenReturn(3);
        when(validation.approvalThreshold(70, settings)).thenReturn(70);

        ChallengeVersionEntity initialVersion = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Algoritmos 1")
                .description("Consigna inicial")
                .difficulty(ChallengeDifficulty.BASIC)
                .retries(3)
                .approvalThreshold(70)
                .dueDate(null)
                .contentReference(null)
                .createdBy(authorId)
                .createdAt(LocalDateTime.now())
                .build();

        when(draftTransactions.create(eq(authorId), eq(editor.organizationId()), eq(ChallengeType.THEORETICAL), definitionCaptor.capture(),
                any(LocalDateTime.class), any(), anyBoolean())).thenReturn(ChallengeViews.challenge(
                        ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(authorId).type(ChallengeType.THEORETICAL)
                                .status(ChallengeStatus.DRAFT).currentVersion(1).createdBy(authorId).createdAt(now)
                                .build(), initialVersion));

        ChallengeResponse response = service.create(request, editor, null);

        assertThat(response).isNotNull();
        assertThat(response.title()).isEqualTo("Algoritmos 1");
        assertThat(response.status()).isEqualTo("DRAFT");
        assertThat(response.incomplete()).isTrue();
        assertThat(response.currentVersion()).isEqualTo(1);
        assertThat(response.dueDate()).isNull();

        verify(draftTransactions).create(eq(authorId), eq(editor.organizationId()), eq(ChallengeType.THEORETICAL), any(AcademicDefinition.class),
                any(LocalDateTime.class), any(), anyBoolean());

        AcademicDefinition savedDef = definitionCaptor.getValue();
        assertThat(savedDef.title()).isEqualTo("Algoritmos 1");
        assertThat(savedDef.contentReference()).isNull();
        assertThat(savedDef.dueDate()).isNull();
        assertThat(savedDef.isIncomplete()).isTrue();
        assertThat(savedDef.xpSemantics()).isEqualTo(XpSemantics.FLAT);
        verifyNoInteractions(practicalAuthoring);
    }

    @Test
    @DisplayName("Create stores the title without the markup typed into it")
    void createStripsMarkupFromTheTitle() {
        ChallengeSettingsBody settingsBody = new ChallengeSettingsBody(
                null, null, null, null, null, null, 100, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "<b>Algoritmos 1</b>", "Consigna inicial", "THEORETICAL", "BASIC", 3, 70, settingsBody, null, null, null);

        ChallengeSettings settings = ChallengeSettings.defaults();
        when(validation.type("THEORETICAL")).thenReturn(ChallengeType.THEORETICAL);
        when(validation.settings(settingsBody, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.xpSemantics(settingsBody, null, settings)).thenReturn(XpSemantics.FLAT);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(3)).thenReturn(3);
        when(validation.approvalThreshold(70, settings)).thenReturn(70);
        when(draftTransactions.create(eq(authorId), eq(editor.organizationId()), eq(ChallengeType.THEORETICAL),
                definitionCaptor.capture(), any(LocalDateTime.class), any(), anyBoolean())).thenReturn(ChallengeViews.challenge(
                        ChallengeEntity.builder().id(challengeId).authorId(authorId).type(ChallengeType.THEORETICAL)
                                .status(ChallengeStatus.DRAFT).currentVersion(1).createdBy(authorId)
                                .createdAt(LocalDateTime.now()).build(),
                        ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(challengeId)
                                .versionNumber(1).title("Algoritmos 1").description("Consigna inicial")
                                .difficulty(ChallengeDifficulty.BASIC).retries(3).approvalThreshold(70)
                                .createdBy(authorId).createdAt(LocalDateTime.now()).build()));

        service.create(request, editor, null);

        assertThat(definitionCaptor.getValue().title()).isEqualTo("Algoritmos 1");
    }

    @Test
    @DisplayName("Create stores MAX_PROPORTIONAL when the new version configures xp")
    void createStoresMaxProportionalForConfiguredXp() {
        ChallengeSettingsBody settingsBody = new ChallengeSettingsBody(
                null, null, null, null, null, null, 100, null, null, null, null, 200, null, null,
                null, null, null, null, null, null, null, null, null, null);
        LocalDateTime now = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Algoritmos 1", "Consigna inicial", "THEORETICAL", "BASIC", 3, 70, settingsBody, null, null, null);
        ChallengeSettings settings = withXp(200);

        when(validation.type("THEORETICAL")).thenReturn(ChallengeType.THEORETICAL);
        when(validation.settings(settingsBody, ChallengeType.THEORETICAL)).thenReturn(settings);
        when(validation.xpSemantics(settingsBody, null, settings)).thenReturn(XpSemantics.MAX_PROPORTIONAL);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(3)).thenReturn(3);
        when(validation.approvalThreshold(70, settings)).thenReturn(70);
        when(draftTransactions.create(eq(authorId), eq(editor.organizationId()), eq(ChallengeType.THEORETICAL), definitionCaptor.capture(),
                any(LocalDateTime.class), any(), anyBoolean())).thenReturn(null);

        service.create(request, editor, null);

        assertThat(definitionCaptor.getValue().xpSemantics()).isEqualTo(XpSemantics.MAX_PROPORTIONAL);
        assertThat(definitionCaptor.getValue().settings().xp()).isEqualTo(200);
    }

    @Test
    @DisplayName("Practical create runs the Git eligibility preflight before challenge and version persistence")
    void practicalCreateRunsPreflightBeforePersistence() {
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Practica 1", "Consigna", "PRACTICAL", "BASIC", 2, 60, null, null, null, null);
        ChallengeSettings settings = ChallengeSettings.defaults();
        when(validation.type("PRACTICAL")).thenReturn(ChallengeType.PRACTICAL);
        when(validation.settings(null, ChallengeType.PRACTICAL)).thenReturn(settings);
        when(validation.xpSemantics(null, null, settings)).thenReturn(XpSemantics.FLAT);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);
        when(draftTransactions.create(eq(authorId), eq(editor.organizationId()), eq(ChallengeType.PRACTICAL), any(AcademicDefinition.class),
                any(LocalDateTime.class), any(), anyBoolean())).thenReturn(null);

        service.create(request, editor, null);

        InOrder ordered = inOrder(practicalAuthoring, draftTransactions);
        ordered.verify(practicalAuthoring).requireProfessorGitIdentity(authorId, editor.organizationId());
        ordered.verify(draftTransactions).create(eq(authorId), eq(editor.organizationId()), eq(ChallengeType.PRACTICAL),
                any(AcademicDefinition.class), any(LocalDateTime.class), any(), anyBoolean());
    }

    @Test
    @DisplayName("Practical rejection stops before saving a challenge or its initial version")
    void practicalRejectionLeavesNoPersistence() {
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Practica 1", "Consigna", "PRACTICAL", "BASIC", 2, 60, null, null, null, null);
        ChallengeSettings settings = ChallengeSettings.defaults();
        when(validation.type("PRACTICAL")).thenReturn(ChallengeType.PRACTICAL);
        when(validation.settings(null, ChallengeType.PRACTICAL)).thenReturn(settings);
        when(validation.xpSemantics(null, null, settings)).thenReturn(XpSemantics.FLAT);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(60, settings)).thenReturn(60);
        doThrow(PracticalAuthoringEligibilityException.gitNotConfigured())
                .when(practicalAuthoring).requireProfessorGitIdentity(authorId, editor.organizationId());

        assertThatThrownBy(() -> service.create(request, editor, null))
                .isInstanceOf(PracticalAuthoringEligibilityException.class);

        verifyNoInteractions(challenges);
        verifyNoInteractions(versions);
        verifyNoInteractions(draftTransactions);
    }

    @Test
    @DisplayName("The IDE tutorial is only valid for a practical challenge")
    void ideTutorialIsRejectedForATheoreticalChallenge() {
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Teoria", "Consigna", "THEORETICAL", "BASIC", 2, 60, null, null, null, true);
        when(validation.type("THEORETICAL")).thenReturn(ChallengeType.THEORETICAL);

        assertThatThrownBy(() -> service.create(request, editor, null))
                .isInstanceOf(ValidationException.class);

        verifyNoInteractions(draftTransactions);
    }

    @Test
    @DisplayName("The IDE tutorial is saved marked, with a zero approval threshold whatever the client sent")
    void ideTutorialIsSavedMarkedWithAZeroThreshold() {
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Tutorial", "Consigna", "PRACTICAL", "BASIC", 2, 90, null, null, null, true);
        ChallengeSettings settings = ChallengeSettings.defaults();
        when(validation.type("PRACTICAL")).thenReturn(ChallengeType.PRACTICAL);
        when(validation.settings(null, ChallengeType.PRACTICAL)).thenReturn(settings);
        when(validation.xpSemantics(eq(null), eq(null), any(ChallengeSettings.class))).thenReturn(XpSemantics.FLAT);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);

        service.create(request, editor, null);

        verify(draftTransactions).createTutorial(eq(authorId), eq(editor.organizationId()),
                eq(ChallengeType.PRACTICAL), definitionCaptor.capture(), any(LocalDateTime.class), any(),
                anyBoolean());
        assertThat(definitionCaptor.getValue().approvalThreshold()).isZero();
    }

    @Test
    @DisplayName("The IDE tutorial is saved with the AI off even when the request enabled it")
    void ideTutorialIsSavedWithTheAiOff() {
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Tutorial", "Consigna", "PRACTICAL", "BASIC", 2, 90, null, null, null, true);
        ChallengeSettings aiOn = ChallengeSettings.defaults();
        when(validation.type("PRACTICAL")).thenReturn(ChallengeType.PRACTICAL);
        when(validation.settings(null, ChallengeType.PRACTICAL)).thenReturn(aiOn);
        when(validation.xpSemantics(eq(null), eq(null), any(ChallengeSettings.class))).thenReturn(XpSemantics.FLAT);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);

        service.create(request, editor, null);

        verify(draftTransactions).createTutorial(eq(authorId), eq(editor.organizationId()),
                eq(ChallengeType.PRACTICAL), definitionCaptor.capture(), any(LocalDateTime.class), any(),
                anyBoolean());
        ChallengeSettings saved = definitionCaptor.getValue().settings();
        assertThat(saved.llmAllowed()).isFalse();
        assertThat(saved.tutorMode()).isNull();
        assertThat(saved.aiAdjustmentEnabled()).isFalse();
    }

    @Test
    @DisplayName("A regular practical challenge keeps the AI the request enabled")
    void regularPracticalChallengeKeepsTheAiOn() {
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Practica", "Consigna", "PRACTICAL", "BASIC", 2, 90, null, null, null, null);
        ChallengeSettings aiOn = ChallengeSettings.defaults();
        when(validation.type("PRACTICAL")).thenReturn(ChallengeType.PRACTICAL);
        when(validation.settings(null, ChallengeType.PRACTICAL)).thenReturn(aiOn);
        when(validation.xpSemantics(null, null, aiOn)).thenReturn(XpSemantics.FLAT);
        when(validation.difficulty("BASIC")).thenReturn(ChallengeDifficulty.BASIC);
        when(validation.retries(2)).thenReturn(2);
        when(validation.approvalThreshold(90, aiOn)).thenReturn(90);

        service.create(request, editor, null);

        verify(draftTransactions).create(eq(authorId), eq(editor.organizationId()),
                eq(ChallengeType.PRACTICAL), definitionCaptor.capture(), any(LocalDateTime.class), any(),
                anyBoolean());
        assertThat(definitionCaptor.getValue().settings()).isEqualTo(aiOn);
        assertThat(definitionCaptor.getValue().settings().llmAllowed()).isTrue();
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
    @DisplayName("Create propagates validation errors without persisting challenge or version")
    void createPropagatesValidationErrors() {
        ChallengeCreateRequest request = new ChallengeCreateRequest(
                "Invalido", "Desc", "UNKNOWN_TYPE", "BASIC", 3, 70, null, null, null, null);

        when(validation.type("UNKNOWN_TYPE")).thenThrow(ValidationException.invalidValue("type inválido: UNKNOWN_TYPE", null, null));

        assertThatThrownBy(() -> service.create(request, editor, null))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("type inválido");

        verifyNoInteractions(challenges);
        verifyNoInteractions(versions);
        verifyNoInteractions(draftTransactions);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"UNKNOWN_STATUS", "FOO", "draft", "published"})
    @DisplayName("Status transition rejects invalid or unrecognized status names with ValidationException")
    void statusRejectsInvalidStatus(String invalidStatus) {
        assertThatThrownBy(() -> service.status(challengeId, invalidStatus, null, editor))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("status inválido");

        verifyNoInteractions(access);
        verifyNoInteractions(challenges);
    }

    @Test
    @DisplayName("Status transition explicitly rejects transitioning directly to DRAFT")
    void statusRejectsDraftTransition() {
        assertThatThrownBy(() -> service.status(challengeId, "DRAFT", null, editor))
                .isInstanceOf(ValidationException.class)
                .hasMessage("status inválido para esta operación: DRAFT");

        verifyNoInteractions(access);
        verifyNoInteractions(challenges);
    }

    @Test
    @DisplayName("Archiving proceeds for a draft challenge")
    void statusAllowsArchivingDraft() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity version = buildVersion(challengeId, 1, "Draft Archival", null);

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(version);

        ChallengeResponse response = service.status(challengeId, "ARCHIVED", null, editor);

        assertThat(response.status()).isEqualTo("ARCHIVED");
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.ARCHIVED);
        assertThat(challenge.getArchivedAt()).isNotNull();
        verify(challenges).save(challenge);
        verify(archivedOutbox).recordOnArchive(challenge, ChallengeStatus.DRAFT, editor);
    }

    @Test
    @DisplayName("Archiving a PUBLISHED challenge publishes a CHALLENGE_ARCHIVED event to outbox")
    void statusPublishesArchivedEventWhenPublishedChallengeIsArchived() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity version = buildVersion(challengeId, 1, "Published Archival", null);

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(version);

        ChallengeResponse response = service.status(challengeId, "ARCHIVED", null, editor);

        assertThat(response.status()).isEqualTo("ARCHIVED");
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.ARCHIVED);
        assertThat(challenge.getArchivedAt()).isNotNull();
        verify(challenges).save(challenge);
        verify(archivedOutbox).recordOnArchive(challenge, ChallengeStatus.PUBLISHED, editor);
    }

    @Test
    void theoreticalArchiveRefusalPreservesStateWithoutOutboxWrite() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(authorId)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.DRAFT).build();
        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(theoretical.checkDeactivation(challengeId, TestOrganizations.TEST_ORGANIZATION)).thenThrow(new TheoreticalArchiveException(
                "THEORETICAL_ARCHIVE_NOT_ALLOWED", HttpStatus.CONFLICT, "Open attempt",
                List.of("open_attempt"), null));

        assertThatThrownBy(() -> service.status(challengeId, "ARCHIVED", null, editor))
                .isInstanceOf(TheoreticalArchiveException.class)
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.DRAFT);
        verifyNoInteractions(archivedOutbox, versions, challenges);
    }

    @Test
    void theoreticalArchiveUnavailablePreservesStateWithoutOutboxWrite() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(authorId)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED).build();
        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(theoretical.checkDeactivation(challengeId, TestOrganizations.TEST_ORGANIZATION)).thenThrow(new TheoreticalArchiveException(
                "THEORETICAL_ARCHIVE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "Tema 04 unavailable",
                List.of(), null));

        assertThatThrownBy(() -> service.status(challengeId, "ARCHIVED", null, editor))
                .isInstanceOf(TheoreticalArchiveException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        verifyNoInteractions(archivedOutbox, versions, challenges);
    }

    @Test
    void practicalArchiveSkipsTheoreticalCheck() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(authorId)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.DRAFT).currentVersion(1).build();
        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(buildVersion(challengeId, 1, "Practical", null));

        assertThat(service.status(challengeId, "ARCHIVED", null, editor).status()).isEqualTo("ARCHIVED");
        verifyNoInteractions(theoretical);
        verify(archivedOutbox).recordOnArchive(challenge, ChallengeStatus.DRAFT, editor);
    }

    @Test
    @DisplayName("Publishes a confirmed draft immediately when its content is ready")
    void publishConfirmedDraftWhenReady() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .build();
        ChallengeVersionEntity version = buildVersion(challengeId, 1, "Ready", "content-ref");
        when(access.findForUpdateIfPresent(challengeId)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenReturn(version);
        when(content.confirmTheoreticalIfAvailable(challengeId)).thenReturn(true);

        assertThat(service.publishConfirmedDraft(challengeId)).isTrue();

        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(challenge.getOpeningRetryAt()).isNull();
        assertThat(challenge.getUpdatedAt()).isNotNull();
        verify(challenges).save(challenge);
        verify(publishedOutbox).recordChallengePublished(challenge, null);
    }

    @Test
    @DisplayName("Skips missing challenges and challenges outside draft status")
    void publishConfirmedDraftSkipsUnavailableChallenges() {
        ChallengeEntity published = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .status(ChallengeStatus.PUBLISHED)
                .build();
        UUID missingId = UUID.randomUUID();
        when(access.findForUpdateIfPresent(missingId)).thenReturn(Optional.empty());
        when(access.findForUpdateIfPresent(challengeId)).thenReturn(Optional.of(published));

        assertThat(service.publishConfirmedDraft(missingId)).isFalse();
        assertThat(service.publishConfirmedDraft(challengeId)).isFalse();

        verifyNoInteractions(versions, content);
        verify(challenges, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLISHED", "ARCHIVED"})
    @DisplayName("Status rejects transitions from ARCHIVED status with InvalidStateTransitionException")
    void statusRejectsTransitionsFromArchived(String targetStatus) {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.ARCHIVED)
                .currentVersion(1)
                .build();

        if ("PUBLISHED".equals(targetStatus)) {
        }
        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);

        assertThatThrownBy(() -> service.status(challengeId, targetStatus, null, editor))
                .isInstanceOf(InvalidStateTransitionException.class)
                .hasMessageContaining("Cannot transition from ARCHIVED to " + targetStatus);

        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("Status rejects transition to DRAFT with ValidationException")
    void statusRejectsTransitionToDraft() {
        assertThatThrownBy(() -> service.status(challengeId, "DRAFT", null, editor))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("status inválido para esta operación: DRAFT");

        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("Status is an idempotent no-op when a PUBLISHED challenge is published again")
    void statusIsNoOpWhenPublishedChallengeIsPublishedAgain() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .build();

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);

        when(versions.current(challenge)).thenReturn(buildVersion(challengeId, 1, "Published", "ref-1"));

        ChallengeResponse response = service.status(challengeId, "PUBLISHED", null, editor);

        assertThat(response.status()).isEqualTo("PUBLISHED");
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        verify(challenges, never()).save(any());
        verifyNoInteractions(archivedOutbox, publishedOutbox);
    }

    @Test
    @DisplayName("Repeating PUBLISHED with opening NOW opens a challenge scheduled for later")
    void statusRepeatingPublishWithNowOpensAScheduledChallenge() {
        LocalDateTime now = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);
        ChallengeEntity challenge = publishedChallenge(now.plusDays(2));
        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(buildVersion(challengeId, 1, "Published", "ref-1"));

        ChallengeResponse response = service.status(challengeId, "PUBLISHED", "NOW", editor);

        assertThat(response.status()).isEqualTo("PUBLISHED");
        assertThat(challenge.getOpensAt()).isEqualTo(now);
        verify(challenges).save(challenge);
        verifyNoInteractions(content, archivedOutbox);
    }

    @Test
    @DisplayName("Repeating PUBLISHED with SCHEDULED but no future opening date is rejected")
    void statusRepeatingPublishScheduledWithoutFutureOpeningIsRejected() {
        ChallengeEntity challenge = publishedChallenge(null);
        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);

        assertThatThrownBy(() -> service.status(challengeId, "PUBLISHED", "SCHEDULED", editor))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("opening SCHEDULED requires a future opens_at");

        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("Repeating PUBLISHED with SCHEDULED keeps a future opening date untouched")
    void statusRepeatingPublishScheduledKeepsTheFutureOpening() {
        LocalDateTime opensAt = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).plusDays(2);
        ChallengeEntity challenge = publishedChallenge(opensAt);
        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(buildVersion(challengeId, 1, "Published", "ref-1"));

        ChallengeResponse response = service.status(challengeId, "PUBLISHED", "SCHEDULED", editor);

        assertThat(response.status()).isEqualTo("PUBLISHED");
        assertThat(challenge.getOpensAt()).isEqualTo(opensAt);
        verify(challenges, never()).save(any());
    }

    private ChallengeEntity publishedChallenge(LocalDateTime opensAt) {
        return ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .opensAt(opensAt)
                .build();
    }

    @Test
    @DisplayName("Publishing theoretical challenge fails when Tema 04 has not confirmed content")
    void statusPublishingTheoreticalFailsWhenUnconfirmed() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .build();

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(content.confirmTheoreticalIfAvailable(challengeId)).thenReturn(false);

        assertThatThrownBy(() -> service.status(challengeId, "PUBLISHED", null, editor))
                .isInstanceOf(IncompleteChallengeException.class)
                .hasMessage("Theoretical content has not been confirmed by Tema 04");

        verify(content, never()).confirmPracticalIfAvailable(any());
        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("Publishing practical challenge fails when Tema 05 has not confirmed content")
    void statusPublishingPracticalFailsWhenUnconfirmed() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .build();

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(content.confirmPracticalIfAvailable(challengeId)).thenReturn(false);

        assertThatThrownBy(() -> service.status(challengeId, "PUBLISHED", null, editor))
                .isInstanceOf(IncompleteChallengeException.class)
                .hasMessage("Practical content has not been confirmed by Tema 05");

        verify(content, never()).confirmTheoreticalIfAvailable(any());
        verify(challenges, never()).save(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Publishing fails when version definition has absent or blank content reference")
    void statusPublishingFailsWhenMaterialIsIncomplete(String missingReference) {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .build();

        ChallengeVersionEntity version = buildVersion(challengeId, 1, "Material Missing", missingReference);

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(content.confirmTheoreticalIfAvailable(challengeId)).thenReturn(true);
        when(versions.current(challenge)).thenReturn(version);

        assertThatThrownBy(() -> service.status(challengeId, "PUBLISHED", null, editor))
                .isInstanceOf(IncompleteChallengeException.class)
                .hasMessageContaining("está INCOMPLETO: falta asociar material");

        verify(challenges, never()).save(any());
    }

    @Test
    @DisplayName("Publishing theoretical challenge succeeds when confirmed by Tema 04 and material is linked")
    void statusPublishingTheoreticalSucceeds() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity version = buildVersion(challengeId, 1, "Theoretical Complete", "t04-content-ref-100");

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(content.confirmTheoreticalIfAvailable(challengeId)).thenReturn(true);
        when(versions.current(challenge)).thenReturn(version);

        ChallengeResponse response = service.status(challengeId, "PUBLISHED", null, editor);

        assertThat(response.status()).isEqualTo("PUBLISHED");
        assertThat(response.incomplete()).isFalse();
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(challenge.getUpdatedAt()).isNotNull();
        verify(challenges).save(challenge);
        verify(publishedOutbox).recordChallengePublished(challenge, editor.id());
    }

    @Test
    @DisplayName("Publishing practical challenge succeeds when confirmed by Tema 05 and workspace is linked")
    void statusPublishingPracticalSucceeds() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity version = buildVersion(challengeId, 1, "Practical Complete", "t05-repo-ref-200");

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(content.confirmPracticalIfAvailable(challengeId)).thenReturn(true);
        when(versions.current(challenge)).thenReturn(version);

        ChallengeResponse response = service.status(challengeId, "PUBLISHED", null, editor);

        assertThat(response.status()).isEqualTo("PUBLISHED");
        assertThat(response.incomplete()).isFalse();
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(challenge.getUpdatedAt()).isNotNull();
        verify(challenges).save(challenge);
    }

    @Test
    @DisplayName("Archiving from PUBLISHED updates status and timestamp")
    void statusArchivingPublished() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdAt(LocalDateTime.now())
                .build();

        ChallengeVersionEntity version = buildVersion(challengeId, 1, "Published Challenge", "ref-xyz");

        when(access.writableForUpdate(challengeId, editor)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(version);

        ChallengeResponse response = service.status(challengeId, "ARCHIVED", null, editor);

        assertThat(response.status()).isEqualTo("ARCHIVED");
        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.ARCHIVED);
        assertThat(challenge.getArchivedAt()).isNotNull();
        verify(challenges).save(challenge);
    }

    @Test
    @DisplayName("Reconciliation ignores missing and non-draft challenges")
    void publishDueIgnoresIneligibleChallenges() {
        LocalDateTime retryAt = LocalDateTime.of(2026, 10, 14, 10, 5);
        when(access.findForUpdateIfPresent(challengeId)).thenReturn(Optional.empty());
        assertThat(service.publishDue(challengeId, retryAt)).isFalse();

        ChallengeEntity published = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).status(ChallengeStatus.PUBLISHED)
                .opensAt(LocalDateTime.of(2026, 10, 14, 9, 0)).build();
        when(access.findForUpdateIfPresent(challengeId)).thenReturn(Optional.of(published));
        assertThat(service.publishDue(challengeId, retryAt)).isFalse();

        verify(challenges, never()).save(any());
        verifyNoInteractions(versions, content);
    }

    @Test
    @DisplayName("Due publication retries incomplete content and preserves opening date")
    void publishDueReschedulesUnconfirmedContent() {
        LocalDateTime opening = LocalDateTime.of(2026, 10, 14, 9, 0);
        LocalDateTime retryAt = LocalDateTime.of(2026, 10, 14, 10, 5);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT).currentVersion(1).opensAt(opening).build();
        when(access.findForUpdateIfPresent(challengeId)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenReturn(buildVersion(challengeId, 1, "Not ready", "ref"));
        when(content.confirmTheoreticalIfAvailable(challengeId)).thenReturn(false);

        assertThat(service.publishDue(challengeId, retryAt)).isFalse();

        assertThat(challenge.getOpeningRetryAt()).isEqualTo(retryAt);
        assertThat(challenge.getOpensAt()).isEqualTo(opening);
        verify(challenges).save(challenge);
    }

    @Test
    @DisplayName("Reconciliation publishes a ready challenge before opening and clears its retry schedule")
    void publishDuePublishesReadyChallenge() {
        LocalDateTime opening = LocalDateTime.of(2026, 10, 14, 10, 1);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT).currentVersion(1).opensAt(opening)
                .openingRetryAt(LocalDateTime.of(2026, 10, 14, 9, 30)).build();
        when(access.findForUpdateIfPresent(challengeId)).thenReturn(Optional.of(challenge));
        when(versions.current(challenge)).thenReturn(buildVersion(challengeId, 1, "Ready", "ref"));
        when(content.confirmTheoreticalIfAvailable(challengeId)).thenReturn(true);

        assertThat(service.publishDue(challengeId, LocalDateTime.of(2026, 10, 14, 10, 5))).isTrue();

        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(challenge.getOpeningRetryAt()).isNull();
        assertThat(challenge.getOpensAt()).isEqualTo(opening);
        assertThat(challenge.getUpdatedAt()).isNotNull();
        verify(challenges).save(challenge);
        verify(publishedOutbox).recordChallengePublished(challenge, null);
    }

    @Test
    void failedPublicationDefersADraftInItsOwnTransactionalStep() {
        ChallengeEntity draft = ChallengeEntity.builder().id(challengeId).status(ChallengeStatus.DRAFT).build();
        when(access.findForUpdateIfPresent(challengeId)).thenReturn(Optional.of(draft));
        LocalDateTime retryAt = LocalDateTime.now(CLOCK).plusMinutes(5);
        service.deferPublication(challengeId, retryAt);
        assertThat(draft.getOpeningRetryAt()).isEqualTo(retryAt);
        verify(challenges).save(draft);
    }

    private ChallengeVersionEntity buildVersion(UUID challenge, int versionNumber, String title, String contentReference) {
        return ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challenge)
                .versionNumber(versionNumber)
                .title(title)
                .description("Version Description")
                .difficulty(ChallengeDifficulty.BASIC)
                .mandatory(true)
                .retries(2)
                .approvalThreshold(60)
                .dueDate(LocalDateTime.of(2026, 12, 1, 0, 0))
                .contentReference(contentReference)
                .createdBy(authorId)
                .createdAt(LocalDateTime.now())
                .build();
    }
}
