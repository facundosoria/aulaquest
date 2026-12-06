package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandFactory;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandInput;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The public launch scripts end to end: real security filters, real credential
 * service and database. Looking at a script never consumes the bootstrap, the
 * binding is revalidated against the persisted challenge, and the query never
 * reaches the request log.
 */
@SpringBootTest(properties = {
        "app.teacher-git.base-url=https://practicos.example.test",
        "app.teacher-git.bootstrap-ttl=PT5M",
        "app.teacher-git.exchange.max-attempts-per-source=10",
        "app.teacher-git.exchange.max-attempts-global=100",
        "app.organization.multi-org-mode=on",
        "logging.level.ar.edu.utn.frc.tup.p4.web.RequestLogFilter=INFO"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class TeacherGitLaunchHttpIntegrationTest {

    private static final String BASE = "https://practicos.example.test";
    private static final String PRIVATE = "/api/practical-challenge";
    private static final String PS1 = PRIVATE + "/public/teacher-git/clone.ps1";
    private static final String SH = PRIVATE + "/public/teacher-git/clone.sh";
    private static final String EXCHANGE = PRIVATE + "/git-local/bootstrap/exchange";
    private static final String PROFESSOR = "professor-launch-1";
    private static final String STUDENT = "student-launch-1";
    private static final Instant START = Instant.parse("2026-10-30T12:00:00Z");
    private static final UUID TEST_ORGANIZATION_ID =
            UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final UUID SPOOFED_ORGANIZATION_ID =
            UUID.fromString("00000000-0000-4000-8000-000000000099");
    private static final AtomicInteger SOURCE_ALLOCATOR = new AtomicInteger();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TeacherGitCredentialService service;

    @Autowired
    private TeacherGitCloneCommandFactory factory;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MutableClock clock;

    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitSourceResolver sources;

    @MockitoBean
    private TeachingMembershipPort memberships;

    @Autowired
    private CohortOrganizationResolver organizations;

    private final List<UUID> resolvedOrganizations = new ArrayList<>();

    private AttemptFixture fixture;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock teacherGitLaunchTestClock() {
            return new MutableClock(START);
        }
    }

    @BeforeEach
    void setUp() {
        clock.set(START);
        fixture = new AttemptFixture(context);
        resolvedOrganizations.clear();
        org.mockito.Mockito.when(sources.resolve(org.mockito.ArgumentMatchers.any()))
                .thenReturn("198.51.100." + SOURCE_ALLOCATOR.getAndIncrement());
        org.mockito.Mockito.when(memberships.teachingMembershipOf(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> {
                    String cohort = invocation.getArgument(0);
                    String user = invocation.getArgument(1);
                    return PROFESSOR.equals(user)
                            ? Optional.of(new TeachingMembership(cohort, user, TeachingRole.PROFESSOR))
                            : Optional.empty();
                });
    }

    @Test
    void repeatedGetsNeverConsumeAndTheExchangeStillWinsOnce() throws Exception {
        IssuedTeacherGitBootstrap issued = issued();

        mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().string(factory.build(input(issued))));
        mockMvc.perform(get(SH).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isOk())
                .andExpect(content().string(factory.buildBashScript(input(issued))));

        mockMvc.perform(post(EXCHANGE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bootstrap_code\":\"" + issued.bootstrapCode() + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(TeacherGitLaunchScriptController.INVALID_SCRIPT));
    }

    @Test
    void anExpiredBootstrapNeverProducesAUsefulScript() throws Exception {
        IssuedTeacherGitBootstrap issued = issued();
        clock.advance(Duration.ofMinutes(6));

        mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(TeacherGitLaunchScriptController.INVALID_SCRIPT));
    }

    @Test
    void aChangedRepositoryBindingHidesTheScriptEvenWithSpoofedTenantHeaders() throws Exception {
        IssuedTeacherGitBootstrap issued = issued();
        jdbc.update("update practical_challenges set repository_url = ? where practical_challenge_id = ?",
                "https://github.com/org/rebound", issued.challengeId());

        mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "other-professor")
                        .header(IdentityHeaders.ORGANIZATION_ID, "00000000-0000-4000-8000-000000000099"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(TeacherGitLaunchScriptController.INVALID_SCRIPT));
    }

    @Test
    void losingTheCurrentEditAccessHidesTheScript() throws Exception {
        IssuedTeacherGitBootstrap issued = issued();
        jdbc.update("update practical_challenges set user_creator_id = ? where practical_challenge_id = ?",
                "another-professor", issued.challengeId());

        mockMvc.perform(get(SH).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isNotFound());
    }

    @Test
    void spoofedIdentityHeadersCannotChangeThePersistedOrganizationOrRepositoryBinding() throws Exception {
        IssuedTeacherGitBootstrap issued = issued();

        String plain = mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String spoofed = mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode())
                        .header(HttpHeaders.HOST, "attacker.example")
                        .header("X-Forwarded-Host", "attacker.example")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "another-professor")
                        .header(IdentityHeaders.ORGANIZATION_ID, SPOOFED_ORGANIZATION_ID.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(spoofed).isEqualTo(plain).contains(BASE + PRIVATE + "/challenges/" + issued.challengeId()
                + "/git-local/repository.git").doesNotContain("attacker.example");
    }

    @Test
    void spoofedTenantHeadersCannotChooseTheMembershipOrganization() throws Exception {
        String cohort = UUID.randomUUID().toString();
        IssuedTeacherGitBootstrap issued = cohortIssued(cohort);
        resolvedOrganizations.clear();
        org.mockito.Mockito.when(memberships.teachingMembershipOf(cohort, PROFESSOR))
                .thenAnswer(invocation -> {
                    assertThat(RequestContextHolder.getRequestAttributes())
                            .as("public lookup must not expose the client identity context")
                            .isNull();
                    resolvedOrganizations.add(organizations.organizationOf(cohort));
                    return Optional.of(new TeachingMembership(cohort, PROFESSOR, TeachingRole.PROFESSOR));
                });

        mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "another-professor")
                        .header(IdentityHeaders.ORGANIZATION_ID, SPOOFED_ORGANIZATION_ID.toString()))
                .andExpect(status().isOk());

        assertThat(resolvedOrganizations).containsExactly(TEST_ORGANIZATION_ID);
    }

    @Test
    void matrixAliasesOnEverySegmentAreRejectedByTheCurrentFirewall() throws Exception {
        IssuedTeacherGitBootstrap issued = issued();
        String matrixPath = "/api;x=1/practical-challenge;x=1/public;x=1/teacher-git;x=1/clone.ps1;x=1";

        mockMvc.perform(get(matrixPath).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(issued.bootstrapCode()))));
    }

    @Test
    void absentBlankAndDuplicateBootstrapParametersAreGeneric404() throws Exception {
        mockMvc.perform(get(PS1)).andExpect(status().isNotFound())
                .andExpect(content().string(TeacherGitLaunchScriptController.INVALID_SCRIPT));
        mockMvc.perform(get(SH).param("bootstrap_code", "  ")).andExpect(status().isNotFound());
        mockMvc.perform(get(SH + "?bootstrap_code=one&bootstrap_code=two"))
                .andExpect(status().isNotFound());
    }

    @Test
    void theLaunchLimitIsSeparateFromTheExchangeBudget() throws Exception {
        IssuedTeacherGitBootstrap issued = issued();
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode()))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, org.hamcrest.Matchers.matchesPattern("\\d+")));

        mockMvc.perform(post(EXCHANGE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bootstrap_code\":\"" + issued.bootstrapCode() + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void neitherTheBootstrapNorTheQueryStringReachesTheLogs(CapturedOutput output) throws Exception {
        IssuedTeacherGitBootstrap issued = issued();

        mockMvc.perform(get(PS1).param("bootstrap_code", issued.bootstrapCode()))
                .andExpect(status().isOk());

        assertThat(output.getAll()).contains("GET " + PS1 + " -> 200")
                .doesNotContain(issued.bootstrapCode())
                .doesNotContain("bootstrap_code=");
    }

    private IssuedTeacherGitBootstrap issued() {
        AttemptEntity attempt = fixture.createAttemptOnChallengeOf(STUDENT, PROFESSOR);
        String challengeId = attempt.getPracticalChallenge().getId();
        try (var identity = TestRequestIdentity.service(TEST_ORGANIZATION_ID)) {
            return service.createBootstrap(challengeId, PROFESSOR, request("Laptop"));
        }
    }

    private IssuedTeacherGitBootstrap cohortIssued(String cohort) {
        AttemptEntity attempt = fixture.createAttemptOnChallengeOf(STUDENT, PROFESSOR);
        String challengeId = attempt.getPracticalChallenge().getId();
        jdbc.update("update practical_challenges set course_cohort_id = ? where practical_challenge_id = ?",
                cohort, challengeId);
        try (var identity = TestRequestIdentity.service(TEST_ORGANIZATION_ID)) {
            return service.createBootstrap(challengeId, PROFESSOR, request("Laptop"));
        }
    }

    private static TeacherGitCloneCommandInput input(IssuedTeacherGitBootstrap issued) {
        return new TeacherGitCloneCommandInput(issued.bootstrapCode(),
                BASE + PRIVATE + "/git-local/bootstrap/exchange",
                BASE + PRIVATE + "/challenges/" + issued.challengeId() + "/git-local/repository.git",
                issued.repositorySlug(), issued.expiresAt());
    }

    private static ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest
            request(String label) {
        ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest request =
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitBootstrapRequest();
        request.setDeviceLabel(label);
        return request;
    }
}
