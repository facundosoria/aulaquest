package ar.edu.utn.frc.tup.p4.community.cohorts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * Tests that mutating requests returning 409 community-read-only are intercepted
 * while GET requests continue to work in read-only communities (HU-C1.2-T3).
 */
class CommunityReadOnlyBarrierEndpointIT extends AbstractIntegrationTest {

    private static final String READ_ONLY_PROBLEM_TYPE = "https://tpi.utn.frc/errors/community-read-only";

    private final UUID userId = UUID.randomUUID();
    private final UUID courseBaseId = UUID.randomUUID();
    private UUID cohortId;

    @BeforeEach
    void setUp() {
        cohortId = UUID.randomUUID();
        when(courseClient.getCohort(eq(cohortId), any()))
                .thenReturn(new CourseClient.CourseCohort(courseBaseId, "Comunidad Algoritmos", "ACTIVE", TestOrganizations.ORGANIZATION_ID));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("PROFESSOR"));
    }

    @Test
    @DisplayName("Mutating request on /cohorts/{cohortId}/forums returns 409 community-read-only when community is READ_ONLY")
    void postInReadOnlyCommunity_returns409CommunityReadOnly() throws Exception {
        // Seed community in READ_ONLY status
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, ?, 'READ_ONLY', ?)",
                cohortId, courseBaseId, "Comunidad Algoritmos", TestOrganizations.ORGANIZATION_ID);

        mvc.perform(post("/api/community/cohorts/{cohortId}/forums", cohortId)
                        .with(IdentityRequests.asUser(userId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Foro nuevo\",\"description\":\"Desc\",\"display_order\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(READ_ONLY_PROBLEM_TYPE))
                .andExpect(jsonPath("$.status").value(409));

        final Integer forumCount = jdbc.queryForObject(
                "SELECT count(*) FROM forums WHERE cohort_id = ?", Integer.class, cohortId);
        assertThat(forumCount).isZero();
    }

    @Test
    @DisplayName("GET requests continue to succeed with 200 OK when community is READ_ONLY")
    void getInReadOnlyCommunity_succeeds() throws Exception {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, ?, 'READ_ONLY', ?)",
                cohortId, courseBaseId, "Comunidad Algoritmos", TestOrganizations.ORGANIZATION_ID);

        mvc.perform(get("/api/community/cohorts/{cohortId}", cohortId)
                        .with(IdentityRequests.asUser(userId, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()))
                .andExpect(jsonPath("$.status").value("READ_ONLY"));
    }

    @Test
    @DisplayName("Mutating request on /cohorts/{cohortId}/forums is allowed through when community is ACTIVE")
    void postInActiveCommunity_isAllowed() throws Exception {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, ?, 'ACTIVE', ?)",
                cohortId, courseBaseId, "Comunidad Algoritmos", TestOrganizations.ORGANIZATION_ID);

        mvc.perform(post("/api/community/cohorts/{cohortId}/forums", cohortId)
                        .with(IdentityRequests.asUser(userId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Foro activo\",\"description\":\"Desc\",\"display_order\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Foro activo"))
                .andExpect(jsonPath("$.cohort_id").value(cohortId.toString()));

        final Integer forumCount = jdbc.queryForObject(
                "SELECT count(*) FROM forums WHERE cohort_id = ?", Integer.class, cohortId);
        assertThat(forumCount).isEqualTo(1);
    }

    @Test
    @DisplayName("Mutating request on /cohorts/{cohortId}/reports returns 409 community-read-only when community is READ_ONLY")
    void postReportInReadOnlyCommunity_returns409CommunityReadOnly() throws Exception {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, ?, 'READ_ONLY', ?)",
                cohortId, courseBaseId, "Comunidad Algoritmos", TestOrganizations.ORGANIZATION_ID);

        mvc.perform(post("/api/community/cohorts/{cohortId}/reports", cohortId)
                        .with(IdentityRequests.asUser(userId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_id\":\"" + UUID.randomUUID() + "\",\"content_type\":\"QUESTION\",\"reason\":\"SPAM\",\"reason_detail\":\"Spam message\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(READ_ONLY_PROBLEM_TYPE))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("Requests to public endpoints are excluded from the interceptor")
    void publicEndpoints_areExcludedFromInterceptor() throws Exception {
        mvc.perform(get("/api/community/public/ping"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET requests for tags in /cohorts/{cohortId}/tags continue to work in READ_ONLY community")
    void getTagsInReadOnlyCommunity_succeeds() throws Exception {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, status, organization_id) VALUES (?, ?, ?, 'READ_ONLY', ?)",
                cohortId, courseBaseId, "Comunidad Algoritmos", TestOrganizations.ORGANIZATION_ID);

        mvc.perform(get("/api/community/cohorts/{cohortId}/tags", cohortId)
                        .with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk());
    }
}


