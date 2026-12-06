package ar.edu.utn.frc.tup.p4.bootstrap;

import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Starts the complete new business composition with isolated common infrastructure for wiring tests. */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import({CommonInfrastructureConfiguration.class, EngineComposition.class})
class EngineTestConfiguration {
}
