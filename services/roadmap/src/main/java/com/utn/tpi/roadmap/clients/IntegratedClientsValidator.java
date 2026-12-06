package com.utn.tpi.roadmap.clients;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Validación de arranque del perfil integrado (HT-09, T-09.2): en un entorno
 * integrado las fallas de integración deben verse, así que ningún cliente
 * puede quedar en modo stub. Falla rápido, antes de atender tráfico,
 * nombrando cada property en stub. Solo activo con el perfil {@code integrated}.
 */
@Component
@Profile({"integrated", "prod"})
public final class IntegratedClientsValidator implements ApplicationRunner {

    /** Properties de modo de cada cliente con doble conmutable. */
    private static final List<String> MODE_KEYS = List.of(
            "app.clients.lost-lives.mode",
            "app.clients.chest-reward.mode",
            "app.clients.motor.mode",
            "app.clients.courses.mode",
            "app.clients.course-sections.mode",
            "app.clients.course-materials.mode",
            "app.clients.course-groups.mode",
            "app.clients.course-restrictions.mode",
            "app.clients.course-participants.mode",
            "app.clients.user-profiles.mode");

    /** Configuración externa resuelta (incluye los defaults del properties). */
    private final Environment environment;

    /**
     * Crea el validador.
     * @param configuration configuración externa resuelta
     */
    public IntegratedClientsValidator(Environment configuration) {
        this.environment = configuration;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> stubs = MODE_KEYS.stream()
                .filter(key -> !"http".equalsIgnoreCase(environment.getProperty(key, "http")))
                .toList();
        if (!stubs.isEmpty()) {
            String profileName = environment.matchesProfiles("prod") ? "prod" : "integrado";
            throw new IllegalStateException(
                    "Perfil " + profileName + " con clientes en modo stub: " + stubs
                            + ". Pasalos a http o salí del perfil " + profileName + ".");
        }
    }
}
