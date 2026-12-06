package ar.edu.utn.frc.tup.p4.community.shared.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Stops a {@code prod} startup when any infrastructure variable is missing or blank,
 * naming all of them at once. The platform compose sends {@code ${X:-}}, an empty value
 * Spring treats as present, so a placeholder without default is not enough. Runs last
 * among the environment listeners, after {@code /run/secrets/app.env} is imported.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class ProdEnvironmentGuard
        implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

    /** Resolved property checked for each variable the operator must provide. */
    private static final Map<String, String> REQUIRED = new LinkedHashMap<>();

    static {
        REQUIRED.put("DB_URL", "spring.datasource.url");
        REQUIRED.put("DB_USER", "spring.datasource.username");
        REQUIRED.put("DB_PASSWORD", "spring.datasource.password");
        REQUIRED.put("APP_CLIENT_SECRET", "app.client-secret");
        REQUIRED.put("GATEWAY_URL", "app.gateway-url");
        REQUIRED.put("JWKS_URL", "app.jwks-url");
        REQUIRED.put("KAFKA_SERVERS", "spring.kafka.bootstrap-servers");
        REQUIRED.put("S3_ENDPOINT", "app.storage.s3.endpoint");
        REQUIRED.put("S3_PUBLIC_ENDPOINT", "app.storage.s3.public-endpoint");
        REQUIRED.put("S3_ACCESS_KEY", "app.storage.s3.access-key");
        REQUIRED.put("S3_SECRET_KEY", "app.storage.s3.secret-key");
    }

    @Override
    public void onApplicationEvent(final ApplicationEnvironmentPreparedEvent event) {
        verify(event.getEnvironment());
    }

    @Override
    public int getOrder() {
        return LOWEST_PRECEDENCE;
    }

    /**
     * Fails when {@code prod} is active and a required variable is blank.
     * @param env the prepared environment
     */
    static void verify(final Environment env) {
        if (!env.acceptsProfiles(Profiles.of("prod"))) {
            return;
        }
        final List<String> missing = missingVariables(env);
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Profile prod requires these variables, missing or blank: " + String.join(", ", missing));
        }
    }

    /**
     * Lists the required variables whose property resolves blank.
     * @param env the environment to inspect
     * @return variable names, in declaration order
     */
    static List<String> missingVariables(final Environment env) {
        return REQUIRED.entrySet().stream()
                .filter(entry -> env.getProperty(entry.getValue(), "").isBlank())
                .map(Map.Entry::getKey)
                .toList();
    }
}
