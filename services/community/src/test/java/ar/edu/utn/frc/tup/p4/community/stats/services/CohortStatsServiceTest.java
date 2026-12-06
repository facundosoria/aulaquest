package ar.edu.utn.frc.tup.p4.community.stats.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortActivity;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.CohortStatsResponse;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CohortStatsServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");

    private CohortCommunityJpaRepository communities;
    private CohortAccessGuard accessGuard;
    private CohortStatsRepository repository;
    private CohortStatsService service;
    private GatewayPrincipal caller;

    @BeforeEach
    void setUp() {
        communities = mock(CohortCommunityJpaRepository.class);
        accessGuard = mock(CohortAccessGuard.class);
        repository = mock(CohortStatsRepository.class);
        service = new CohortStatsService(communities, accessGuard, repository,
                Clock.fixed(NOW, ZoneOffset.UTC), 5);
        caller = GatewayPrincipal.person(UUID.randomUUID(), Set.of("TEACHER"));
    }

    @Test
    void rejectsUnknownCommunityBeforeCheckingPermissions() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.stats(COHORT_ID, caller))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Comunidad no encontrada");
        verify(accessGuard, org.mockito.Mockito.never()).require(COHORT_ID, caller, CohortPermission.VIEW_AUDIT);
    }

    @Test
    void propagatesPermissionDenialWithoutReadingStats() {
        givenCommunity();
        doThrow(CommunityException.accessDenied("audit required"))
                .when(accessGuard).require(COHORT_ID, caller, CohortPermission.VIEW_AUDIT);

        assertThatThrownBy(() -> service.stats(COHORT_ID, caller))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("audit required");
        verify(repository, org.mockito.Mockito.never()).activity(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void propagatesStatsRepositoryFailureAfterAuthorization() {
        givenCommunity();
        RuntimeException failure = new RuntimeException("stats query failed");
        when(repository.activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L))).thenThrow(failure);

        assertThatThrownBy(() -> service.stats(COHORT_ID, caller))
                .isSameAs(failure);

        verify(accessGuard).require(COHORT_ID, caller, CohortPermission.VIEW_AUDIT);
        verify(repository).activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L));
    }

    @Test
    void returnsNoDataWithNullMetricsForEmptyCommunity() {
        givenCommunity();
        when(repository.activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L)))
                .thenReturn(new CohortActivity(0, 3, 2, 12.0, 1, 4, 6, 0));

        CohortStatsResponse response = service.stats(COHORT_ID, caller);

        assertThat(response.status()).isEqualTo("NO_DATA");
        assertThat(response.posts()).isNull();
        assertThat(response.questionsUnanswered()).isNull();
        assertThat(response.answersValidatedByTeacher()).isNull();
        assertThat(response.openReports()).isNull();
        assertThat(response.activeParticipants7d()).isNull();
        assertThat(response.medianFirstResponseSeconds()).isNull();
        assertThat(response.generatedAt()).isEqualTo(NOW);
        verify(accessGuard).require(COHORT_ID, caller, CohortPermission.VIEW_AUDIT);
        verify(repository).activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L));
    }

    @Test
    void withholdsMedianUntilMinimumAnsweredSample() {
        givenCommunity();
        CohortActivity activity = new CohortActivity(8, 1, 4, 42.5, 3, 2, 9, 0);
        when(repository.activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L))).thenReturn(activity);

        CohortStatsResponse response = service.stats(COHORT_ID, caller);

        assertThat(response.status()).isEqualTo("INSUFFICIENT_SAMPLE");
        assertThat(response.posts()).isEqualTo(8);
        assertThat(response.medianFirstResponseSeconds()).isNull();
    }
    @Test
    void keepsMedianNullWhenRepositoryHasNoMedian() {
        givenCommunity();
        CohortActivity activity = new CohortActivity(4, 2, 1, null, 0, 1, 3, 0);
        when(repository.activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L))).thenReturn(activity);

        CohortStatsResponse response = service.stats(COHORT_ID, caller);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.posts()).isEqualTo(4);
        assertThat(response.medianFirstResponseSeconds()).isNull();
    }

    @Test
    void returnsAllMetricsWhenSampleIsEnough() {
        givenCommunity();
        CohortActivity activity = new CohortActivity(8, 1, 5, 42.5, 3, 2, 9, 0);
        when(repository.activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L))).thenReturn(activity);

        CohortStatsResponse response = service.stats(COHORT_ID, caller);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.posts()).isEqualTo(8);
        assertThat(response.questionsUnanswered()).isEqualTo(1);
        assertThat(response.answersValidatedByTeacher()).isEqualTo(3);
        assertThat(response.openReports()).isEqualTo(2);
        assertThat(response.activeParticipants7d()).isEqualTo(9);
        assertThat(response.medianFirstResponseSeconds()).isEqualTo(42.5);
        assertThat(response.generatedAt()).isEqualTo(NOW);
        verify(accessGuard).require(COHORT_ID, caller, CohortPermission.VIEW_AUDIT);
    }

    @Test
    void showsMedianWhenAnsweredSampleExactlyMeetsMinimum() {
        givenCommunity();
        when(repository.activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L)))
                .thenReturn(new CohortActivity(2, 0, 5, 12.25, 1, 0, 2, 0));

        CohortStatsResponse response = service.stats(COHORT_ID, caller);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.medianFirstResponseSeconds()).isEqualTo(12.25);
    }

    @Test
    void showsMedianWhenConfiguredMinimumSampleIsZero() {
        service = new CohortStatsService(communities, accessGuard, repository,
                Clock.fixed(NOW, ZoneOffset.UTC), 0);
        givenCommunity();
        when(repository.activity(COHORT_ID, NOW.minusSeconds(7 * 24 * 60 * 60L)))
                .thenReturn(new CohortActivity(1, 0, 0, 8.5, 0, 0, 1, 0));

        CohortStatsResponse response = service.stats(COHORT_ID, caller);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.medianFirstResponseSeconds()).isEqualTo(8.5);
    }

    private void givenCommunity() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, UUID.randomUUID(), UUID.randomUUID(), "Test", "ACTIVE")));
    }
}
