package com.utn.tpi.roadmap.load;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Dependencias técnicas exclusivas del fixture local de carga T-15.6. */
@Configuration(proxyBeanMethods = false)
@Profile("load")
public class GateLoadTestConfiguration {

    /**
     * Token opaco del fixture; no representa credenciales ni scopes reales.
     * @return token fijo aceptado por el mock local de Accounting
     */
    @Bean
    TechnicalTokenProvider loadTechnicalTokenProvider() {
        return target -> "local-load-test-token";
    }
}
