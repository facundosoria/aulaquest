package ar.edu.utn.frc.tup.p4.community.stats.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.domain.UserParticipation;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.UserParticipationResponse;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class UserParticipationServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID CALLER_ID = UUID.randomUUID();
    private static final UUID OTHER_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");
    private static final String MEMBER_MESSAGE = "Cohort membership is required";

    private CohortCommunityJpaRepository communities;
    private CohortAccessGuard accessGuard;
    private CohortStatsRepository statsRepository;
    private UserParticipationService service;
    private GatewayPrincipal caller;

    @BeforeEach
    void setUp() {
        communities = mock(CohortCommunityJpaRepository.class);
        accessGuard = mock(CohortAccessGuard.class);
        statsRepository = mock(CohortStatsRepository.class);
        service = new UserParticipationService(communities, accessGuard, statsRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
        caller = GatewayPrincipal.person(CALLER_ID, Set.of("STUDENT"));
    }

    private void communityExists() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.of(new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(),
                "Cohort Test", "ACTIVE")));
    }

    @Test
    @DisplayName("Una cohorte sin comunidad responde 404 antes de autorizar o leer")
    void unknownCommunityIsNotFoundBeforeAuthorizing() {
        when(communities.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.forUser(COHORT_ID, OTHER_ID, caller))
                .isInstanceOf(CommunityException.class).hasMessageContaining("Comunidad no encontrada");
        assertThatThrownBy(() -> service.forCaller(COHORT_ID, caller))
                .isInstanceOf(CommunityException.class).hasMessageContaining("Comunidad no encontrada");
        verifyNoInteractions(accessGuard, statsRepository);
    }

    @Test
    @DisplayName("Leer a otro usuario exige VIEW_AUDIT y autoriza antes de leer")
    void otherUserRequiresStaffPermissionBeforeReading() {
        communityExists();
        when(statsRepository.participation(COHORT_ID, OTHER_ID)).thenReturn(new UserParticipation(2, 5, 1, 3));

        final UserParticipationResponse response = service.forUser(COHORT_ID, OTHER_ID, caller);

        final InOrder order = inOrder(accessGuard, statsRepository);
        order.verify(accessGuard).require(COHORT_ID, caller, CohortPermission.VIEW_AUDIT);
        order.verify(statsRepository).participation(COHORT_ID, OTHER_ID);
        assertThat(response.userId()).isEqualTo(OTHER_ID);
        assertThat(response.cohortId()).isEqualTo(COHORT_ID);
        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.generatedAt()).isEqualTo(NOW);
        assertThat(response.questionsCount()).isEqualTo(2L);
        assertThat(response.answersCount()).isEqualTo(5L);
        assertThat(response.answersAccepted()).isEqualTo(1L);
        assertThat(response.answersTeacherValidated()).isEqualTo(3L);
    }

    @Test
    @DisplayName("Sin permiso de staff no se lee nada del repositorio")
    void deniedStaffCheckDoesNotRead() {
        communityExists();
        doThrow(CommunityException.accessDenied("no")).when(accessGuard)
                .require(COHORT_ID, caller, CohortPermission.VIEW_AUDIT);

        assertThatThrownBy(() -> service.forUser(COHORT_ID, OTHER_ID, caller))
                .isInstanceOf(CommunityException.class);
        verifyNoInteractions(statsRepository);
    }

    @Test
    @DisplayName("Un userId igual al del llamador se resuelve como la propia: solo exige ser miembro")
    void ownUserIdOnlyRequiresMembership() {
        communityExists();
        when(accessGuard.requireMember(COHORT_ID, caller, MEMBER_MESSAGE)).thenReturn(CommunityRole.STUDENT);
        when(statsRepository.participation(COHORT_ID, CALLER_ID)).thenReturn(new UserParticipation(0, 0, 0, 0));

        final UserParticipationResponse response = service.forUser(COHORT_ID, CALLER_ID, caller);

        verify(accessGuard).requireMember(COHORT_ID, caller, MEMBER_MESSAGE);
        verify(accessGuard, org.mockito.Mockito.never()).require(any(), any(), any());
        assertThat(response.userId()).isEqualTo(CALLER_ID);
        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.questionsCount()).isZero();
    }

    @Test
    @DisplayName("La propia participacion lee al llamador y un no miembro no lee nada")
    void forCallerReadsOwnAndDeniesNonMembers() {
        communityExists();
        when(accessGuard.requireMember(COHORT_ID, caller, MEMBER_MESSAGE)).thenReturn(CommunityRole.STUDENT);
        when(statsRepository.participation(COHORT_ID, CALLER_ID)).thenReturn(new UserParticipation(1, 2, 0, 0));

        assertThat(service.forCaller(COHORT_ID, caller).answersCount()).isEqualTo(2L);

        doThrow(CommunityException.accessDenied(MEMBER_MESSAGE)).when(accessGuard)
                .requireMember(COHORT_ID, caller, MEMBER_MESSAGE);
        assertThatThrownBy(() -> service.forCaller(COHORT_ID, caller)).isInstanceOf(CommunityException.class);
    }
}
