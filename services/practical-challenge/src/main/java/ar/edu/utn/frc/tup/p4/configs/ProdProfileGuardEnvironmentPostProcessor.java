package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Profiles;

import java.util.Locale;

/**
 * Fails fast on a misconfigured environment. With no active profile at all
 * the application refuses to start (a deployment that forgot
 * {@code SPRING_PROFILES_ACTIVE} must not silently boot on development
 * defaults); {@code app.profile-guard.allow-no-profile=true} lifts that rule
 * and is meant for the test resources only. The {@code prod} profile is also
 * refused with development leftovers: the in-process fake tutor client
 * ({@code app.tutor.client=fake}), the assessment mocks
 * ({@code app.assessment.mock.enabled=true}) and blank platform endpoints
 * (Kafka, Eureka, Gateway, JWKS). The fake answers canned
 * replies and never reaches llm-service, so running it in production would
 * look healthy while silently serving students fake tutoring; a variable set
 * to an empty string passes the placeholder check of
 * {@code application-prod.properties} (which only covers "missing"). The
 * fake stays available in every other profile (dev, tests). With any other
 * profile this class does nothing.
 *
 * <p>It runs last so that the profile-specific files, environment variables
 * and command-line arguments are already resolved when the value is read.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class ProdProfileGuardEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    /**
     * Profile in which the fake tutor client is refused.
     */
    private static final String PROD_PROFILE = "prod";

    /**
     * Property that selects the tutor client adapter.
     */
    private static final String TUTOR_CLIENT_PROPERTY = "app.tutor.client";

    /**
     * Value that selects the in-process fake tutor client.
     */
    private static final String FAKE_CLIENT = "fake";

    /**
     * Property that lifts the "no active profile" rule (test resources only).
     */
    private static final String ALLOW_NO_PROFILE_PROPERTY = "app.profile-guard.allow-no-profile";

    /**
     * Property that turns the assessment mocks on.
     */
    private static final String ASSESSMENT_MOCK_PROPERTY = "app.assessment.mock.enabled";

    /**
     * Platform endpoint properties of the prod profile, each followed by the
     * environment variable that feeds it.
     */
    private static final String[][] PLATFORM_ENDPOINTS = {
        {"spring.kafka.bootstrap-servers", "KAFKA_BOOTSTRAP"},
        {"eureka.client.service-url.defaultZone", "EUREKA_URL"},
        {"app.gateway-url", "GATEWAY_URL"},
        {"app.jwks-url", "JWKS_URL"},
    };

    /**
     * {@inheritDoc}
     * Checks that a profile is active and, in {@code prod}, that no development leftover remains.
     * @throws IllegalStateException if no profile is active (and the rule is not lifted), or if,
     *     in the {@code prod} profile, the tutor client is {@code fake} (or unset, which resolves
     *     to the fake client), the assessment mocks are on or a platform endpoint is blank
     */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getActiveProfiles().length == 0
                && !environment.getProperty(ALLOW_NO_PROFILE_PROPERTY, Boolean.class, false)) {
            throw new IllegalStateException("No Spring profile is active. Set SPRING_PROFILES_ACTIVE=prod"
                    + " for a deployment, or SPRING_PROFILES_ACTIVE=dev for local development.");
        }
        if (!environment.acceptsProfiles(Profiles.of(PROD_PROFILE))) {
            return;
        }
        checkTutorClient(environment);
        checkMocksAreOff(environment);
        for (String[] endpoint : PLATFORM_ENDPOINTS) {
            checkEndpoint(environment, endpoint[0], endpoint[1]);
        }
    }

    private static void checkTutorClient(ConfigurableEnvironment environment) {
        String client = environment.getProperty(TUTOR_CLIENT_PROPERTY);
        boolean fake = client == null || client.isBlank()
                || FAKE_CLIENT.equals(client.trim().toLowerCase(Locale.ROOT));
        if (fake) {
            throw new IllegalStateException(TUTOR_CLIENT_PROPERTY + " resolves to '" + FAKE_CLIENT
                    + "' in the prod profile (value: " + client + "). The fake tutor is for dev and tests only;"
                    + " set TUTOR_CLIENT=http or remove the override.");
        }
    }

    private static void checkMocksAreOff(ConfigurableEnvironment environment) {
        String mock = environment.getProperty(ASSESSMENT_MOCK_PROPERTY);
        if (mock != null && "true".equalsIgnoreCase(mock.trim())) {
            throw new IllegalStateException(ASSESSMENT_MOCK_PROPERTY + " is true in the prod profile."
                    + " The assessment mocks are for dev and tests only; set ASSESSMENT_MOCK_ENABLED=false.");
        }
    }

    private static void checkEndpoint(ConfigurableEnvironment environment, String property, String variable) {
        String value;
        try {
            value = environment.getProperty(property);
        } catch (IllegalArgumentException unresolved) {
            throw new IllegalStateException(variable + " is required in the prod profile but is not set ("
                    + property + ")", unresolved);
        }
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(variable + " is required in the prod profile but is blank ("
                    + property + ")");
        }
    }

    /**
     * {@inheritDoc}
     * Lowest precedence: runs after the configuration files have been loaded.
     */
    @Override
    public int getOrder() {
        return LOWEST_PRECEDENCE;
    }
}
