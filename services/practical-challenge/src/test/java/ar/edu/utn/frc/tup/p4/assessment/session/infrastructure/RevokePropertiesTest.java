package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.config.CallerRoles;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RevokePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Only.class);

    @Configuration
    @EnableConfigurationProperties(RevokeProperties.class)
    static class Only {
    }

    @Test
    void defaultsToAdminAndGestor() {
        runner.run(context -> assertThat(context.getBean(RevokeProperties.class).revokeRoles())
                .containsExactlyInAnyOrder("ADMIN", "GESTOR"));
    }

    @Test
    void theRoleNamesAreASettingNotCode() {
        runner.withPropertyValues("app.assessment.revoke-roles=SUPERVISOR,OPS")
                .run(context -> assertThat(context.getBean(RevokeProperties.class).revokeRoles())
                        .containsExactlyInAnyOrder("SUPERVISOR", "OPS"));
    }

    @Test
    void refusesNoRoles() {
        assertThatThrownBy(() -> new RevokeProperties(Set.of())).hasMessageContaining("revoke-roles");
        assertThatThrownBy(() -> new RevokeProperties(Set.of(" "))).hasMessageContaining("revoke-roles");
    }

    @Test
    void callerRolesTellsWhetherTheCallerHasAnyOfThem() {
        var gestor = UsernamePasswordAuthenticationToken.authenticated("u", null,
                Set.of(new SimpleGrantedAuthority("ROLE_GESTOR")));
        var student = UsernamePasswordAuthenticationToken.authenticated("u", null,
                Set.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

        assertThat(CallerRoles.hasAnyRole(gestor, Set.of("ADMIN", "GESTOR"))).isTrue();
        assertThat(CallerRoles.hasAnyRole(student, Set.of("ADMIN", "GESTOR"))).isFalse();
        assertThat(CallerRoles.hasAnyRole(gestor, Set.of())).isFalse();
    }
}
