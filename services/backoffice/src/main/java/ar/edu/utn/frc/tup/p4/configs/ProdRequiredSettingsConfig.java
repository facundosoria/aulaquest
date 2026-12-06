package ar.edu.utn.frc.tup.p4.configs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Startup guard of the prod profile: the service does not start unless every
 * setting without a safe default is provided. application-prod.properties
 * declares them with no fallback, so a variable that does not exist already
 * fails its placeholder; this guard also stops one that exists but is blank
 * (an unset Compose variable reaches the container as an empty string).
 * The message names the settings and variables, never their values.
 */
@Configuration
@Profile("prod")
public class ProdRequiredSettingsConfig {

    /** Logger of the guard. */
    private static final Logger LOG =
            LoggerFactory.getLogger(ProdRequiredSettingsConfig.class);

    /** Settings that must be non-blank in prod, with the variables behind. */
    static final Map<String, String> REQUIRED_SETTINGS = Map.of(
            "spring.datasource.url", eitherOf("SPRING_DATASOURCE_URL", "DB_URL"),
            "spring.datasource.username", eitherOf("SPRING_DATASOURCE_USERNAME", "DB_USER"),
            "spring.datasource.password", eitherOf("SPRING_DATASOURCE_PASSWORD", "DB_PASSWORD"),
            "spring.kafka.bootstrap-servers", "SPRING_KAFKA_BOOTSTRAP_SERVERS",
            "app.integration.gateway.base-url", "GATEWAY_URL");

    /**
     * Origin check of the Gateway: it must be declared, but empty is valid.
     * T01 confirmed the Gateway sends no shared secret, so trust relies on
     * network isolation and the check stays off; a value turns it on.
     */
    static final String GATEWAY_SHARED_SECRET = "app.security.gateway.shared-secret";

    /** Variable behind {@link #GATEWAY_SHARED_SECRET}, as the message shows it. */
    private static final String SECRET_VARIABLE =
            "GATEWAY_SHARED_SECRET, empty keeps the check off";

    /** Switch of the Eureka client; its URL is required only while it is on. */
    static final String EUREKA_ENABLED = "eureka.client.enabled";

    /** Eureka server URL, required in prod while the Eureka client is on. */
    static final String EUREKA_URL = "eureka.client.service-url.defaultZone";

    /**
     * Registers the check as a BeanFactoryPostProcessor, so it runs before any
     * bean exists: nothing connects to a database or broker without settings.
     * @param environment the application environment
     * @return the post processor that verifies the required settings
     */
    @Bean
    public static BeanFactoryPostProcessor prodRequiredSettingsGuard(Environment environment) {
        return beanFactory -> verify(environment);
    }

    /**
     * Fails with an IllegalStateException when a required setting is missing.
     * @param environment the environment to read the settings from
     */
    static void verify(Environment environment) {
        List<String> missing = new ArrayList<>();
        REQUIRED_SETTINGS.forEach((key, variables) -> {
            if (isMissing(environment, key)) {
                missing.add(key + " (" + variables + ")");
            }
        });
        if (environment.getProperty(EUREKA_ENABLED, Boolean.class, Boolean.TRUE)
                && isMissing(environment, EUREKA_URL)) {
            missing.add(EUREKA_URL + " (EUREKA_URL, or EUREKA_CLIENT_ENABLED=false)");
        }
        if (isUndeclared(environment, GATEWAY_SHARED_SECRET)) {
            missing.add(GATEWAY_SHARED_SECRET + " (" + SECRET_VARIABLE + ")");
        }
        if (!missing.isEmpty()) {
            missing.sort(String::compareTo);
            throw new IllegalStateException("Profile prod cannot start: required "
                    + "settings are missing or blank: " + String.join("; ", missing)
                    + ". prod has no defaults on purpose.");
        }
        if (!StringUtils.hasText(environment.getProperty(GATEWAY_SHARED_SECRET))) {
            LOG.warn("Profile prod: the Gateway origin check is OFF because "
                    + "GATEWAY_SHARED_SECRET is empty (T01: the Gateway sends none). "
                    + "Network isolation is the only trust boundary: do not expose "
                    + "this service's port outside the Gateway network.");
        }
    }

    /**
     * Describes two variables that feed one setting, the first one winning.
     * Spring takes a variable that is present but empty, so the second one is
     * used only while the first does not exist at all.
     * @param first the variable that wins when it exists
     * @param second the fallback variable
     * @return the text shown in the failure message
     */
    private static String eitherOf(String first, String second) {
        return first + ", or " + second + " with " + first
                + " unset (an empty " + first + " wins over " + second + ")";
    }

    /**
     * Tells whether a setting has no usable value: absent, blank, or built on
     * a placeholder that nothing resolves.
     * @param environment the environment to read from
     * @param key the property key
     * @return true when the setting is missing or blank
     */
    private static boolean isMissing(Environment environment, String key) {
        try {
            return !StringUtils.hasText(environment.getProperty(key));
        } catch (IllegalArgumentException unresolvedPlaceholder) {
            return true;
        }
    }

    /**
     * Tells whether nothing defines a setting, so its placeholder cannot be
     * resolved. A blank value counts as declared.
     * @param environment the environment to read from
     * @param key the property key
     * @return true when the setting was never declared
     */
    private static boolean isUndeclared(Environment environment, String key) {
        try {
            return environment.getProperty(key) == null;
        } catch (IllegalArgumentException unresolvedPlaceholder) {
            return true;
        }
    }
}
