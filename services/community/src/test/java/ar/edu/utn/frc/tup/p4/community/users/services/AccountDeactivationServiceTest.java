package ar.edu.utn.frc.tup.p4.community.users.services;

import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.users.MiniProfileByIdRow;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserMiniProfile;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserMiniProfiles;
import ar.edu.utn.frc.tup.p4.community.integration.users.UsersClient;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class AccountDeactivationServiceTest {

    private static final UUID ANA = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID BETO = UUID.fromString("5b1c3d2e-1111-4a2b-9c3d-000000000002");
    private static final UUID ADMIN = UUID.fromString("9f8e7d6c-9999-4b5a-8c3d-000000000080");
    private static final Instant DEACTIVATED_AT = Instant.parse("2026-10-15T20:00:00Z");
    private static final Duration TTL = Duration.ofMinutes(50);

    private UsersClient users;
    private UserDisplayNames names;
    private UserMiniProfiles profiles;
    private CohortModeratorAssignmentJpaRepository assignments;
    private AccountDeactivationService service;

    @BeforeEach
    void setUp() {
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of()),
                null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        users = mock(UsersClient.class);
        assignments = mock(CohortModeratorAssignmentJpaRepository.class);
        // Real caches: the test proves the entries are gone, not that a method was called.
        names = new UserDisplayNames(users, TTL);
        profiles = new UserMiniProfiles(users, TTL);
        service = new AccountDeactivationService(names, profiles, assignments);

        // The batch answers every author as active, so the names are cached.
        when(users.miniProfilesByIds(anyList(), any())).thenAnswer(call -> {
            final List<UUID> ids = call.getArgument(0);
            return ids.stream().map(id -> new MiniProfileByIdRow(id, true, "Nombre", "Apellido", null, null)).toList();
        });
        when(users.miniProfile(any(), any())).thenAnswer(call -> Optional.of(
                new UserMiniProfile(call.getArgument(0), "Nombre", "Apellido", null, null, null, null)));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("La baja olvida el nombre cacheado: el proximo listado vuelve a preguntar a users-service")
    void forgetsTheCachedName() {
        names.resolve(List.of(ANA));
        names.resolve(List.of(ANA));
        verify(users, times(1)).miniProfilesByIds(eq(List.of(ANA)), any());

        service.deactivate(ANA, ADMIN, DEACTIVATED_AT);
        names.resolve(List.of(ANA));

        verify(users, times(2)).miniProfilesByIds(eq(List.of(ANA)), any());
    }

    @Test
    @DisplayName("La baja olvida el mini perfil cacheado: la proxima tarjeta vuelve a preguntar a users-service")
    void forgetsTheCachedMiniProfile() {
        profiles.find(ANA);
        profiles.find(ANA);
        verify(users, times(1)).miniProfile(eq(ANA), any());

        service.deactivate(ANA, ADMIN, DEACTIVATED_AT);
        profiles.find(ANA);

        verify(users, times(2)).miniProfile(eq(ANA), any());
    }

    @Test
    @DisplayName("La baja no toca lo cacheado de otros usuarios")
    void keepsTheOtherUsersCached() {
        names.resolve(List.of(BETO));
        profiles.find(BETO);

        service.deactivate(ANA, ADMIN, DEACTIVATED_AT);
        names.resolve(List.of(BETO));
        profiles.find(BETO);

        verify(users, times(1)).miniProfilesByIds(eq(List.of(BETO)), any());
        verify(users, times(1)).miniProfile(eq(BETO), any());
    }

    @Test
    @DisplayName("La baja revoca sus asignaciones de moderador vigentes con el motivo ACCOUNT_DEACTIVATED")
    void revokesTheModeratorAssignments() {
        when(assignments.revokeActiveAssignmentsOf(ANA, DEACTIVATED_AT, ADMIN, "ACCOUNT_DEACTIVATED"))
                .thenReturn(2);

        final int revoked = service.deactivate(ANA, ADMIN, DEACTIVATED_AT);

        assertThat(revoked).isEqualTo(2);
        verify(assignments).revokeActiveAssignmentsOf(ANA, DEACTIVATED_AT, ADMIN, "ACCOUNT_DEACTIVATED");
    }
}
