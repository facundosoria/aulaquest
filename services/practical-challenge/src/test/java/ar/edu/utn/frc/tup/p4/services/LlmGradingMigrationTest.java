package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmGradingMigrationTest {

    @Test
    void additiveMigrationPreservesLegacyRowsAndEnforcesVersionIdentityAndOwnership() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:llm-rubric-" + UUID.randomUUID()
                + ";MODE=PostgreSQL", "sa", ""); var sql = connection.createStatement()) {
            sql.execute("create table practical_challenges(practical_challenge_id varchar(36) primary key)");
            sql.execute("create table attempts(attempt_id varchar(36) primary key, practical_challenge_id varchar(36))");
            sql.execute("insert into practical_challenges values('first'),('second')");
            sql.execute("insert into attempts values('legacy','first')");
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V64__llm_grading_versions.sql"));

            try (var row = sql.executeQuery("select llm_grading_version_id from attempts where attempt_id='legacy'")) {
                assertTrue(row.next());
                assertEquals(null, row.getObject(1));
            }
            String first = UUID.randomUUID().toString();
            String second = UUID.randomUUID().toString();
            sql.execute(insertVersion(first, "first", 1));
            sql.execute(insertVersion(second, "second", 1));
            assertThrows(SQLException.class, () -> sql.execute(insertVersion(UUID.randomUUID().toString(), "first", 1)));
            assertThrows(SQLException.class, () -> sql.execute(insertVersion(UUID.randomUUID().toString(), "first", 0)));
            assertThrows(SQLException.class, () -> sql.execute(insertVersion(UUID.randomUUID().toString(), "missing", 1)));
            sql.execute("update practical_challenges set llm_grading_version_id='" + first + "' where practical_challenge_id='first'");
            sql.execute("update attempts set llm_grading_version_id='" + first + "' where attempt_id='legacy'");
            assertThrows(SQLException.class, () -> sql.execute("update practical_challenges set llm_grading_version_id='"
                    + second + "' where practical_challenge_id='first'"));
            assertThrows(SQLException.class, () -> sql.execute("update attempts set llm_grading_version_id='"
                    + second + "' where attempt_id='legacy'"));
            assertThrows(SQLException.class, () -> sql.execute("delete from llm_grading_versions where llm_grading_version_id='"
                    + first + "'"));

            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V69__attempt_grading_evaluator.sql"));
            try (var row = sql.executeQuery("select grading_evaluator from attempts where attempt_id='legacy'")) {
                assertTrue(row.next());
                assertEquals("INTERNAL", row.getString(1));
            }
            try (var row = sql.executeQuery("select grading_evaluator from practical_challenges where practical_challenge_id='first'")) {
                assertTrue(row.next());
                assertEquals("INTERNAL", row.getString(1));
            }
            assertThrows(SQLException.class, () -> sql.execute(
                    "update practical_challenges set grading_evaluator='UNKNOWN' where practical_challenge_id='first'"));
            assertThrows(SQLException.class, () -> sql.execute(
                    "update practical_challenges set grading_evaluator='LLM' where practical_challenge_id='second'"));
            sql.execute("update practical_challenges set grading_evaluator='LLM' where practical_challenge_id='first'");
            sql.execute("insert into attempts(attempt_id, practical_challenge_id) values('without-rubric','first')");
            assertThrows(SQLException.class, () -> sql.execute(
                    "update attempts set grading_evaluator='LLM' where attempt_id='without-rubric'"));
            sql.execute("update attempts set grading_evaluator='LLM' where attempt_id='legacy'");

            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V87__llm_grading_prompt_approvals.sql"));
            try (var rows = sql.executeQuery("select count(*) from llm_grading_prompt_approvals")) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
            String approval = "insert into llm_grading_prompt_approvals values('" + first + "','"
                    + "a".repeat(64) + "','teacher',current_timestamp)";
            sql.execute(approval);
            assertThrows(SQLException.class, () -> sql.execute(approval));
            assertThrows(SQLException.class, () -> sql.execute("insert into llm_grading_prompt_approvals values('"
                    + UUID.randomUUID() + "','" + "a".repeat(64) + "','teacher',current_timestamp)"));
            assertThrows(SQLException.class, () -> sql.execute("insert into llm_grading_prompt_approvals values('"
                    + second + "','short','teacher',current_timestamp)"));
            try (var row = sql.executeQuery("select grading_evaluator,llm_grading_version_id from attempts where attempt_id='legacy'")) {
                assertTrue(row.next());
                assertEquals("LLM", row.getString(1));
                assertEquals(first, row.getString(2));
            }
        }
    }

    private static String insertVersion(String id, String owner, int version) {
        return "insert into llm_grading_versions values('" + id + "','" + owner + "'," + version
                + ",'practical-grading-v1','{}',current_timestamp)";
    }
}
