package com.utn.tpi.roadmap.common.organization;

import org.hibernate.cfg.MultiTenancySettings;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Configures Hibernate's organization discriminator. */
@Configuration(proxyBeanMethods = false)
public class OrganizationHibernateConfig {

    /**
     * Publishes the tenant resolver.
     * @return resolver used by Hibernate sessions
     */
    @Bean
    public RoadmapTenantIdentifierResolver roadmapTenantIdentifierResolver() {
        return new RoadmapTenantIdentifierResolver();
    }

    /** Marks repository initialization complete after Spring has validated its queries.
     * @param resolver tenant identifier resolver
     * @return callback that completes the resolver bootstrap phase
     */
    @Bean
    public SmartInitializingSingleton organizationTenantResolverBootstrap(
            RoadmapTenantIdentifierResolver resolver) {
        return resolver::completeBootstrap;
    }

    /**
     * Registers the resolver with Hibernate.
     * @param resolver current tenant resolver
     * @return Hibernate property customizer
     */
    @Bean
    public HibernatePropertiesCustomizer organizationTenantIdentifier(
            RoadmapTenantIdentifierResolver resolver) {
        return properties -> properties.put(MultiTenancySettings.MULTI_TENANT_IDENTIFIER_RESOLVER, resolver);
    }
}
