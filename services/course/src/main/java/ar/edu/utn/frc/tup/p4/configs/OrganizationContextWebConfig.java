package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.OrganizationContextInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Registers tenant organization enforcement for MVC routes. */
@Configuration
public class OrganizationContextWebConfig implements WebMvcConfigurer {

    /** Interceptor that requires organization context on tenant routes. */
    private final OrganizationContextInterceptor organizationContextInterceptor;

    /** Creates the MVC configuration.
     *
     * @param interceptor organization interceptor registered before handlers
     */
    public OrganizationContextWebConfig(OrganizationContextInterceptor interceptor) {
        organizationContextInterceptor = interceptor;
    }

    /** Applies the organization check before every MVC handler. */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(organizationContextInterceptor);
    }
}
