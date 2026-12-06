package ar.edu.utn.frc.tup.p4.sql.remote;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers only remote SQL settings, never a JDBC execution engine. */
@Configuration
@EnableConfigurationProperties(SqlSandboxProperties.class)
public class SqlSandboxConfiguration {
}
