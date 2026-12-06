package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Executes the actual additive migration against the compatible pre-V43 table shape. */
class EvaluationRubricMigrationTest {
    @Test
    void migrationPreservesLegacyRowsAndAllowsSeveralPublishedPresetsAtVersionOne() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:rubric-" + UUID.randomUUID()
                + ";MODE=PostgreSQL", "sa", ""); var sql = connection.createStatement()) {
            sql.execute("create table practical_challenges(practical_challenge_id varchar(36) primary key)");
            sql.execute("create table attempts(attempt_id varchar(36) primary key)");
            sql.execute("create table evaluation_profiles(evaluation_profile_id uuid primary key, version integer)");
            sql.execute("create table profile_dimension_weights(weight integer)");
            sql.execute("insert into practical_challenges values('challenge')");
            sql.execute("insert into attempts values('legacy-attempt')");
            sql.execute("insert into profile_dimension_weights values(-5)");
            UUID preset = UUID.randomUUID();
            sql.execute("insert into evaluation_profiles values('" + preset + "',1)");
            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V43__immutable_evaluation_rubrics.sql"));
            sql.execute("insert into evaluation_profiles(evaluation_profile_id,version) values('"
                    + UUID.randomUUID() + "',1)");
            sql.execute("insert into evaluation_profiles(evaluation_profile_id,version,owner_challenge_id,base_profile_id)"
                    + " values('" + UUID.randomUUID() + "',1,'challenge','" + preset + "')");
            assertThrows(SQLException.class, () -> sql.execute("insert into evaluation_profiles"
                    + "(evaluation_profile_id,version,owner_challenge_id) values('"
                    + UUID.randomUUID() + "',1,'challenge')"));
            assertThrows(SQLException.class, () -> sql.execute("update attempts set evaluation_profile_id='"
                    + UUID.randomUUID() + "'"));
            try (var rows = sql.executeQuery("select weight from profile_dimension_weights")) {
                rows.next();
                assertEquals(-5, rows.getInt(1));
            }
            try (var rows = sql.executeQuery("select count(*) from attempts where evaluation_profile_id is null")) {
                rows.next();
                assertEquals(1, rows.getInt(1));
            }
        }
    }
}
