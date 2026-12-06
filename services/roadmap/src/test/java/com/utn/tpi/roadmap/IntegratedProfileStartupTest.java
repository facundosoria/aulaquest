package com.utn.tpi.roadmap;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T-09.2: el perfil integrado no levanta con ningún cliente en modo stub (HT-09, CA2/CA3).
 * Arranca el contexto real contra H2 y falla si algún modo quedó en stub.
 */
class IntegratedProfileStartupTest {

    /** Modos reales para todos los clientes conmutables, con credenciales de prueba. */
    private static final String[] ALL_HTTP = {
            "app.clients.lost-lives.mode=http",
            "app.clients.chest-reward.mode=http",
            "app.clients.motor.mode=http",
            "app.clients.courses.mode=http",
            "app.clients.course-sections.mode=http",
            "app.clients.course-sections.token-audience=test-audience",
            "app.clients.course-sections.token-scope=test-scope",
            "app.clients.course-materials.mode=http",
            "app.clients.course-materials.token-audience=test-audience",
            "app.clients.course-materials.token-scope=test-scope",
            "app.clients.course-groups.mode=http",
            "app.clients.course-groups.token-audience=test-audience",
            "app.clients.course-groups.groups-token-scope=test-scope",
            "app.clients.course-groups.participants-token-scope=test-scope",
            "app.clients.course-restrictions.mode=http",
            "app.clients.course-restrictions.token-audience=test-audience",
            "app.clients.course-restrictions.token-scope=test-scope",
            "app.clients.course-participants.mode=http",
            "app.clients.course-participants.token-audience=test-audience",
            "app.clients.course-participants.token-scope=test-scope",
            "app.clients.user-profiles.mode=http",
            "app.clients.user-profiles.token.audience=test-audience",
            "app.clients.user-profiles.token.scope=test-scope",
            "app.clients.inventory.token-audience=test-audience",
            "app.clients.inventory.token-scope=test-scope",
    };

    @Test
    void integratedProfileWithAStubClientFailsWithAClearMessage() {
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> runWith(
                "app.clients.motor.mode=http",
                "app.clients.courses.mode=http",
                "app.clients.course-sections.mode=stub",
                "app.clients.course-sections.token-audience=test-audience",
                "app.clients.course-sections.token-scope=test-scope",
                "app.clients.inventory.token-audience=test-audience",
                "app.clients.inventory.token-scope=test-scope"));
        assertTrue(messageChain(failure).contains("app.clients.course-sections.mode"),
                "El error debe nombrar el cliente en stub: " + failure.getMessage());
    }

    @Test
    void integratedProfileWithTheCoursesMaterialInStubFailsNamingIt() {
        String[] properties = ALL_HTTP.clone();
        for (int i = 0; i < properties.length; i++) {
            if ("app.clients.course-materials.mode=http".equals(properties[i])) {
                properties[i] = "app.clients.course-materials.mode=stub";
            }
        }
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> runWith(properties));
        assertTrue(messageChain(failure).contains("app.clients.course-materials.mode"),
                "El error debe nombrar el cliente en stub: " + failure.getMessage());
    }

    @Test
    void integratedProfileWithTheCourseGroupsInStubFailsNamingIt() {
        String[] properties = ALL_HTTP.clone();
        for (int i = 0; i < properties.length; i++) {
            if ("app.clients.course-groups.mode=http".equals(properties[i])) {
                properties[i] = "app.clients.course-groups.mode=stub";
            }
        }
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> runWith(properties));
        assertTrue(messageChain(failure).contains("app.clients.course-groups.mode"),
                "El error debe nombrar el cliente en stub: " + failure.getMessage());
    }

    @Test
    void integratedProfileWithTheCourseRestrictionsInStubFailsNamingIt() {
        String[] properties = ALL_HTTP.clone();
        for (int i = 0; i < properties.length; i++) {
            if ("app.clients.course-restrictions.mode=http".equals(properties[i])) {
                properties[i] = "app.clients.course-restrictions.mode=stub";
            }
        }
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> runWith(properties));
        assertTrue(messageChain(failure).contains("app.clients.course-restrictions.mode"),
                "El error debe nombrar el cliente en stub: " + failure.getMessage());
    }

    @Test
    void integratedProfileWithAllHttpClientsStarts() {
        try (ConfigurableApplicationContext context = runWith(ALL_HTTP)) {
            assertTrue(context.isRunning());
        }
    }

    /** Arranca la aplicación con el perfil integrado y las properties dadas. */
    private static ConfigurableApplicationContext runWith(String... properties) {
        String[] args = new String[properties.length];
        for (int i = 0; i < properties.length; i++) {
            args[i] = "--" + properties[i];
        }
        return new SpringApplicationBuilder(Application.class)
                .profiles("integrated")
                .run(args);
    }

    /** Mensaje de la excepción y de todas sus causas. */
    private static String messageChain(Throwable failure) {
        StringBuilder chain = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            chain.append(current.getMessage());
        }
        return chain.toString();
    }
}
