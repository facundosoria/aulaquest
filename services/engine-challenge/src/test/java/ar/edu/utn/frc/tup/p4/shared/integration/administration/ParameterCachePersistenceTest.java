package ar.edu.utn.frc.tup.p4.shared.integration.administration;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Separate replica stores and restarted consumers resolve the same durable revisions. */
class ParameterCachePersistenceTest {
    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(ParameterCachePersistenceTest.class);

    @Test
    void persistsMonotonicScopedUpdatesAcrossReplicasAndRestart() throws Exception {
        var source = new DriverManagerDataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        ObjectMapper json = new ObjectMapper();
        ParameterCache first = new ParameterCache(jdbc, json);
        ParameterCache second = new ParameterCache(jdbc, json);
        UUID organization = UUID.randomUUID();
        first.update("deadline", json.readTree("36"), 2);
        assertThat(second.getInteger("deadline", 24)).isEqualTo(36);
        second.update(organization, "deadline", json.readTree("48"), 3);
        first.update(organization, "deadline", json.readTree("12"), 2);
        ParameterCache restarted = new ParameterCache(new JdbcTemplate(source), new ObjectMapper());
        assertThat(restarted.getInteger(organization, "deadline", 24)).isEqualTo(48);
        assertThat(restarted.versionOf(organization, "deadline")).isEqualTo(3);
        assertThat(restarted.getInteger(UUID.randomUUID(), "deadline", 24)).isEqualTo(36);
        second.update("deadline", json.readTree("72"), 4);
        assertThat(first.getInteger("deadline", 24)).isEqualTo(72);
    }
}
