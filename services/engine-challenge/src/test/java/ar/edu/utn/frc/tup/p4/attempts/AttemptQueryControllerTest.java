package ar.edu.utn.frc.tup.p4.attempts;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentCorrectionReleaseResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies G09-HU29 authentication, role enforcement and result contract. */
@SpringBootTest
@AutoConfigureMockMvc
class AttemptQueryControllerTest {

    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final String STUDENT_REVIEW_VERDICT = "/student-review-verdict";
    private static final String REVIEW_SCOPE = "engine-challenge.attempt.student-review.read";
    private static final String THEORETICAL_SERVICE = "theoretical-challenge-service";

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private AttemptQueryService attemptQueryService;

    @Test
    void studentCanQueryOwnAttempt() throws Exception {
        when(attemptQueryService.getResult(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(STUDENT_ID), any(), eq(true), eq(false), eq(false)))
                .thenReturn(pendingResponse());

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.score").doesNotExist())
                .andExpect(jsonPath("$.criteria").isEmpty());
    }

    @Test
    void studentSeesTheRubricBreakdownWithSnakeCaseNames() throws Exception {
        when(attemptQueryService.getResult(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(STUDENT_ID), eq(TestOrganizations.TEST_ORGANIZATION), eq(true), eq(false), eq(false)))
                .thenReturn(resultWithBreakdown());

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.criteria.length()").value(2))
                .andExpect(jsonPath("$.criteria[0].criterion_id").value("code_quality"))
                .andExpect(jsonPath("$.criteria[0].criterionId").doesNotExist())
                .andExpect(jsonPath("$.criteria[0].label").value("Calidad"))
                .andExpect(jsonPath("$.criteria[0].weight").value(30.0))
                .andExpect(jsonPath("$.criteria[0].score").value(65.0))
                .andExpect(jsonPath("$.criteria[0].contribution").value(19.5))
                .andExpect(jsonPath("$.criteria[0].description").value("Calidad del codigo entregado."))
                .andExpect(jsonPath("$.criteria[0].source").value("NON_DETERMINISTIC"))
                .andExpect(jsonPath("$.criteria[0].effective_weight").value(30.0))
                .andExpect(jsonPath("$.criteria[0].not_applicable").value(false))
                .andExpect(jsonPath("$.criteria[0].minimum").doesNotExist())
                .andExpect(jsonPath("$.criteria[0].minimum_met").doesNotExist())
                .andExpect(jsonPath("$.criteria[1].criterion_id").value("functional_correctness"))
                .andExpect(jsonPath("$.criteria[1].minimum").value(60.0))
                .andExpect(jsonPath("$.criteria[1].minimum_met").value(true))
                .andExpect(jsonPath("$.criteria[1].feedback").value("7 de 14 casos fallan."))
                .andExpect(jsonPath("$.max_experience").value(100))
                .andExpect(jsonPath("$.approval_threshold").value(60))
                .andExpect(jsonPath("$.max_score").value(100))
                .andExpect(jsonPath("$.threshold_inclusive").value(false))
                .andExpect(jsonPath("$.required_minimums_met").value(true));
    }

    @Test
    void studentSeesTheWorkspaceRefusalOfAnAttemptThatNeverStarted() throws Exception {
        when(attemptQueryService.getResult(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(STUDENT_ID), any(), eq(true), eq(false), eq(false)))
                .thenReturn(pendingResponse("PRACTICAL_BUG_FIX_BASELINE_NOT_READY", 409));

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace_preparation_error").value("PRACTICAL_BUG_FIX_BASELINE_NOT_READY"))
                .andExpect(jsonPath("$.workspace_preparation_http_status").value(409));
    }

    @Test
    void workspaceRefusalFieldsAreOmittedWhenThereIsNoFailure() throws Exception {
        when(attemptQueryService.getResult(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(STUDENT_ID), any(), eq(true), eq(false), eq(false)))
                .thenReturn(pendingResponse());

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspace_preparation_error").doesNotExist())
                .andExpect(jsonPath("$.workspace_preparation_http_status").doesNotExist());
    }

