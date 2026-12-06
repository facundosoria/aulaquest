package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU112 - The rollout decisions that are not visible in a request: the production default of the authorization
 * mode and which operations never use the cache grace (D-P7).
 */
class AuthzRolloutDefaultsTest {

    @Test
    @DisplayName("HU112: produccion arranca en off mientras compose no inyecte USERS_AUTHZ_BASE_URL")
    void productionStartsOffUntilComposeInjectsTheUsersUrl() throws IOException {
        final Properties prod = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-prod.properties"));
        final MutablePropertySources sources = new MutablePropertySources();
        sources.addFirst(new PropertiesPropertySource("application-prod", prod));

        // Only the file: no AUTHZ_MODE from the machine running the test, so this is the value compose gets today.
        assertThat(new PropertySourcesPropertyResolver(sources).getProperty("authz.mode")).isEqualTo("off");
    }

    @Test
    @DisplayName("HU112 D-P7: la exportacion y la anonimizacion son sensibles: sin gracia de cache con Users caido")
    void downloadsAndIrreversibleOperationsAreSensitive() {
        assertThat(permissionOf(ItemExportController.class, "export").sensitive()).isTrue();
        assertThat(permissionOf(AnonymizationController.class, "anonymize").sensitive()).isTrue();
    }

    private static RequirePermission permissionOf(final Class<?> controller, final String name) {
        final Method method = Arrays.stream(controller.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(name)).findFirst().orElseThrow();
        return method.getAnnotation(RequirePermission.class);
    }
}
