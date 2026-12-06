package ar.edu.utn.frc.tup.p4.configs;

import lombok.NoArgsConstructor;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Startup guard of the {@code dev}/{@code prod} split (US-9727 T02/T03/T05).
 * It runs once the profiles and their files are resolved and before any bean
 * exists, so a misconfigured deployment stops with one message instead of
 * falling back to H2, {@code localhost} or a mock.
 *
 * <ul>
 *   <li>{@code dev} and {@code prod} cannot be active together.</li>
 *   <li>With an explicit profile other than {@code dev}, neither
 *       {@code market.accounting.client},
 *       {@code market.messaging.transport},
 *       {@code market.holds.orders.transport} nor
 *       {@code market.ai-credits.client} may be {@code mock} (a variable
 *       could override the value fixed by the prod file).</li>
 *   <li>With {@code prod}, every mandatory variable must be set.</li>
 * </ul>
 *
 * <p>Without any active profile (unit and slice tests) nothing is checked.
 * Registered in {@code META-INF/spring.factories}.</p>
 */
@NoArgsConstructor
public class ProfileEnvironmentGuard implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

    /**
     * Development profile: the only one with mocks, demo seeds and dev routes.
     */
    public static final String DEV_PROFILE = "dev";

    /**
     * Production profile.
     */
    public static final String PROD_PROFILE = "prod";

    /**
     * Value that selects a simulated collaborator.
     */
    private static final String MOCK = "mock";

    /**
     * Mandatory properties of {@code prod}, mapped to their variables.
     */
    private static final Map<String, String> PROD_REQUIRED = new LinkedHashMap<>();

    /**
     * Properties that select a mock collaborator, only accepted in {@code dev}.
     */
    private static final List<String> MOCKABLE = List.of(
            "market.accounting.client",
            "market.messaging.transport",
            "market.holds.orders.transport",
            "market.ai-credits.client"
    );

    static {
        PROD_REQUIRED.put("spring.datasource.url", "SPRING_DATASOURCE_URL");
        PROD_REQUIRED.put("spring.datasource.username", "SPRING_DATASOURCE_USERNAME");
        PROD_REQUIRED.put("spring.datasource.password", "SPRING_DATASOURCE_PASSWORD");
        PROD_REQUIRED.put("spring.kafka.bootstrap-servers", "SPRING_KAFKA_BOOTSTRAP_SERVERS (or KAFKA_SERVERS)");
        PROD_REQUIRED.put("eureka.client.service-url.defaultZone", "EUREKA_URL");
        PROD_REQUIRED.put("app.gateway-url", "GATEWAY_URL");
        PROD_REQUIRED.put("app.jwks-url", "JWKS_URL");
        PROD_REQUIRED.put("app.client-secret", "APP_CLIENT_SECRET");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        check(event.getEnvironment());
    }

    /**
     * Runs after the config data processing that resolves the profiles.
     *
     * @return the lowest precedence
     */
    @Override
    public int getOrder() {
        return LOWEST_PRECEDENCE;
    }

    /**
     * Validates the environment against the rules of the class comment.
     *
     * @param environment prepared environment, with its profiles active
     * @throws IllegalStateException when a rule is broken
     */
    public static void check(ConfigurableEnvironment environment) {
        Set<String> active = Arrays.stream(environment.getActiveProfiles()).collect(Collectors.toSet());
        boolean dev = active.contains(DEV_PROFILE);
        if (dev && active.contains(PROD_PROFILE)) {
            throw new IllegalStateException("The dev and prod profiles cannot be active together: "
                    + "set SPRING_PROFILES_ACTIVE to one of them.");
        }
        if (!active.isEmpty() && !dev) {
            rejectMocks(environment, active);
        }
        if (active.contains(PROD_PROFILE)) {
            requireProdVariables(environment);
        }
    }

    /**
     * Stops the startup when a mock is selected outside {@code dev}.
     *
     * @param environment prepared environment
     * @param active active profiles, none of them {@code dev}
     */
    private static void rejectMocks(ConfigurableEnvironment environment, Set<String> active) {
        List<String> mocked = MOCKABLE.stream()
                .filter(property -> MOCK.equalsIgnoreCase(read(environment, property).trim()))
                .toList();
        if (!mocked.isEmpty()) {
            throw new IllegalStateException("mock is only allowed with the dev profile, but active profiles "
                    + active + " set it in: " + String.join(", ", mocked));
        }
    }

    /**
     * Stops the startup naming every missing or blank {@code prod} variable.
     *
     * @param environment prepared environment
     */
    private static void requireProdVariables(ConfigurableEnvironment environment) {
        List<String> missing = new ArrayList<>();
        PROD_REQUIRED.forEach((property, variable) -> {
            if (read(environment, property).isBlank()) {
                missing.add(variable);
            }
        });
        if (!missing.isEmpty()) {
            throw new IllegalStateException("The prod profile requires these environment variables, missing or "
                    + "blank: " + String.join(", ", missing));
        }
    }

    /**
     * Reads a property, treating an absent or unresolvable value as blank.
     *
     * @param environment prepared environment
     * @param property property name
     * @return the resolved value, or an empty string
     */
    private static String read(ConfigurableEnvironment environment, String property) {
        try {
            String value = environment.getProperty(property);
            return value == null ? "" : value;
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }
}
