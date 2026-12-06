package ar.edu.utn.frc.tup.p4.sql.engine;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the settings of the SQL challenges.
 */
@Configuration
@EnableConfigurationProperties(SqlProperties.class)
public class SqlConfiguration {
}
