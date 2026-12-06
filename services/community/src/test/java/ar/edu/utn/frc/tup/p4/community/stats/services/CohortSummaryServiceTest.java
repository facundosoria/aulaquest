package ar.edu.utn.frc.tup.p4.community.stats.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import org.mockito.InOrder;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortSummaryData;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.CohortSummaryResponse;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CohortSummaryServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();

    private CohortCommunityJpaRepository communities;
    private CohortAccessGuard accessGuard;
    private CohortStatsRepository statsRepository;
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");
    private CohortSummaryService service;
    private GatewayPrincipal caller;

    @BeforeEach
    void setUp() {
        communities = mock(CohortCommunityJpaRepository.class);
        accessGuard = mock(CohortAccessGuard.class);
        statsRepository = mock(CohortStatsRepository.class);
        service = new CohortSummaryService(communities, accessGuard, statsRepository,
                Clock.fixed(NOW, ZoneOffset.UTC), 5L);
        caller = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));
    }

    @Test
    @DisplayName("Lanza 404 si la cohorte no existe o no tiene comunidad aprovisionada")
    void summaryWhenCohortNotFoundThrowsNotFound() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.summary(COHORT_ID, caller))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Comunidad no encontrada");
    }

    @Test
    @DisplayName("Lanza 403 si el usuario no tiene membresía en la cohorte")
    void summaryWhenCallerNotMemberThrowsAccessDenied() {
        final CohortCommunityEntity entity = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE");
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(entity));
        doThrow(CommunityException.accessDenied("Cohort membership is required"))
                .when(accessGuard).requireMember(COHORT_ID, caller, "Cohort membership is required");

        assertThatThrownBy(() -> service.summary(COHORT_ID, caller))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Cohort membership is required");

        verify(statsRepository, never()).summary(any(), any());
    }

    @Test
    @DisplayName("Devuelve el resumen de publicaciones y participantes para un miembro activo")
    void summaryWhenCallerIsMemberReturnsSummary() {
        final CohortCommunityEntity entity = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE");
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(entity));
        when(accessGuard.requireMember(COHORT_ID, caller, "Cohort membership is required"))
                .thenReturn(CommunityRole.STUDENT);
        when(statsRepository.summary(any(), any())).thenReturn(new CohortSummaryData(42L, 17L, 3L, 9L, 1800.0, 7L));

        final CohortSummaryResponse response = service.summary(COHORT_ID, caller);

        assertThat(response.cohortId()).isEqualTo(COHORT_ID);
        assertThat(response.posts()).isEqualTo(42L);
        assertThat(response.participants()).isEqualTo(17L);
        assertThat(response.questionsUnanswered()).isEqualTo(3L);
        assertThat(response.medianFirstResponseSeconds()).isEqualTo(1800.0);
        assertThat(response.activeParticipants7d()).isEqualTo(7L);
        final InOrder inOrder = inOrder(accessGuard, statsRepository);
        inOrder.verify(accessGuard).requireMember(COHORT_ID, caller, "Cohort membership is required");
        inOrder.verify(statsRepository).summary(COHORT_ID, NOW.minus(Duration.ofDays(7)));
    }

    @Test
    @DisplayName("Devuelve ceros cuando la comunidad no tiene publicaciones ni actividad")
    void summaryWhenCommunityIsEmptyReturnsZeros() {
        final CohortCommunityEntity entity = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE");
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(entity));
        when(accessGuard.requireMember(COHORT_ID, caller, "Cohort membership is required"))
                .thenReturn(CommunityRole.PROFESSOR);
        when(statsRepository.summary(any(), any())).thenReturn(new CohortSummaryData(0L, 0L, 0L, 0L, null, 0L));

        final CohortSummaryResponse response = service.summary(COHORT_ID, caller);

        assertThat(response.posts()).isZero();
        assertThat(response.participants()).isZero();
        assertThat(response.questionsUnanswered()).isZero();
        assertThat(response.activeParticipants7d()).isZero();
        assertThat(response.medianFirstResponseSeconds()).isNull();
    }

    @Test
    @DisplayName("La mediana va null con menos respuestas que el minimo de muestra")
    void summaryWithholdsMedianBelowMinSample() {
        stubMember(new CohortSummaryData(10L, 4L, 5L, 4L, 900.0, 3L));

        assertThat(service.summary(COHORT_ID, caller).medianFirstResponseSeconds()).isNull();
    }

    @Test
    @DisplayName("La mediana se informa cuando las respuestas alcanzan el minimo de muestra")
    void summaryKeepsMedianAtMinSample() {
        stubMember(new CohortSummaryData(10L, 4L, 5L, 5L, 900.0, 3L));

        assertThat(service.summary(COHORT_ID, caller).medianFirstResponseSeconds()).isEqualTo(900.0);
    }

    @Test
    @DisplayName("La mediana va null cuando no hay preguntas respondidas")
    void summaryMedianNullWithoutAnsweredQuestions() {
        stubMember(new CohortSummaryData(2L, 1L, 2L, 0L, null, 1L));

        assertThat(service.summary(COHORT_ID, caller).medianFirstResponseSeconds()).isNull();
    }

    private void stubMember(final CohortSummaryData data) {
        final CohortCommunityEntity entity = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort Test", "ACTIVE");
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(entity));
        when(accessGuard.requireMember(COHORT_ID, caller, "Cohort membership is required"))
                .thenReturn(CommunityRole.STUDENT);
        when(statsRepository.summary(any(), any())).thenReturn(data);
    }
}
