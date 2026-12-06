package ar.edu.utn.frc.tup.p4.configs;

import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the platform Gateway settings ({@link T01ClientProperties}).
 * The Backoffice reaches the other services only through that Gateway; the
 * clients that read these settings (T02, T07, T08, the service token and the
 * Git installation check) build their own RestClient from them.
 */
@Configuration
@EnableConfigurationProperties(T01ClientProperties.class)
@NoArgsConstructor
public class T01ClientConfig {
}