    @Test
    void professorCanQueryAttempt() throws Exception {
        UUID professorId = UUID.randomUUID();
        when(attemptQueryService.getResult(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(professorId), any(), eq(false), eq(true), eq(false)))
                .thenReturn(pendingResponse());

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, professorId.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk());
    }

    @Test
    void adminCanQueryAttempt() throws Exception {
        UUID adminId = UUID.randomUUID();
        when(attemptQueryService.getResult(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(adminId), any(), eq(false), eq(false), eq(false)))
                .thenReturn(pendingResponse());

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, adminId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk());
    }

    @Test
    void serviceCanQueryTheoreticalAttempt() throws Exception {
        when(attemptQueryService.getResult(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(null), any(), eq(false), eq(false), eq(true)))
                .thenReturn(pendingResponse());

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "challenges-theoretical-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,theoretical-challenge.correction.request")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.correction_deadline").value("2026-10-13T10:45:00Z"));
    }

    @Test
    void serviceWithDedicatedScopeCanQueryTheoreticalAttempt() throws Exception {
        when(attemptQueryService.getResult(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(null), any(), eq(false), eq(false), eq(true)))
                .thenReturn(pendingResponse());

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "any-remote-caller")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,theoretical-challenge.correction.request")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()));
    }

    @Test
    void unrelatedServiceIsRejectedWithForbidden() throws Exception {
        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "unrelated-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({"ON_PASS,true", "AFTER_NODE_CLOSE,false", "NEVER,false"})
    void scopedServiceReceivesOnlyTheStudentCorrectionReleaseDecision(
            CorrectionRelease release, boolean visible) throws Exception {
        when(attemptQueryService.getStudentCorrectionRelease(
                CHALLENGE_ID, ATTEMPT_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(new StudentCorrectionReleaseResponse(ATTEMPT_ID, CHALLENGE_ID, release, visible));

        mockMvc.perform(get(attemptUrl() + STUDENT_REVIEW_VERDICT)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, THEORETICAL_SERVICE)
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS," + REVIEW_SCOPE)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"attempt_id":"%s","challenge_id":"%s","correction_release":"%s","correction_visible":%s}
                        """.formatted(ATTEMPT_ID, CHALLENGE_ID, release, visible), JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"MS,theoretical-challenge.correction.request", REVIEW_SCOPE})
    void studentReviewRequiresBothServiceRoleAndDedicatedScope(String authorities) throws Exception {
        mockMvc.perform(get(attemptUrl() + STUDENT_REVIEW_VERDICT)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, THEORETICAL_SERVICE)
                        .header(IdentityHeaders.SERVICE_SCOPES, authorities)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @Test
    void personCannotQueryStudentReviewVerdict() throws Exception {
        mockMvc.perform(get(attemptUrl() + STUDENT_REVIEW_VERDICT)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentReviewScopeDoesNotAuthorizeTheUnmaskedAttemptResult() throws Exception {
        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "any-remote-caller")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS," + REVIEW_SCOPE)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsNotFoundWhenAttemptDoesNotExist() throws Exception {
        when(attemptQueryService.getResult(any(), any(), any(), any(), anyBoolean(), anyBoolean(), anyBoolean()))
                .thenThrow(new AttemptNotFoundException(ATTEMPT_ID));

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsForbiddenWhenStudentQueriesAnotherStudentsAttempt() throws Exception {
        when(attemptQueryService.getResult(any(), any(), any(), any(), anyBoolean(), anyBoolean(), anyBoolean()))
                .thenThrow(new AttemptOwnershipException());

        mockMvc.perform(get(attemptUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsUnauthenticatedRequest() throws Exception {
        mockMvc.perform(get(attemptUrl()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsBadRequestForInvalidAttemptIdFormat() throws Exception {
        String invalidUrl = privatePath + "/challenges/" + CHALLENGE_ID + "/intentos/not-a-uuid";
        mockMvc.perform(get(invalidUrl)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isBadRequest());
    }

    private String attemptUrl() {
        return privatePath + "/challenges/" + CHALLENGE_ID + "/intentos/" + ATTEMPT_ID;
    }

    private AttemptResultResponse pendingResponse() {
        return pendingResponse(null, null);
    }

    private AttemptResultResponse pendingResponse(String workspaceError, Integer workspaceHttpStatus) {
        return new AttemptResultResponse(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID,
                1, ChallengeCategory.NORMAL, AttemptStatus.SUBMITTED,
                LocalDateTime.now().minusMinutes(30), LocalDateTime.now().minusMinutes(5),
                null, null, null, null, null, null,
                null, null, null, null, null, null,
                Instant.parse("2026-10-13T10:45:00Z"), null, null, null, null, List.of(), null, null, List.of(),
                List.of(), null, null, false, null, null, null, workspaceError, workspaceHttpStatus);
    }

    private AttemptResultResponse resultWithBreakdown() {
        return new AttemptResultResponse(
                ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID,
                1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED,
                LocalDateTime.now().minusMinutes(30), LocalDateTime.now().minusMinutes(5),
                LocalDateTime.now().minusMinutes(2), 600L, new BigDecimal("82.50"),
                AcademicResultStatus.PASSED,
                null, null,
                Integer.valueOf(100), Integer.valueOf(60), Integer.valueOf(100), Boolean.FALSE, Boolean.TRUE,
                null, null, null, null, null,
                null,
                List.of(new AttemptCriterionResponse("code_quality", "Calidad",
                                "Calidad del codigo entregado.", CriterionSource.NON_DETERMINISTIC,
                                new BigDecimal("30.00"), new BigDecimal("30.00"), false,
                                null, null, new BigDecimal("65"), new BigDecimal("19.50"), null, null, null),
                        new AttemptCriterionResponse("functional_correctness", "Funciona",
                                "Pruebas automaticas de tu codigo.", CriterionSource.DETERMINISTIC,
                                new BigDecimal("70.00"), new BigDecimal("70.00"), false,
                                new BigDecimal("60"), Boolean.TRUE, new BigDecimal("90"),
                                new BigDecimal("63.00"), "7 de 14 casos fallan.", null, null)), null, null, List.of(), List.of(),
                        null, null, false, null, null, null, null, null);
    }
}
