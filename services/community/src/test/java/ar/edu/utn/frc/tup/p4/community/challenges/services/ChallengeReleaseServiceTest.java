package ar.edu.utn.frc.tup.p4.community.challenges.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.challenges.repositories.ChallengeReleaseJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClientPort;
import ar.edu.utn.frc.tup.p4.community.integration.roadmap.ChallengeWindow;
import ar.edu.utn.frc.tup.p4.community.integration.roadmap.RoadmapClient;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChallengeReleaseServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final UUID ORGANIZATION_ID = UUID.fromString("7f3c9a10-1111-4222-8333-444455556666");
    private static final UUID COHORT_ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000001");
    private static final UUID CHALLENGE_ID = UUID.fromString("b3e34b1a-85d8-4a92-93cb-33d31fc3a9b2");

    private ChallengeClientPort challengeClient;
    private RoadmapClient roadmapClient;
    private ChallengeReleaseJpaRepository repository;
    private CohortCommunityJpaRepository cohortCommunities;
    private ChallengeReleaseService service;
    private ChallengeReleaseRecorder recorder;

    @BeforeEach
    void setUp() {
        challengeClient = mock(ChallengeClientPort.class);
        roadmapClient = mock(RoadmapClient.class);
        repository = mock(ChallengeReleaseJpaRepository.class);
        cohortCommunities = mock(CohortCommunityJpaRepository.class);
        recorder = mock(ChallengeReleaseRecorder.class);
        givenCohortOrganization(ORGANIZATION_ID);
        service = new ChallengeReleaseService(challengeClient, roadmapClient, repository, cohortCommunities, recorder,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(5));
    }

    private void givenCohortOrganization(final UUID organizationId) {
        final CohortCommunityEntity community = mock(CohortCommunityEntity.class);
        when(community.getOrganizationId()).thenReturn(organizationId);
        when(cohortCommunities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));
    }

    @Test
    @DisplayName("Asks Engine for the open attempts of the organization that owns the cohort")
    void isReleased_whenUntilPassed_scopesOpenCountToTheCohortOrganization() {
        final UUID otherOrganization = UUID.fromString("9d8c7b6a-2222-4333-8444-555566667777");
        givenCohortOrganization(otherOrganization);
        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, otherOrganization))
                .thenReturn(windowUntil(NOW.minusSeconds(60)));
        when(challengeClient.openAttemptCount(otherOrganization, COHORT_ID, CHALLENGE_ID)).thenReturn(0L);

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isTrue();
        verify(challengeClient).openAttemptCount(otherOrganization, COHORT_ID, CHALLENGE_ID);
        verify(challengeClient, never()).openAttemptCount(eq(ORGANIZATION_ID), any(), any());
    }

    @Test
    @DisplayName("Is not released and does not query Engine when the cohort has no community")
    void isReleased_whenCohortHasNoCommunity_isNotReleasedAndSkipsEngine() {
        when(cohortCommunities.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());
        givenWindowUntil(NOW.minusSeconds(60));

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();
        verify(challengeClient, never()).openAttemptCount(any(), any(), any());
        verify(recorder, never()).record(any(), any(), any());
    }

    @Test
    @DisplayName("Asks Roadmap for the window with the persisted organization of the cohort when evaluating")
    void isReleased_asksRoadmapWithThePersistedCohortOrganization() {
        final UUID otherOrganization = UUID.fromString("9d8c7b6a-2222-4333-8444-555566667777");
        givenCohortOrganization(otherOrganization);
        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, otherOrganization))
                .thenReturn(windowUntil(NOW.plusSeconds(60)));

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();

        verify(roadmapClient).findWindow(COHORT_ID, CHALLENGE_ID, otherOrganization);
        verify(roadmapClient, never()).findWindow(any(), any(), eq(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("windowUntil asks Roadmap with the persisted organization of the cohort")
    void windowUntil_asksRoadmapWithThePersistedCohortOrganization() {
        final UUID otherOrganization = UUID.fromString("9d8c7b6a-2222-4333-8444-555566667777");
        givenCohortOrganization(otherOrganization);
        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, otherOrganization))
                .thenReturn(windowUntil(NOW.plusSeconds(3600)));

        assertThat(service.windowUntil(COHORT_ID, CHALLENGE_ID)).contains(NOW.plusSeconds(3600));
        verify(roadmapClient, never()).findWindow(any(), any(), eq(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("windowUntil is empty and does not call Roadmap when the cohort has no community")
    void windowUntil_whenCohortHasNoCommunity_isEmptyWithoutCallingRoadmap() {
        when(cohortCommunities.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        assertThat(service.windowUntil(COHORT_ID, CHALLENGE_ID)).isEmpty();
        verifyNoInteractions(roadmapClient);
    }

    private static Optional<ChallengeWindow> windowUntil(final Instant until) {
        return Optional.of(new ChallengeWindow(CHALLENGE_ID, COHORT_ID,
                OffsetDateTime.ofInstant(NOW.minus(Duration.ofDays(30)), ZoneOffset.UTC),
                until == null ? null : OffsetDateTime.ofInstant(until, ZoneOffset.ofHours(-3))));
    }

    private void givenWindowUntil(final Instant until) {
        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID)).thenReturn(windowUntil(until));
    }

    @Test
    @DisplayName("Releases and records the pair when until has passed and no attempt is open")
    void isReleased_whenUntilPassedAndNoOpenAttempts_releasesAndInserts() {
        givenWindowUntil(NOW.minusSeconds(60));
        when(challengeClient.openAttemptCount(any(), eq(COHORT_ID), eq(CHALLENGE_ID))).thenReturn(0L);

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isTrue();

        verify(recorder).record(COHORT_ID, CHALLENGE_ID, NOW);
    }

    @Test
    @DisplayName("Releases exactly at until: the bound is exclusive")
    void isReleased_whenUntilIsNow_releases() {
        givenWindowUntil(NOW);
        when(challengeClient.openAttemptCount(any(), eq(COHORT_ID), eq(CHALLENGE_ID))).thenReturn(0L);

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isTrue();
    }

    @Test
    @DisplayName("Does not release while attempts are open")
    void isReleased_whenUntilPassedButAttemptsOpen_isNotReleased() {
        givenWindowUntil(NOW.minusSeconds(60));
        when(challengeClient.openAttemptCount(any(), eq(COHORT_ID), eq(CHALLENGE_ID))).thenReturn(2L);

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();

        verify(recorder, never()).record(any(), any(), any());
    }

    @Test
    @DisplayName("Does not release before until, and does not even ask the engine")
    void isReleased_whenUntilInFuture_isNotReleased() {
        givenWindowUntil(NOW.plusSeconds(1));

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();

        verifyNoInteractions(challengeClient);
        verify(recorder, never()).record(any(), any(), any());
    }

    @Test
    @DisplayName("Does not release when until is null")
    void isReleased_whenUntilIsNull_isNotReleased() {
        givenWindowUntil(null);

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();

        verifyNoInteractions(challengeClient);
    }

    @Test
    @DisplayName("Fail-closed: a Roadmap 404 (no window) is not released")
    void isReleased_whenRoadmapHasNoWindow_isNotReleased() {
        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID)).thenReturn(Optional.empty());

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();

        verifyNoInteractions(challengeClient);
    }

    @Test
    @DisplayName("Fail-closed: Roadmap down, 5xx or 403 is not released and never throws")
    void isReleased_whenRoadmapFails_isNotReleased() {
        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID))
                .thenThrow(CommunityException.serviceUnavailable("roadmap down", 30));

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();

        verify(recorder, never()).record(any(), any(), any());
    }

    @Test
    @DisplayName("Fail-closed: Engine down, 5xx or 403 is not released and never throws")
    void isReleased_whenEngineFails_isNotReleased() {
        givenWindowUntil(NOW.minusSeconds(60));
        when(challengeClient.openAttemptCount(any(), eq(COHORT_ID), eq(CHALLENGE_ID)))
                .thenThrow(CommunityException.serviceUnavailable("engine down", 30));

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();

        verify(recorder, never()).record(any(), any(), any());
    }

    @Test
    @DisplayName("evaluateAll isolates a failure and continues with later challenges")
    void evaluateAll_whenOneFails_continuesAndReportsFailure() {
        final UUID second = UUID.randomUUID();
        final UUID third = UUID.randomUUID();
        givenWindowUntil(NOW.minusSeconds(60));
        when(challengeClient.openAttemptCount(any(), eq(COHORT_ID), eq(CHALLENGE_ID))).thenReturn(0L);
        when(roadmapClient.findWindow(COHORT_ID, second, ORGANIZATION_ID))
                .thenThrow(CommunityException.serviceUnavailable("roadmap down", 30));
        when(roadmapClient.findWindow(COHORT_ID, third, ORGANIZATION_ID)).thenReturn(Optional.empty());

        final boolean completed = service.evaluateAll(COHORT_ID, List.of(CHALLENGE_ID, second, third));

        assertThat(completed).isFalse();
        verify(recorder).record(COHORT_ID, CHALLENGE_ID, NOW);
        verify(roadmapClient).findWindow(COHORT_ID, third, ORGANIZATION_ID);
    }

    @Test
    @DisplayName("evaluateAll reports completion when every challenge was evaluated, even if none is due")
    void evaluateAll_whenAllEvaluated_reportsCompletion() {
        givenWindowUntil(NOW.plusSeconds(60));

        assertThat(service.evaluateAll(COHORT_ID, List.of(CHALLENGE_ID))).isTrue();
        assertThat(service.evaluateAll(COHORT_ID, List.of())).isTrue();
    }

    @Test
    @DisplayName("Fail-closed: an unexpected exception is not released and never propagates")
    void isReleased_whenUnexpectedExceptionOccurs_isNotReleased() {
        when(repository.existsByCohortIdAndChallengeId(COHORT_ID, CHALLENGE_ID))
                .thenThrow(new IllegalStateException("database down"));

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();
    }

    @Test
    @DisplayName("An already released pair answers true without calling any client")
    void isReleased_whenAlreadyRecorded_doesNotCallClients() {
        when(repository.existsByCohortIdAndChallengeId(COHORT_ID, CHALLENGE_ID)).thenReturn(true);

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isTrue();

        // Nothing is written on the read path: late notices are the job's responsibility.
        verifyNoInteractions(roadmapClient, challengeClient, recorder);
    }

    @Test
    @DisplayName("Caches the evaluation: a second call does not query again")
    void isReleased_whenCalledTwiceWithinTtl_evaluatesOnce() {
        givenWindowUntil(NOW.plusSeconds(3600));

        service.isReleased(COHORT_ID, CHALLENGE_ID);
        service.isReleased(COHORT_ID, CHALLENGE_ID);

        verify(roadmapClient, times(1)).findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);
        verify(repository, times(1)).existsByCohortIdAndChallengeId(COHORT_ID, CHALLENGE_ID);
    }

    @Test
    @DisplayName("Does not cache a failed evaluation: the next call retries")
    void isReleased_afterFailure_retries() {
        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID))
                .thenThrow(CommunityException.serviceUnavailable("roadmap down", 30))
                .thenReturn(windowUntil(NOW.minusSeconds(60)));
        when(challengeClient.openAttemptCount(any(), eq(COHORT_ID), eq(CHALLENGE_ID))).thenReturn(0L);

        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();
        assertThat(service.isReleased(COHORT_ID, CHALLENGE_ID)).isTrue();
    }

    @Test
    @DisplayName("invalidate forces a new evaluation and drops the Roadmap window cache")
    void invalidate_forcesRequery() {
        givenWindowUntil(NOW.plusSeconds(3600));
        service.isReleased(COHORT_ID, CHALLENGE_ID);

        service.invalidate(COHORT_ID, CHALLENGE_ID);
        service.isReleased(COHORT_ID, CHALLENGE_ID);

        verify(roadmapClient, times(2)).findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);
        verify(roadmapClient).invalidate(COHORT_ID, CHALLENGE_ID);
    }

    @Test
    @DisplayName("The cache is per (cohort, challenge) pair")
    void isReleased_isCachedPerPair() {
        final UUID otherChallenge = UUID.randomUUID();
        givenWindowUntil(NOW.plusSeconds(3600));
        when(roadmapClient.findWindow(COHORT_ID, otherChallenge, ORGANIZATION_ID)).thenReturn(windowUntil(NOW.plusSeconds(3600)));

        service.isReleased(COHORT_ID, CHALLENGE_ID);
        service.isReleased(COHORT_ID, otherChallenge);

        verify(roadmapClient).findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID);
        verify(roadmapClient).findWindow(COHORT_ID, otherChallenge, ORGANIZATION_ID);
    }

    @Test
    @DisplayName("windowUntil exposes the until as an Instant")
    void windowUntil_whenPresent_returnsInstant() {
        givenWindowUntil(NOW.plusSeconds(3600));

        assertThat(service.windowUntil(COHORT_ID, CHALLENGE_ID)).contains(NOW.plusSeconds(3600));
    }

    @Test
    @DisplayName("windowUntil is empty when until is null, the window is unknown or Roadmap fails")
    void windowUntil_whenUnknownNullOrFailing_isEmpty() {
        givenWindowUntil(null);
        assertThat(service.windowUntil(COHORT_ID, CHALLENGE_ID)).isEmpty();

        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID)).thenReturn(Optional.empty());
        assertThat(service.windowUntil(COHORT_ID, CHALLENGE_ID)).isEmpty();

        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID))
                .thenThrow(CommunityException.serviceUnavailable("roadmap down", 30));
        assertThat(service.windowUntil(COHORT_ID, CHALLENGE_ID)).isEmpty();
    }

    @Test
    @DisplayName("unlocksAt only reports an until that is still in the future")
    void unlocksAt_onlyForFutureUntil() {
        givenWindowUntil(NOW.plusSeconds(3600));
        assertThat(service.unlocksAt(COHORT_ID, CHALLENGE_ID)).contains(NOW.plusSeconds(3600));

        givenWindowUntil(NOW);
        assertThat(service.unlocksAt(COHORT_ID, CHALLENGE_ID)).isEmpty();

        givenWindowUntil(NOW.minusSeconds(1));
        assertThat(service.unlocksAt(COHORT_ID, CHALLENGE_ID)).isEmpty();
    }

    @Test
    @DisplayName("The production constructor uses the system clock")
    void productionConstructor_usesSystemClock() {
        final ChallengeReleaseService systemClockService =
                new ChallengeReleaseService(challengeClient, roadmapClient, repository, cohortCommunities, recorder, Duration.ofMinutes(1));
        when(roadmapClient.findWindow(COHORT_ID, CHALLENGE_ID, ORGANIZATION_ID))
                .thenReturn(windowUntil(Instant.now().plus(Duration.ofDays(1))));

        assertThat(systemClockService.isReleased(COHORT_ID, CHALLENGE_ID)).isFalse();
    }
}
