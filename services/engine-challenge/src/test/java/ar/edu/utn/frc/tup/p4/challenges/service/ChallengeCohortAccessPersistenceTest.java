package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import ar.edu.utn.frc.tup.p4.challenges.CourseParametersFixtures;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeListQuery;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeListResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Proves with real PostgreSQL who may read and who may write a challenge bound to a course cohort,
 * and that a request asks Courses once per (user, cohort). Courses is a fake that counts its calls.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
            "spring.kafka.listener.auto-startup=false",
            "eureka.client.enabled=false",
            "app.outbox.publisher-enabled=false",
            "app.practical-challenge.reconciliation.enabled=false",
            "app.theoretical-challenge.reconciliation.enabled=false",
            "app.challenge.opening.enabled=false",
            "app.marketplace.copy.enabled=false"
        })
@MockitoBean(types = {JwksRefreshJob.class, PracticalProvisioningWorker.class})
@AutoConfigureMockMvc
class ChallengeCohortAccessPersistenceTest {

    /** Base path of the challenge routes, as the gateway exposes them. */
    private static final String CHALLENGES = "/api/engine-challenge/challenges";

    static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(ChallengeCohortAccessPersistenceTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    /** Courses fake: teaching roles per user and cohort, a call counter, and an outage switch. */
    static final class FakeCourses implements CourseAccessClient {
        private final Map<String, String> roles = new ConcurrentHashMap<>();
        private final Map<String, Integer> calls = new ConcurrentHashMap<>();
        private final AtomicBoolean down = new AtomicBoolean();

        void assign(UUID user, UUID cohort, String role) {
            roles.put(key(user, cohort), role);
        }

        void revoke(UUID user, UUID cohort) {
            roles.remove(key(user, cohort));
        }

        int callsFor(UUID user, UUID cohort) {
            return calls.getOrDefault(key(user, cohort), 0);
        }

        void resetCalls() {
            calls.clear();
        }

        void setDown(boolean value) {
            down.set(value);
        }

        @Override
        public Optional<String> activeTeachingRole(UUID userId, UUID courseCohortId, UUID organizationId) {
            String key = key(userId, courseCohortId);
            calls.merge(key, 1, Integer::sum);
            if (down.get()) {
                throw new CourseServiceUnavailableException();
            }
            return Optional.ofNullable(roles.get(key));
        }

        @Override
        public boolean belongsToProfessor(UUID professorId, UUID courseId, UUID organizationId) {
            return activeTeachingRole(professorId, courseId, organizationId)
                    .map(role -> List.of("PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR").contains(role))
                    .orElse(false);
        }

        @Override
        public boolean isEditorOf(UUID userId, UUID courseCohortId, UUID organizationId) {
            return activeTeachingRole(userId, courseCohortId, organizationId)
                    .map(role -> role.equals("PROFESSOR") || role.equals("GESTOR"))
                    .orElse(false);
        }

        private static String key(UUID user, UUID cohort) {
            return user + "|" + cohort;
        }
    }

    @TestConfiguration
    static class FakeCoursesConfiguration {
        @Bean
        @Primary
        FakeCourses fakeCourses() {
            return new FakeCourses();
        }
    }

    @MockitoBean
    private GatewayPracticalChallengeClient practicalAuthoring;

    @MockitoBean
    private ContentConfirmation content;

    @MockitoBean
    private CourseParametersProvider courseParameters;

    @MockitoBean
    private GatewayTheoreticalChallengeClient theoretical;

    @Autowired
    private FakeCourses courses;
    @Autowired
    private MockMvc http;
    @Autowired
    private ChallengeLifecycle lifecycle;
    @Autowired
    private ChallengeEditing editing;
    @Autowired
    private ChallengeReads reads;
    @Autowired
    private ChallengeRepository challenges;
    @Autowired
    private ChallengeVersionRepository versions;
    @Autowired
    private OutboxEventRepository outbox;

    private final UUID cohort = UUID.randomUUID();
    private final UUID author = UUID.randomUUID();
    private final UUID otherProfessor = UUID.randomUUID();
    private final UUID readOnlyProfessor = UUID.randomUUID();
    private final UUID gestor = UUID.randomUUID();
    private final UUID admin = UUID.randomUUID();
    private final CurrentUser authorUser = user(author, false);
    private final CurrentUser otherUser = user(otherProfessor, false);
    private final CurrentUser readOnlyUser = user(readOnlyProfessor, false);
    private final CurrentUser gestorUser = user(gestor, false);
    private final CurrentUser adminUser = user(admin, true);
    private final UUID otherCohort = UUID.randomUUID();
    private final UUID elsewhere = UUID.randomUUID();
    private final UUID multi = UUID.randomUUID();
    private final CurrentUser elsewhereUser = user(elsewhere, false);
    private final CurrentUser multiUser = user(multi, false);
    private final CurrentUser strangerUser = user(UUID.randomUUID(), false);

    @BeforeEach
    void setUp() {
        outbox.deleteAll();
        versions.deleteAll();
        challenges.deleteAll();
        when(courseParameters.current()).thenReturn(CourseParametersFixtures.global(5));
        when(content.confirmTheoreticalIfAvailable(any())).thenReturn(true);
        courses.roles.clear();
        courses.calls.clear();
        courses.setDown(false);
        courses.assign(author, cohort, "PROFESSOR");
        courses.assign(otherProfessor, cohort, "PROFESSOR");
        courses.assign(readOnlyProfessor, cohort, "PROFESSOR_READ_ONLY");
        courses.assign(gestor, cohort, "GESTOR");
        courses.assign(elsewhere, otherCohort, "PROFESSOR");
        courses.assign(multi, cohort, "PROFESSOR");
        courses.assign(multi, otherCohort, "PROFESSOR");
        TheoreticalContentDescriptorResponse descriptor = mock(TheoreticalContentDescriptorResponse.class);
        when(descriptor.sourceRevision()).thenReturn("rev-1");
        when(theoretical.describe(any(), any())).thenReturn(Optional.of(descriptor));
    }

    @Test
    @DisplayName("A PROFESSOR who is not the author lists the whole cohort, drafts included")
    void cohortProfessorListsTheCohort() {
        UUID draft = createCohortChallenge();

        assertThat(listedInCohort(otherUser)).containsExactly(draft);
    }

    @Test
    @DisplayName("A READ_ONLY teacher of the cohort can list it")
    void readOnlyTeacherListsTheCohort() {
        UUID draft = createCohortChallenge();

        assertThat(listedInCohort(readOnlyUser)).containsExactly(draft);
    }

    @Test
    @DisplayName("A caller who does not teach the cohort gets 403 when listing it")
    void nonTeacherCannotListTheCohort() {
        createCohortChallenge();

        assertThatThrownBy(() -> listedInCohort(strangerUser)).isInstanceOf(CourseAccessDeniedException.class);
    }

    @Test
    @DisplayName("When Courses is down, listing a cohort fails closed with the unavailable error")
    void cohortListingFailsClosedWhenCoursesIsDown() {
        createCohortChallenge();
        courses.setDown(true);

        assertThatThrownBy(() -> listedInCohort(otherUser)).isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("Without the cohort parameter the author's own list does not change")
    void listWithoutCohortKeepsTheAuthorList() {
        UUID draft = createCohortChallenge();

        assertThat(listed(author, authorUser)).containsExactly(draft);
    }

    private List<UUID> listedInCohort(CurrentUser viewer) {
        return ids(reads.listForCohort(cohort.toString(), null, null, null, noRefinements(), page(), viewer));
    }

    private List<UUID> listed(UUID authorFilter, CurrentUser viewer) {
        return ids(reads.list(authorFilter, null, null, null, noRefinements(), page(), viewer));
    }

    private static List<UUID> ids(ChallengeListResponse response) {
        return response.content().stream().map(ChallengeResponse::id).toList();
    }

    private static ChallengeListQuery noRefinements() {
        return new ChallengeListQuery(null, null, null, null, null);
    }

    private static PageRequest page() {
        return PageRequest.of(0, 50);
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("A PROFESSOR of the cohort who is not the author can edit and publish the challenge")
    void cohortProfessorWritesAnotherAuthorsChallenge() {
        UUID id = createCohortChallenge();

        edit(id, otherUser);
        ChallengeVersionEntity draft = versions.findAll().stream()
                .filter(row -> row.getChallengeId().equals(id)).findFirst().orElseThrow();
        draft.setContentReference("material");
        versions.saveAndFlush(draft);
        lifecycle.status(id, "PUBLISHED", null, otherUser);

        assertThat(onlyChallenge().getStatus().name()).isEqualTo("PUBLISHED");
    }

    @Test
    @DisplayName("A GESTOR of the cohort can also edit the challenge")
    void gestorOfCohortWrites() {
        UUID id = createCohortChallenge();

        edit(id, gestorUser);

        assertThat(reads.history(id, gestorUser)).isNotEmpty();
    }

    @Test
    @DisplayName("A READ_ONLY teacher of the cohort reads the challenge but gets 403 when editing or publishing")
    void readOnlyTeacherReadsButCannotWrite() {
        UUID id = createCohortChallenge();

        assertThat(reads.history(id, readOnlyUser)).isNotEmpty();
        assertThatThrownBy(() -> edit(id, readOnlyUser))
                .isInstanceOf(CourseAccessDeniedException.class);
        assertThatThrownBy(() -> lifecycle.status(id, "PUBLISHED", null, readOnlyUser))
                .isInstanceOf(CourseAccessDeniedException.class);
    }

    @Test
    @DisplayName("An author who left the cohort loses both reading and writing")
    void authorWhoLeftTheCohortLosesAccess() {
        UUID id = createCohortChallenge();
        courses.revoke(author, cohort);

        assertThatThrownBy(() -> reads.history(id, authorUser)).isInstanceOf(ChallengeOwnershipException.class);
        assertThatThrownBy(() -> edit(id, authorUser)).isInstanceOf(ChallengeOwnershipException.class);
    }

    @Test
    @DisplayName("A challenge without a course cohort stays with its author only")
    void challengeWithoutCohortBelongsToItsAuthor() {
        UUID id = createChallenge(null, author);

        assertThat(reads.history(id, authorUser)).isNotEmpty();
        edit(id, authorUser);
        assertThatThrownBy(() -> reads.history(id, otherUser)).isInstanceOf(ChallengeOwnershipException.class);
        assertThatThrownBy(() -> edit(id, otherUser)).isInstanceOf(ChallengeOwnershipException.class);
        assertThatThrownBy(() -> reads.history(id, gestorUser)).isInstanceOf(ChallengeOwnershipException.class);
    }

    @Test
    @DisplayName("An administrator passes every rule, with or without a cohort")
    void adminPasses() {
        UUID withCohort = createCohortChallenge();
        UUID withoutCohort = createChallenge(null, author);

        assertThat(reads.history(withCohort, adminUser)).isNotEmpty();
        edit(withCohort, adminUser);
        edit(withoutCohort, adminUser);
        assertThat(reads.history(withoutCohort, adminUser)).isNotEmpty();
    }

    @Test
    @DisplayName("When Courses is down, reads and writes fail closed with the unavailable error")
    void coursesOutageFailsClosed() {
        UUID id = createCohortChallenge();
        courses.setDown(true);

        assertThatThrownBy(() -> reads.history(id, otherUser)).isInstanceOf(CourseServiceUnavailableException.class);
        assertThatThrownBy(() -> edit(id, otherUser))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("Within one request each (user, cohort) costs one Courses call, however many checks run")
    void oneCoursesCallPerUserAndCohortWithinARequest() {
        UUID id = createCohortChallenge();
        courses.resetCalls();
        openRequest();

        edit(id, otherUser);
        reads.history(id, otherUser);
        reads.opening(id, otherUser);

        assertThat(courses.callsFor(otherProfessor, cohort)).isEqualTo(1);
    }

    @Test
    @DisplayName("Each HTTP request asks Courses again: the memo is never shared between requests")
    void memoDoesNotSurviveTheRequest() {
        UUID id = createCohortChallenge();
        courses.resetCalls();

        openRequest();
        reads.history(id, otherUser);
        openRequest();
        reads.history(id, otherUser);

        assertThat(courses.callsFor(otherProfessor, cohort)).isEqualTo(2);
    }

    @Test
    @DisplayName("Outside an HTTP request there is no memo and each check asks Courses directly")
    void worksOutsideARequestWithoutMemo() {
        RequestContextHolder.resetRequestAttributes();
        UUID id = createCohortChallenge();
        courses.resetCalls();

        reads.history(id, otherUser);
        reads.opening(id, otherUser);

        assertThat(courses.callsFor(otherProfessor, cohort)).isEqualTo(2);
    }

    @Test
    @DisplayName("GET challenges?course_cohort_id binds the parameter: a teacher lists the cohort, others get 403")
    void httpListingBindsTheCohortParameter() throws Exception {
        UUID draft = createCohortChallenge();

        http.perform(asUser(get(CHALLENGES).param("course_cohort_id", cohort.toString()), otherProfessor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(draft.toString()));
        http.perform(asUser(get(CHALLENGES).param("course_cohort_id", cohort.toString()), UUID.randomUUID()))
                .andExpect(status().isForbidden());
        http.perform(asUser(get(CHALLENGES).param("course_cohort_id", "not-a-uuid"), otherProfessor))
                .andExpect(status().isBadRequest());
    }

    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, UUID userId) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }

    private void openRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    /** Edits the draft the way a professor does, which is the write access every rule here protects. */
    private ChallengeResponse edit(UUID id, CurrentUser editor) {
        return editing.update(id, new ChallengeUpdateRequest("Desafio", "Consigna", "BASIC", 2, 60, null, null, null, 1),
                editor);
    }

    private UUID createCohortChallenge() {
        return createChallenge(cohort, author);
    }

    private UUID createChallenge(UUID courseCohort, UUID creator) {
        Set<UUID> existing = challenges.findAll().stream().map(ChallengeEntity::getId).collect(Collectors.toSet());
        lifecycle.create(new ChallengeCreateRequest("Desafio", "Consigna", "THEORETICAL", "BASIC", 2, 60, null,
                courseCohort == null ? null : courseCohort.toString(), null, null), user(creator, false), null);
        return challenges.findAll().stream()
                .filter(challenge -> !existing.contains(challenge.getId()))
                .findFirst()
                .orElseThrow()
                .getId();
    }

    private ChallengeEntity onlyChallenge() {
        return challenges.findAll().get(0);
    }

    private static CurrentUser user(UUID id, boolean admin) {
        return new CurrentUser(id, admin, TestOrganizations.TEST_ORGANIZATION);
    }
}
