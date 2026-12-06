package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The lightweight summary reads the current version of a challenge of the caller's organization, whoever owns it. */
class ChallengeReadsSummaryTest {
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID AUTHOR_ID = UUID.randomUUID();
    private static final CurrentUser VIEWER = new CurrentUser(UUID.randomUUID(), false,
            TestOrganizations.TEST_ORGANIZATION);

    private ChallengeRepository challenges;
    private AcademicVersions versions;
    private ChallengeAccess access;
    private ChallengeReads reads;

    @BeforeEach
    void setUp() {
        challenges = mock(ChallengeRepository.class);
        versions = mock(AcademicVersions.class);
        access = mock(ChallengeAccess.class);
        reads = new ChallengeReads(challenges, versions, access);
    }

    private ChallengeEntity stored(ChallengeType type, ChallengeStatus status, int currentVersion) {
        ChallengeEntity challenge = ChallengeEntity.builder().id(CHALLENGE_ID).authorId(AUTHOR_ID).type(type)
                .status(status).currentVersion(currentVersion).build();
        when(access.visible(CHALLENGE_ID, VIEWER)).thenReturn(challenge);
        return challenge;
    }

    private void currentVersion(ChallengeEntity challenge, ChallengeVersionEntity version) {
        when(versions.current(challenge)).thenReturn(version);
    }

    private static ChallengeVersionEntity version(String title, Integer retries, Integer timeLimit) {
        return ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(CHALLENGE_ID).title(title)
                .difficulty(ChallengeDifficulty.ADVANCED).retries(retries).timeLimitMinutes(timeLimit).build();
    }

    @Test
    @DisplayName("Reads name and attempt rules from the current version")
    void readsTheCurrentVersion() {
        ChallengeEntity challenge = stored(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 4);
        currentVersion(challenge, version("Recursión", 3, 30));

        ChallengeSummaryResponse summary = reads.summary(CHALLENGE_ID, VIEWER);

        assertThat(summary.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(summary.title()).isEqualTo("Recursión");
        assertThat(summary.type()).isEqualTo(ChallengeType.THEORETICAL);
        assertThat(summary.status()).isEqualTo(ChallengeStatus.PUBLISHED);
        assertThat(summary.difficulty()).isEqualTo(ChallengeDifficulty.ADVANCED);
        assertThat(summary.currentVersion()).isEqualTo(4);
        assertThat(summary.retries()).isEqualTo(3);
        assertThat(summary.timeLimitMinutes()).isEqualTo(30);
    }

    @Test
    @DisplayName("A version without time limit answers a null time limit")
    void unlimitedVersion() {
        ChallengeEntity challenge = stored(ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED, 1);
        currentVersion(challenge, version("API REST", 0, null));

        ChallengeSummaryResponse summary = reads.summary(CHALLENGE_ID, VIEWER);

        assertThat(summary.timeLimitMinutes()).isNull();
        assertThat(summary.retries()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ChallengeStatus.class)
    @DisplayName("Every lifecycle status answers, archived included")
    void everyStatusAnswers(ChallengeStatus status) {
        ChallengeEntity challenge = stored(ChallengeType.PRACTICAL, status, 1);
        currentVersion(challenge, version("API REST", 1, null));

        assertThat(reads.summary(CHALLENGE_ID, VIEWER).status()).isEqualTo(status);
    }

    @Test
    @DisplayName("An unknown challenge is not found")
    void unknownChallengeIsNotFound() {
        when(access.visible(CHALLENGE_ID, VIEWER)).thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        assertThatThrownBy(() -> reads.summary(CHALLENGE_ID, VIEWER)).isInstanceOf(ChallengeNotFoundException.class);
        verifyNoInteractions(versions);
    }

    @Test
    @DisplayName("Only the organization is checked: no ownership, no readable or writable check")
    void onlyTheOrganizationIsChecked() {
        ChallengeEntity challenge = stored(ChallengeType.THEORETICAL, ChallengeStatus.PUBLISHED, 2);
        currentVersion(challenge, version("Recursión", 1, null));

        reads.summary(CHALLENGE_ID, VIEWER);

        verify(access).visible(CHALLENGE_ID, VIEWER);
        verifyNoMoreInteractions(access);
        verifyNoInteractions(challenges);
    }

    @Test
    @DisplayName("A challenge of another organization is not found, even for an admin")
    void anotherOrganizationIsNotFound() {
        CurrentUser foreignAdmin = new CurrentUser(UUID.randomUUID(), true, TestOrganizations.OTHER);
        when(access.visible(CHALLENGE_ID, foreignAdmin)).thenThrow(new ChallengeNotFoundException(CHALLENGE_ID));

        assertThatThrownBy(() -> reads.summary(CHALLENGE_ID, foreignAdmin))
                .isInstanceOf(ChallengeNotFoundException.class);
        verifyNoInteractions(versions);
    }

    @Test
    @DisplayName("The caller reaches the access check unchanged, with its organization")
    void passesTheCallerToTheAccessCheck() {
        ChallengeEntity challenge = stored(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT, 1);
        currentVersion(challenge, version("Grafos", 2, 15));

        reads.summary(CHALLENGE_ID, VIEWER);

        verify(access).visible(CHALLENGE_ID, VIEWER);
        verify(access, never()).find(CHALLENGE_ID);
    }
}
