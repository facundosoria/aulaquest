package ar.edu.utn.frc.tup.p4.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.progress.controller.CourseGradeScopeController;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.service.CourseGradeQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeMatrixResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Route, role, body and bound coverage of the course grade reads that take their scope in the body. */
@SpringBootTest(classes = {ProgressWebFixture.class, CourseGradeScopeController.class})
@AutoConfigureMockMvc
class CourseGradeScopeWebTest {
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID CALLER_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final String COURSE = "/api/engine-challenge/courses/" + COURSE_ID;
    private static final String GRADES = COURSE + "/grades";
    private static final String MATRIX = GRADES + "/matrix";
    private static final String STUDENT_GRADE = COURSE + "/students/" + STUDENT_ID + "/grade";
    private static final String OWN_GRADE = COURSE + "/students/me/grade";
    private static final String VALIDATION_FAILED = "https://tpi.utn.frc/errors/validation-failed";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 27, 12, 0);
    private static final String ROADMAP_SERVICE = "roadmap-service";
    private static final String GRADES_SCOPE = CourseGradeScopeController.GRADES_ROSTER_SCOPE;

    @Autowired private MockMvc mvc;
    @MockitoBean private CourseGradeQueries courseGradeQueries;

    @Test
    @DisplayName("The matrix accepts 37 challenges in the body, the case that broke the URL")
    void matrixAcceptsTheScopeThatBrokeTheUrl() throws Exception {
        List<UUID> challenges = identifiers(37);
        List<UUID> mandatory = challenges.subList(0, 20);
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(professor(MATRIX).content(body(null, challenges, mandatory, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.rule").value("AVERAGE_MANDATORY"))
                .andExpect(jsonPath("$.challenges[0].title").value("TP 2"))
                .andExpect(jsonPath("$.courseId").doesNotExist());

        CourseGradeFilters filters = matrixFilters();
        assertThat(filters.challengeIds()).containsExactlyElementsOf(challenges);
        assertThat(filters.mandatoryChallengeIds()).containsExactlyElementsOf(mandatory);
        assertThat(filters.studentIds()).isEmpty();
    }

    @Test
    @DisplayName("The matrix accepts the widest scope the query form allows, far beyond any URL limit")
    void matrixAcceptsTheWidestAllowedScope() throws Exception {
        List<UUID> students = identifiers(200);
        List<UUID> challenges = identifiers(200);
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(professor(MATRIX).content(body(students, challenges, challenges, null, null)))
                .andExpect(status().isOk());

        CourseGradeFilters filters = matrixFilters();
        assertThat(filters.studentIds()).hasSize(200);
        assertThat(filters.challengeIds()).hasSize(200);
    }

    @Test
    @DisplayName("The matrix forwards the rule and the threshold of the body")
    void matrixForwardsRuleAndThreshold() throws Exception {
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(professor(MATRIX).content(body(null, null, null, "AVERAGE_ALL", 70)))
                .andExpect(status().isOk());

        CourseGradeFilters filters = matrixFilters();
        assertThat(filters.rule()).isEqualTo(CourseGradeRule.AVERAGE_ALL);
        assertThat(filters.approvalThreshold()).isEqualTo(70);
    }

    @Test
    @DisplayName("A matrix request without body answers like the GET without filters")
    void matrixWithoutBodyUsesNoScope() throws Exception {
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(userRequest(MATRIX, "PROFESSOR")).andExpect(status().isOk());

        assertThat(matrixFilters()).isEqualTo(CourseGradeFilters.empty());
    }

    @Test
    @DisplayName("An empty JSON object is the same as no scope")
    void emptyObjectIsNoScope() throws Exception {
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(professor(MATRIX).content("{}")).andExpect(status().isOk());

        assertThat(matrixFilters()).isEqualTo(CourseGradeFilters.empty());
    }

    @Test
    @DisplayName("Repeated identifiers in the body are sent once")
    void repeatedIdentifiersAreDropped() throws Exception {
        UUID challenge = UUID.randomUUID();
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(professor(MATRIX).content(body(null, List.of(challenge, challenge, challenge), null, null, null)))
                .andExpect(status().isOk());

        assertThat(matrixFilters().challengeIds()).containsExactly(challenge);
    }

    @Test
    @DisplayName("camelCase keys are not part of the wire contract and are ignored")
    void camelCaseKeysAreNotRead() throws Exception {
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(professor(MATRIX).content("{\"challengeIds\":[\"" + UUID.randomUUID() + "\"]}"))
                .andExpect(status().isOk());

        assertThat(matrixFilters().challengeIds()).isEmpty();
    }

    @Test
    @DisplayName("A professor reads the commission grades with the roster of the body")
    void professorReadsCommissionGrades() throws Exception {
        List<UUID> students = identifiers(3);
        when(courseGradeQueries.getCourseGrades(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(grades());

        mvc.perform(professor(GRADES).content(body(students, identifiers(2), null, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.content[0].student_id").value(STUDENT_ID.toString()));

        ArgumentCaptor<CourseGradeFilters> filters = ArgumentCaptor.forClass(CourseGradeFilters.class);
        verify(courseGradeQueries).getCourseGrades(eq(CALLER_ID), eq(List.of("ROLE_PROFESSOR")),
                eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID),
                filters.capture());
        assertThat(filters.getValue().studentIds()).containsExactlyElementsOf(students);
        assertThat(filters.getValue().challengeIds()).hasSize(2);
    }

    @Test
    @DisplayName("A course manager reads the matrix like a professor")
    void courseManagerReadsTheMatrix() throws Exception {
        when(courseGradeQueries.getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(matrix());

        mvc.perform(asRole(MATRIX, "GESTOR").content("{}")).andExpect(status().isOk());

        verify(courseGradeQueries).getCourseGradeMatrix(eq(CALLER_ID), eq(List.of("ROLE_GESTOR")),
                eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID),
                any());
    }

    @Test
    @DisplayName("An admin reads the commission grades")
    void adminReadsCommissionGrades() throws Exception {
        when(courseGradeQueries.getCourseGrades(any(), any(), any(), eq(COURSE_ID), any())).thenReturn(grades());

        mvc.perform(asRole(GRADES, "ADMIN").content("{}")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A student cannot read the commission grades nor the matrix")
    void studentCannotReadCohortViews() throws Exception {
        mvc.perform(asRole(GRADES, "STUDENT").content("{}")).andExpect(status().isForbidden());
        mvc.perform(asRole(MATRIX, "STUDENT").content("{}")).andExpect(status().isForbidden());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("A service with grades.roster.read reads the commission grades of its organization")
    void serviceWithTheScopeReadsCommissionGrades() throws Exception {
        List<UUID> challenges = identifiers(37);
        List<UUID> mandatory = challenges.subList(0, 12);
        when(courseGradeQueries.getCourseGradesForService(any(), eq(COURSE_ID), any())).thenReturn(grades());

        mvc.perform(service(GRADES, GRADES_SCOPE).content(body(null, challenges, mandatory, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.content[0].student_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.content[0].final_score").value(80.5));

        ArgumentCaptor<CourseGradeFilters> filters = ArgumentCaptor.forClass(CourseGradeFilters.class);
        verify(courseGradeQueries).getCourseGradesForService(eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID),
                filters.capture());
        assertThat(filters.getValue().challengeIds()).containsExactlyElementsOf(challenges);
        assertThat(filters.getValue().mandatoryChallengeIds()).containsExactlyElementsOf(mandatory);
        verify(courseGradeQueries, never()).getCourseGrades(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A service without grades.roster.read cannot read the commission grades")
    void serviceWithoutTheScopeIsForbidden() throws Exception {
        mvc.perform(service(GRADES, "attempts.open.read").content("{}")).andExpect(status().isForbidden());
        mvc.perform(service(GRADES, "challenges.catalog.read,MS").content("{}")).andExpect(status().isForbidden());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("grades.roster.read opens only the commission grades, not the matrix nor one student")
    void theScopeOpensOnlyTheCommissionGrades() throws Exception {
        mvc.perform(service(MATRIX, GRADES_SCOPE).content("{}")).andExpect(status().isForbidden());
        mvc.perform(service(STUDENT_GRADE, GRADES_SCOPE).content("{}")).andExpect(status().isForbidden());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("A course of another organization does not exist for a service")
    void serviceGetsNotFoundForACourseOfAnotherOrganization() throws Exception {
        when(courseGradeQueries.getCourseGradesForService(any(), eq(COURSE_ID), any()))
                .thenThrow(new CourseNotFoundException("Course does not exist in the caller's organization"));

        mvc.perform(service(GRADES, GRADES_SCOPE).content("{}")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("A professor reads one student's grade and the roster of the body is ignored")
    void professorReadsStudentGradeIgnoringRoster() throws Exception {
        when(courseGradeQueries.getStudentGrade(any(), any(), any(), eq(COURSE_ID), eq(STUDENT_ID), any()))
                .thenReturn(grade());

        mvc.perform(professor(STUDENT_GRADE).content(body(identifiers(5), identifiers(3), null, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(STUDENT_ID.toString()));

        ArgumentCaptor<CourseGradeFilters> filters = ArgumentCaptor.forClass(CourseGradeFilters.class);
        verify(courseGradeQueries).getStudentGrade(any(), any(), any(), eq(COURSE_ID), eq(STUDENT_ID), filters.capture());
        assertThat(filters.getValue().studentIds()).isEmpty();
        assertThat(filters.getValue().challengeIds()).hasSize(3);
    }

    @Test
    @DisplayName("The literal me grade route resolves the student from the token")
    void studentReadsOwnGrade() throws Exception {
        when(courseGradeQueries.getStudentGrade(any(), any(), any(), eq(COURSE_ID), eq(null), any())).thenReturn(grade());

        mvc.perform(asRole(OWN_GRADE, "STUDENT").content(body(null, identifiers(4), null, null, null)))
                .andExpect(status().isOk());

        verify(courseGradeQueries).getStudentGrade(eq(CALLER_ID), eq(List.of("ROLE_STUDENT")),
                eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID),
                eq(null), any());
    }

    @Test
    @DisplayName("A professor reads one student's breakdown with 37 challenges in the body")
    void professorReadsStudentBreakdownWithWideScope() throws Exception {
        List<UUID> challenges = identifiers(37);
        when(courseGradeQueries.getStudentGradeBreakdown(any(), any(), any(), eq(COURSE_ID), eq(STUDENT_ID), any()))
                .thenReturn(breakdown());

        mvc.perform(professor(STUDENT_GRADE + "/breakdown").content(body(null, challenges, challenges, null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(STUDENT_ID.toString()));

        ArgumentCaptor<CourseGradeFilters> filters = ArgumentCaptor.forClass(CourseGradeFilters.class);
        verify(courseGradeQueries).getStudentGradeBreakdown(any(), any(), any(), eq(COURSE_ID), eq(STUDENT_ID),
                filters.capture());
        assertThat(filters.getValue().challengeIds()).containsExactlyElementsOf(challenges);
        assertThat(filters.getValue().mandatoryChallengeIds()).hasSize(37);
    }

    @Test
    @DisplayName("The literal me breakdown route resolves the student from the token")
    void studentReadsOwnBreakdown() throws Exception {
        when(courseGradeQueries.getStudentGradeBreakdown(any(), any(), any(), eq(COURSE_ID), eq(null), any()))
                .thenReturn(breakdown());

        mvc.perform(asRole(OWN_GRADE + "/breakdown", "STUDENT").content("{}")).andExpect(status().isOk());

        verify(courseGradeQueries).getStudentGradeBreakdown(eq(CALLER_ID), eq(List.of("ROLE_STUDENT")),
                eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID), eq(null), any());
    }

    @Test
    @DisplayName("A threshold out of range in the body is a validation error")
    void rejectsThresholdOutOfRange() throws Exception {
        mvc.perform(professor(MATRIX).content(body(null, null, null, null, 101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
        mvc.perform(professor(MATRIX).content(body(null, null, null, null, -1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("More identifiers than the engine accepts is a validation error")
    void rejectsAScopeWiderThanAllowed() throws Exception {
        mvc.perform(professor(MATRIX).content(body(null, identifiers(201), null, null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_FAILED));
        mvc.perform(professor(GRADES).content(body(identifiers(201), null, null, null, null)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("An unknown rule, a malformed identifier and broken JSON are rejected")
    void rejectsMalformedBodies() throws Exception {
        mvc.perform(professor(MATRIX).content("{\"rule\":\"WEIGHTED\"}")).andExpect(status().isBadRequest());
        mvc.perform(professor(MATRIX).content("{\"challenge_ids\":[\"not-a-uuid\"]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(professor(MATRIX).content("{\"challenge_ids\":")).andExpect(status().isBadRequest());

        verifyNoInteractions(courseGradeQueries);
    }

    @Test
    @DisplayName("A request without identity is not authenticated")
    void rejectsARequestWithoutIdentity() throws Exception {
        mvc.perform(post(MATRIX).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(courseGradeQueries);
    }

    private CourseGradeFilters matrixFilters() {
        ArgumentCaptor<CourseGradeFilters> filters = ArgumentCaptor.forClass(CourseGradeFilters.class);
        verify(courseGradeQueries).getCourseGradeMatrix(any(), any(), any(), eq(COURSE_ID), filters.capture());
        return filters.getValue();
    }

    private static List<UUID> identifiers(int count) {
        return IntStream.range(0, count).mapToObj(index -> UUID.randomUUID()).toList();
    }

    private static String body(List<UUID> students, List<UUID> challenges, List<UUID> mandatory, String rule,
            Integer threshold) {
        StringBuilder json = new StringBuilder("{");
        appendList(json, "student_ids", students);
        appendList(json, "challenge_ids", challenges);
        appendList(json, "mandatory_challenge_ids", mandatory);
        if (rule != null) {
            separator(json).append("\"rule\":\"").append(rule).append('"');
        }
        if (threshold != null) {
            separator(json).append("\"approval_threshold\":").append(threshold);
        }
        return json.append('}').toString();
    }

    private static void appendList(StringBuilder json, String name, List<UUID> values) {
        if (values != null) {
            separator(json).append('"').append(name).append("\":[")
                    .append(values.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(",")))
                    .append(']');
        }
    }

    private static StringBuilder separator(StringBuilder json) {
        return json.length() > 1 ? json.append(',') : json;
    }

    private CourseGradesResponse grades() {
        return new CourseGradesResponse(COURSE_ID, NOW, CourseGradeRule.AVERAGE_MANDATORY, 60, List.of(grade()), 1);
    }

    private CourseGradeResponse grade() {
        return new CourseGradeResponse(STUDENT_ID, new BigDecimal("80.50"), CourseGradeStatus.APPROVED,
                CourseGradeRule.AVERAGE_MANDATORY, 60, 3, 2, 2, 1, 1, NOW);
    }

    private CourseGradeMatrixResponse matrix() {
        return new CourseGradeMatrixResponse(COURSE_ID, NOW, CourseGradeRule.AVERAGE_MANDATORY, 60,
                List.of(new CourseGradeMatrixChallengeResponse(
                        UUID.randomUUID(), "TP 2", ChallengeType.THEORETICAL, true, new BigDecimal("1.00"), 60)),
                List.of(), 0);
    }

    private CourseGradeBreakdownResponse breakdown() {
        return new CourseGradeBreakdownResponse(STUDENT_ID, new BigDecimal("85.00"), CourseGradeStatus.APPROVED,
                CourseGradeRule.AVERAGE_MANDATORY, 60, NOW, List.of());
    }

    private MockHttpServletRequestBuilder professor(String path) {
        return asRole(path, "PROFESSOR");
    }

    private MockHttpServletRequestBuilder asRole(String path, String role) {
        return userRequest(path, role).contentType(MediaType.APPLICATION_JSON);
    }

    private MockHttpServletRequestBuilder userRequest(String path, String role) {
        return post(path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, CALLER_ID.toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private MockHttpServletRequestBuilder service(String path, String scopes) {
        return post(path).contentType(MediaType.APPLICATION_JSON)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, ROADMAP_SERVICE)
                .header(IdentityHeaders.SERVICE_SCOPES, scopes)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }
}
