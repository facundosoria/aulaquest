package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.DockerClientFactory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Comprueba en PostgreSQL la tabla de auditoría y la consulta de alertas de HU115. */
@EnabledIf("postgresAvailable")
class IntegrityReviewPostgresTest {
    private static final long FLAGGED_VERSION = 77L;
    private static final long EXPECTED_ACTIVE_FLAGS = 2L;
    private static final long EXPECTED_OPEN_REVIEW_FLAGS = 1L;
    private static final long EXPECTED_AUDIT_ROWS = 1L;
    static boolean postgresAvailable() {
        return DockerClientFactory.instance().isDockerAvailable();
    }

    @Test
    @DisplayName("HU115 CA auditoría: PostgreSQL conserva el acceso lógico al detalle")
    void auditTableAcceptsReadAuditRows() throws SQLException {
        MigratedPostgres.start();
        final UUID contentId = UUID.randomUUID();
        final UUID attemptId = UUID.randomUUID();
        final UUID evaluationId = UUID.randomUUID();
        try (Connection owner = MigratedPostgres.asOwner()) {
            owner.setAutoCommit(false);
            try {
                insertContentAndEvaluation(owner, contentId, attemptId, evaluationId);
                insertFlag(owner, attemptId, evaluationId, "EXTERNAL_PASTE", "OPEN");
                insertFlag(owner, attemptId, evaluationId, "INSERTION_BURST", "CONTACTED");
                insertFlag(owner, attemptId, evaluationId, "LEFT_EXAM", "DISMISSED");
                try (PreparedStatement review = owner.prepareStatement("SELECT da.student_id, "
                        + "count(f.id) FILTER (WHERE f.status='OPEN') open_flags "
                        + "FROM teoricos.evaluation e JOIN teoricos.contents c ON c.id=e.content_id "
                        + "LEFT JOIN teoricos.draft_attempt da ON da.delivery_id=e.delivery_id AND da.deleted_at IS NULL "
                        + "JOIN teoricos.integrity_flag f ON f.evaluation_id=e.id AND f.deleted_at IS NULL "
                        + "WHERE e.id=? AND e.deleted_at IS NULL AND c.deleted_at IS NULL "
                        + "GROUP BY e.id,c.id,c.challenge_id,e.attempt_number,e.closed_at,da.student_id")) {
                    review.setObject(1, evaluationId);
                    try (var result = review.executeQuery()) {
                        assertThat(result.next()).isTrue();
                        assertThat(result.getString("student_id")).isEqualTo("anonymous-student");
                        assertThat(result.getLong("open_flags")).isEqualTo(EXPECTED_OPEN_REVIEW_FLAGS);
                    }
                }
                try (PreparedStatement queueCount = owner.prepareStatement("SELECT count(*) "
                        + "FROM teoricos.integrity_flag WHERE attempt_id=? AND item_version_id=? "
                        + "AND status IN ('OPEN','CONTACTED') AND deleted_at IS NULL")) {
                    queueCount.setObject(1, attemptId);
                    queueCount.setLong(2, FLAGGED_VERSION);
                    try (var result = queueCount.executeQuery()) {
                        result.next();
                        assertThat(result.getLong(1)).isEqualTo(EXPECTED_ACTIVE_FLAGS);
                    }
                }
                try (PreparedStatement audit = owner.prepareStatement("INSERT INTO teoricos.integrity_access_audit "
                        + "(id,evaluation_id,actor_id,accessed_at) VALUES (?,?,?,now())")) {
                    audit.setObject(1, UUID.randomUUID());
                    audit.setObject(2, evaluationId);
                    audit.setString(3, "teacher-hu115");
                    assertThat(audit.executeUpdate()).isEqualTo(1);
                }
                try (PreparedStatement query = owner.prepareStatement("SELECT count(*) FROM teoricos.integrity_access_audit "
                        + "WHERE evaluation_id=? AND deleted_at IS NULL")) {
                    query.setObject(1, evaluationId);
                    try (var result = query.executeQuery()) {
                        result.next();
                        assertThat(result.getLong(1)).isEqualTo(EXPECTED_AUDIT_ROWS);
                    }
                }
            } finally {
                owner.rollback();
            }
        }
    }

