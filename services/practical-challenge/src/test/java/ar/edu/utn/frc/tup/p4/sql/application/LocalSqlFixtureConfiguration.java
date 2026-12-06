package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.sql.engine.H2SqlEngine;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlExecutionGuard;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Explicit test-only legacy oracle, never scanned or packaged in production. */
@TestConfiguration
public class LocalSqlFixtureConfiguration {
    @Bean(destroyMethod = "shutdown")
    public SqlExecutionGuard sqlFixtureGuard() {
        return new SqlExecutionGuard(SqlTestProperties.enabled(), SqlTestProperties.noRegistry());
    }

    @Bean
    @Primary
    public SqlExecutionPort sqlFixturePort(SqlExecutionGuard guard) {
        return new LocalSqlExecutionFixture(new H2SqlEngine(guard, SqlTestProperties.enabled()), SqlTestProperties.enabled());
    }
}
