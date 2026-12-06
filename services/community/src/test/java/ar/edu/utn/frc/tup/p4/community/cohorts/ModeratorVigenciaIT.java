package ar.edu.utn.frc.tup.p4.community.cohorts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Vigencia de las designaciones de moderador (HU-C1.3-T2) contra PostgreSQL
 * real. Los tests unitarios de {@code CohortPermissionService} mockean el
 * repositorio, así que acá se prueba la consulta que decide si un alumno es
 * moderador: {@code revoked_at IS NULL AND (expires_at IS NULL OR expires_at > now)}.
 *
 * <p>Cada caso inserta la fila por JDBC, sin pasar por los endpoints, para que
 * el resultado dependa solo de la consulta y de las columnas de la tabla.
 */
@SuppressWarnings("PMD.CommentSize")
class ModeratorVigenciaIT extends AbstractIntegrationTest {

    /** Margen entre el instante consultado y los vencimientos sembrados. */
    private static final Duration MARGIN = Duration.ofHours(1);

    @Autowired
    private CohortModeratorAssignmentJpaRepository assignments;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final Instant now = Instant.now();

    @BeforeEach
    void seedCommunity() {
        seedCommunity(cohortId);
    }

    @Test
    @DisplayName("Sin vencimiento ni revocación la designación está vigente")
    void withoutExpirationAndNotRevokedIsActive() {
        insert(cohortId, studentId, null, null);

        assertThat(isActive()).isTrue();
    }

    @Test
    @DisplayName("Con vencimiento futuro la designación está vigente")
    void withFutureExpirationIsActive() {
        insert(cohortId, studentId, now.plus(MARGIN), null);

        assertThat(isActive()).isTrue();
    }

    @Test
    @DisplayName("Con vencimiento pasado la designación ya no está vigente")
    void withPastExpirationIsNotActive() {
        insert(cohortId, studentId, now.minus(MARGIN), null);

        assertThat(isActive()).isFalse();
    }

    @Test
    @DisplayName("Vencida exactamente en el instante consultado no está vigente")
    void expiringExactlyNowIsNotActive() {
        insert(cohortId, studentId, now, null);

        assertThat(isActive()).isFalse();
    }

    @Test
    @DisplayName("Revocada sin vencimiento no está vigente")
    void revokedWithoutExpirationIsNotActive() {
        insert(cohortId, studentId, null, now.minus(MARGIN));

        assertThat(isActive()).isFalse();
    }

    @Test
    @DisplayName("Revocada antes de su vencimiento futuro no está vigente")
    void revokedBeforeFutureExpirationIsNotActive() {
        insert(cohortId, studentId, now.plus(MARGIN), now.minus(MARGIN));

        assertThat(isActive()).isFalse();
    }

    @Test
    @DisplayName("Una designación revocada no tapa a una nueva vigente del mismo alumno")
    void newActiveAssignmentCountsAfterAnEarlierRevocation() {
        insert(cohortId, studentId, null, now.minus(MARGIN));
        insert(cohortId, studentId, null, null);

        assertThat(isActive()).isTrue();
    }

    @Test
    @DisplayName("La vigencia es por alumno: la designación de otro no cuenta")
    void anotherStudentsAssignmentDoesNotCount() {
        insert(cohortId, UUID.randomUUID(), null, null);

        assertThat(isActive()).isFalse();
    }

    @Test
    @DisplayName("La vigencia es por cohorte: la designación de otra cohorte no cuenta")
    void anotherCohortsAssignmentDoesNotCount() {
        final UUID otherCohort = UUID.randomUUID();
        seedCommunity(otherCohort);
        insert(otherCohort, studentId, null, null);

        assertThat(isActive()).isFalse();
    }

    private boolean isActive() {
        return assignments.existsActiveModeratorAssignment(cohortId, studentId, now);
    }

    private void seedCommunity(final UUID cohort) {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohort, UUID.randomUUID(), "Comunidad Algoritmos 2026", TestOrganizations.ORGANIZATION_ID);
    }

    private void insert(final UUID cohort, final UUID student, final Instant expiresAt, final Instant revokedAt) {
        jdbc.update("INSERT INTO cohort_moderator_assignments "
                        + "(cohort_id, student_user_id, assigned_by_user_id, expires_at, revoked_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                cohort, student, UUID.randomUUID(), utc(expiresAt), utc(revokedAt));
    }

    private static OffsetDateTime utc(final Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
