package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU102 - Que hace el motor al vencer un intento, en la base: {@code teoricos.on_time_limits} tiene
 * exactamente los valores de {@link OnTimeLimit} y {@code draft_attempt.on_time_limit} es opcional
 * y apunta a esa tabla.
 *
 * <p><strong>Necesita Docker.</strong> Corre las migraciones reales sobre PostgreSQL. Sin Docker JUnit
 * lo saltea, y saltado quiere decir que la migracion no se verifico en esa corrida.</p>
 */
@EnabledIfDockerAvailable
class DraftAttemptOnTimeLimitPostgresTest {

    @BeforeAll
    static void migrate() {
        MigratedPostgres.start();
    }

    /**
     * Compara contra el enum: si el motor suma un valor y alguien lo agrega a {@link OnTimeLimit}
     * sin el {@code INSERT}, falla aca y no al abrir un intento en produccion.
     */
    @Test
    @DisplayName("HU102: on_time_limits tiene exactamente los valores de OnTimeLimit")
    void onTimeLimitsHasExactlyTheValuesOfOnTimeLimit() throws SQLException {
        final Set<String> expected = Arrays.stream(OnTimeLimit.values()).map(Enum::name).collect(Collectors.toSet());
        assertEquals(expected, column("SELECT code FROM teoricos.on_time_limits"));
    }

    @Test
    @DisplayName("HU102: draft_attempt.on_time_limit es opcional y tiene su foreign key a on_time_limits")
    void theColumnIsOptionalAndReferencesTheTable() throws SQLException {
        assertEquals(Set.of("YES"), column("SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'teoricos' AND table_name = 'draft_attempt' AND column_name = 'on_time_limit'"));
        assertTrue(column("SELECT constraint_name FROM information_schema.table_constraints "
                + "WHERE table_schema = 'teoricos' AND table_name = 'draft_attempt' AND constraint_type = 'FOREIGN KEY'")
                .contains("fk_draft_attempt_on_time_limit"));
    }

    private static Set<String> column(final String sql) throws SQLException {
        final Set<String> found = new HashSet<>();
        try (Connection app = MigratedPostgres.asAppUser();
             Statement statement = app.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                found.add(rows.getString(1));
            }
        }
        return found;
    }
}
