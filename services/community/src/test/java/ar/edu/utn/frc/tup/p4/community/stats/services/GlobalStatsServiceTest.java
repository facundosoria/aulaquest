package ar.edu.utn.frc.tup.p4.community.stats.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.stats.domain.GlobalActivity;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.GlobalStatsResponse;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GlobalStatsServiceTest {

    private static final UUID ORG_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID USER_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-29T12:00:00Z");

    private CohortStatsRepository statsRepository;
    private OrganizationPolicy organizationPolicy;
    private GlobalStatsService service;

    @BeforeEach
    void setUp() {
        statsRepository = mock(CohortStatsRepository.class);
        organizationPolicy = mock(OrganizationPolicy.class);
        service = new GlobalStatsService(statsRepository, organizationPolicy, Clock.fixed(NOW, ZoneOffset.UTC));
        when(organizationPolicy.forPerson(any())).thenReturn(ORG_ID);
    }

    @Test
    @DisplayName("Un ADMIN lee exitosamente los indicadores globales calculados")
    void adminReadsGlobalStatsSuccessfully() {
        final GatewayPrincipal caller = GatewayPrincipal.person(USER_ID, ORG_ID, Set.of("ADMIN"));
        when(statsRepository.globalActivity(eq(ORG_ID), eq(NOW.minus(Duration.ofDays(7)))))
                .thenReturn(new GlobalActivity(100L, 60L, 10L, 150L, 40L, 5L, 35L, 8L));

        final GlobalStatsResponse response = service.globalStats(caller);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.generatedAt()).isEqualTo(NOW);
        assertThat(response.posts()).isEqualTo(100L);
        assertThat(response.questions()).isEqualTo(60L);
        assertThat(response.questionsUnanswered()).isEqualTo(10L);
        assertThat(response.answers()).isEqualTo(150L);
        assertThat(response.answersValidatedByTeacher()).isEqualTo(40L);
        assertThat(response.openReports()).isEqualTo(5L);
        assertThat(response.activeParticipants7d()).isEqualTo(35L);
        assertThat(response.cohortsWithActivity7d()).isEqualTo(8L);
        verify(organizationPolicy).forPerson(caller);
    }

    @Test
    @DisplayName("Un GESTOR de plataforma lee exitosamente los indicadores globales")
    void gestorReadsGlobalStatsSuccessfully() {
        final GatewayPrincipal caller = GatewayPrincipal.person(USER_ID, ORG_ID, Set.of("GESTOR"));
        when(statsRepository.globalActivity(eq(ORG_ID), eq(NOW.minus(Duration.ofDays(7)))))
                .thenReturn(new GlobalActivity(15L, 5L, 1L, 20L, 3L, 0L, 12L, 2L));

        final GlobalStatsResponse response = service.globalStats(caller);

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.posts()).isEqualTo(15L);
        assertThat(response.openReports()).isZero();
    }

    @Test
    @DisplayName("Una organizacion sin publicaciones devuelve NO_DATA y todos los indicadores en null")
    void organizationWithoutPostsReturnsNoData() {
        final GatewayPrincipal caller = GatewayPrincipal.person(USER_ID, ORG_ID, Set.of("ADMIN"));
        when(statsRepository.globalActivity(eq(ORG_ID), any()))
                .thenReturn(new GlobalActivity(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L));

        final GlobalStatsResponse response = service.globalStats(caller);

        assertThat(response.status()).isEqualTo("NO_DATA");
        assertThat(response.generatedAt()).isEqualTo(NOW);
        assertThat(response.posts()).isNull();
        assertThat(response.questions()).isNull();
        assertThat(response.questionsUnanswered()).isNull();
        assertThat(response.answers()).isNull();
        assertThat(response.answersValidatedByTeacher()).isNull();
        assertThat(response.openReports()).isNull();
        assertThat(response.activeParticipants7d()).isNull();
        assertThat(response.cohortsWithActivity7d()).isNull();
    }

    @Test
    @DisplayName("Un estudiante o docente sin rol global ADMIN/GESTOR recibe 403 Forbidden")
    void nonStaffRolesAreDenied() {
        final GatewayPrincipal student = GatewayPrincipal.person(USER_ID, ORG_ID, Set.of("STUDENT"));
        final GatewayPrincipal professor = GatewayPrincipal.person(USER_ID, ORG_ID, Set.of("PROFESSOR"));
        final GatewayPrincipal noRoles = GatewayPrincipal.person(USER_ID, ORG_ID, Set.of());

        assertThatThrownBy(() -> service.globalStats(student))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Se requiere rol ADMIN o GESTOR");

        assertThatThrownBy(() -> service.globalStats(professor))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Se requiere rol ADMIN o GESTOR");

        assertThatThrownBy(() -> service.globalStats(noRoles))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Se requiere rol ADMIN o GESTOR");
    }

    @Test
    @DisplayName("Un llamador nulo, sin userId o de tipo servicio recibe 403 Forbidden")
    void unauthenticatedOrServiceCallerIsDenied() {
        final GatewayPrincipal serviceCaller = GatewayPrincipal.service("svc-test", Set.of("scope"));
        final GatewayPrincipal noUser = new GatewayPrincipal(GatewayPrincipal.Type.USER, null, ORG_ID, null,
                Set.of("ADMIN"), Set.of());

        assertThatThrownBy(() -> service.globalStats(null))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("A user identity is required");

        assertThatThrownBy(() -> service.globalStats(serviceCaller))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("A user identity is required");

        assertThatThrownBy(() -> service.globalStats(noUser))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("A user identity is required");
    }

    @Test
    @DisplayName("Cuando falta la organizacion el policy lanza notFound 404")
    void missingOrganizationThrowsNotFound() {
        final GatewayPrincipal caller = GatewayPrincipal.person(USER_ID, null, Set.of("ADMIN"));
        when(organizationPolicy.forPerson(caller)).thenThrow(CommunityException.notFound("Resource not found"));

        assertThatThrownBy(() -> service.globalStats(caller))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Resource not found");
    }

    @Test
    @DisplayName("El constructor de produccion inicializa correctamente con el reloj del sistema")
    void productionConstructorWorks() {
        final GlobalStatsService prodService = new GlobalStatsService(statsRepository, organizationPolicy);
        assertThat(prodService).isNotNull();
    }
}
