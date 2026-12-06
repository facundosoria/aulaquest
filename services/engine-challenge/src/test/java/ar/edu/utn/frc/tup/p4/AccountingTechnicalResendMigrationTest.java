package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

/** Verifies the resend counter upgrade after the IDE tutorial migration has already run. */
class AccountingTechnicalResendMigrationTest {
    private static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(AccountingTechnicalResendMigrationTest.class);

    @Test
    void upgradesAnExistingV148DatabaseWithoutOutOfOrderMigrations() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setUrl(DATABASE.getJdbcUrl());
        source.setUser(DATABASE.getUsername());
        source.setPassword(DATABASE.getPassword());
        Flyway.configure().dataSource(source).target(MigrationVersion.fromVersion("148")).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = 'attempt_result_propagation' "
                + "AND column_name = 'technical_resends'", Integer.class)).isZero();

        Flyway upgraded = Flyway.configure().dataSource(source)
                .target(MigrationVersion.fromVersion("149")).load();
        assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
        upgraded.validate();

        assertThat(upgraded.info().current().getVersion()).isEqualTo(MigrationVersion.fromVersion("149"));
        assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = 'attempt_result_propagation' "
                + "AND column_name = 'technical_resends'", String.class)).isEqualTo("0");
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = 'attempt_result_propagation' "
                + "AND column_name = 'technical_resends'", String.class)).isEqualTo("NO");
    }
}
