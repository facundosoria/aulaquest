package ar.edu.utn.frc.tup.p4.assessment.regrade.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceExceptionHandler;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.AttemptRegradeService;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP, gateway identity and the cohort policy around the teacher re-correction (wire in snake_case).
 * Only the assigned professor can ask for or read a re-correction.
 */
@WebMvcTest(value = AttemptRegradeController.class, properties = "app.regrade.enabled=true")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, EvidenceExceptionHandler.class, AttemptRegradeExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, EvidenceAccessPolicy.class, TeachingCourseAccessPolicy.class})
class AttemptRegradeControllerTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID REVIEW = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID REGRADE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String PATH = "/api/practical-challenge/assessment/attempts/" + ATTEMPT + "/regrades";
    private static final String ONE = PATH + "/" + REGRADE;
    private static final String REQUEST_BODY = "{\"code_review_id\":\"" + REVIEW + "\"}";
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private AttemptRegradeService regrades;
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
    void assignedProfessorRequestsAndReadsARegradeWithSnakeCaseWire() throws Exception {
        assignedProfessor();
        when(regrades.request(ATTEMPT, "professor-1", REVIEW)).thenReturn(regrade(RegradeStatus.COMPLETED));
        when(regrades.view(ATTEMPT)).thenReturn(List.of(regrade(RegradeStatus.COMPLETED)));
        when(regrades.find(ATTEMPT, REGRADE)).thenReturn(regrade(RegradeStatus.COMPLETED));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST_BODY)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.regrade_id").value(REGRADE.toString()))
                .andExpect(jsonPath("$.code_review_id").value(REVIEW.toString()))
                .andExpect(jsonPath("$.submitted_sha").value("c".repeat(40)))
                .andExpect(jsonPath("$.applied_comment_ids[0]").value(REVIEW.toString()))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.quality").value(72.5))
                .andExpect(jsonPath("$.requested_by_user_id").value("professor-1"))
                .andExpect(jsonPath("$.requested_at").isNotEmpty())
                .andExpect(jsonPath("$.completed_at").isNotEmpty());
        mvc.perform(get(PATH).headers(identity("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.regrades[0].regrade_id").value(REGRADE.toString()));
        mvc.perform(get(ONE).headers(identity("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        verify(regrades).request(ATTEMPT, "professor-1", REVIEW);
    }

    @Test
    void aPendingRegradeAnswersAccepted() throws Exception {
        assignedProfessor();
        when(regrades.request(ATTEMPT, "professor-1", REVIEW)).thenReturn(regrade(RegradeStatus.PENDING));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST_BODY)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void anUnknownRegradeAnswersNotFound() throws Exception {
        assignedProfessor();
        when(regrades.find(ATTEMPT, REGRADE)).thenThrow(new RegradeNotFoundException(REGRADE.toString()));

        mvc.perform(get(ONE).headers(identity("PROFESSOR"))).andExpect(status().isNotFound());
    }

    @Test
    void anUnknownAttemptAnswersNotFoundInsteadOfAnError() throws Exception {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.empty());

        mvc.perform(get(PATH).headers(identity("PROFESSOR"))).andExpect(status().isNotFound());
        mvc.perform(get(ONE).headers(identity("PROFESSOR"))).andExpect(status().isNotFound());
    }

    @Test
    void aReviewThatIsNotPublishedAnswersFieldErrorsInSnakeCase() throws Exception {
        assignedProfessor();
        when(regrades.request(ATTEMPT, "professor-1", REVIEW)).thenThrow(new RegradeValidationException(
                List.of(new FieldIssue("code_review_id", PracticalErrorCode.VALIDATION_INVALID_VALUE, Map.of()))));

        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST_BODY)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("code_review_id"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_INVALID_VALUE"));
    }

    @Test
    void conflictsAndUnavailabilityAnswerTheirStatuses() throws Exception {
        assignedProfessor();
        doThrow(new RegradeConflictException("The submission changed.")).when(regrades)
                .request(ATTEMPT, "professor-1", REVIEW);
        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST_BODY)).andExpect(status().isConflict());

        doThrow(new RegradeUnavailableException("Not available.")).when(regrades)
                .request(ATTEMPT, "professor-1", REVIEW);
        mvc.perform(post(PATH).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(REQUEST_BODY)).andExpect(status().isServiceUnavailable());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "ADMIN", "GESTOR", "UNKNOWN"})
    void otherRolesCannotReachAnyRegradeOperation(String role) throws Exception {
        assertAllOperationsDenied(identity(role), 403);
        verifyNoInteractions(regrades, memberships);
    }

    @Test
    void unassignedProfessorCannotReachAnyOperation() throws Exception {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.empty());

        assertAllOperationsDenied(identity("PROFESSOR"), 403);
        verifyNoInteractions(regrades);
    }

    @Test
    void missingIdentityCannotReachAnyOperation() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        assertAllOperationsDenied(headers, 401);
        verifyNoInteractions(regrades, memberships);
    }

    private void assignedProfessor() {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership("cohort-1", "professor-1",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
    }

    private void assertAllOperationsDenied(HttpHeaders headers, int expected) throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(get(PATH), get(ONE),
                post(PATH).content(REQUEST_BODY))) {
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

    private static AttemptRegrade regrade(RegradeStatus status) {
        boolean pending = status == RegradeStatus.PENDING;
        return new AttemptRegrade(REGRADE, ATTEMPT, REVIEW, null, "c".repeat(40), List.of(REVIEW), null, status,
                pending ? null : new BigDecimal("72.50"), null, List.of(), null, "professor-1", NOW,
                pending ? null : NOW);
    }
}
