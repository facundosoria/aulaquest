package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceExceptionHandler;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptReviewMarkService;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP, gateway identity and real cohort policy run before any review service operation. */
@WebMvcTest(ReviewMarkController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, EvidenceExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        EvidenceAccessPolicy.class, TeachingCourseAccessPolicy.class})
class ReviewMarkControllerTest {
    private static final String ATTEMPT = "attempt-1";
    private static final UUID MARK = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String PATH = "/api/practical-challenge/assessment/attempts/" + ATTEMPT + "/review-marks";
    private static final String BODY = """
            {"motive":"OTHER","severity":"OBSERVATION","rationale":"A sufficiently detailed rationale.",
             "evidence_event_ids":[],"confirm":false}
            """;

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private AttemptReviewMarkService marks;
    @MockitoBean
    private AttemptJpaRepository attempts;
    @MockitoBean
    private TeachingMembershipPort memberships;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void attemptExists() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId("student-1").courseCohortId("cohort-1").build()));
    }

    @Test
    void assignedProfessorCanListCreateAndTransitionUsingEnglishSnakeCaseContract() throws Exception {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership("cohort-1", "professor-1",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        when(marks.list(ATTEMPT)).thenReturn(List.of(mark()));
        when(marks.create(eq(ATTEMPT), any(), eq("professor-1"))).thenReturn(mark());
        when(marks.changeState(ATTEMPT, MARK, "CONFIRMED", "professor-1", "Checked"))
                .thenReturn(mark());

        mvc.perform(get(PATH).headers(identity("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mark_id").value(MARK.toString()))
                .andExpect(jsonPath("$[0].motive").value("OTHER"))
                .andExpect(jsonPath("$[0].severity").value("OBSERVATION"))
                .andExpect(jsonPath("$[0].state").value("CONFIRMED"))
                .andExpect(jsonPath("$[0].evidence_event_ids").isArray())
                .andExpect(jsonPath("$[0].created_by").value("professor-1"))
                .andExpect(jsonPath("$[0].markId").doesNotExist());
        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isCreated());
        mvc.perform(post(PATH + "/" + MARK + "/state").headers(identity("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"state\":\"CONFIRMED\",\"note\":\"Checked\"}"))
                .andExpect(status().isOk());
        verify(marks).create(eq(ATTEMPT), eq(new AttemptReviewMarkService.CreateCommand(
                "OTHER", "OBSERVATION", "A sufficiently detailed rationale.", List.of(), false)), eq("professor-1"));
        verify(marks).changeState(ATTEMPT, MARK, "CONFIRMED", "professor-1", "Checked");
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "ADMIN", "GESTOR", "UNKNOWN"})
    void otherRolesCannotReachAnyProfessorOperation(String role) throws Exception {
        assertAllOperationsDenied(identity(role), 403);
        verifyNoInteractions(marks, memberships);
    }

    @Test
    void unassignedProfessorCannotReachAnyOperation() throws Exception {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.empty());
        assertAllOperationsDenied(identity("PROFESSOR"), 403);
        verifyNoInteractions(marks);
    }

    @Test
    void membershipOutageNeverReachesTheReviewService() throws Exception {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1"))
                .thenThrow(new TeachingMembershipUnavailableException(new IllegalStateException("Unavailable")));
        assertAllOperationsDenied(identity("PROFESSOR"), 503);
        verifyNoInteractions(marks);
    }

    @Test
    void missingIdentityCannotReachAnyOperation() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        assertAllOperationsDenied(headers, 401);
        verifyNoInteractions(marks, memberships);
    }

    private void assertAllOperationsDenied(HttpHeaders headers, int expected) throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(get(PATH), post(PATH).content(BODY),
                post(PATH + "/" + MARK + "/state").content("{\"state\":\"CONFIRMED\"}"))) {
            mvc.perform(request.headers(headers).contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().is(expected));
        }
    }

    private HttpHeaders identity(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, "professor-1");
        headers.set(IdentityHeaders.USER_ROLES, role);
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private AttemptReviewMark mark() {
        Instant now = Instant.parse("2026-10-20T12:00:00Z");
        return new AttemptReviewMark(MARK, ATTEMPT, AttemptReviewMark.Motive.OTHER,
                AttemptReviewMark.Severity.OBSERVATION, AttemptReviewMark.State.CONFIRMED,
                "A sufficiently detailed rationale.", List.of(), "professor-1", now, now, now);
    }
}