    @Test
    @DisplayName("HU115 CA auditoría: la app no cambia quién ni cuándo de un acceso; solo puede darlo de baja (HU20)")
    void theAppCannotRewriteAnAuditRow() throws SQLException {
        MigratedPostgres.start();
        final UUID contentId = UUID.randomUUID();
        final UUID attemptId = UUID.randomUUID();
        final UUID evaluationId = UUID.randomUUID();
        final UUID auditId = UUID.randomUUID();
        try (Connection owner = MigratedPostgres.asOwner()) {
            insertContentAndEvaluation(owner, contentId, attemptId, evaluationId);
            try (PreparedStatement audit = owner.prepareStatement("INSERT INTO teoricos.integrity_access_audit "
                    + "(id,evaluation_id,actor_id,accessed_at) VALUES (?,?,'teacher-hu115',now())")) {
                audit.setObject(1, auditId);
                audit.setObject(2, evaluationId);
                audit.executeUpdate();
            }
            try (Connection app = MigratedPostgres.asAppUser();
                 PreparedStatement rewrite = app.prepareStatement(
                         "UPDATE teoricos.integrity_access_audit SET actor_id='otro' WHERE id=?");
                 PreparedStatement softDelete = app.prepareStatement(
                         "UPDATE teoricos.integrity_access_audit SET deleted_at=now() WHERE id=?")) {
                rewrite.setObject(1, auditId);
                assertThatThrownBy(rewrite::executeUpdate).isInstanceOf(SQLException.class)
                        .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo("42501"));
                softDelete.setObject(1, auditId);
                assertThat(softDelete.executeUpdate()).isEqualTo(1);
            }
        } finally {
            try (Connection owner = MigratedPostgres.asOwner(); var statement = owner.createStatement()) {
                statement.execute("DELETE FROM teoricos.integrity_access_audit WHERE id='" + auditId + "'");
                statement.execute("DELETE FROM teoricos.evaluation WHERE id='" + evaluationId + "'");
                statement.execute("DELETE FROM teoricos.draft_attempt WHERE delivery_id='" + attemptId + "'");
                statement.execute("DELETE FROM teoricos.contents WHERE id='" + contentId + "'");
            }
        }
    }

    private static void insertContentAndEvaluation(final Connection owner, final UUID contentId,
                                                    final UUID attemptId, final UUID evaluationId) throws SQLException {
        try (PreparedStatement content = owner.prepareStatement("INSERT INTO teoricos.contents "
                + "(organization_id,id,author_id,total_points,correction,created_at) "
                + "VALUES ('" + TestOrganizations.PRIMARY + "', ?, ?, 100, 'IMMEDIATE', now())")) {
            content.setObject(1, contentId);
            content.setString(2, "teacher-hu115");
            content.executeUpdate();
        }
        try (PreparedStatement draft = owner.prepareStatement("INSERT INTO teoricos.draft_attempt "
                + "(id,delivery_id,content_id,version,closed,student_id) VALUES (?, ?, ?, NULL, TRUE, ?)")) {
            draft.setObject(1, UUID.randomUUID());
            draft.setObject(2, attemptId);
            draft.setObject(3, contentId);
            draft.setString(4, "anonymous-student");
            draft.executeUpdate();
        }
        try (PreparedStatement evaluation = owner.prepareStatement("INSERT INTO teoricos.evaluation "
                + "(id,delivery_id,content_id,status,correction,created_at,closed_at) "
                + "VALUES (?, ?, ?, 'FINAL', 'IMMEDIATE', now(), now())")) {
            evaluation.setObject(1, evaluationId);
            evaluation.setObject(2, attemptId);
            evaluation.setObject(3, contentId);
            evaluation.executeUpdate();
        }
    }

    private static void insertFlag(final Connection owner, final UUID attemptId, final UUID evaluationId,
                                   final String code, final String status) throws SQLException {
        try (PreparedStatement flag = owner.prepareStatement("INSERT INTO teoricos.integrity_flag "
                + "(id,attempt_id,evaluation_id,item_version_id,code,severity,status,evidence,created_at) "
                + "VALUES (?, ?, ?, " + FLAGGED_VERSION + ", ?, 'REVIEW', ?, '{}'::jsonb, now())")) {
            flag.setObject(1, UUID.randomUUID());
            flag.setObject(2, attemptId);
            flag.setObject(3, evaluationId);
            flag.setString(4, code);
            flag.setString(5, status);
            flag.executeUpdate();
        }
    }
}
