package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.repositories.InlineGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.sql.git.SqlGitAnswersFeature;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract and security of the student Git eligibility preflight: a trusted
 * MS service gets 204 for an eligible workspace student or an inline mode,
 * 422 for a missing Git account, 503 for a Users outage, 404 for a foreign or
 * unknown challenge and 400/401/403 for an invalid caller.
 */
@WebMvcTest(controllers = StudentGitEligibilityController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class})
@SuppressWarnings("PMD.CommentSize")
class StudentGitEligibilityControllerTest {

    private static final String PATH = "/api/practical-challenge/internal/students/";
    private static final String SUFFIX = "/git-workspace-eligibility";
    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String CHALLENGE_ID = "7e570000-0000-4000-8000-000000000002";
    private static final String COURSE_ID = "7e570000-0000-4000-8000-000000000003";
    private static final String SHA = "a".repeat(40);
    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PracticalChallengeJpaRepository challenges;

    @MockitoBean
    private CourseGitConfigPort courseGitConfigs;

    @MockitoBean(name = "studentIdentityProvider")
    private StudentIdentityProvider studentIdentities;

    @MockitoBean
    private SqlGitAnswersFeature sqlGitAnswers;

    @MockitoBean
    private InlineGradingVersionJpaRepository gradingVersions;

