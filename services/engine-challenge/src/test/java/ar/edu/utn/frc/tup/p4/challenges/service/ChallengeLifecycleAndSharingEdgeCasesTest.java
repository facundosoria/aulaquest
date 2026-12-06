package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidStateTransitionException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * Isolated unit tests for lifecycle state machine and error validation in {@link ChallengeLifecycle}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class ChallengeLifecycleAndSharingEdgeCasesTest {

    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-27T10:00:00Z");

    @Mock
    private ChallengeRepository challengeRepo;

    @Mock
    private AcademicVersions academicVersions;

    @Mock
    private ContentConfirmation contentConfirmation;

    @Mock
    private DefinitionValidation definitionValidation;

    @Mock
    private ChallengeAccess challengeAccess;

    @Mock
    private ChallengeArchivedOutbox archivedOutbox;
    @Mock
    private PublicationRevisionGate publicationRevision;

    private Clock fixedClock;
    private CurrentUser editor;
    private ChallengeLifecycle lifecycle;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
        editor = new CurrentUser(AUTHOR_ID, false, TestOrganizations.TEST_ORGANIZATION);

        GatewayPracticalChallengeClient practicalAuthoring = mock(GatewayPracticalChallengeClient.class);
        GatewayTheoreticalChallengeClient theoretical = mock(GatewayTheoreticalChallengeClient.class);
        ChallengePublicationTransactions transactions = new ChallengePublicationTransactions(
                challengeRepo, academicVersions, contentConfirmation, challengeAccess, archivedOutbox,
                mock(ChallengePublishedOutbox.class), theoretical, publicationRevision, fixedClock);

        lifecycle = new ChallengeLifecycle(
                challengeRepo,
                academicVersions,
                definitionValidation,
                practicalAuthoring,
                fixedClock,
                mock(ChallengeDraftTransactions.class),
                mock(ChallengeCreationIdempotencyService.class),
                mock(CourseAccessClient.class),
                transactions);
    }

    @Test
    @DisplayName("status throws ValidationException when requested status is null")
    void statusThrowsWhenNull() {
        assertThatThrownBy(() -> lifecycle.status(CHALLENGE_ID, null, null, editor))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("status inválido: null");
    }

    @Test
    @DisplayName("status throws ValidationException when requested status is DRAFT")
    void statusThrowsWhenDraftRequested() {
        assertThatThrownBy(() -> lifecycle.status(CHALLENGE_ID, "DRAFT", null, editor))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("status inválido para esta operación: DRAFT");
    }

    @Test
    @DisplayName("status throws ValidationException when opening value is invalid")
    void statusThrowsWhenOpeningInvalid() {
        assertThatThrownBy(() -> lifecycle.status(CHALLENGE_ID, "PUBLISHED", "LATER", editor))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("opening inválido: LATER");
    }

    @Test
    @DisplayName("status throws InvalidStateTransitionException when transition not allowed")
    void statusThrowsWhenTransitionNotAllowed() {
        ChallengeEntity archivedChallenge = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.ARCHIVED)
                .build();
        when(challengeAccess.writableForUpdate(CHALLENGE_ID, editor)).thenReturn(archivedChallenge);

        assertThatThrownBy(() -> lifecycle.status(CHALLENGE_ID, "PUBLISHED", null, editor))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    @DisplayName("status throws ValidationException when SCHEDULED requested without future opens_at")
    void statusThrowsWhenScheduledWithoutFutureDate() {
        ChallengeEntity draft = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.DRAFT)
                .type(ChallengeType.THEORETICAL)
                .opensAt(null)
                .build();
        when(challengeAccess.writableForUpdate(CHALLENGE_ID, editor)).thenReturn(draft);
        when(contentConfirmation.confirmTheoreticalIfAvailable(CHALLENGE_ID)).thenReturn(true);

        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .title("Sorting")
                .contentReference("ref-123")
                .build();
        when(academicVersions.current(draft)).thenReturn(version);

        assertThatThrownBy(() -> lifecycle.status(CHALLENGE_ID, "PUBLISHED", "SCHEDULED", editor))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("opening SCHEDULED requires a future opens_at");
    }

    @Test
    @DisplayName("publishDue returns false when challenge not found or not draft")
    void publishDueReturnsFalseWhenNotDraft() {
        when(challengeAccess.findForUpdateIfPresent(CHALLENGE_ID)).thenReturn(Optional.empty());

        boolean published = lifecycle.publishDue(CHALLENGE_ID, LocalDateTime.now(fixedClock));

        assertThat(published).isFalse();
    }

    @Test
    @DisplayName("publishConfirmedDraft returns false when unconfirmed")
    void publishConfirmedDraftReturnsFalseWhenUnconfirmed() {
        ChallengeEntity draft = ChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .status(ChallengeStatus.DRAFT)
                .type(ChallengeType.PRACTICAL)
                .build();
        when(challengeAccess.findForUpdateIfPresent(CHALLENGE_ID)).thenReturn(Optional.of(draft));
        when(contentConfirmation.confirmPracticalIfAvailable(CHALLENGE_ID)).thenReturn(false);

        boolean published = lifecycle.publishConfirmedDraft(CHALLENGE_ID);

        assertThat(published).isFalse();
    }
}
