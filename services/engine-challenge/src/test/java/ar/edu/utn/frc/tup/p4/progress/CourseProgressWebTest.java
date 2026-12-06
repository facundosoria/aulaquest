package ar.edu.utn.frc.tup.p4.progress;

import ar.edu.utn.frc.tup.p4.progress.model.CourseChallengeAttemptFilter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.progress.controller.ProgressController;
import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptFilter;
import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptOrder;
import ar.edu.utn.frc.tup.p4.progress.service.CourseAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.OwnAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressQueries;
import ar.edu.utn.frc.tup.p4.progress.service.StudentDeadlineQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseProgressPageResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Page bounds and role authorization of the progress and history endpoints. */
@SpringBootTest(classes = {ProgressWebFixture.class, ProgressController.class})
@AutoConfigureMockMvc
class CourseProgressWebTest {
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final String PATH = "/api/engine-challenge/courses/" + COURSE_ID + "/progress";
    private static final String QUEUE_PATH = "/api/engine-challenge/courses/" + COURSE_ID + "/attempts";
    private static final String VALIDATION_FAILED = "https://tpi.utn.frc/errors/validation-failed";

    @Autowired private MockMvc mvc;
    @MockitoBean private ProgressQueries progressQueries;
    @MockitoBean private CourseAttemptQueries courseQueries;
    @MockitoBean private OwnAttemptQueries ownQueries;
    @MockitoBean private StudentDeadlineQueries deadlineQueries;

    @Test
    void keepsTheDefaultPageOfTen() throws Exception {
        stubEmptyPage();

        mvc.perform(studentRequest(PATH)).andExpect(status().isOk());

        assertThat(requestedPage().getPageNumber()).isZero();
        assertThat(requestedPage().getPageSize()).isEqualTo(10);
    }

    @Test
    void acceptsTheLargestAllowedPage() throws Exception {
        stubEmptyPage();

        mvc.perform(studentRequest(PATH).param("page", "2").param("size", "48"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()));

        assertThat(requestedPage().getPageNumber()).isEqualTo(2);
        assertThat(requestedPage().getPageSize()).isEqualTo(48);
    }

    @Test
    void rejectsPageSizesOutsideTheBoundsBeforeReadingAnything() throws Exception {
        for (String size : List.of("0", "49", "1000")) {
            mvc.perform(studentRequest(PATH).param("size", size))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
        }
        mvc.perform(studentRequest(PATH).param("page", "-1"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));

        verifyNoInteractions(progressQueries);
    }

