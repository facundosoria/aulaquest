package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.OrganizationContextInterceptor;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * HU112 - Requires organization context for authenticated calls on private routes.
 */
@Configuration
public class OrganizationContextConfig implements WebMvcConfigurer {

    /** Prefix of the private routes. */
    private final String privatePath;

    /** Prefix of public routes, which are exempt from tenant context. */
    private final String publicPath;

    /**
     * Builds the configuration with the route prefixes of the service.
     *
     * @param privateRoutes {@code app.api.private-path}
     * @param publicRoutes  {@code app.api.public-path}
     */
    public OrganizationContextConfig(@Value("${app.api.private-path}") final String privateRoutes,
                                     @Value("${app.api.public-path}") final String publicRoutes) {
        this.privatePath = privateRoutes;
        this.publicPath = publicRoutes;
    }

    /**
     * Adds the organization requirement to the private routes, leaving the public ones out.
     *
     * @param registry the interceptor registry of Spring MVC
     */
    @Override
    public void addInterceptors(final InterceptorRegistry registry) {
        registry.addInterceptor(new OrganizationContextInterceptor(OrganizationGuard.NO_CONTEXT))
                .addPathPatterns(privatePath + "/**")
                .excludePathPatterns(publicPath + "/**");
    }
}
