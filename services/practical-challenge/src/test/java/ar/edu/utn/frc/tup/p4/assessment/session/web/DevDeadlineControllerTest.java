package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptCloseAdapter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.MockAttemptDeadlineAdapter;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = DevDeadlineController.class, properties = "app.assessment.mock.enabled=true")
@ActiveProfiles("dev")
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        AuthzConfiguration.class})
class DevDeadlineControllerTest {

    private static final String OWNER = "10000000-0000-4000-8000-000000000001";

    private static final String OTHER_STUDENT = "10000000-0000-4000-8000-000000000002";

    private static final String PROFESSOR = "20000000-0000-4000-8000-000000000001";

    private static final String URL = "/api/practical-challenge/assessment/dev/attempts/attempt-1/deadline";

    private static final String BODY = "{\"deadline\":\"2026-10-03T10:00:00Z\"}";

    private static final String ERROR_PREFIX = "https://tpi.utn.frc/errors/";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MockAttemptDeadlineAdapter deadlines;

    @MockitoBean
    private MockAttemptCloseAdapter closes;

    @MockitoBean
    private AttemptJpaRepository attempts;

    /**
     * Boot 4's web slice has no security wiring: this brings it in so the
     * gateway filter and the method security run for real.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private static HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private void attemptOf(String studentId) {
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(AttemptEntity.builder().id("attempt-1")
                .studentId(studentId).creationDatetime(Instant.parse("2026-10-03T09:00:00Z")).build()));
    }

    @Test
    void theOwnerMovesTheMockedDeadlineOfTheirAttempt() throws Exception {
        attemptOf(OWNER);

        mockMvc.perform(put(URL).headers(user(OWNER, "STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deadline").value("2026-10-03T10:00:00Z"));

        verify(deadlines).override("attempt-1", Instant.parse("2026-10-03T10:00:00Z"));
    }

    @Test
    void anotherStudentCannotMoveTheDeadlineOfSomeoneElsesAttempt() throws Exception {
        attemptOf(OTHER_STUDENT);

        mockMvc.perform(put(URL).headers(user(OWNER, "STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "access-denied"));

        verifyNoInteractions(deadlines);
    }

    @Test
    void anUnknownAttemptIsNotFoundInsteadOfASilentNoOp() throws Exception {
        when(attempts.findById("attempt-1")).thenReturn(Optional.empty());

        mockMvc.perform(put(URL).headers(user(OWNER, "STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "attempt-not-found"));

        verifyNoInteractions(deadlines);
    }

    @Test
    void aCallerThatIsNotAStudentIsRefused() throws Exception {
        mockMvc.perform(put(URL).headers(user(PROFESSOR, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden());

        verifyNoInteractions(deadlines, attempts);
    }

    @Test
    void rejectsARequestWithoutDeadline() throws Exception {
        attemptOf(OWNER);

        mockMvc.perform(put(URL).headers(user(OWNER, "STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "validation-error"));

        verifyNoInteractions(deadlines);
    }

    @Test
    void rejectsAnAnonymousCaller() throws Exception {
        mockMvc.perform(put(URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(deadlines, attempts);
    }

    private static final String CLOSE_URL = "/api/practical-challenge/assessment/dev/attempts/attempt-1/close";

    @Test
    void theOwnerRecordsASubmitOfTheirAttempt() throws Exception {
        attemptOf(OWNER);

        mockMvc.perform(post(CLOSE_URL).headers(user(OWNER, "STUDENT"))).andExpect(status().isNoContent());

        verify(closes).recordSubmitNow("attempt-1");
    }

    @Test
    void anotherStudentCannotCloseSomeoneElsesAttempt() throws Exception {
        attemptOf(OTHER_STUDENT);

        mockMvc.perform(post(CLOSE_URL).headers(user(OWNER, "STUDENT"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "access-denied"));

        verifyNoInteractions(closes);
    }

    @Test
    void anUnknownAttemptCannotBeClosed() throws Exception {
        when(attempts.findById("attempt-1")).thenReturn(Optional.empty());

        mockMvc.perform(post(CLOSE_URL).headers(user(OWNER, "STUDENT"))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERROR_PREFIX + "attempt-not-found"));

        verifyNoInteractions(closes);
    }

    @Test
    void onlyAStudentMayRecordASubmit() throws Exception {
        mockMvc.perform(post(CLOSE_URL).headers(user(PROFESSOR, "PROFESSOR"))).andExpect(status().isForbidden());
        mockMvc.perform(post(CLOSE_URL)).andExpect(status().isUnauthorized());

        verifyNoInteractions(closes, attempts);
    }
}
