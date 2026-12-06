package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LlmGradingInferenceMigrationTest {

    @Test
    void additiveMigrationsPreserveLegacyRowsAndConstrainOwnershipRetentionAndAcademicFeedback() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:inference-migration-" + UUID.randomUUID()
                + ";MODE=PostgreSQL", "sa", ""); var sql = connection.createStatement()) {
            sql.execute("create table practical_challenges(practical_challenge_id varchar(36) primary key)");
            sql.execute("create table attempts(attempt_id varchar(36) primary key, practical_challenge_id varchar(36))");
            sql.execute("create table executions(execution_id uuid primary key, attempt_id varchar(36) not null)");
            sql.execute("insert into practical_challenges values('owner')");
            sql.execute("insert into attempts values('legacy','owner'),('first','owner'),('second','owner')");
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V64__llm_grading_versions.sql"));
            String version = UUID.randomUUID().toString();
            sql.execute("insert into llm_grading_versions values('" + version + "','owner',1,'practical-grading-v1','{}',current_timestamp)");
            sql.execute("update attempts set llm_grading_version_id='" + version + "' where attempt_id in ('first','second')");
            String execution = UUID.randomUUID().toString();
            sql.execute("insert into executions values('" + execution + "','first')");
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V66__llm_grading_inference_ledger.sql"));

            try (var rows = sql.executeQuery("select count(*) from llm_grading_inferences")) {
                rows.next();
                assertEquals(0, rows.getInt(1));
            }
            try (var rows = sql.executeQuery("select count(*) from attempts")) {
                rows.next();
                assertEquals(3, rows.getInt(1));
            }
            UUID inferenceId = UUID.randomUUID();
            String initial = insert(inferenceId, "first", version, execution);
            sql.execute(initial);
            assertThrows(SQLException.class, () -> sql.execute(insert(UUID.randomUUID(), "first", version, execution)));
            assertThrows(SQLException.class, () -> sql.execute(insert(UUID.randomUUID(), "second", version, execution)));
            assertThrows(SQLException.class, () -> sql.execute(insert(UUID.randomUUID(), "legacy", version, execution)));
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_inferences set state='UNKNOWN'"));
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_inferences set state='COMPLETED',"
                    + "dispatch_count=1,dispatch_token=random_uuid()"));
            assertThrows(SQLException.class, () -> sql.execute("delete from executions where execution_id='" + execution + "'"));
            sql.execute("update llm_grading_inferences set state='CANCELLED'");
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V67__llm_grading_payload_retention.sql"));
            try (var rows = sql.executeQuery("select input_snapshot,correction_finalized_at,payload_erased_at,retention_hold "
                    + "from llm_grading_inferences")) {
                rows.next();
                assertEquals("{}", rows.getString(1));
                assertEquals(null, rows.getTimestamp(2));
                assertEquals(null, rows.getTimestamp(3));
                assertEquals(false, rows.getBoolean(4));
            }
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_inferences set input_snapshot=null"));
            String erase = "update llm_grading_inferences set input_snapshot=null,system_instructions=null,"
                    + "prompt_input_json=null,output_schema_json=null,outcome_snapshot=null,payload_erased_at=current_timestamp";
            assertThrows(SQLException.class, () -> sql.execute(erase));
            sql.execute("update llm_grading_inferences set state='COMPLETED',dispatch_count=1,dispatch_token=random_uuid(),"
                    + "outcome_snapshot='{}',correction_finalized_at=current_timestamp,retention_hold=true");
            assertThrows(SQLException.class, () -> sql.execute(erase));
            sql.execute("update llm_grading_inferences set retention_hold=false");
            sql.execute(erase);
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_inferences set input_snapshot='resurrected'"));
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_inferences set state='DISPATCHING'"));
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_inferences set correction_finalized_at=null"));
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V68__llm_grading_feedback_publication.sql"));
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_inferences set feedback_draft_open=true"));
            sql.execute("insert into llm_grading_feedback values('" + inferenceId
                    + "','first',62.00,'[]','{}',1,false,current_timestamp)");
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_feedback set grade=101"));
            assertThrows(SQLException.class, () -> sql.execute("update llm_grading_feedback set attempt_id='second'"));
            String reviewerDraft = "insert into llm_grading_feedback_drafts values(random_uuid(),'" + inferenceId
                    + "','teacher',1,'{}',current_timestamp)";
            sql.execute(reviewerDraft);
            assertThrows(SQLException.class, () -> sql.execute(reviewerDraft));
            String revision = "insert into llm_grading_feedback_revisions values(random_uuid(),'" + inferenceId
                    + "',1,null,'{}',current_timestamp)";
            sql.execute(revision);
            assertThrows(SQLException.class, () -> sql.execute(revision));
            try (var rows = sql.executeQuery("select grade from llm_grading_feedback")) {
                rows.next();
                assertEquals(new java.math.BigDecimal("62.00"), rows.getBigDecimal(1));
            }
        }
    }

    private static String insert(UUID id, String attempt, String rubric, String execution) {
        return "insert into llm_grading_inferences(inference_id,attempt_id,practical_challenge_id,llm_grading_version_id,execution_id,"
                + "submitted_sha,sandbox_execution_id,payload_hash,input_snapshot,prompt_template_version,system_instructions,"
                + "prompt_input_json,output_schema_json,state,created_at,updated_at) values('" + id + "','" + attempt
                + "','owner','" + rubric + "','" + execution + "','" + "a".repeat(40) + "','run','" + "b".repeat(64)
                + "','{}','practical-grading-v1','policy','{}','{}','PREPARED',current_timestamp,current_timestamp)";
    }
}
