package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRequestRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.IsolationHttp;
import ar.edu.utn.frc.tup.p4.support.OrganizationPermissionTestConfig;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With valid permissions in both directions, A &lt;-&gt; B isolation of collective goals, their contributions and their notices:
 * a goal of organization A cannot be listed, read, edited, published, cancelled,
 * discarded or contributed to by organization B, and it answers the very same 404
 * as a goal that does not exist.
 */
@SpringBootTest(properties = "authz.mode=on")
@Import(OrganizationPermissionTestConfig.class)
@ParameterizedClass(name = "owner={0}, foreign={1}")
@MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
@DisplayName("Goals: organization isolation")
class GoalOrganizationIsolationAcceptanceTest {

    private static final String COURSE = "COURSE_ORG_ISOLATION_GOALS";
    private static final String GOALS_URL = "/api/market/courses/" + COURSE + "/goals";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final String STUDENT = TestUsers.id("student-iso-1");
    private static final String CREATE_BODY = "{\"title\":\"Meta de B\",\"benefit_type\":\"EXTERNAL\","
            + "\"external_benefit\":{\"title\":\"Premio\",\"description\":\"Descripcion\"},"
            + "\"target_amount\":500,\"contribution_mode\":\"FREE\",\"min_contribution\":10,"
            + "\"max_per_student\":100,\"closes_at\":\"%s\",\"on_failure\":\"REFUND\",\"publish\":true}";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GoalRepository goals;

    @Autowired
    private GoalContributionRepository contributions;

    @Autowired
    private GoalContributionRequestRepository requests;

    @Autowired
    private GoalNotificationRepository notifications;

    @Autowired
    private OutboxEventRepository outbox;

    private final UUID ownerOrganization;
    private final UUID otherOrganization;

    GoalOrganizationIsolationAcceptanceTest(UUID ownerOrganization, UUID otherOrganization) {
        this.ownerOrganization = ownerOrganization;
        this.otherOrganization = otherOrganization;
    }

    private MockMvc mvc;

    private GoalEntity ownedOpenGoal;

