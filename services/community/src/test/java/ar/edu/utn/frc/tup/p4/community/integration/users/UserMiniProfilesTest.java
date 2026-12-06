package ar.edu.utn.frc.tup.p4.community.integration.users;

import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.ResourceAccessException;

class UserMiniProfilesTest {

    private static final Duration TTL = Duration.ofMinutes(50);

    private final AtomicLong nanos = new AtomicLong();
    private UsersClient users;
    private UserMiniProfiles profiles;

    @BeforeEach
    void setUp() {
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of()), null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        users = mock(UsersClient.class);
        profiles = new UserMiniProfiles(users, TTL, nanos::get);
        // Re-stubbing with matchers calls this answer with null arguments.
        when(users.miniProfile(any(), any())).thenAnswer(call -> call.getArgument(0) == null
                ? Optional.empty() : Optional.of(profileOf(call.getArgument(0))));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void theProfileIsReusedForFiftyMinutesAndAskedAgainAfterwards() {
        final UUID ana = UUID.randomUUID();

        assertThat(profiles.find(ana)).contains(profileOf(ana));
        nanos.addAndGet(TTL.minusSeconds(1).toNanos());
        assertThat(profiles.find(ana)).contains(profileOf(ana));
        verify(users, times(1)).miniProfile(eq(ana), any());

        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        assertThat(profiles.find(ana)).contains(profileOf(ana));
        verify(users, times(2)).miniProfile(eq(ana), any());
    }

    @Test
    void aNotFoundAnswerIsCachedToo() {
        final UUID gone = UUID.randomUUID();
        when(users.miniProfile(eq(gone), any())).thenReturn(Optional.empty());

        assertThat(profiles.find(gone)).isEmpty();
        assertThat(profiles.find(gone)).isEmpty();
        verify(users, times(1)).miniProfile(eq(gone), any());
    }

    @Test
    void aFailureReachesTheCallerAndIsAskedAgainNextTime() {
        final UUID ana = UUID.randomUUID();
        when(users.miniProfile(eq(ana), any()))
                .thenThrow(new ResourceAccessException("Connection refused"))
                .thenReturn(Optional.of(profileOf(ana)));

        assertThatThrownBy(() -> profiles.find(ana)).isInstanceOf(ResourceAccessException.class);
        assertThat(profiles.find(ana)).contains(profileOf(ana));
        verify(users, times(2)).miniProfile(eq(ana), any());
    }

    @Test
    void usersAreCachedOneByOne() {
        final UUID ana = UUID.randomUUID();
        final UUID bea = UUID.randomUUID();

        profiles.find(ana);
        profiles.find(bea);
        profiles.find(ana);

        verify(users, times(1)).miniProfile(eq(ana), any());
        verify(users, times(1)).miniProfile(eq(bea), any());
    }

    @Test
    void miniProfilesOutsideTupAskUsersInTheCallersOrganization() {
        final UUID userId = UUID.randomUUID();
        final UUID firstOrganization = UUID.randomUUID();
        final UUID secondOrganization = UUID.randomUUID();
        final UserMiniProfiles scopedProfiles = new UserMiniProfiles(
                users, TTL, nanos::get, new OrganizationPolicy());
        when(users.miniProfile(userId, firstOrganization)).thenReturn(Optional.of(
                new UserMiniProfile(userId, "Ana", "Lopez", null, null, null, null)));
        when(users.miniProfile(userId, secondOrganization)).thenReturn(Optional.empty());

        assertThat(scopedProfiles.find(userId, firstOrganization)).isPresent();
        assertThat(scopedProfiles.find(userId, secondOrganization)).isEmpty();
        assertThat(scopedProfiles.find(userId, firstOrganization)).isPresent();

        verify(users, times(1)).miniProfile(userId, firstOrganization);
        verify(users, times(1)).miniProfile(userId, secondOrganization);
    }

    @Test
    void evictForcesTheNextLookupOfThatUserOnly() {
        final UUID evicted = UUID.randomUUID();
        final UUID kept = UUID.randomUUID();
        profiles.find(evicted);
        profiles.find(kept);

        profiles.evict(evicted);
        profiles.find(evicted);
        profiles.find(kept);

        verify(users, times(2)).miniProfile(eq(evicted), any());
        verify(users, times(1)).miniProfile(eq(kept), any());
    }

    @Test
    void theTtlMustBePositiveAndShorterThanTheSignedUrls() {
        assertThatThrownBy(() -> new UserMiniProfiles(users, Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.users.mini-profiles.ttl");
        assertThatThrownBy(() -> new UserMiniProfiles(users, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new UserMiniProfiles(users, Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(new UserMiniProfiles(users, Duration.ofMinutes(59)).find(UUID.randomUUID())).isPresent();
    }

    private static UserMiniProfile profileOf(final UUID id) {
        return new UserMiniProfile(id, "Nombre", id.toString().substring(0, 8), null,
                "https://garage.test/avatar?sig=" + id, null, null);
    }
}
