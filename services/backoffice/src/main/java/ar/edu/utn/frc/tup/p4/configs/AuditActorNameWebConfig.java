package ar.edu.utn.frc.tup.p4.configs;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Registers actor resolution after organization attestation's default order. */
@Configuration
@RequiredArgsConstructor
public class AuditActorNameWebConfig implements WebMvcConfigurer {

    /** Organization attestation has MVC's default order zero. */
    static final int ACTOR_NAME_ORDER = 1;
    /** Configured private API prefix. */
    private static final String PRIVATE_PATH_PROPERTY = "app.api.private-path";
    /** Pre-transaction directory boundary. */
    private final AuditActorNameInterceptor interceptor;
    /** Reads the same API prefix as the private controllers. */
    private final Environment environment;

    @Override
    public final void addInterceptors(InterceptorRegistry registry) {
        String privatePath = environment.getRequiredProperty(PRIVATE_PATH_PROPERTY);
        registry.addInterceptor(interceptor)
                .addPathPatterns(
                        privatePath + "/parameters",
                        privatePath + "/parameters/*",
                        privatePath + "/system-settings/*",
                        "/api/administration/parameters",
                        "/api/administration/parameters/*")
                .excludePathPatterns(
                        privatePath + "/parameters/*/validate",
                        "/api/administration/parameters/*/validate")
                .order(ACTOR_NAME_ORDER);
    }
}
