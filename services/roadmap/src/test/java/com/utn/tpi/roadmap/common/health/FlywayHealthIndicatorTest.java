package com.utn.tpi.roadmap.common.health;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FlywayHealthIndicatorTest {

    private final Flyway flyway = mock(Flyway.class);

    private final MigrationInfoService info = mock(MigrationInfoService.class);

    private final FlywayHealthIndicator indicator = new FlywayHealthIndicator(flyway);

    private MigrationInfo migration(String version, MigrationState state) {
        MigrationInfo migration = mock(MigrationInfo.class);
        when(migration.getVersion()).thenReturn(MigrationVersion.fromVersion(version));
        when(migration.getState()).thenReturn(state);
        return migration;
    }

    @Test
    void isUpWhenEveryMigrationWasApplied() {
        MigrationInfo previous = migration("7", MigrationState.SUCCESS);
        MigrationInfo last = migration("8", MigrationState.SUCCESS);
        when(flyway.info()).thenReturn(info);
        when(info.all()).thenReturn(new MigrationInfo[] {previous, last});
        when(info.pending()).thenReturn(new MigrationInfo[0]);
        when(info.current()).thenReturn(last);

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("version", "8");
    }

    @Test
    void isDownWhileMigrationsArePending() {
        MigrationInfo next = migration("9", MigrationState.PENDING);
        when(flyway.info()).thenReturn(info);
        when(info.all()).thenReturn(new MigrationInfo[] {next});
        when(info.pending()).thenReturn(new MigrationInfo[] {next});

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("pendingMigrations", 1);
    }

    @Test
    void isDownWhenAMigrationFailed() {
        MigrationInfo broken = migration("9", MigrationState.FAILED);
        when(flyway.info()).thenReturn(info);
        when(info.all()).thenReturn(new MigrationInfo[] {broken});
        when(info.pending()).thenReturn(new MigrationInfo[0]);

        Health health = indicator.health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("failedMigrations", true);
    }

    @Test
    void isDownWhenFlywayCannotReadTheSchemaHistory() {
        when(flyway.info()).thenThrow(new FlywayException("no connection"));

        assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
    }
}
