package ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration and property wiring for the stack-layer distribution module.
 */
@Configuration
@EnableConfigurationProperties(StackLayerProperties.class)
public class StackLayerConfiguration {
}
