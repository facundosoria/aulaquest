package ar.edu.utn.frc.tup.p4.configs;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers the organization attestation interceptor for every MVC handler
 * unless {@value #ENABLED_PROPERTY} is {@code false}. The switch turns the
 * attestation off with a restart while the platform has not confirmed it.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(name = OrganizationAttestationWebConfig.ENABLED_PROPERTY, havingValue = "true",
        matchIfMissing = true)
public class OrganizationAttestationWebConfig implements WebMvcConfigurer, InitializingBean {

    /** Switch of the attestation; it is on when absent. */
    static final String ENABLED_PROPERTY = "reporting.organization-attestation.enabled";

    /** Gateway secret; when blank, only the network proves the headers. */
    private static final String GATEWAY_SECRET_PROPERTY = "app.security.gateway.shared-secret";

    /** Registers the organization the Gateway attested for authenticated people. */
    private final OrganizationAttestationInterceptor organizationAttestationInterceptor;

    /** Reads the Gateway secret to warn about the trust boundary. */
    private final Environment environment;

    @Override
    public final void afterPropertiesSet() {
        if (!StringUtils.hasText(environment.getProperty(GATEWAY_SECRET_PROPERTY))) {
            log.warn("{} is on while {} is empty: a forged person header that reaches this port "
                    + "registers its organization as ACTIVE. Keep the port inside the Gateway network, "
                    + "or set {}=false.", ENABLED_PROPERTY, GATEWAY_SECRET_PROPERTY, ENABLED_PROPERTY);
        }
    }

    @Override
    public final void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(organizationAttestationInterceptor);
    }
}
