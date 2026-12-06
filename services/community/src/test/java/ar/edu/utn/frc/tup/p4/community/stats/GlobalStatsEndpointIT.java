package ar.edu.utn.frc.tup.p4.community.stats;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Integration tests for GET /stats/global on PostgreSQL:
 * Computes aggregated indicators across all cohorts of the caller's organization.
 * Validates role restrictions, multi-tenant isolation, 7-day active window and NO_DATA semantics.
 */
class GlobalStatsEndpointIT extends AbstractIntegrationTest {

    private static final UUID OTHER_ORG_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");

    @Autowired
    private CohortCommunityJpaRepository cohortRepository;

    private UUID cohortA1;
    private UUID cohortA2;
    private UUID cohortB;
    private UUID forumA1;
    private UUID forumA2;
    private UUID forumB;
    private UUID adminUser;
    private UUID gestorUser;
    private UUID professorUser;
    private UUID studentUser;
    private Instant now;

    @BeforeEach
    void setUp() {
        now = Instant.now();
        adminUser = UUID.randomUUID();
        gestorUser = UUID.randomUUID();
        professorUser = UUID.randomUUID();
        studentUser = UUID.randomUUID();

        cohortA1 = UUID.randomUUID();
        cohortA2 = UUID.randomUUID();
        cohortB = UUID.randomUUID();

        forumA1 = UUID.randomUUID();
        forumA2 = UUID.randomUUID();
        forumB = UUID.randomUUID();

        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortA1, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort A1", "ACTIVE"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortA2, TestOrganizations.ORGANIZATION_ID, UUID.randomUUID(), "Cohort A2", "ACTIVE"));
        cohortRepository.saveAndFlush(new CohortCommunityEntity(
                UUID.randomUUID(), cohortB, OTHER_ORG_ID, UUID.randomUUID(), "Cohort B", "ACTIVE"));

        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumA1, cohortA1, "Foro A1", adminUser);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumA2, cohortA2, "Foro A2", adminUser);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, ?, ?)",
                forumB, cohortB, "Foro B", adminUser);
    }

    private static RequestPostProcessor asUserWithOrg(final UUID userId, final UUID orgId, final String... roles) {
        return request -> {
            request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
            request.addHeader(IdentityHeaders.USER_ID, userId.toString());
            request.addHeader(IdentityHeaders.USER_ROLES, String.join(",", roles));
            if (orgId != null) {
                request.addHeader(IdentityHeaders.ORGANIZATION_ID, orgId.toString());
            }
            return request;
        };
    }

    private UUID createPost(final UUID cohortId, final UUID forumId, final UUID authorId,
                            final String postType, final String status, final boolean isDeleted,
                            final Instant createdAt) {
        final UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status, is_deleted, created_at) VALUES (?, ?, ?, ?, ?, 'T', 'C', ?, ?, ?)",
                id, cohortId, forumId, authorId, postType, status, isDeleted, Timestamp.from(createdAt));
        return id;
    }

    private void createAnswer(final UUID postId, final UUID authorId, final boolean validated,
                              final boolean hidden, final boolean deleted, final Instant createdAt) {
        jdbc.update("INSERT INTO post_answers (id, post_id, author_user_id, content_markdown, "
                        + "is_teacher_validated, is_hidden, is_deleted, created_at) VALUES (?, ?, ?, 'R', ?, ?, ?, ?)",
                UUID.randomUUID(), postId, authorId, validated, hidden, deleted, Timestamp.from(createdAt));
    }

    private void createComment(final UUID cohortId, final UUID postId, final UUID authorId, final Instant createdAt) {
        jdbc.update("INSERT INTO post_comments (id, cohort_id, post_id, author_user_id, content_text, created_at) "
                        + "VALUES (?, ?, ?, ?, 'Comentario', ?)",
                UUID.randomUUID(), cohortId, postId, authorId, Timestamp.from(createdAt));
    }

    private void createReport(final UUID cohortId, final UUID targetId, final String status) {
        jdbc.update("INSERT INTO content_reports (id, cohort_id, target_type, target_id, reporter_user_id, "
                        + "reason, status) VALUES (?, ?, 'POST', ?, ?, 'SPAM', ?)",
                UUID.randomUUID(), cohortId, targetId, studentUser, status);
    }

    @Test
    @DisplayName("Admin lee los indicadores globales de la organizacion agregando multiples cohortes")
    void adminReadsGlobalStatsAggregated() throws Exception {
        final UUID author1 = UUID.randomUUID();
        final UUID author2 = UUID.randomUUID();
        final UUID answerer1 = UUID.randomUUID();
        final UUID commenter = UUID.randomUUID();

        // Cohort A1:
        // 1 pregunta respondida reciente con sello docente
        final UUID q1 = createPost(cohortA1, forumA1, author1, "QUESTION", "OPEN", false, now.minus(2, ChronoUnit.HOURS));
        createAnswer(q1, answerer1, true, false, false, now.minus(1, ChronoUnit.HOURS));

        // 1 pregunta sin respuesta reciente
        createPost(cohortA1, forumA1, author2, "QUESTION", "OPEN", false, now.minus(3, ChronoUnit.HOURS));

        // 1 comentario en q1
        createComment(cohortA1, q1, commenter, now.minus(30, ChronoUnit.MINUTES));

        // 1 reporte pendiente en cohort A1
        createReport(cohortA1, q1, "PENDING");

        // Cohort A2:
        // 1 post regular (no pregunta) creado hace 10 días (fuera de la ventana de 7 días pero visible)
        final UUID oldPost = createPost(cohortA2, forumA2, author1, "CHALLENGE_RESOLUTION", "OPEN", false, now.minus(10, ChronoUnit.DAYS));

        // 1 pregunta en A2 respondida recientemente sin sello
        final UUID q2 = createPost(cohortA2, forumA2, author2, "QUESTION", "OPEN", false, now.minus(4, ChronoUnit.HOURS));
        createAnswer(q2, answerer1, false, false, false, now.minus(2, ChronoUnit.HOURS));

        // Post borrado y post oculto en A2 (no deben contar)
        createPost(cohortA2, forumA2, author1, "QUESTION", "OPEN", true, now.minus(1, ChronoUnit.HOURS));
        createPost(cohortA2, forumA2, author1, "QUESTION", "HIDDEN", false, now.minus(1, ChronoUnit.HOURS));

        // Reporte resuelto en A2 (no cuenta como abierto)
        createReport(cohortA2, oldPost, "RESOLVED");

        // Cohort B (otra organizacion - NUNCA debe ser sumado)
        final UUID qB = createPost(cohortB, forumB, UUID.randomUUID(), "QUESTION", "OPEN", false, now.minus(1, ChronoUnit.HOURS));
        createAnswer(qB, UUID.randomUUID(), true, false, false, now.minus(30, ChronoUnit.MINUTES));
        createReport(cohortB, qB, "PENDING");

        mvc.perform(get("/api/community/stats/global")
                        .with(IdentityRequests.asUser(adminUser, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.generated_at").exists())
                // Visible posts in org A: q1, q(unanswered), oldPost, q2 = 4 posts
                .andExpect(jsonPath("$.posts").value(4))
                // Questions in org A: q1, q(unanswered), q2 = 3 questions
                .andExpect(jsonPath("$.questions").value(3))
                // Unanswered questions in org A: 1
                .andExpect(jsonPath("$.questions_unanswered").value(1))
                // Answers in org A: 2
                .andExpect(jsonPath("$.answers").value(2))
                // Teacher validated in org A: 1
                .andExpect(jsonPath("$.answers_validated_by_teacher").value(1))
                // Open reports in org A: 1 (Cohort B is excluded)
                .andExpect(jsonPath("$.open_reports").value(1))
                // Active participants in 7d in org A: author1 (q1), author2 (q and q2), answerer1 (answers), commenter = 4
                .andExpect(jsonPath("$.active_participants_7d").value(4))
                // Cohorts with activity in 7d in org A: cohortA1 (q1, q, comment), cohortA2 (q2) = 2
                .andExpect(jsonPath("$.cohorts_with_activity_7d").value(2));
    }

    @Test
    @DisplayName("Gestor de plataforma puede consultar los indicadores globales")
    void gestorReadsGlobalStats() throws Exception {
        final UUID post = createPost(cohortA1, forumA1, adminUser, "QUESTION", "OPEN", false, now.minus(1, ChronoUnit.HOURS));
        createAnswer(post, adminUser, false, false, false, now.minus(30, ChronoUnit.MINUTES));

        mvc.perform(get("/api/community/stats/global")
                        .with(IdentityRequests.asUser(gestorUser, "GESTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.posts").value(1));
    }

    @Test
    @DisplayName("Aislamiento multi-tenant: la organizacion B solo ve sus propios datos")
    void multiTenantIsolation() throws Exception {
        // Post en Org A
        createPost(cohortA1, forumA1, adminUser, "QUESTION", "OPEN", false, now.minus(1, ChronoUnit.HOURS));
        // Dos posts en Org B
        createPost(cohortB, forumB, adminUser, "QUESTION", "OPEN", false, now.minus(1, ChronoUnit.HOURS));
        createPost(cohortB, forumB, adminUser, "QUESTION", "OPEN", false, now.minus(1, ChronoUnit.HOURS));

        // Consulta Org B
        mvc.perform(get("/api/community/stats/global")
                        .with(asUserWithOrg(adminUser, OTHER_ORG_ID, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.posts").value(2))
                .andExpect(jsonPath("$.cohorts_with_activity_7d").value(1));
    }

    @Test
    @DisplayName("Organizacion sin publicaciones responde NO_DATA y valores null")
    void emptyOrganizationReturnsNoData() throws Exception {
        mvc.perform(get("/api/community/stats/global")
                        .with(IdentityRequests.asUser(adminUser, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_DATA"))
                .andExpect(jsonPath("$.generated_at").exists())
                .andExpect(jsonPath("$.posts").value((Object) null))
                .andExpect(jsonPath("$.questions").value((Object) null))
                .andExpect(jsonPath("$.questions_unanswered").value((Object) null))
                .andExpect(jsonPath("$.answers").value((Object) null))
                .andExpect(jsonPath("$.answers_validated_by_teacher").value((Object) null))
                .andExpect(jsonPath("$.open_reports").value((Object) null))
                .andExpect(jsonPath("$.active_participants_7d").value((Object) null))
                .andExpect(jsonPath("$.cohorts_with_activity_7d").value((Object) null));
    }

    @Test
    @DisplayName("Estudiante o docente sin rol global reciben 403 Forbidden")
    void unauthorizedRolesReceiveForbidden() throws Exception {
        mvc.perform(get("/api/community/stats/global")
                        .with(IdentityRequests.asUser(studentUser, "STUDENT")))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/community/stats/global")
                        .with(IdentityRequests.asUser(professorUser, "PROFESSOR")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Peticion sin autenticacion recibe 401 Unauthorized")
    void unauthenticatedReceivesUnauthorized() throws Exception {
        mvc.perform(get("/api/community/stats/global"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Peticion sin cabecera de organizacion recibe 404")
    void missingOrganizationReceivesNotFound() throws Exception {
        mvc.perform(get("/api/community/stats/global")
                        .with(asUserWithOrg(adminUser, null, "ADMIN")))
                .andExpect(status().isNotFound());
    }
}