    private GoalEntity ownedDraftGoal;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ownedOpenGoal = save(GoalStatus.OPEN);
        ownedDraftGoal = save(GoalStatus.DRAFT);
        contributions.saveAndFlush(GoalContributionEntity.builder().organizationId(ownerOrganization)
                .goalId(ownedOpenGoal.getId()).studentId(STUDENT).confirmedAmount(new BigDecimal("50.00"))
                .pendingAmount(BigDecimal.ZERO).status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE).build());
    }

    @AfterEach
    void cleanUp() {
        requests.deleteAll();
        contributions.deleteAll();
        notifications.deleteAll();
        outbox.deleteAll();
        goals.findAll().stream().filter(goal -> COURSE.equals(goal.getCourseId())).forEach(goals::delete);
    }

    @Test
    @DisplayName("lists show only the goals of the caller's organization, to students and to staff")
    void listsAreScopedByOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(get(GOALS_URL), ownerOrganization, STUDENT, "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(GOALS_URL), otherOrganization, STUDENT, "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(IsolationHttp.as(get(GOALS_URL), ownerOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(2)));
        mvc.perform(IsolationHttp.as(get(GOALS_URL).param("status", "OPEN"), otherOrganization, TestUsers.id("201"),
                "PROFESSOR")).andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    @DisplayName("the detail of a foreign goal is the 404 of a missing one, for students and for staff")
    void detailIsNotFound() throws Exception {
        String url = GOALS_URL + "/" + ownedOpenGoal.getId();
        mvc.perform(IsolationHttp.as(get(url), ownerOrganization, STUDENT, "STUDENT"))
                .andExpect(status().isOk());

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(url), otherOrganization, STUDENT,
                "STUDENT"), "goal-not-found", ownedOpenGoal);
        ownedOpenGoal = save(GoalStatus.OPEN);
        String again = GOALS_URL + "/" + ownedOpenGoal.getId();
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(again), otherOrganization, TestUsers.id("201"),
                "PROFESSOR"), "goal-not-found", ownedOpenGoal);
    }

    @Test
    @DisplayName("the contributors of a foreign goal are the 404 of a missing one")
    void contributorsAreNotFound() throws Exception {
        String url = GOALS_URL + "/" + ownedOpenGoal.getId() + "/contributors";
        mvc.perform(IsolationHttp.as(get(url), ownerOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.contributors", hasSize(1)));

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(url), otherOrganization, TestUsers.id("201"),
                "PROFESSOR"), "goal-not-found", ownedOpenGoal);
    }

    @Test
    @DisplayName("a foreign goal cannot be edited and keeps its title")
    void editIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(patch(GOALS_URL + "/" + ownedDraftGoal.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Hackeada\"}"),
                otherOrganization, TestUsers.id("201"), "PROFESSOR"), "goal-not-found", ownedDraftGoal,
                () -> assertThat(goals.findById(ownedDraftGoal.getId()).orElseThrow().getTitle())
                        .isEqualTo("Meta de A"));
    }

    @Test
    @DisplayName("a foreign draft cannot be published and stays a draft")
    void publishIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(post(GOALS_URL + "/" + ownedDraftGoal.getId()
                        + "/publish"), otherOrganization, TestUsers.id("201"), "PROFESSOR"), "goal-not-found",
                ownedDraftGoal, () -> assertThat(goals.findById(ownedDraftGoal.getId()).orElseThrow().getStatus())
                        .isEqualTo(GoalStatus.DRAFT));
    }

    @Test
    @DisplayName("a foreign goal cannot be cancelled and stays open")
    void cancelIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(post(GOALS_URL + "/" + ownedOpenGoal.getId()
                        + "/cancel"), otherOrganization, TestUsers.id("201"), "PROFESSOR"), "goal-not-found",
                ownedOpenGoal, () -> assertThat(goals.findById(ownedOpenGoal.getId()).orElseThrow().getStatus())
                        .isEqualTo(GoalStatus.OPEN));
    }

    @Test
    @DisplayName("a foreign draft cannot be discarded and is not marked deleted")
    void discardIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(delete(GOALS_URL + "/" + ownedDraftGoal.getId()),
                        otherOrganization, TestUsers.id("201"), "PROFESSOR"), "goal-not-found", ownedDraftGoal,
                () -> assertThat(goals.findById(ownedDraftGoal.getId()).orElseThrow().getDeleted()).isFalse());
    }

    @Test
    @DisplayName("a student of another organization cannot contribute to a foreign goal: nothing is written")
    void contributionIsNotFoundAndWritesNothing() throws Exception {
        long contributionsBefore = contributions.count();
        long requestsBefore = requests.count();
        String body = "{\"amount\":50,\"idempotency_key\":\"" + UUID.randomUUID() + "\"}";

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(post(GOALS_URL + "/" + ownedOpenGoal.getId()
                        + "/contributions").contentType(MediaType.APPLICATION_JSON).content(body),
                otherOrganization, TestUsers.id("student-iso-2"), "STUDENT"), "goal-not-found", ownedOpenGoal,
                () -> {
                    assertThat(contributions.count()).isEqualTo(contributionsBefore);
                    assertThat(requests.count()).isEqualTo(requestsBefore);
                });
    }

    @Test
    @DisplayName("a goal created by a person of B belongs to B, and so do its notice and its listing")
    void createdGoalBelongsToTheCreatorOrganization() throws Exception {
        String body = CREATE_BODY.formatted(LocalDateTime.now().plusDays(10).withNano(0));

        mvc.perform(IsolationHttp.as(post(GOALS_URL).contentType(MediaType.APPLICATION_JSON).content(body),
                otherOrganization, TestUsers.id("201"), "PROFESSOR")).andExpect(status().isCreated());

        GoalEntity created = goals.findAll().stream().filter(goal -> "Meta de B".equals(goal.getTitle()))
                .findFirst().orElseThrow();
        assertThat(created.getOrganizationId()).isEqualTo(otherOrganization);
        assertThat(notifications.findByGoalId(created.getId())).isNotEmpty()
                .extracting(GoalNotificationEntity::getOrganizationId).containsOnly(otherOrganization);
        mvc.perform(IsolationHttp.as(get(GOALS_URL), ownerOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(jsonPath("$.content", hasSize(2)));
        mvc.perform(IsolationHttp.as(get(GOALS_URL), otherOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(jsonPath("$.content", hasSize(1)));
    }

    @Test
    @DisplayName("without an organization every goal route answers the 404 of an unknown route")
    void withoutOrganizationEveryRouteIsRouteNotFound() throws Exception {
        String goal = GOALS_URL + "/" + ownedOpenGoal.getId();
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                get(GOALS_URL), get(goal), get(goal + "/contributors"),
                post(GOALS_URL).contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY.formatted(LocalDateTime.now().plusDays(10).withNano(0))),
                patch(goal).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\"}"),
                post(goal + "/publish"), post(goal + "/cancel"), delete(goal),
                post(goal + "/contributions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":50,\"idempotency_key\":\"k\"}")}) {
            mvc.perform(IsolationHttp.as(request, null, TestUsers.id("201"), "PROFESSOR"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value(ERRORS + "route-not-found"));
        }
        assertThat(goals.findById(ownedOpenGoal.getId()).orElseThrow().getStatus()).isEqualTo(GoalStatus.OPEN);
    }

    private GoalEntity save(GoalStatus status) {
        return goals.saveAndFlush(GoalEntity.builder().organizationId(ownerOrganization).courseId(COURSE)
                .professorId(TestUsers.id("201")).title("Meta de A").benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Premio").externalBenefitDescription("Descripcion")
                .targetAmount(new BigDecimal("1000.00")).committedAmount(new BigDecimal("50.00"))
                .confirmedAmount(new BigDecimal("50.00")).contributorsCount(1)
                .contributionMode(GoalContributionMode.FREE).minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("500.00")).onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(30)).status(status).deleted(false).build());
    }

    private void assertForeignAnswersLikeMissing(Supplier<MockHttpServletRequestBuilder> request, String slug,
                                                 GoalEntity goal) throws Exception {
        assertForeignAnswersLikeMissing(request, slug, goal, () -> { });
    }

    /**
     * Sends the foreign request, removes the goal and its contributions so it truly does not exist,
     * sends it again, and requires both answers to be the same 404.
     */
    private void assertForeignAnswersLikeMissing(Supplier<MockHttpServletRequestBuilder> request, String slug,
                                                 GoalEntity goal, Runnable unchangedCheck) throws Exception {
        long outboxBefore = outbox.count();
        MvcResult foreign = mvc.perform(request.get()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + slug)).andReturn();
        unchangedCheck.run();
        assertThat(outbox.count()).as("foreign request emits nothing").isEqualTo(outboxBefore);

        contributions.deleteAll(contributions.findByGoalId(goal.getId()));
        goals.deleteById(goal.getId());
        MvcResult missing = mvc.perform(request.get()).andExpect(status().isNotFound()).andReturn();

        assertThat(outbox.count()).as("missing request emits nothing").isEqualTo(outboxBefore);
        assertThat(IsolationHttp.comparable(foreign.getResponse().getContentAsString(StandardCharsets.UTF_8)))
                .isEqualTo(IsolationHttp.comparable(missing.getResponse().getContentAsString(StandardCharsets.UTF_8)));
    }
}
