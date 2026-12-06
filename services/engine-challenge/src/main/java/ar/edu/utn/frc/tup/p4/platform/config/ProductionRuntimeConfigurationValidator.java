package ar.edu.utn.frc.tup.p4.platform.config;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Fails production startup when required integration configuration is missing. */
@Component
@Profile("prod")
public final class ProductionRuntimeConfigurationValidator {

    /** Whether development-only stubs were explicitly enabled. */
    private final boolean stubsEnabled;

    /** Identity client secret configured by the production environment. */
    private final String clientSecret;

    /** Shared HMAC secret configured by the production environment. */
    private final String callbackSecret;

    /** Whether this instance must register with Eureka. */
    private final boolean eurekaEnabled;

    /** Eureka endpoint configured by the production environment. */
    private final String eurekaUrl;

    /** Database URL resolved for the production datasource. */
    private final String datasourceUrl;

    /** Database username resolved for the production datasource. */
    private final String datasourceUsername;

    /** Database password resolved for the production datasource. */
    private final String datasourcePassword;

    /** @param environment resolved Spring runtime properties */
    public ProductionRuntimeConfigurationValidator(Environment environment) {
        this.stubsEnabled = environment.getProperty("challenge.stubs.enabled", Boolean.class, false);
        this.clientSecret = environment.getProperty("app.client-secret", "");
        this.callbackSecret = environment.getProperty("app.correction.callback-secret", "");
        this.eurekaEnabled = environment.getProperty("eureka.client.enabled", Boolean.class, true);
        this.eurekaUrl = environment.getProperty("eureka.client.service-url.defaultZone", "");
        this.datasourceUrl = environment.getProperty("spring.datasource.url", "");
        this.datasourceUsername = environment.getProperty("spring.datasource.username", "");
        this.datasourcePassword = environment.getProperty("spring.datasource.password", "");
    }

    /** Rejects missing values without ever including secret values in the error. */
    @PostConstruct
    void validate() {
        if (stubsEnabled) {
            throw new IllegalStateException("Development stubs cannot be enabled in production");
        }
        List<String> missing = new ArrayList<>();
        if (!StringUtils.hasText(clientSecret)) {
            missing.add("APP_CLIENT_SECRET");
        }
        if (!StringUtils.hasText(callbackSecret)) {
            missing.add("APP_CORRECTION_CALLBACK_SECRET");
        }
        if (eurekaEnabled && !StringUtils.hasText(eurekaUrl)) {
            missing.add("EUREKA_URL (when Eureka is enabled)");
        }
        if (!StringUtils.hasText(datasourceUrl)) {
            missing.add("SPRING_DATASOURCE_URL or DB_URL");
        }
        if (!StringUtils.hasText(datasourceUsername)) {
            missing.add("SPRING_DATASOURCE_USERNAME or DB_USER");
        }
        if (!StringUtils.hasText(datasourcePassword)) {
            missing.add("SPRING_DATASOURCE_PASSWORD or DB_PASSWORD");
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing required production configuration: "
                    + String.join(", ", missing));
        }
    }
}
