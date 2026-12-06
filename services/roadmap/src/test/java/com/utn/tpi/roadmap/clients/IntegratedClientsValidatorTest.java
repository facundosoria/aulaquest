package com.utn.tpi.roadmap.clients;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas unitarias para la validación de clientes en perfiles integrado y prod (#219).
 */
class IntegratedClientsValidatorTest {

    @Test
    void allowsStartupWhenAllClientsAreHttp() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        IntegratedClientsValidator validator = new IntegratedClientsValidator(env);

        assertThatCode(() -> validator.run(new DefaultApplicationArguments()))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsStartupWhenStubClientInProdProfile() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("app.clients.lost-lives.mode", "stub");
        IntegratedClientsValidator validator = new IntegratedClientsValidator(env);

        assertThatThrownBy(() -> validator.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Perfil prod con clientes en modo stub")
                .hasMessageContaining("app.clients.lost-lives.mode");
    }

    @Test
    void rejectsStartupWhenStubClientInIntegratedProfile() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("integrated");
        env.setProperty("app.clients.motor.mode", "stub");
        IntegratedClientsValidator validator = new IntegratedClientsValidator(env);

        assertThatThrownBy(() -> validator.run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Perfil integrado con clientes en modo stub")
                .hasMessageContaining("app.clients.motor.mode");
    }
}
