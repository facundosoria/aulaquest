package ar.edu.utn.frc.tup.p4.community.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Proves the cleanup contract of {@link AbstractIntegrationTest}. */
class DatabaseCleanupIT extends AbstractIntegrationTest {

    private static final String COUNT = "SELECT count(*) FROM cohort_communities";
    private static final String INSERT =
            "INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)";

    @Test
    void cleanupEmptiesBusinessTablesButKeepsMigrationHistory() {
        jdbc.update(INSERT, UUID.randomUUID(), UUID.randomUUID(), "Cohort A", TestOrganizations.ORGANIZATION_ID);
        assertThat(jdbc.queryForObject(COUNT, Integer.class)).isEqualTo(1);

        cleanDatabase();

        assertThat(jdbc.queryForObject(COUNT, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history", Integer.class)).isPositive();
    }

    @Test
    void startsEmptyRegardlessOfTestOrder() {
        assertThat(jdbc.queryForObject(COUNT, Integer.class)).isZero();
        jdbc.update(INSERT, UUID.randomUUID(), UUID.randomUUID(), "Left behind on purpose", TestOrganizations.ORGANIZATION_ID);
    }
}
