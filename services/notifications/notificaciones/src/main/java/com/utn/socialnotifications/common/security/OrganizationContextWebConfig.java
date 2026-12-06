package com.utn.socialnotifications.common.security;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Registers the organization receiving rule on every MVC route. */
@Configuration
public class OrganizationContextWebConfig implements WebMvcConfigurer {

    private final OrganizationContextInterceptor interceptor;

    /**
     * Creates the configuration.
     *
     * @param organizationInterceptor the receiving rule.
     */
    public OrganizationContextWebConfig(final OrganizationContextInterceptor organizationInterceptor) {
        this.interceptor = organizationInterceptor;
    }

    @Override
    public void addInterceptors(final InterceptorRegistry registry) {
        registry.addInterceptor(interceptor);
    }
}