    @Test
    @DisplayName("Course manager (GESTOR) can read course progress")
    void courseManagerCanReadCourseProgress() throws Exception {
        UUID gestorId = UUID.randomUUID();
        when(progressQueries.getCourseProgress(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(),
                eq(COURSE_ID), eq(STUDENT_ID), any(Pageable.class)))
                .thenReturn(new CourseProgressPageResponse(COURSE_ID, STUDENT_ID, List.of(), 0, 10, 0, 0));

        mvc.perform(userRequest(PATH, gestorId, "GESTOR").param("studentId", STUDENT_ID.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Course manager (GESTOR) can read course progress naming the student as alumnoId")
    void courseManagerCanReadCourseProgressWithSpanishStudentParameter() throws Exception {
        UUID gestorId = UUID.randomUUID();
        when(progressQueries.getCourseProgress(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(),
                eq(COURSE_ID), eq(STUDENT_ID), any(Pageable.class)))
                .thenReturn(new CourseProgressPageResponse(COURSE_ID, STUDENT_ID, List.of(), 0, 10, 0, 0));

        mvc.perform(userRequest(PATH, gestorId, "GESTOR")
                .param("alumnoId", STUDENT_ID.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Course manager (GESTOR) can read challenge attempt history")
    void courseManagerCanReadChallengeAttemptHistory() throws Exception {
        UUID gestorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        when(progressQueries.getChallengeAttemptHistory(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(),
                eq(challengeId), eq(COURSE_ID), eq(STUDENT_ID)))
                .thenReturn(List.of());

        mvc.perform(userRequest("/api/engine-challenge/challenges/" + challengeId + "/attempts", gestorId, "GESTOR")
                .param("courseId", COURSE_ID.toString())
                .param("studentId", STUDENT_ID.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Course manager (GESTOR) can read challenge attempt history with Spanish query parameters")
    void courseManagerCanReadChallengeAttemptHistoryWithSpanishParameters() throws Exception {
        UUID gestorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        when(progressQueries.getChallengeAttemptHistory(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(),
                eq(challengeId), eq(COURSE_ID), eq(STUDENT_ID)))
                .thenReturn(List.of());

        mvc.perform(userRequest("/api/engine-challenge/challenges/" + challengeId + "/attempts", gestorId, "GESTOR")
                .param("cursoId", COURSE_ID.toString())
                .param("alumnoId", STUDENT_ID.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Course manager (GESTOR) can read course challenge attempts")
    void courseManagerCanReadCourseChallengeAttempts() throws Exception {
        UUID gestorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        when(courseQueries.getCourseChallengeAttempts(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(),
                eq(COURSE_ID), eq(challengeId), eq(CourseChallengeAttemptFilter.NONE), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE))))
                .thenReturn(new PageImpl<>(List.of()));

        mvc.perform(userRequest("/api/engine-challenge/courses/" + COURSE_ID + "/challenges/" + challengeId + "/attempts",
                gestorId, "GESTOR"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Course challenge attempts accept a student_ids filter")
    void challengeAttemptsAcceptStudentIds() throws Exception {
        UUID gestorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        when(courseQueries.getCourseChallengeAttempts(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(),
                eq(COURSE_ID), eq(challengeId),
                eq(new CourseChallengeAttemptFilter(null, java.util.Set.of(STUDENT_ID))),
                eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE))))
                .thenReturn(new PageImpl<>(List.of()));

        mvc.perform(userRequest("/api/engine-challenge/courses/" + COURSE_ID + "/challenges/" + challengeId + "/attempts",
                gestorId, "GESTOR").param("student_ids", STUDENT_ID.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Course challenge attempts reject more than 100 student ids")
    void challengeAttemptsRejectMoreThan100StudentIds() throws Exception {
        String ids = java.util.stream.Stream.generate(UUID::randomUUID).limit(101).map(UUID::toString)
                .collect(java.util.stream.Collectors.joining(","));

        mvc.perform(userRequest("/api/engine-challenge/courses/" + COURSE_ID + "/challenges/" + UUID.randomUUID() + "/attempts",
                UUID.randomUUID(), "GESTOR").param("student_ids", ids))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(courseQueries);
    }

    @Test
    @DisplayName("Multi-role user with GESTOR role retains course manager access")
    void multiRoleUserWithGestorRoleRetainsManagerAccess() throws Exception {
        UUID gestorId = UUID.randomUUID();
        when(progressQueries.getCourseProgress(eq(gestorId), any(), any(), eq(COURSE_ID), eq(STUDENT_ID), any(Pageable.class)))
                .thenReturn(new CourseProgressPageResponse(COURSE_ID, STUDENT_ID, List.of(), 0, 10, 0, 0));

        mvc.perform(userRequest(PATH, gestorId, "GESTOR,STUDENT").param("studentId", STUDENT_ID.toString()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Course manager can filter course attempts by status")
    void courseManagerCanFilterCourseAttemptsByStatus() throws Exception {
        UUID gestorId = UUID.randomUUID();
        when(courseQueries.getCourseAttempts(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(),
                eq(COURSE_ID), eq(List.of(AttemptStatus.COMPLETED, AttemptStatus.SUBMITTED)), eq(CourseAttemptFilter.NONE), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE))))
                .thenReturn(new PageImpl<>(List.of()));

        mvc.perform(userRequest("/api/engine-challenge/courses/" + COURSE_ID + "/attempts", gestorId, "GESTOR")
                .param("status", "COMPLETED,SUBMITTED"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("The queue without the new params is called with the same arguments as before")
    void queueWithoutNewParamsIsUnchanged() throws Exception {
        UUID gestorId = UUID.randomUUID();
        when(courseQueries.getCourseAttempts(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(), eq(COURSE_ID),
                eq(null), eq(CourseAttemptFilter.NONE), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE))))
                .thenReturn(new PageImpl<>(List.of()));

        mvc.perform(userRequest(QUEUE_PATH, gestorId, "GESTOR")).andExpect(status().isOk());

        verify(courseQueries).getCourseAttempts(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(), eq(COURSE_ID),
                eq(null), eq(CourseAttemptFilter.NONE), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)));
    }

    @Test
    @DisplayName("The queue accepts submitted_at_desc and the id filters")
    void acceptsSubmittedAtDesc() throws Exception {
        UUID gestorId = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(courseQueries.getCourseAttempts(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(), eq(COURSE_ID),
                eq(null), eq(new CourseAttemptFilter(java.util.Set.of(challenge), java.util.Set.of(student), true)),
                eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE, CourseAttemptOrder.SUBMITTED_AT_DESC.sort()))))
                .thenReturn(new PageImpl<>(List.of()));

        mvc.perform(userRequest(QUEUE_PATH, gestorId, "GESTOR")
                .param("sort", "submitted_at_desc").param("challenge_ids", challenge.toString())
                .param("student_ids", student.toString()).param("match", "any"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Latest attempts per student return the total of students in the header")
    void listStudentLatestAttemptsReturnsTotalHeader() throws Exception {
        UUID gestorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        var row = new ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentLatestAttemptResponse(student, 2, null);
        when(courseQueries.getStudentLatestAttempts(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(), eq(COURSE_ID),
                eq(challengeId), any(), eq(PageRequest.of(0, 1))))
                .thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 1), 7));

        mvc.perform(userRequest(trackingPath(challengeId, "students/latest-attempts"), gestorId, "GESTOR")
                .param("page", "0").param("size", "1").param("sort", "score_desc")
                .param("status", "COMPLETED,STARTED").param("student_ids", student.toString()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("X-Total-Count", "7"))
                .andExpect(jsonPath("$[0].student_id").value(student.toString()))
                .andExpect(jsonPath("$[0].attempt_count").value(2));
    }

    @Test
    @DisplayName("Latest attempts per student reject an unknown sort and an oversized page")
    void rejectsUnknownSort() throws Exception {
        UUID challengeId = UUID.randomUUID();

        mvc.perform(userRequest(trackingPath(challengeId, "students/latest-attempts"), UUID.randomUUID(), "GESTOR")
                .param("sort", "name"))
                .andExpect(status().isBadRequest());
        mvc.perform(userRequest(trackingPath(challengeId, "students/latest-attempts"), UUID.randomUUID(), "GESTOR")
                .param("size", "101"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(courseQueries);
    }

    @Test
    @DisplayName("A student cannot read the latest attempts of the course")
    void studentIsForbidden() throws Exception {
        mvc.perform(studentRequest(trackingPath(UUID.randomUUID(), "students/latest-attempts")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(courseQueries);
    }

    @Test
    @DisplayName("The tracking summary has the snake_case shape")
    void trackingSummaryShape() throws Exception {
        UUID gestorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        when(courseQueries.getChallengeTrackingSummary(eq(gestorId), eq(List.of("ROLE_GESTOR")), any(), eq(COURSE_ID),
                eq(challengeId)))
                .thenReturn(new ar.edu.utn.frc.tup.p4.shared.api.attempts.ChallengeTrackingSummaryResponse(7, 3, 2, 2));

        mvc.perform(userRequest(trackingPath(challengeId, "attempts/summary"), gestorId, "GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students_with_attempts").value(7))
                .andExpect(jsonPath("$.solving").value(3))
                .andExpect(jsonPath("$.pending").value(2))
                .andExpect(jsonPath("$.finished").value(2));
    }

    @Test
    @DisplayName("A student cannot read the tracking summary")
    void summaryStudentIsForbidden() throws Exception {
        mvc.perform(studentRequest(trackingPath(UUID.randomUUID(), "attempts/summary")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(courseQueries);
    }

    private static String trackingPath(UUID challengeId, String suffix) {
        return "/api/engine-challenge/courses/" + COURSE_ID + "/challenges/" + challengeId + "/" + suffix;
    }

    @Test
    @DisplayName("The queue rejects an unknown match value")
    void rejectsUnknownMatch() throws Exception {
        mvc.perform(userRequest(QUEUE_PATH, UUID.randomUUID(), "GESTOR").param("match", "some"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(courseQueries);
    }

    @Test
    @DisplayName("The queue rejects more than 100 student ids")
    void rejectsMoreThan100StudentIds() throws Exception {
        String ids = java.util.stream.Stream.generate(UUID::randomUUID).limit(101).map(UUID::toString)
                .collect(java.util.stream.Collectors.joining(","));

        mvc.perform(userRequest(QUEUE_PATH, UUID.randomUUID(), "GESTOR").param("student_ids", ids))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(courseQueries);
    }

    private void stubEmptyPage() {
        when(progressQueries.getCourseProgress(eq(STUDENT_ID), eq(List.of("ROLE_STUDENT")),
                any(), eq(COURSE_ID), eq(null), any(Pageable.class)))
                .thenReturn(new CourseProgressPageResponse(COURSE_ID, STUDENT_ID, List.of(), 0, 10, 0, 0));
    }

    private Pageable requestedPage() {
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(progressQueries).getCourseProgress(eq(STUDENT_ID), eq(List.of("ROLE_STUDENT")),
                any(), eq(COURSE_ID), eq(null), page.capture());
        return page.getValue();
    }

    private MockHttpServletRequestBuilder studentRequest(String path) {
        return userRequest(path, STUDENT_ID, "STUDENT");
    }

    private MockHttpServletRequestBuilder userRequest(String path, UUID userId, String role) {
        return get(path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }
}
