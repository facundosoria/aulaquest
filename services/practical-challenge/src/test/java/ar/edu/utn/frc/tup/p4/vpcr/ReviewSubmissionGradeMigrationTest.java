package ar.edu.utn.frc.tup.p4.vpcr;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Applies the VPCR automatic-grade migration and checks its constraints. */
class ReviewSubmissionGradeMigrationTest {
    private static final String SUBMISSION_ID = "5a1f7d8e-3f0a-4ad8-8c3f-2a7d9d8f1a01";
    private static final String ATTEMPT_ID = "5a1f7d8e-3f0a-4ad8-8c3f-2a7d9d8f1a02";

    @Test
    void appliesV213AndEnforcesItsRevisionSourceAndQualityConstraints() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                "jdbc:h2:mem:vpcr-grade-migration;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE vpcr_submission (id UUID PRIMARY KEY)");
            statement.execute("INSERT INTO vpcr_submission (id) VALUES ('" + SUBMISSION_ID + "')");
            for (String sql : Files.readString(Path.of(
                    "src/main/resources/db/migration/V213__vpcr_auto_grading.sql")).split(";")) {
                if (!sql.isBlank()) {
                    statement.execute(sql);
                }
            }

            statement.executeUpdate(validGrade("AUTOMATIC", "100.00", 1));
            try (var rows = statement.executeQuery("SELECT source FROM vpcr_submission_grade")) {
                rows.next();
                assertEquals("AUTOMATIC", rows.getString(1));
            }

            assertThrows(SQLException.class, () -> statement.executeUpdate(validGrade("AUTOMATIC", "90.00", 1)));
            assertThrows(SQLException.class, () -> statement.executeUpdate(validGrade("OTHER", "90.00", 2)));
            assertThrows(SQLException.class, () -> statement.executeUpdate(validGrade("AUTOMATIC", "101.00", 2)));
        }
    }

    private static String validGrade(String source, String quality, int revision) {
        return "INSERT INTO vpcr_submission_grade "
                + "(id, submission_id, attempt_id, revision, source, quality, algorithm_version, graded_at) VALUES "
                + "('" + java.util.UUID.randomUUID() + "', '" + SUBMISSION_ID + "', '" + ATTEMPT_ID + "', "
                + revision + ", '" + source + "', " + quality + ", 'vpcr-auto-v1', CURRENT_TIMESTAMP)";
    }
}
