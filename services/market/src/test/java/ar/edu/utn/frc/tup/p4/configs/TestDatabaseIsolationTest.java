package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Guards test database isolation: closing a cached Spring context must not
 * let Hibernate drop another context's schema on the shared test JVM.
 */
class TestDatabaseIsolationTest {

    /** Independently creates the datasource with the actual test properties. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class));

    /** Proves that schema state from one context cannot leak into another. */
    @Test
    void dataSource_shouldIsolateSchemas_betweenApplicationContexts() {
        runner.run(first -> {
            JdbcTemplate firstJdbc = new JdbcTemplate(first.getBean(DataSource.class));
            firstJdbc.execute("create table context_isolation_marker (marker_value integer)");
            try {
                runner.run(second -> {
                    JdbcTemplate secondJdbc = new JdbcTemplate(second.getBean(DataSource.class));
                    assertThat(secondJdbc.queryForObject("select 1", Integer.class)).isEqualTo(1);
                    assertThatThrownBy(() -> secondJdbc.queryForObject(
                            "select count(*) from context_isolation_marker", Integer.class))
                            .isInstanceOf(BadSqlGrammarException.class);
                });
            } finally {
                firstJdbc.execute("drop table context_isolation_marker");
            }
        });
    }
}
