package ar.edu.utn.frc.tup.p4.challenges;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeCopyController;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyService;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyService.CopyOperationView;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeCopyService.CopyRequestResult;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CopyOperationStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalChallengeCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalContentCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** HTTP statuses of POST /challenges/{id}/copy-to-cohort and the poll of its operation. */
@SpringBootTest(classes = {ChallengeWebFixture.class, ChallengeCopyControllerTest.Slice.class})
@AutoConfigureMockMvc
@DisplayName("ChallengeCopyController HTTP Tests")
class ChallengeCopyControllerTest {

    private static final UUID SOURCE = UUID.fromString("60000000-0000-4000-8000-000000000001");
    private static final UUID DESTINATION = UUID.fromString("60000000-0000-4000-8000-000000000002");
    private static final UUID COHORT = UUID.fromString("60000000-0000-4000-8000-000000000003");
    private static final UUID OPERATION = UUID.fromString("60000000-0000-4000-8000-000000000004");
    private static final UUID PROFESSOR = UUID.fromString("60000000-0000-4000-8000-000000000005");
    private static final String URL = "/api/engine-challenge/challenges/" + SOURCE + "/copy-to-cohort";
    private static final String BODY = "{\"destination_course_cohort_id\":\"" + COHORT + "\"}";

    @Autowired
    private MockMvc http;

    @MockitoBean
    private ChallengeCopyService copies;

    private static CopyOperationView view(CopyOperationStatus status) {
        return new CopyOperationView(OPERATION, DESTINATION, COHORT, SOURCE, 1, status, null);
    }

    private void answers(CopyOperationStatus status, boolean replayed) {
        when(copies.requestCopy(any(CurrentUser.class), eq(SOURCE), eq(COHORT), any()))
                .thenReturn(new CopyRequestResult(view(status), replayed));
    }

    private void fails(RuntimeException failure) {
        when(copies.requestCopy(any(CurrentUser.class), eq(SOURCE), eq(COHORT), any())).thenThrow(failure);
    }

    @Test
    @DisplayName("a new completed copy answers 201 with the operation location")
    void created() throws Exception {
        answers(CopyOperationStatus.COMPLETED, false);
        http.perform(copy("key-00000001", BODY)).andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("a replay answers 200")
    void replayed() throws Exception {
        answers(CopyOperationStatus.COMPLETED, true);
        http.perform(copy("key-00000001", BODY)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("an unknown remote outcome answers 202, and polling shows the operation settle")
    void acceptedThenPoll() throws Exception {
        answers(CopyOperationStatus.PENDING, false);
        http.perform(copy("key-00000001", BODY)).andExpect(status().isAccepted())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        String poll = "/api/engine-challenge/challenges/copy-operations/" + OPERATION;
        when(copies.operation(eq(PROFESSOR), eq(TestOrganizations.TEST_ORGANIZATION), eq(OPERATION)))
                .thenReturn(view(CopyOperationStatus.PENDING), view(CopyOperationStatus.COMPLETED));
        http.perform(user(get(poll))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        http.perform(user(get(poll))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("a missing key or a missing destination answers 400")
    void badRequest() throws Exception {
        fails(ValidationException.required("Copy requests require an idempotency key", "idempotencyKey"));
        http.perform(copy(null, BODY)).andExpect(status().isBadRequest());
        http.perform(copy("key-00000001", "{}")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("refusals and provider failures keep their statuses")
    void failures() throws Exception {
        fails(new ChallengeCopyException("CHALLENGE_COPY_SOURCE_FORBIDDEN", HttpStatus.FORBIDDEN, "no"));
        http.perform(copy("key-00000001", BODY)).andExpect(status().isForbidden());
        fails(new ChallengeNotFoundException(SOURCE));
        http.perform(copy("key-00000001", BODY)).andExpect(status().isNotFound());
        fails(new ChallengeCopyException("CHALLENGE_COPY_KEY_CONFLICT", HttpStatus.CONFLICT, "other copy"));
        http.perform(copy("key-00000001", BODY)).andExpect(status().isConflict());
        fails(new TheoreticalContentCopyException("THEORETICAL_COPY_REJECTED", HttpStatus.BAD_GATEWAY, "refused"));
        http.perform(copy("key-00000001", BODY)).andExpect(status().isBadGateway());
        fails(new PracticalChallengeCopyException("PRACTICAL_COPY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "down"));
        http.perform(copy("key-00000001", BODY)).andExpect(status().isServiceUnavailable());
    }

    private MockHttpServletRequestBuilder copy(String key, String body) {
        MockHttpServletRequestBuilder request = post(URL).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return user(request);
    }

    private MockHttpServletRequestBuilder user(MockHttpServletRequestBuilder request) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, PROFESSOR)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ChallengeWebFixture.class, ChallengeCopyController.class})
    static class Slice {
    }
}
