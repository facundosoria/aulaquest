package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemKey;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Code;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Problem;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationService;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationService.PinnedVersion;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationService.Preview;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationService.Recalculation;

import org.junit.jupiter.api.Test;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP status codes and the snake_case wire of the bulk grade recalculation, for the teachers of the challenge.
 */
@WebMvcTest(GradingRecalculationController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({GradingRecalculationExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class})
class GradingRecalculationControllerTest {

    private static final String PROFESSOR_ID = "20000000-0000-4000-8000-0000000000b1";
    private static final String OTHER_PROFESSOR_ID = "20000000-0000-4000-8000-0000000000b2";
    private static final String READER_ID = "20000000-0000-4000-8000-0000000000b3";
    private static final String CHALLENGE = "challenge-v";
    private static final String BASE = "/api/practical-challenge/challenges/" + CHALLENGE
            + "/grading-recalculations";
    private static final UUID RECALCULATION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TARGET = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ORIGINAL = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String ATTEMPT = "attempt-1";
    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private static final String RESOLVE = "/api/practical-challenge/grading-recalculations/" + RECALCULATION
            + "/items/" + ATTEMPT + "/resolution";
    private static final String FIND = "/api/practical-challenge/grading-recalculations/" + RECALCULATION;
    private static final String CREATE_BODY = "{\"plan_version_id\":\"" + TARGET + "\",\"reason\":\"new weights\"}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private GradingRecalculationService service;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }


    @Test
    void previewAnswersTheAffectedAttemptsAndTheProblemsWithSnakeCaseKeys() throws Exception {
        var problem = new Problem("c", Code.NEW_ITEM, "requires re-evaluation");
        when(service.preview(eq(CHALLENGE), eq(TARGET), eq(PROFESSOR_ID))).thenReturn(new Preview(CHALLENGE, TARGET,
                2, List.of(new PinnedVersion(ORIGINAL, 2, List.of(problem)))));

        mvc.perform(get(BASE + "/preview?plan_version_id=" + TARGET).headers(identity("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE))
                .andExpect(jsonPath("$.affected_count").value(2))
                .andExpect(jsonPath("$.compatible").value(false))
                .andExpect(jsonPath("$.pinned_versions[0].plan_version_id").value(ORIGINAL.toString()))
                .andExpect(jsonPath("$.pinned_versions[0].attempt_count").value(2))
                .andExpect(jsonPath("$.pinned_versions[0].problems[0].item_id").value("c"))
                .andExpect(jsonPath("$.pinned_versions[0].problems[0].code").value("NEW_ITEM"));
    }

    @Test
    void startingARecalculationAnswersCreatedWithItsOutcomes() throws Exception {
        when(service.recalculate(eq(CHALLENGE), eq(TARGET), eq("new weights"), eq(PROFESSOR_ID)))
                .thenReturn(completed());

        mvc.perform(post(BASE).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(RECALCULATION.toString()))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.affected_count").value(1))
                .andExpect(jsonPath("$.applied_count").value(1))
                .andExpect(jsonPath("$.items[0].attempt_id").value(ATTEMPT))
                .andExpect(jsonPath("$.items[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.items[0].previous_quality").value(70.00))
                .andExpect(jsonPath("$.items[0].new_quality").value(76.00));
    }

    @Test
    void aBlankReasonIsAValidationError() throws Exception {
        mvc.perform(post(BASE).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan_version_id\":\"" + TARGET + "\",\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aRefusedRecalculationAnswersUnprocessableWithItsProblems() throws Exception {
        when(service.recalculate(eq(CHALLENGE), eq(TARGET), eq("new weights"), eq(PROFESSOR_ID)))
                .thenThrow(new GradingRecalculationRejectedException("The plan version cannot recalculate the graded attempts",
                        List.of(new Problem("c", Code.NEW_ITEM, "requires re-evaluation"))));

        mvc.perform(post(BASE).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.params.problems[0].item_id").value("c"))
                .andExpect(jsonPath("$.params.problems[0].code").value("NEW_ITEM"));
    }

    @Test
    void aRecalculationThatDoesNotExistAnswersNotFound() throws Exception {
        when(service.find(eq(RECALCULATION), any())).thenThrow(
                new GradingRecalculationNotFoundException("The grading recalculation does not exist"));

        mvc.perform(get(FIND).headers(identity("PROFESSOR"))).andExpect(status().isNotFound());
    }

    @Test
    void aChallengeTheCallerCannotSeeAnswersNotFoundOnRecalculation() throws Exception {
        when(service.recalculate(eq(CHALLENGE), eq(TARGET), eq("new weights"), eq(OTHER_PROFESSOR_ID)))
                .thenThrow(new PracticalChallengeNotFoundException(CHALLENGE));

        mvc.perform(post(BASE).headers(identity("PROFESSOR", OTHER_PROFESSOR_ID)).contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isNotFound());
    }

    @Test
    void aReadOnlyTeacherOfTheChallengeIsForbiddenToRecalculate() throws Exception {
        when(service.recalculate(eq(CHALLENGE), eq(TARGET), eq("new weights"), eq(READER_ID)))
                .thenThrow(new PracticalChallengeEditForbiddenException(CHALLENGE));

        mvc.perform(post(BASE).headers(identity("PROFESSOR", READER_ID)).contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void theProfessorReadsARecalculation() throws Exception {
        when(service.find(eq(RECALCULATION), any())).thenReturn(completed());
        mvc.perform(get(FIND).headers(identity("PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE));
    }

    @Test
    void resolvingAConflictAnswersTheResolvedOutcome() throws Exception {
        var resolved = item();
        when(service.resolve(RECALCULATION, ATTEMPT, "KEEP_MANUAL", PROFESSOR_ID)).thenReturn(resolved);

        mvc.perform(post(RESOLVE).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":\"KEEP_MANUAL\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT))
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolution").value("KEEP_MANUAL"))
                .andExpect(jsonPath("$.resolved_by").value(PROFESSOR_ID));
        verify(service).resolve(RECALCULATION, ATTEMPT, "KEEP_MANUAL", PROFESSOR_ID);
    }

    @Test
    void aResolutionOutsideTheTwoOptionsIsAValidationError() throws Exception {
        mvc.perform(post(RESOLVE).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":\"MAYBE\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aResolutionOfAnOutcomeThatIsNotAConflictAnswersConflict() throws Exception {
        when(service.resolve(RECALCULATION, ATTEMPT, "TAKE_RECALCULATED", PROFESSOR_ID)).thenThrow(
                new GradingRecalculationConflictException("Only a conflict can be resolved"));

        mvc.perform(post(RESOLVE).headers(identity("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":\"TAKE_RECALCULATED\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void aStudentIsForbidden() throws Exception {
        mvc.perform(get(FIND).headers(identity("STUDENT"))).andExpect(status().isForbidden());
    }

    private HttpHeaders identity(String role) {
        return identity(role, PROFESSOR_ID);
    }

    private HttpHeaders identity(String role, String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, userId);
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.set(IdentityHeaders.USER_ROLES, role);
        return headers;
    }

    private static Recalculation completed() {
        var header = new GradingRecalculationEntity(RECALCULATION, CHALLENGE, TARGET, PROFESSOR_ID, "new weights", 1,
                NOW);
        header.complete(1, 0, 0, 0, NOW);
        var outcome = new GradingRecalculationItemEntity(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT),
                GradingRecalculationItemEntity.APPLIED, null, 1, new BigDecimal("70.00"), new BigDecimal("76.00"));
        return new Recalculation(header, List.of(outcome));
    }

    private static GradingRecalculationItemEntity item() {
        var outcome = new GradingRecalculationItemEntity(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT),
                GradingRecalculationItemEntity.CONFLICT, null, 2, new BigDecimal("75.00"), new BigDecimal("76.00"));
        outcome.resolve("KEEP_MANUAL", PROFESSOR_ID, NOW);
        return outcome;
    }
}
