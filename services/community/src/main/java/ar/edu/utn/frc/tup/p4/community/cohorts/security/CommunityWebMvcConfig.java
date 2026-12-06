package ar.edu.utn.frc.tup.p4.community.cohorts.security;

import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationContextInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers Spring MVC interceptors for the community service, including the
 * read-only mutation barrier (HU-C1.2-T3).
 */
@Configuration(proxyBeanMethods = false)
public final class CommunityWebMvcConfig implements WebMvcConfigurer {

    /** Wildcard used to cover every route beneath a configured API base. */
    private static final String PATH_WILDCARD = "/**";

    /** Read-only mutation interceptor. */
    private final CommunityReadOnlyInterceptor readOnlyInterceptor;

    /** Organization context validation before method permission advice. */
    private final OrganizationContextInterceptor organizationContextInterceptor;

    /** Base private path for community endpoints. */
    private final String privatePath;

    /** Base public path for anonymous endpoints. */
    private final String publicPath;

    /**
     * @param pReadOnlyInterceptor interceptor checking community read-only status
     * @param pOrganizationContextInterceptor organization context interceptor
     * @param pPrivatePath private API base path
     * @param pPublicPath public API base path
     */
    public CommunityWebMvcConfig(final CommunityReadOnlyInterceptor pReadOnlyInterceptor,
                                final OrganizationContextInterceptor pOrganizationContextInterceptor,
                                @Value("${app.api.private-path:/api/community}") final String pPrivatePath,
                                @Value("${app.api.public-path:/api/community/public}") final String pPublicPath) {
        this.readOnlyInterceptor = pReadOnlyInterceptor;
        this.organizationContextInterceptor = pOrganizationContextInterceptor;
        this.privatePath = pPrivatePath;
        this.publicPath = pPublicPath;
    }

    @Override
    public void addInterceptors(final InterceptorRegistry registry) {
        registry.addInterceptor(organizationContextInterceptor)
                .addPathPatterns(privatePath + PATH_WILDCARD)
                .excludePathPatterns(
                        publicPath,
                        publicPath + PATH_WILDCARD,
                        "/actuator" + PATH_WILDCARD,
                        "/error"
                );
        registry.addInterceptor(readOnlyInterceptor)
                .addPathPatterns(privatePath + PATH_WILDCARD)
                .excludePathPatterns(
                        publicPath,
                        publicPath + PATH_WILDCARD,
                        privatePath + "/admin" + PATH_WILDCARD,
                        "/actuator" + PATH_WILDCARD,
                        "/error"
                );
    }
}
