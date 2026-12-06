package ar.edu.utn.frc.tup.p4.community.users;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.users.services.AccountDeactivationService;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

// No @MockitoBean on purpose: it reuses the shared context instead of adding one (issue #41).
class AccountDeactivationIT extends AbstractIntegrationTest {

    private static final UUID ANA = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID BETO = UUID.fromString("5b1c3d2e-1111-4a2b-9c3d-000000000002");
    private static final UUID TEACHER = UUID.fromString("1c2d3e4f-2222-4b3c-8d4e-000000000003");
    private static final UUID ADMIN = UUID.fromString("9f8e7d6c-9999-4b5a-8c3d-000000000080");
    private static final UUID COHORT_A = UUID.fromString("7d2c5e1a-9b2c-4c8d-a1e2-3f4b5c6d7e8f");
    private static final UUID COHORT_B = UUID.fromString("8e3d6f2b-0c3d-4d9e-b2f3-4a5b6c7d8e9f");
    private static final Instant DEACTIVATED_AT = Instant.parse("2026-10-15T20:00:00Z");

    @Autowired
    private AccountDeactivationService service;

    @BeforeEach
    void createCommunities() {
        for (final UUID cohort : new UUID[] {COHORT_A, COHORT_B}) {
            jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                    cohort, UUID.randomUUID(), "Account deactivation community", TestOrganizations.ORGANIZATION_ID);
        }
    }

    @Test
    @DisplayName("Revoca las asignaciones vigentes del usuario en todas sus cohortes, con quien, cuando y por que")
    void revokesEveryActiveAssignmentOfTheUser() {
        final UUID indefinite = assign(COHORT_A, ANA, null);
        final UUID expiresLater = assign(COHORT_B, ANA, DEACTIVATED_AT.plusSeconds(3600));

        final int revoked = service.deactivate(ANA, ADMIN, DEACTIVATED_AT);

        assertThat(revoked).isEqualTo(2);
        for (final UUID id : new UUID[] {indefinite, expiresLater}) {
            final Map<String, Object> row = row(id);
            assertThat(((Timestamp) row.get("revoked_at")).toInstant()).isEqualTo(DEACTIVATED_AT);
            assertThat(row.get("revoked_by_user_id")).isEqualTo(ADMIN);
            assertThat(row.get("revocation_reason")).isEqualTo("ACCOUNT_DEACTIVATED");
        }
    }

    @Test
    @DisplayName("No toca asignaciones ya revocadas, ya vencidas ni de otros alumnos")
    void leavesTheRestAlone() {
        final UUID alreadyRevoked = assign(COHORT_A, ANA, null);
        jdbc.update("UPDATE cohort_moderator_assignments SET revoked_at = ?, revoked_by_user_id = ?, "
                        + "revocation_reason = 'TERM_ENDED' WHERE id = ?",
                Timestamp.from(DEACTIVATED_AT.minusSeconds(86_400)), TEACHER, alreadyRevoked);
        final UUID expiredBefore = assign(COHORT_B, ANA, DEACTIVATED_AT.minusSeconds(60));
        final UUID otherStudent = assign(COHORT_A, BETO, null);

        final int revoked = service.deactivate(ANA, ADMIN, DEACTIVATED_AT);

        assertThat(revoked).isZero();
        assertThat(row(alreadyRevoked).get("revocation_reason")).isEqualTo("TERM_ENDED");
        assertThat(row(alreadyRevoked).get("revoked_by_user_id")).isEqualTo(TEACHER);
        assertThat(row(expiredBefore).get("revoked_at")).isNull();
        assertThat(row(otherStudent).get("revoked_at")).isNull();
    }

    @Test
    @DisplayName("Aplicar la misma baja dos veces no cambia nada la segunda vez")
    void isIdempotent() {
        final UUID id = assign(COHORT_A, ANA, null);
        service.deactivate(ANA, ADMIN, DEACTIVATED_AT);

        final int second = service.deactivate(ANA, TEACHER, DEACTIVATED_AT.plusSeconds(60));

        assertThat(second).isZero();
        assertThat(((Timestamp) row(id).get("revoked_at")).toInstant()).isEqualTo(DEACTIVATED_AT);
        assertThat(row(id).get("revoked_by_user_id")).isEqualTo(ADMIN);
    }

    private UUID assign(final UUID cohort, final UUID student, final Instant expiresAt) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_moderator_assignments "
                        + "(id, cohort_id, student_user_id, assigned_by_user_id, assigned_at, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                id, cohort, student, TEACHER, Timestamp.from(DEACTIVATED_AT.minusSeconds(7 * 86_400)),
                expiresAt == null ? null : Timestamp.from(expiresAt));
        return id;
    }

    private Map<String, Object> row(final UUID id) {
        return jdbc.queryForMap("SELECT revoked_at, revoked_by_user_id, revocation_reason "
                + "FROM cohort_moderator_assignments WHERE id = ?", id);
    }
}
