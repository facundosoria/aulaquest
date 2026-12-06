package ar.edu.utn.frc.tup.p4.progress;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.progress.controller.ProgressController;
import ar.edu.utn.frc.tup.p4.progress.service.CourseAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.OwnAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressQueries;
import ar.edu.utn.frc.tup.p4.progress.service.StudentDeadlineQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentDeadlineItemResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentDeadlinesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(classes = {ProgressWebFixture.class, ProgressController.class})
@AutoConfigureMockMvc
class StudentDeadlinesWebTest {
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final String PATH = "/api/engine-challenge/students/me/deadlines";
    private static final String VALIDATION_FAILED = "https://tpi.utn.frc/errors/validation-failed";

    @Autowired private MockMvc mvc;
    @MockitoBean private ProgressQueries progressQueries;
    @MockitoBean private CourseAttemptQueries courseQueries;
    @MockitoBean private OwnAttemptQueries ownQueries;
    @MockitoBean private StudentDeadlineQueries deadlineQueries;

    @Test
    @DisplayName("Returns 200 with snake_case contract mapping")
    void returnsOkWithSnakeCaseProperties() throws Exception {
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        Instant dueAt = Instant.parse("2026-11-15T23:59:00Z");
        Instant generatedAt = Instant.parse("2026-11-01T21:00:00Z");

        StudentDeadlineItemResponse item = new StudentDeadlineItemResponse(
                challengeId, courseId, "Challenge Title", ChallengeType.PRACTICAL,
                dueAt, ChallengeProgressStatus.IN_PROGRESS, 2);

        when(deadlineQueries.getOwnDeadlines(
                eq(STUDENT_ID), any(), eq(TestOrganizations.TEST_ORGANIZATION), eq(List.of(challengeId)), eq(courseId)))
                .thenReturn(new StudentDeadlinesResponse(List.of(item), generatedAt));

        mvc.perform(studentRequest()
                        .param("challenge_ids", challengeId.toString())
                        .param("course_id", courseId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.content[0].course_id").value(courseId.toString()))
                .andExpect(jsonPath("$.content[0].title").value("Challenge Title"))
                .andExpect(jsonPath("$.content[0].content_type").value("PRACTICAL"))
                .andExpect(jsonPath("$.content[0].due_at").value("2026-11-15T23:59:00Z"))
                .andExpect(jsonPath("$.content[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.content[0].attempts_left").value(2))
                .andExpect(jsonPath("$.generated_at").value("2026-11-01T21:00:00Z"))
                .andExpect(jsonPath("$.content[0].challengeId").doesNotExist())
                .andExpect(jsonPath("$.content[0].courseId").doesNotExist())
                .andExpect(jsonPath("$.content[0].contentType").doesNotExist())
                .andExpect(jsonPath("$.content[0].dueAt").doesNotExist())
                .andExpect(jsonPath("$.content[0].attemptsLeft").doesNotExist())
                .andExpect(jsonPath("$.generatedAt").doesNotExist());

        verify(deadlineQueries).getOwnDeadlines(
                eq(STUDENT_ID), any(), eq(TestOrganizations.TEST_ORGANIZATION), eq(List.of(challengeId)), eq(courseId));
    }

    @Test
    @DisplayName("Rejects anonymous and non-student requests")
    void rejectsAnonymousAndNonStudentRequests() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());

        mvc.perform(get(PATH)
                        .param("challenge_ids", UUID.randomUUID().toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Rejects requests exceeding 200 challenge_ids with 400 Bad Request")
    void rejectsRequestsExceedingMaxChallengeIds() throws Exception {
        List<String> tooManyIds = new ArrayList<>();
        for (int i = 0; i < 201; i++) {
            tooManyIds.add(UUID.randomUUID().toString());
        }

        MockHttpServletRequestBuilder request = studentRequest();
        for (String id : tooManyIds) {
            request.param("challenge_ids", id);
        }

        mvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
    }

    @Test
    @DisplayName("Rejects malformed challenge_id with 400 Bad Request")
    void rejectsMalformedChallengeIdWithBadRequest() throws Exception {
        mvc.perform(studentRequest().param("challenge_ids", "not-a-valid-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Accepts duplicate challenge_ids with 200 OK")
    void acceptsDuplicateChallengeIds() throws Exception {
        UUID challengeId = UUID.randomUUID();
        when(deadlineQueries.getOwnDeadlines(any(), any(), any(), any(), any()))
                .thenReturn(new StudentDeadlinesResponse(List.of(), Instant.now()));

        mvc.perform(studentRequest()
                        .param("challenge_ids", challengeId.toString())
                        .param("challenge_ids", challengeId.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Propagates CourseAccessDeniedException with 403 Forbidden")
    void courseAccessDeniedReturnsForbidden() throws Exception {
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        when(deadlineQueries.getOwnDeadlines(any(), any(), any(), any(), eq(courseId)))
                .thenThrow(new CourseAccessDeniedException("Student is not enrolled in the requested course"));

        mvc.perform(studentRequest()
                        .param("challenge_ids", challengeId.toString())
                        .param("course_id", courseId.toString()))
                .andExpect(status().isForbidden());
    }

    private static MockHttpServletRequestBuilder studentRequest() {
        return get(PATH)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }
}
