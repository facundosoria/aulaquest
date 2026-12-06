package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Web MVC configuration for CORS mapping, API routing and the caller
 * organization argument.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * Configures global Cross-Origin Resource Sharing (CORS) rules.
     *
     * @param registry CORS registry to configure
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(false);
    }

    /**
     * Registers the resolver of the {@link CallerOrganization} parameter.
     *
     * @param resolvers argument resolvers to extend
     */
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CallerOrganizationResolver());
    }
}