    @MockitoBean
    private InlineGradingVersionService gradingVersionService;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter and the method security rule run end to end.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void eligibleWorkspaceCourse() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge("java-algorithms-auto-tests-v1")));
        when(courseGitConfigs.findByCohortId(COURSE_ID, ORGANIZATION_ID))
                .thenReturn(Optional.of(new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(studentIdentities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", "student-login", "student@example.edu", "42"));
    }

    @Test
    void acceptsAnEligibleWorkspaceStudent() throws Exception {
        mockMvc.perform(get(request()).headers(service())).andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(studentIdentities).studentIdentityFor(STUDENT_ID, ORGANIZATION_ID);
    }

    @Test
    void rejectsAStudentWithoutTheGitLoginAsUnprocessable() throws Exception {
        when(studentIdentities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", null, "student@example.edu", "42"));

        mockMvc.perform(get(request()).headers(service()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-git-not-configured"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.detail")
                        .value("The student has no Git account configured for the course provider"))
                .andExpect(jsonPath("$.params.provider").value("github"));
    }

    @Test
    void rejectsAStudentWithoutTheGitEmailAsUnprocessable() throws Exception {
        when(studentIdentities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", "student-login", null, "42"));

        mockMvc.perform(get(request()).headers(service()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED"));
    }

    @Test
    void reportsAnIdentityOutageAsServiceUnavailable() throws Exception {
        when(studentIdentities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenThrow(new StudentIdentityUnavailableException("unavailable"));

        mockMvc.perform(get(request()).headers(service()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/identity-unavailable"))
                .andExpect(jsonPath("$.detail").value("The student identity could not be resolved"))
                .andExpect(jsonPath("$.params.dependency").value("identity"));
    }

    @Test
    void acceptsAnInlineModeWithoutConsultingGitOrIdentity() throws Exception {
        when(challenges.findByIdWithType(CHALLENGE_ID))
                .thenReturn(Optional.of(challenge("java-code-completion-v1")));

        mockMvc.perform(get(request()).headers(service())).andExpect(status().isNoContent());

        verifyNoInteractions(courseGitConfigs, studentIdentities, gradingVersions);
    }

    @Test
    void acceptsAnSqlModeWhileTheAnswersStayInline() throws Exception {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge("java-sql-query-v1")));
        when(sqlGitAnswers.isEnabled()).thenReturn(false);

        mockMvc.perform(get(request()).headers(service())).andExpect(status().isNoContent());

        verifyNoInteractions(courseGitConfigs, studentIdentities, gradingVersions);
    }

    @Test
    void checksIdentityWhenAnSqlAnswerLivesInGit() throws Exception {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge("java-sql-query-v1")));
        when(sqlGitAnswers.isEnabled()).thenReturn(true);
        InlineGradingVersionEntity version = InlineGradingVersionEntity.builder().templateCommitSha(SHA).build();
        when(gradingVersions.findByPracticalChallengeIdAndTemplateCommitSha(CHALLENGE_ID, SHA))
                .thenReturn(Optional.of(version));
        when(gradingVersionService.answerKey(version)).thenReturn(new AnswerKey(ChallengeType.SQL_QUERY,
                ScoringMode.ALL_OR_NOTHING, "solution.sql", List.of(), List.of()));

        mockMvc.perform(get(request()).headers(service())).andExpect(status().isNoContent());

        verify(studentIdentities).studentIdentityFor(STUDENT_ID, ORGANIZATION_ID);
    }

    @Test
    void failsClosedWhenAnSqlAnswerPathIsUnknown() throws Exception {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge("java-sql-query-v1")));
        when(sqlGitAnswers.isEnabled()).thenReturn(true);
        when(gradingVersions.findByPracticalChallengeIdAndTemplateCommitSha(CHALLENGE_ID, SHA))
                .thenReturn(Optional.empty());
        when(studentIdentities.studentIdentityFor(STUDENT_ID, ORGANIZATION_ID))
                .thenReturn(new StudentIdentity("12345678", null, null, null));

        mockMvc.perform(get(request()).headers(service()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED"));
    }

    @Test
    void hidesAForeignChallengeBehindNotFound() throws Exception {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challengeBuilder()
                .organizationId(UUID.fromString("7e570000-0000-4000-8000-000000000099")).build()));

        mockMvc.perform(get(request()).headers(service())).andExpect(status().isNotFound());

        verifyNoInteractions(courseGitConfigs, studentIdentities);
    }

    @Test
    void hidesAnUnknownChallengeBehindNotFound() throws Exception {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.empty());

        mockMvc.perform(get(request()).headers(service())).andExpect(status().isNotFound());

        verifyNoInteractions(courseGitConfigs, studentIdentities);
    }

    @Test
    void hidesACourseThatDoesNotBelongToTheChallenge() throws Exception {
        when(challenges.findByIdWithType(CHALLENGE_ID))
                .thenReturn(Optional.of(challengeBuilder().courseId("other-course")
                        .courseCohortId("other-cohort").build()));

        mockMvc.perform(get(request()).headers(service())).andExpect(status().isNotFound());

        verifyNoInteractions(courseGitConfigs, studentIdentities);
    }

    @Test
    void requiresTheTrustedOrganizationHeader() throws Exception {
        HttpHeaders headers = service();
        headers.remove(IdentityHeaders.ORGANIZATION_ID);

        mockMvc.perform(get(request()).headers(headers))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(challenges, courseGitConfigs, studentIdentities);
    }

    @Test
    void rejectsAMalformedOrganizationHeader() throws Exception {
        HttpHeaders headers = service();
        headers.set(IdentityHeaders.ORGANIZATION_ID, "not-a-uuid");

        mockMvc.perform(get(request()).headers(headers)).andExpect(status().isForbidden());

        verifyNoInteractions(challenges, courseGitConfigs, studentIdentities);
    }

    @Test
    void rejectsAServiceWithoutTheEligibilityScope() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "challenges-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());

        mockMvc.perform(get(request()).headers(headers)).andExpect(status().isForbidden());

        verifyNoInteractions(challenges, courseGitConfigs, studentIdentities);
    }

    @Test
    void rejectsAPersonEvenWhenItClaimsTheMsRole() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, STUDENT_ID);
        headers.add(IdentityHeaders.USER_ROLES, "MS,STUDENT");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());

        mockMvc.perform(get(request()).headers(headers)).andExpect(status().isForbidden());

        verifyNoInteractions(challenges, courseGitConfigs, studentIdentities);
    }

    @Test
    void rejectsAnAnonymousCaller() throws Exception {
        mockMvc.perform(get(request())).andExpect(status().isUnauthorized());

        verifyNoInteractions(challenges, courseGitConfigs, studentIdentities);
    }

    @Test
    void rejectsAnInvalidStudentUuid() throws Exception {
        mockMvc.perform(get(PATH + "not-a-uuid" + SUFFIX + query()).headers(service()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(challenges, courseGitConfigs, studentIdentities);
    }

    @Test
    void rejectsAMalformedCourseId() throws Exception {
        mockMvc.perform(get(PATH + STUDENT_ID + SUFFIX
                        + "?course_id=not-a-uuid&practical_challenge_id=" + CHALLENGE_ID).headers(service()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(challenges, courseGitConfigs, studentIdentities);
    }

    @Test
    void rejectsAMalformedChallengeId() throws Exception {
        mockMvc.perform(get(PATH + STUDENT_ID + SUFFIX
                        + "?course_id=" + COURSE_ID + "&practical_challenge_id=not-a-uuid").headers(service()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(challenges, courseGitConfigs, studentIdentities);
    }

    private static String request() {
        return PATH + STUDENT_ID + SUFFIX + query();
    }

    private static String query() {
        return "?course_id=" + COURSE_ID + "&practical_challenge_id=" + CHALLENGE_ID;
    }

    private static PracticalChallengeEntity challenge(String typeId) {
        return challengeBuilder().challengeType(ChallengeTypeEntity.builder().id(typeId).build()).build();
    }

    private static PracticalChallengeEntity.PracticalChallengeEntityBuilder challengeBuilder() {
        return PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(ORGANIZATION_ID)
                .courseId(COURSE_ID)
                .courseCohortId(COURSE_ID)
                .versionCommitSha(SHA)
                .statement("statement")
                .repositoryUrl("https://git.test/org/template");
    }

    private static HttpHeaders service() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "challenges-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES,
                "MS,practical-challenge.git-authoring-eligibility.read");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        return headers;
    }
}
