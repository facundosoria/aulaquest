package ar.edu.utn.frc.tup.p4.community.cohorts;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortMembershipPort;
import ar.edu.utn.frc.tup.p4.community.integration.users.MiniProfileByIdRow;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Permisos y vigencia de los moderadores de cohorte (HU-C1.3-T4) de punta a
 * punta: los endpoints de designación y el campo {@code is_cohort_moderator} de
 * {@code /me}, contra PostgreSQL y los filtros HTTP reales. La membresía de
 * tpi-course se mockea por usuario con {@link CohortMembershipPort}.
 */
@SuppressWarnings("PMD.CommentSize")
class ModeratorEndpointsIT extends AbstractIntegrationTest {

    private static final String PROBLEM = "https://tpi.utn.frc/errors/";

    private final UUID cohortId = UUID.randomUUID();
    private final UUID teacherId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();

    @BeforeEach
    void seedCohort() {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                cohortId, UUID.randomUUID(), "Comunidad Algoritmos 2026", TestOrganizations.ORGANIZATION_ID);
        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.empty());
        when(cohortMembershipPort.findRole(cohortId, teacherId)).thenReturn(Optional.of("PROFESSOR"));
        when(cohortMembershipPort.findRole(cohortId, studentId)).thenReturn(Optional.of("STUDENT"));
    }

    // ---- designación, vigencia y revocación vistas desde /me ----

    @Test
    @DisplayName("Designar convierte al alumno en moderador en /me y revocar se lo quita")
    void assignThenRevokeTogglesTheModerationFlag() throws Exception {
        expectModerator(false);

        mvc.perform(assignRequest(teacherId, "PROFESSOR", studentId, "{\"student_user_id\":\"%s\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.student_user_id").value(studentId.toString()))
                .andExpect(jsonPath("$.assigned_by_user_id").value(teacherId.toString()))
                .andExpect(jsonPath("$.active").value(true));
        expectModerator(true);
        verify(cohortMembershipPort).invalidateMembership(cohortId, studentId);

        mvc.perform(revokeRequest(teacherId, "PROFESSOR", studentId, "Fin del cuatrimestre"))
                .andExpect(status().isNoContent());
        expectModerator(false);
    }

    @Test
    @DisplayName("Un moderador con vencimiento futuro sigue vigente en /me")
    void futureExpirationKeepsTheStudentModerator() throws Exception {
        final String expires = Instant.now().plus(Duration.ofDays(30)).toString();

        mvc.perform(assignRequest(teacherId, "PROFESSOR", studentId,
                        "{\"student_user_id\":\"%s\",\"expires_at\":\"" + expires + "\"}"))
                .andExpect(status().isCreated());

        expectModerator(true);
    }

    @Test
    @DisplayName("Una designación vencida deja de contar en /me aunque no esté revocada")
    void expiredAssignmentIsNotModerator() throws Exception {
        insertAssignment(studentId, Instant.now().minus(Duration.ofHours(1)), null);

        expectModerator(false);
    }

    @Test
    @DisplayName("Una designación revocada por base deja de contar en /me")
    void revokedAssignmentIsNotModerator() throws Exception {
        insertAssignment(studentId, null, Instant.now().minus(Duration.ofHours(1)));

        expectModerator(false);
    }

    @Test
    @DisplayName("Se puede volver a designar tras revocar y el historial queda, el más nuevo primero")
    void reassigningAfterRevocationKeepsTheHistory() throws Exception {
        mvc.perform(assignRequest(teacherId, "PROFESSOR", studentId, "{\"student_user_id\":\"%s\"}"))
                .andExpect(status().isCreated());
        mvc.perform(revokeRequest(teacherId, "PROFESSOR", studentId, "Prueba")).andExpect(status().isNoContent());
        mvc.perform(assignRequest(teacherId, "PROFESSOR", studentId, "{\"student_user_id\":\"%s\"}"))
                .andExpect(status().isCreated());

        mvc.perform(listRequest(teacherId, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].active").value(true))
                .andExpect(jsonPath("$.items[1].active").value(false))
                .andExpect(jsonPath("$.items[1].revocation_reason").value("Prueba"))
                .andExpect(jsonPath("$.active_student_ids[0]").value(studentId.toString()));

        mvc.perform(listRequest(teacherId, "PROFESSOR").param("status", "REVOKED").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].active").value(false));
        expectModerator(true);
    }

    @Test
    @DisplayName("El historial nombra a quien designó y a quien revocó, sin revocador mientras está vigente")
    void historyNamesWhoAssignedAndWhoRevoked() throws Exception {
        when(usersClient.miniProfilesByIds(anyList(), any())).thenReturn(List.of(
                new MiniProfileByIdRow(teacherId, true, "Laura", "Docente", null, null),
                new MiniProfileByIdRow(studentId, true, "Ana", "Perez", null, null)));
        mvc.perform(assignRequest(teacherId, "PROFESSOR", studentId, "{\"student_user_id\":\"%s\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assigned_by_name").value("Laura Docente"))
                .andExpect(jsonPath("$.revoked_by_name").doesNotExist());
        mvc.perform(revokeRequest(teacherId, "PROFESSOR", studentId, "Prueba")).andExpect(status().isNoContent());

        mvc.perform(listRequest(teacherId, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].student_name").value("Ana Perez"))
                .andExpect(jsonPath("$.items[0].assigned_by_name").value("Laura Docente"))
                .andExpect(jsonPath("$.items[0].revoked_by_name").value("Laura Docente"));
    }

    @Test
    @DisplayName("Designar dos veces al mismo alumno vigente devuelve 409")
    void assigningAnActiveModeratorTwiceIsAConflict() throws Exception {
        mvc.perform(assignRequest(teacherId, "PROFESSOR", studentId, "{\"student_user_id\":\"%s\"}"))
                .andExpect(status().isCreated());

        expectProblem(mvc.perform(assignRequest(teacherId, "PROFESSOR", studentId,
                "{\"student_user_id\":\"%s\"}")), 409, "conflict");
    }

    @Test
    @DisplayName("Designar a alguien que no es alumno de la cohorte devuelve 422")
    void assigningANonStudentIsRejected() throws Exception {
        final UUID otherProfessor = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, otherProfessor)).thenReturn(Optional.of("PROFESSOR"));

        mvc.perform(assignRequest(teacherId, "PROFESSOR", otherProfessor, "{\"student_user_id\":\"%s\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("Revocar a un alumno sin designación vigente devuelve 404")
    void revokingWithoutAnActiveAssignmentIsNotFound() throws Exception {
        expectProblem(mvc.perform(revokeRequest(teacherId, "PROFESSOR", studentId, "Sin motivo")),
                404, "not-found");
    }

    // ---- mover el vencimiento ----

    @Test
    @DisplayName("Mover el vencimiento deja una sola designación y audita quién, cuándo, el valor anterior y el nuevo")
    void movingTheExpirationIsAudited() throws Exception {
        final Instant previous = Instant.now().plus(5, ChronoUnit.DAYS);
        final Instant moved = Instant.now().plus(20, ChronoUnit.DAYS);
        insertAssignment(studentId, previous, null);

        mvc.perform(updateRequest(teacherId, "PROFESSOR", studentId,
                        "{\"expires_at\":\"" + moved + "\",\"reason\":\"Sigue ayudando\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("Sigue ayudando"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.expiration_changes.length()").value(1))
                .andExpect(jsonPath("$.expiration_changes[0].changed_by_user_id").value(teacherId.toString()))
                .andExpect(jsonPath("$.expiration_changes[0].previous_expires_at").exists())
                .andExpect(jsonPath("$.expiration_changes[0].new_expires_at").exists())
                .andExpect(jsonPath("$.expiration_changes[0].changed_at").exists());

        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM cohort_moderator_assignments WHERE student_user_id = ?", Integer.class,
                studentId)).as("the history keeps a single row").isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM moderator_expiration_changes WHERE changed_by_user_id = ?", Integer.class,
                teacherId)).isEqualTo(1);

        mvc.perform(listRequest(teacherId, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].expiration_changes.length()").value(1));
    }

    @Test
    @DisplayName("Mover el vencimiento sin designación vigente devuelve 404 y no audita nada")
    void movingTheExpirationWithoutAnActiveAssignmentIsNotFound() throws Exception {
        expectProblem(mvc.perform(updateRequest(teacherId, "PROFESSOR", studentId,
                "{\"expires_at\":\"" + Instant.now().plus(3, ChronoUnit.DAYS) + "\"}")), 404, "not-found");
        org.assertj.core.api.Assertions.assertThat(
                jdbc.queryForObject("SELECT count(*) FROM moderator_expiration_changes", Integer.class)).isZero();
    }

    @Test
    @DisplayName("Mover el vencimiento a una fecha pasada, o sin expires_at, devuelve 422")
    void movingTheExpirationToThePastOrWithoutDateIsRejected() throws Exception {
        insertAssignment(studentId, Instant.now().plus(5, ChronoUnit.DAYS), null);

        mvc.perform(updateRequest(teacherId, "PROFESSOR", studentId,
                        "{\"expires_at\":\"" + Instant.now().minus(1, ChronoUnit.DAYS) + "\"}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(updateRequest(teacherId, "PROFESSOR", studentId, "{\"reason\":\"Solo motivo\"}"))
                .andExpect(status().isUnprocessableEntity());
        org.assertj.core.api.Assertions.assertThat(
                jdbc.queryForObject("SELECT count(*) FROM moderator_expiration_changes", Integer.class)).isZero();
    }

    @Test
    @DisplayName("Un alumno no puede mover el vencimiento de un moderador")
    void aStudentCannotMoveAnExpiration() throws Exception {
        insertAssignment(studentId, Instant.now().plus(5, ChronoUnit.DAYS), null);

        expectProblem(mvc.perform(updateRequest(studentId, "STUDENT", studentId,
                "{\"expires_at\":\"" + Instant.now().plus(20, ChronoUnit.DAYS) + "\"}")), 403, "access-denied");
        org.assertj.core.api.Assertions.assertThat(
                jdbc.queryForObject("SELECT count(*) FROM moderator_expiration_changes", Integer.class)).isZero();
    }

    // ---- quién puede administrar moderadores ----

    @ParameterizedTest(name = "{0} puede administrar moderadores")
    @ValueSource(strings = {"PROFESSOR", "GESTOR", "ADMIN"})
    void rolesWithAssignPermissionCanManageModerators(final String role) throws Exception {
        final UUID caller = callerWithRole(role);

        mvc.perform(listRequest(caller, role)).andExpect(status().isOk());
        mvc.perform(assignRequest(caller, role, studentId, "{\"student_user_id\":\"%s\"}"))
                .andExpect(status().isCreated());
        mvc.perform(revokeRequest(caller, role, studentId, "Revocado")).andExpect(status().isNoContent());
    }

    @ParameterizedTest(name = "{0} no puede administrar moderadores")
    @ValueSource(strings = {"PROFESSOR_READ_ONLY", "STUDENT"})
    void otherCohortRolesAreForbidden(final String role) throws Exception {
        final UUID caller = callerWithRole(role);

        assertForbiddenEverywhere(caller, role);
    }

    @Test
    @DisplayName("Un alumno moderador tampoco puede administrar moderadores")
    void studentModeratorCannotManageModerators() throws Exception {
        final UUID moderator = UUID.randomUUID();
        when(cohortMembershipPort.findRole(cohortId, moderator)).thenReturn(Optional.of("STUDENT"));
        insertAssignment(moderator, null, null);

        assertForbiddenEverywhere(moderator, "STUDENT");
    }

    @Test
    @DisplayName("Quien no es miembro de la cohorte recibe 403")
    void nonMemberIsForbidden() throws Exception {
        assertForbiddenEverywhere(UUID.randomUUID(), "STUDENT");
    }

    @Test
    @DisplayName("Sin identidad el acceso es 401 y un servicio recibe 403")
    void anonymousIsUnauthorizedAndServicesAreForbidden() throws Exception {
        mvc.perform(get(path())).andExpect(status().isUnauthorized());
        expectProblem(mvc.perform(get(path()).with(IdentityRequests.asService("course-service"))),
                403, "access-denied");
    }

    // ---- helpers ----

    private void assertForbiddenEverywhere(final UUID caller, final String globalRole) throws Exception {
        expectProblem(mvc.perform(listRequest(caller, globalRole)), 403, "access-denied");
        expectProblem(mvc.perform(assignRequest(caller, globalRole, studentId, "{\"student_user_id\":\"%s\"}")),
                403, "access-denied");
        expectProblem(mvc.perform(revokeRequest(caller, globalRole, studentId, "Motivo")), 403, "access-denied");
        final int rows = jdbc.queryForObject("SELECT count(*) FROM cohort_moderator_assignments "
                + "WHERE assigned_by_user_id = ?", Integer.class, caller);
        org.assertj.core.api.Assertions.assertThat(rows).isZero();
    }

    /**
     * Prepara un usuario con el rol pedido. GESTOR y ADMIN llegan por el rol de
     * plataforma y no consultan la membresía; el resto, por la de la cohorte.
     */
    private UUID callerWithRole(final String role) {
        if ("PROFESSOR".equals(role)) {
            return teacherId;
        }
        final UUID caller = UUID.randomUUID();
        if (!"GESTOR".equals(role) && !"ADMIN".equals(role)) {
            when(cohortMembershipPort.findRole(cohortId, caller)).thenReturn(Optional.of(role));
        }
        return caller;
    }

    private void expectModerator(final boolean expected) throws Exception {
        mvc.perform(get("/api/community/cohorts/" + cohortId + "/me").with(IdentityRequests.asUser(studentId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_role").value("STUDENT"))
                .andExpect(jsonPath("$.is_cohort_moderator").value(expected))
                .andExpect(jsonPath("$.permissions.can_hide_content").value(expected));
    }

    private void insertAssignment(final UUID student, final Instant expiresAt, final Instant revokedAt) {
        jdbc.update("INSERT INTO cohort_moderator_assignments "
                        + "(cohort_id, student_user_id, assigned_by_user_id, expires_at, revoked_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                cohortId, student, teacherId, utc(expiresAt), utc(revokedAt));
    }

    private static OffsetDateTime utc(final Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private MockHttpServletRequestBuilder listRequest(final UUID caller, final String role) {
        return get(path()).with(IdentityRequests.asUser(caller, role));
    }

    private MockHttpServletRequestBuilder assignRequest(final UUID caller, final String role,
            final UUID student, final String bodyTemplate) {
        return post(path()).with(IdentityRequests.asUser(caller, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(bodyTemplate.replace("%s", student.toString()));
    }

    private MockHttpServletRequestBuilder updateRequest(final UUID caller, final String role,
            final UUID student, final String body) {
        return patch(path() + "/" + student).with(IdentityRequests.asUser(caller, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private MockHttpServletRequestBuilder revokeRequest(final UUID caller, final String role,
            final UUID student, final String reason) {
        return delete(path() + "/" + student).with(IdentityRequests.asUser(caller, role))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"revocation_reason\":\"" + reason + "\"}");
    }

    private static ResultActions expectProblem(final ResultActions result, final int httpStatus,
            final String slug) throws Exception {
        return result.andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.type").value(PROBLEM + slug));
    }

    private String path() {
        return "/api/community/cohorts/" + cohortId + "/moderators";
    }
}
