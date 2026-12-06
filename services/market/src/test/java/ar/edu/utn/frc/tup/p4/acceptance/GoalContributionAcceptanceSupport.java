package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankBalances;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingCollectivePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.GoalHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRequestRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.awaitility.core.ConditionTimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;

/**
 * Shared context and helpers of the US-9473 T06 end-to-end tests of a
 * student's contribution to a collective goal: real HTTP on a random port,
 * the real service, Accounting handler, outbox and mock bank, with only
 * Cursos replaced by {@link CourseCohortClientStub} and
 * {@link GoalHoldEventHandler} spied, so a test can hold the bank's answer
 * back, and {@link AccountingCollectivePurchaseEventHandler} spied and muted
 * until {@link #answerCollectiveCharges()} (US-9474 T02), and
 * {@link GoalNotificationPublisher} spied (T06). Every subclass declares no
 * other override, so they all share one
 * cached Spring context. The H2 database and the mock balances outlive each
 * test: every test uses its own goals and fresh students, and the goals it
 * registers are cleaned up after it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class GoalContributionAcceptanceSupport {

    /**
     * Longest wait for an asynchronous answer of the mock bank.
     */
    protected static final Duration WAIT = Duration.ofSeconds(15);

    /**
     * Longest wait for a racer thread or a held-back answer.
     */
    protected static final long RACE_TIMEOUT_SECONDS = 30L;

    /**
     * Contributors already counted on a seeded goal with a committed amount.
     */
    protected static final int SEEDED_CONTRIBUTORS = 4;

    /**
     * Professor of every seeded goal, who teaches every course for the
     * Cursos stub.
     */
    protected static final String PROFESSOR_ID = TestUsers.id("PROF_GOAL_T06");

    /**
     * Item copy of every seeded goal: a shield with 2 charges (US-9474 T03).
     */
    protected static final String SEEDED_ITEM_NAME = "Escudo de la meta";

    /**
     * Error type prefix of every business error.
     */
    private static final String ERROR_TYPE = "https://tpi.utn.frc/errors/";

    /**
     * Parser of the response bodies.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @MockitoBean
    protected CourseCohortClient courseCohortClient;

    @MockitoSpyBean
    protected GoalHoldEventHandler goalHoldEventHandler;

    @MockitoSpyBean
    protected AccountingCollectivePurchaseEventHandler collectivePurchaseEventHandler;

    @MockitoSpyBean
    protected GoalNotificationPublisher goalNotificationPublisher;

    @LocalServerPort
    protected int port;

    @Autowired
    protected GoalRepository goalRepository;

    @Autowired
    protected GoalContributionRepository goalContributionRepository;

    @Autowired
    protected GoalContributionRequestRepository goalContributionRequestRepository;

    @Autowired
    protected OutboxEventRepository outboxEventRepository;

    @Autowired
    protected MockBankBalances mockBankBalances;

    /**
     * Real HTTP client pointed at the running server.
     */
    protected RestClient client;

    /**
     * Goals created by the current test, cleaned up after it.
     */
    protected final List<Long> goalIds = new ArrayList<>();

    /**
     * Gates opened after the current test, so no loopback thread stays blocked.
     */
    private final List<CountDownLatch> gates = new ArrayList<>();

    @BeforeEach
    void setUpSupport() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        doAnswer(invocation -> isForfeitAnswer(invocation.getArgument(0)) ? invocation.callRealMethod() : null)
                .when(collectivePurchaseEventHandler).handle(any());
    }

    /**
     * Tells whether a collective charge answer belongs to a {@code FORFEITING}
     * goal: those always reach the goal, so the US-9475 forfeit flows run
     * while the settlement answers stay muted.
     *
     * @param envelope the answer
     * @return {@code true} for a forfeit answer
     */
    private boolean isForfeitAnswer(EventEnvelope<CollectivePurchaseEventDto> envelope) {
        if (envelope == null || envelope.payload() == null || envelope.payload().orderId() == null) {
            return false;
        }
        return goalRepository.findByGoalRef(UUID.fromString(envelope.payload().orderId()))
                .map(goal -> goal.getStatus() == GoalStatus.FORFEITING)
                .orElse(false);
    }

    /**
     * Lets the mock bank's answer to the collective charge reach the goal
     * (US-9474 T02). Every test starts with the settlement answers muted, so
     * a goal that reaches its target stays {@code SETTLING}, as the
     * contribution tests expect; forfeit answers always pass.
     */
    protected void answerCollectiveCharges() {
        doCallRealMethod().when(collectivePurchaseEventHandler).handle(any());
    }

    /**
     * Hands an answer to the collective charge straight to its real handler,
     * as Accounting would deliver it (US-9474 T03), e.g. to redeliver it.
     *
     * @param envelope the answer
     */
    protected void deliverCollectiveAnswer(EventEnvelope<CollectivePurchaseEventDto> envelope) {
        answerCollectiveCharges();
        collectivePurchaseEventHandler.handle(envelope);
    }

    /**
     * Holds back the mock bank's answer to the collective charge until the
     * returned gate is opened, then applies it for real (US-9474 T06). The
     * spy sits before the handler's transaction, so the test may change the
     * goal meanwhile. The gate is also opened after the test.
     *
     * @return the gate to open
     */
    protected CountDownLatch holdBackCollectiveAnswers() {
        CountDownLatch gate = new CountDownLatch(1);
        gates.add(gate);
        MockBankHoldClient.holdBackCollectiveDelivery(gate);
        doAnswer(invocation -> {
            assertThat(gate.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("the gate is opened").isTrue();
            return invocation.callRealMethod();
        }).when(collectivePurchaseEventHandler).handle(any());
        return gate;
    }

    @AfterEach
    void cleanUpSupport() {
        MockBankHoldClient.clearCollectiveDeliveryGate();
        gates.forEach(CountDownLatch::countDown);
        awaitNoAnswerPending();
        List<Long> contributionIds = goalContributionRepository.findAll().stream()
                .filter(row -> goalIds.contains(row.getGoalId()))
                .map(GoalContributionEntity::getId)
                .toList();
        outboxEventRepository.deleteAll(outboxEventRepository.findAll().stream()
                .filter(row -> (OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                        && contributionIds.contains(row.getAggregateId()))
                        || (OutboxEventEntity.AGGREGATE_GOAL.equals(row.getAggregateType())
                        && goalIds.contains(row.getAggregateId())))
                .toList());
        goalContributionRequestRepository.deleteAll(goalContributionRequestRepository.findAll().stream()
                .filter(row -> goalIds.contains(row.getGoalId()))
                .toList());
        goalContributionRepository.deleteAllById(contributionIds);
        goalRepository.deleteAllById(goalIds);
    }

    /**
     * Waits until no contribution of this test's goals waits for an answer
     * the mock bank will still send, so no late answer writes over the rows
     * being deleted. The timeout sentinel never gets one.
     */
    private void awaitNoAnswerPending() {
        try {
            await().atMost(WAIT).until(() -> goalContributionRepository.findAll().stream()
                    .filter(row -> goalIds.contains(row.getGoalId()))
                    .filter(row -> !MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID.equals(row.getStudentId()))
                    .noneMatch(row -> row.getStatus().isInFlight()));
        } catch (ConditionTimeoutException ex) {
            // The test already failed or left an answer pending: clean up anyway.
        }
    }

    /**
     * Posts a contribution as the given student, never throwing on an error
     * status: the assertions decide what each status means.
     *
     * @param courseId course of the goal
     * @param goalId goal to contribute to
     * @param studentId requester, sent as {@code X-User-Id}
     * @param amount coins asked for
     * @param key idempotency key
     * @return the raw response
     */
    protected ResponseEntity<String> contribute(String courseId, Long goalId, String studentId, long amount,
            String key) {
        return client.post()
                .uri("/api/market/courses/{courseId}/goals/{goalId}/contributions", courseId, goalId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, studentId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount, "idempotency_key", key))
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(String.class);
    }

    /**
     * Patches a goal's target amount as its professor (US-9474 T01), never
     * throwing on an error status.
     *
     * @param courseId course of the goal
     * @param goalId goal to edit
     * @param targetAmount new target amount
     * @return the raw response
     */
    protected ResponseEntity<String> lowerTarget(String courseId, Long goalId, long targetAmount) {
        return client.patch()
                .uri("/api/market/courses/{courseId}/goals/{goalId}", courseId, goalId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("target_amount", targetAmount))
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(String.class);
    }

    /**
     * Posts a direct purchase of an offer as the given student, never
     * throwing on an error status.
     *
     * @param courseId course of the offer
     * @param offerId offer to buy
     * @param studentId requester, sent as {@code X-User-Id}
     * @return the raw response
     */
    protected ResponseEntity<String> purchase(String courseId, Long offerId, String studentId) {
        return client.post()
                .uri("/api/market/courses/{courseId}/orders", courseId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, studentId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("offer_id", offerId, "idempotency_key", UUID.randomUUID().toString()))
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(String.class);
    }

    /**
     * Posts a goal cancellation as the given professor, never throwing on
     * an error status.
     *
     * @param courseId course of the goal
     * @param goalId goal to cancel
     * @param professorId requester, sent as {@code X-User-Id}
     * @return the raw response
     */
    protected ResponseEntity<String> cancelGoal(String courseId, Long goalId, String professorId) {
        return client.post()
                .uri("/api/market/courses/{courseId}/goals/{goalId}/cancel", courseId, goalId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, professorId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(String.class);
    }

    /**
     * Parses a response body.
     *
     * @param response the response
     * @return its JSON body
     */
    protected static JsonNode json(ResponseEntity<String> response) {
        return JSON.readTree(response.getBody());
    }

    /**
     * Reads an amount of a response body.
     *
     * @param response the response
     * @param field the snake_case field
     * @return the amount
     */
    protected static BigDecimal amount(ResponseEntity<String> response, String field) {
        return json(response).path(field).decimalValue();
    }

    /**
     * Asserts that a response is a business error with the given slug.
     *
     * @param response the response
     * @param status expected HTTP status
     * @param slug expected error slug, the end of {@code type}
     */
    protected static void assertError(ResponseEntity<String> response, int status, String slug) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(status);
        assertThat(json(response).path("type").asString()).isEqualTo(ERROR_TYPE + slug);
    }

    /**
     * A new student id the Cursos stub treats as enrolled, unique so mock
     * balances and contribution rows never cross between tests.
     *
     * @return the student id
     */
    protected static String newStudent() {
        return TestUsers.id("student-t06-" + UUID.randomUUID().toString().substring(0, 8));
    }

    /**
     * Saves an open FREE goal whose committed amount is already confirmed.
     *
     * @param courseId course of the goal
     * @param target target amount
     * @param committed committed and confirmed amount of earlier contributors
     * @param cap maximum per student, or {@code null} for none
     * @return the goal id
     */
    protected Long freeGoal(String courseId, long target, long committed, Long cap) {
        return save(goal(courseId, target, committed)
                .contributionMode(GoalContributionMode.FREE)
                .maxPerStudent(cap == null ? null : BigDecimal.valueOf(cap))
                .build());
    }

    /**
     * Saves an open FIXED goal whose committed amount is already confirmed.
     *
     * @param courseId course of the goal
     * @param target target amount
     * @param committed committed and confirmed amount of earlier contributors
     * @param fee fixed amount each student pays
     * @return the goal id
     */
    protected Long fixedGoal(String courseId, long target, long committed, long fee) {
        return save(goal(courseId, target, committed)
                .contributionMode(GoalContributionMode.FIXED)
                .fixedAmount(BigDecimal.valueOf(fee))
                .build());
    }

    /**
     * Saves an open FREE goal with an external benefit and nothing committed
     * (US-9474 T06).
     *
     * @param courseId course of the goal
     * @param target target amount
     * @return the goal id
     */
    protected Long externalGoal(String courseId, long target) {
        return save(goal(courseId, target, 0)
                .contributionMode(GoalContributionMode.FREE)
                .benefitType(GoalBenefitType.EXTERNAL)
                .itemType(null)
                .itemName(null)
                .itemConfiguration(null)
                .externalBenefitTitle("Clase de repaso para el curso")
                .build());
    }

    private Long save(GoalEntity goal) {
        Long goalId = goalRepository.save(goal).getId();
        goalIds.add(goalId);
        return goalId;
    }

    private static GoalEntity.GoalEntityBuilder goal(String courseId, long target, long committed) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .professorId(PROFESSOR_ID)
                .goalRef(UUID.randomUUID())
                .title("Meta colectiva de punta a punta")
                .benefitType(GoalBenefitType.ITEM)
                .itemType(ItemType.SHIELD)
                .itemName(SEEDED_ITEM_NAME)
                .itemConfiguration("{\"charges\":2,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}")
                .targetAmount(BigDecimal.valueOf(target))
                .committedAmount(BigDecimal.valueOf(committed))
                .confirmedAmount(BigDecimal.valueOf(committed))
                .contributorsCount(committed > 0 ? SEEDED_CONTRIBUTORS : 0)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalStatus.OPEN)
                .deleted(false);
    }

    /**
     * Runs the calls at the same time, each on its own thread, released
     * together once every thread is ready.
     *
     * @param racers number of threads
     * @param call the call of each racer, given its index
     * @return the responses, in racer order
     * @throws InterruptedException if interrupted while waiting
     */
    protected static List<ResponseEntity<String>> race(int racers, IntFunction<ResponseEntity<String>> call)
            throws InterruptedException {
        CountDownLatch ready = new CountDownLatch(racers);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(racers);
        try {
            List<Future<ResponseEntity<String>>> futures = new ArrayList<>();
            for (int i = 0; i < racers; i++) {
                int racer = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!start.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for the race start");
                    }
                    return call.apply(racer);
                }));
            }
            assertThat(ready.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("every racer is ready").isTrue();
            start.countDown();
            List<ResponseEntity<String>> responses = new ArrayList<>();
            for (Future<ResponseEntity<String>> future : futures) {
                try {
                    responses.add(future.get(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
                } catch (Exception ex) {
                    throw new IllegalStateException("A racer failed or timed out", ex);
                }
            }
            return responses;
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    /**
     * Holds back every hold-create answer of the mock bank (granted or
     * rejected) until the returned gate is opened, then applies it for real.
     * The spy sits before {@code GoalHoldEventHandlerImpl} locks the goal,
     * so the test may change the goal meanwhile. The gate is also opened
     * after the test.
     *
     * @return the gate to open
     */
    protected CountDownLatch holdBackBankAnswers() {
        CountDownLatch gate = new CountDownLatch(1);
        gates.add(gate);
        doAnswer(invocation -> {
            assertThat(gate.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("the gate is opened").isTrue();
            return invocation.callRealMethod();
        }).when(goalHoldEventHandler).applyHoldResult(any(), any());
        return gate;
    }

    /**
     * Waits until a contribution reaches the given status.
     *
     * @param contributionId the contribution
     * @param status expected status
     */
    protected void awaitStatus(Long contributionId, GoalContributionStatus status) {
        await().atMost(WAIT).untilAsserted(() -> assertThat(contribution(contributionId).getStatus())
                .isEqualTo(status));
    }

    /**
     * Waits until a goal shows the given amounts and contributors.
     *
     * @param goalId the goal
     * @param committed expected committed amount
     * @param confirmed expected confirmed amount
     * @param contributors expected contributors count
     */
    protected void awaitGoal(Long goalId, long committed, long confirmed, int contributors) {
        await().atMost(WAIT).untilAsserted(() -> assertGoal(goalId, committed, confirmed, contributors));
    }

    /**
     * Asserts a goal's amounts and contributors now.
     *
     * @param goalId the goal
     * @param committed expected committed amount
     * @param confirmed expected confirmed amount
     * @param contributors expected contributors count
     */
    protected void assertGoal(Long goalId, long committed, long confirmed, int contributors) {
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        assertThat(goal.getCommittedAmount()).as("committed").isEqualByComparingTo(BigDecimal.valueOf(committed));
        assertThat(goal.getConfirmedAmount()).as("confirmed").isEqualByComparingTo(BigDecimal.valueOf(confirmed));
        assertThat(goal.getContributorsCount()).as("contributors").isEqualTo(contributors);
    }

    /**
     * Reads a goal's committed amount.
     *
     * @param goalId the goal
     * @return the committed amount
     */
    protected BigDecimal committedOf(Long goalId) {
        return goalRepository.findById(goalId).orElseThrow().getCommittedAmount();
    }

    /**
     * Reads a contribution.
     *
     * @param contributionId the contribution
     * @return the row
     */
    protected GoalContributionEntity contribution(Long contributionId) {
        return goalContributionRepository.findById(contributionId).orElseThrow();
    }

    /**
     * Contribution rows of a goal.
     *
     * @param goalId the goal
     * @return its rows
     */
    protected List<GoalContributionEntity> contributionsOf(Long goalId) {
        return goalContributionRepository.findAll().stream()
                .filter(row -> goalId.equals(row.getGoalId()))
                .toList();
    }

    /**
     * Idempotency records of a goal.
     *
     * @param goalId the goal
     * @return its records
     */
    protected List<GoalContributionRequestEntity> requestsOf(Long goalId) {
        return goalContributionRequestRepository.findAll().stream()
                .filter(row -> goalId.equals(row.getGoalId()))
                .toList();
    }

    /**
     * Outbox commands of a contribution with the given type.
     *
     * @param contributionId the contribution
     * @param eventType the command type
     * @return the matching rows
     */
    protected List<OutboxEventEntity> commandsOf(Long contributionId, String eventType) {
        return outboxEventRepository.findByAggregateIdAndEventType(contributionId, eventType).stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType()))
                .toList();
    }

    /**
     * Message key every command of a goal's contributions carries:
     * {@code course_id:order_id} (DEC-029, Q-026 #10).
     *
     * @param goalId the goal
     * @return the goal's collective key
     */
    protected String collectiveKeyOf(Long goalId) {
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        return goal.getCourseId() + ":" + goal.getGoalRef();
    }

    /**
     * Outbox commands of a goal itself (aggregate {@code GOAL}) with the
     * given type (US-9474 T01).
     *
     * @param goalId the goal
     * @param eventType the command type
     * @return the matching rows
     */
    protected List<OutboxEventEntity> goalCommandsOf(Long goalId, String eventType) {
        return outboxEventRepository.findByAggregateIdAndEventType(goalId, eventType).stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL.equals(row.getAggregateType()))
                .toList();
    }

    /**
     * Hold-create commands of every contribution of a goal.
     *
     * @param goalId the goal
     * @return the matching rows
     */
    protected List<OutboxEventEntity> holdCommandsOf(Long goalId) {
        return contributionsOf(goalId).stream()
                .flatMap(row -> commandsOf(row.getId(), "HOLD_CREATE_REQUESTED").stream())
                .toList();
    }
}
