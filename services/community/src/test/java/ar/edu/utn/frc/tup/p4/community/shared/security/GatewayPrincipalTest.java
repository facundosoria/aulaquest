package ar.edu.utn.frc.tup.p4.community.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GatewayPrincipalTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    void personExposesUserIdAndRolesAndNamesItselfByUserId() {
        final GatewayPrincipal p = GatewayPrincipal.person(ID, Set.of("STUDENT"));

        assertThat(p.isPerson()).isTrue();
        assertThat(p.isService()).isFalse();
        assertThat(p.userId()).isEqualTo(ID);
        assertThat(p.serviceId()).isNull();
        assertThat(p.roles()).containsExactly("STUDENT");
        assertThat(p.scopes()).isEmpty();
        assertThat(p.getName()).isEqualTo(ID.toString());
    }

    @Test
    void serviceExposesServiceIdAndScopesAndNamesItselfByServiceId() {
        final GatewayPrincipal p = GatewayPrincipal.service("users-service", Set.of("MS", "x.y"));

        assertThat(p.isService()).isTrue();
        assertThat(p.isPerson()).isFalse();
        assertThat(p.userId()).isNull();
        assertThat(p.serviceId()).isEqualTo("users-service");
        assertThat(p.roles()).isEmpty();
        assertThat(p.scopes()).containsExactlyInAnyOrder("MS", "x.y");
        assertThat(p.getName()).isEqualTo("users-service");
    }

    @Test
    void setsAreCopiedAndImmutable() {
        final Set<String> source = new HashSet<>(Set.of("ADMIN"));
        final GatewayPrincipal p = GatewayPrincipal.person(ID, source);
        source.add("OTHER");

        assertThat(p.roles()).containsExactly("ADMIN");
        assertThatThrownBy(() -> p.roles().add("X")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nullSetsBecomeEmpty() {
        final GatewayPrincipal p = GatewayPrincipal.person(ID, null);

        assertThat(p.roles()).isEmpty();
    }
}
