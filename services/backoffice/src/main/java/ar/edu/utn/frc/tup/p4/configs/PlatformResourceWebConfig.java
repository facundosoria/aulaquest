package ar.edu.utn.frc.tup.p4.configs;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Applies platform resource guards to MVC handlers. */
@Configuration
@RequiredArgsConstructor
public class PlatformResourceWebConfig implements WebMvcConfigurer {

    /** Handler guard for platform-owned resources. */
    private final PlatformResourceInterceptor platformResourceInterceptor;

    @Override
    public final void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(platformResourceInterceptor);
    }
}
