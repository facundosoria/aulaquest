package ar.edu.utn.frc.tup.p4.progress;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.progress.controller.ProgressController;
import ar.edu.utn.frc.tup.p4.progress.service.CourseAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.OwnAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressQueries;
import ar.edu.utn.frc.tup.p4.progress.service.StudentDeadlineQueries;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentAttemptPageResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Own-history HTTP authorization, pagination bounds, and wire naming. */
@SpringBootTest(classes = {ProgressWebFixture.class, ProgressController.class})
@AutoConfigureMockMvc
class OwnAttemptsWebTest {
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final String PATH = "/api/engine-challenge/attempts/me";

    @Autowired private MockMvc mvc;
    @MockitoBean private ProgressQueries progressQueries;
    @MockitoBean private CourseAttemptQueries courseQueries;
    @MockitoBean private OwnAttemptQueries queries;
    @MockitoBean private StudentDeadlineQueries deadlineQueries;

    @Test
    void ownHistoryIgnoresStudentQueryParametersAndUsesSnakeCase() throws Exception {
        when(queries.getOwnAttempts(eq(STUDENT_ID), eq(List.of("ROLE_STUDENT")),
                any(), eq(null), eq(null), eq(""), any(Pageable.class)))
                .thenReturn(new StudentAttemptPageResponse(List.of(), 0, 12, 25, 3));
        mvc.perform(studentRequest().param("studentId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(25))
                .andExpect(jsonPath("$.total_pages").value(3))
                .andExpect(jsonPath("$.totalElements").doesNotExist());
    }

    @Test
    void rejectsAnonymousAndNonStudentRequests() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentIdentityComesExclusivelyFromTheToken() throws Exception {
        when(queries.getOwnAttempts(eq(STUDENT_ID), any(), any(), eq(null), eq(null), eq(""), any(Pageable.class)))
                .thenReturn(new StudentAttemptPageResponse(List.of(), 0, 12, 0, 0));
        mvc.perform(studentRequest().param("student_id", UUID.randomUUID().toString()))
                .andExpect(status().isOk());
    }

    private static MockHttpServletRequestBuilder studentRequest() {
        return get(PATH)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }
}
