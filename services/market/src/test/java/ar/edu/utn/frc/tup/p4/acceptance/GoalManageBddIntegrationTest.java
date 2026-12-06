package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankBalances;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRequestRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end BDD integration tests for collective goal management (US-9465 T06).
 *
 * <p>Validates the core business scenarios through the full Spring Security filter chain,
 * gateway identity propagation, controller parsing, business service validation (D12),
 * JPA persistence, and RFC 9457 error contracts:
 * <ol>
 *   <li>FREE goal created with publish: true transition directly to OPEN with published_at and valid closes_at.</li>
 *   <li>OPEN goal with 300 committed, PATCH target to 200 is rejected with 409 goal-edit-not-allowed.</li>
 *   <li>Discarded draft goal returns 404 on subsequent lookups and is excluded from
 *       {@code GoalRepository.findByCourseIdAndDeletedFalse}.</li>
 * </ol>
 * </p>
 */
@SpringBootTest
@Tag("integration")
@DisplayName("US-9465 T06: Tests de integración BDD para la gestión de metas colectivas")
class GoalManageBddIntegrationTest {

    private static final String COURSE_ID = "COURSE_BDD_GOAL_2026";
    private static final String PROFESSOR_ID = TestUsers.id("prof-bdd-100");
    private static final String BASE_URL = "/api/market/courses/{courseId}/goals";
    private static final String GOAL_URL = BASE_URL + "/{goalId}";

    private final ObjectMapper objectMapper = RestWire.requestMapper();

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository goalContributionRepository;

    @Autowired
    private GoalContributionRequestRepository goalContributionRequestRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private MockBankBalances mockBankBalances;

    @Autowired
    private GoalProperties goalProperties;

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    /**
     * Bulk deletes skip the version check, so a goal that the work started by
     * a scenario updates after its last assertion is still removed.
     */
    @AfterEach
    void tearDown() {
        outboxEventRepository.deleteAllInBatch();
        goalContributionRequestRepository.deleteAllInBatch();
        goalContributionRepository.deleteAllInBatch();
        goalRepository.deleteAllInBatch();
    }

    @Test
    @DisplayName("BDD Escenario 1: Meta FREE creada con publish=true pasa a OPEN con published_at y closes_at válido")
    void bddScenario1_createFreeGoalWithPublishTrue_opensImmediately() throws Exception {
        LocalDateTime expectedDeadline = LocalDateTime.now().plusDays(25);
        GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                .title("Servidor Cloud de Pruebas")
                .description("Meta colectiva para desplegar base de datos de pruebas")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(new GoalExternalBenefitDto("Instancia Cloud", "Acceso SSH para la cohorte", null))
                .targetAmount(new BigDecimal("1200.00"))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("25.00"))
                .maxPerStudent(new BigDecimal("300.00"))
                .closesAt(expectedDeadline)
                .onFailure(GoalFailurePolicy.REFUND)
                .publish(Boolean.TRUE)
                .build();

        MvcResult result = mockMvc.perform(post(BASE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.published_at").isNotEmpty())
                .andExpect(jsonPath("$.closes_at").isNotEmpty())
                .andExpect(jsonPath("$.target_amount").value(1200.00))
                .andExpect(jsonPath("$.committed_amount").value(0))
                .andExpect(jsonPath("$.confirmed_amount").value(0))
                .andExpect(jsonPath("$.contributors_count").value(0))
                .andExpect(jsonPath("$.has_contributions").value(false))
                .andReturn();

        JsonNode responseNode = objectMapper.readTree(result.getResponse().getContentAsString());
        Long createdGoalId = responseNode.get("goal_id").asLong();
        assertThat(createdGoalId).isPositive();

        Optional<GoalEntity> persisted = goalRepository.findById(createdGoalId);
        assertThat(persisted).isPresent();
        GoalEntity goal = persisted.get();
        assertThat(goal.getCourseId()).isEqualTo(COURSE_ID);
        assertThat(goal.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(goal.getPublishedAt()).isNotNull();
        assertThat(goal.getClosesAt()).isNotNull();
        assertThat(goal.getClosesAt()).isAfter(goal.getPublishedAt());
        assertThat(goal.getDeleted()).isFalse();
    }

    @Test
    @DisplayName("BDD Escenario 2: Meta OPEN con 300 comprometidos, PATCH target a 200 rechaza con 409 goal-edit-not-allowed")
    void bddScenario2_openGoalWithCommitted300_patchTargetTo200_returns409Conflict() throws Exception {
        GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title("Meta comunitaria abierta")
                .description("Meta con aportes activos")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Servidor")
                .targetAmount(new BigDecimal("500.00"))
                .committedAmount(new BigDecimal("300.00"))
                .confirmedAmount(new BigDecimal("300.00"))
                .contributorsCount(2)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("300.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(20))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
        GoalEntity saved = goalRepository.save(openGoal);
        Long goalId = saved.getId();

        GoalUpdateRequestDto updateRequest = GoalUpdateRequestDto.builder()
                .targetAmount(new BigDecimal("200.00"))
                .build();

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, goalId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-edit-not-allowed"))
                .andExpect(jsonPath("$.errors[0].field").value("target_amount"));

        GoalEntity unchanged = goalRepository.findById(goalId).orElseThrow();
        assertThat(unchanged.getTargetAmount()).isEqualByComparingTo(new BigDecimal("500.00"));
        assertThat(unchanged.getCommittedAmount()).isEqualByComparingTo(new BigDecimal("300.00"));
    }

    @Test
    @DisplayName("BDD Escenario 3: Borrador descartado retorna 404 y no aparece en findByCourseIdAndDeletedFalse")
    void bddScenario3_discardedDraft_returns404AndExcludedFromActiveListing() throws Exception {
        GoalEntity draftGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title("Meta borrador para descartar")
                .description("Descripción borrador")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio borrador")
                .targetAmount(new BigDecimal("600.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("200.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(15))
                .status(GoalStatus.DRAFT)
                .deleted(false)
                .build();
        GoalEntity savedDraft = goalRepository.save(draftGoal);
        Long draftId = savedDraft.getId();

        mockMvc.perform(delete(GOAL_URL, COURSE_ID, draftId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete(GOAL_URL, COURSE_ID, draftId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-not-found"));

        Page<GoalEntity> activeGoals = goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, 
                COURSE_ID, PageRequest.of(0, 10));
        assertThat(activeGoals.getContent())
                .noneMatch(g -> g.getId().equals(draftId));

        Optional<GoalEntity> activeById = goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, draftId, COURSE_ID);
        assertThat(activeById).isEmpty();

        GoalEntity discardedEntity = goalRepository.findById(draftId).orElseThrow();
        assertThat(discardedEntity.getDeleted()).isTrue();
        assertThat(discardedEntity.getStatus()).isEqualTo(GoalStatus.DRAFT);
    }

    @Test
    @DisplayName("BDD Escenario 4: Meta OPEN con aportes reales; profesor extiende una semana -> 202 Accepted -> loopback confirma HOLDS_EXPIRY_EXTENDED -> closes_at y holds actualizados (US-9477 / D20)")
    void bddScenario4_openGoalWithContributions_extendOneWeek_confirmsAndUpdatesClosesAt() throws Exception {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime originalClosesAt = now.plusDays(3);
        LocalDateTime extendedClosesAt = originalClosesAt.plusWeeks(1);

        GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title("Meta con aportes para extender")
                .description("Meta comunitaria")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Servidor")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("300.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .publishedAt(now.minusDays(2))
                .closesAt(originalClosesAt)
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
        GoalEntity saved = goalRepository.save(openGoal);
        Long goalId = saved.getId();

        // 1. Crear aporte real por el flujo de contribucion
        String studentId = TestUsers.id("student-bdd-1");
        GoalContributionRequestDto contributionRequest = new GoalContributionRequestDto(
                new BigDecimal("200.00"), "idem-key-s4-" + goalId);

        mockMvc.perform(post(BASE_URL + "/{goalId}/contributions", COURSE_ID, goalId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, studentId)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(contributionRequest)))
                .andExpect(status().isAccepted());

        // 2. Esperar que el hold sea otorgado y la contribucion pase a HELD
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            List<GoalContributionEntity> contributions = goalContributionRepository.findByGoalId(goalId);
            assertThat(contributions).isNotEmpty();
            assertThat(contributions.get(0).getStatus()).isEqualTo(GoalContributionStatus.HELD);
            assertThat(contributions.get(0).getHoldId()).isNotNull();
        });

        GoalContributionEntity contribution = goalContributionRepository.findByGoalId(goalId).get(0);
        String holdId = contribution.getHoldId();
        assertThat(mockBankBalances.expiresAtOf(holdId)).isPresent();

        // 3. Ejecutar el PATCH del profesor
        GoalUpdateRequestDto updateRequest = GoalUpdateRequestDto.builder()
                .closesAt(extendedClosesAt)
                .build();

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, goalId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.goal_id").value(goalId))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.has_contributions").value(true))
                .andExpect(jsonPath("$.pending_closes_at").isNotEmpty());

        // 4. Verificar el comando publicado en outbox
        Instant expectedHoldExpiresAt = extendedClosesAt.plus(goalProperties.getHoldTtlMargin())
                .toInstant(ZoneOffset.UTC);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            List<OutboxEventEntity> commands = outboxEventRepository.findByAggregateIdAndEventType(
                    goalId, "HOLD_EXPIRY_EXTEND_REQUESTED");
            assertThat(commands).isNotEmpty();
            OutboxEventEntity command = commands.get(commands.size() - 1);
            assertThat(command.getPayload())
                    .contains("\"order_id\":\"" + saved.getGoalRef() + "\"")
                    .contains("\"course_id\":\"" + COURSE_ID + "\"")
                    .contains("\"new_expires_at\":");
        });

        // 5. Esperar confirmacion de loopback (closes_at actualizado, pending_closes_at null)
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            GoalEntity reloaded = goalRepository.findById(goalId).orElseThrow();
            assertThat(reloaded.getClosesAt()).isEqualTo(extendedClosesAt);
            assertThat(reloaded.getPendingClosesAt()).isNull();
            assertThat(reloaded.getPendingClosesAtRequestedAt()).isNull();
        });

        // 6. Verificar que el vencimiento del hold en el banco mock sea nuevo cierre + margen, en UTC
        assertThat(mockBankBalances.expiresAtOf(holdId)).hasValue(expectedHoldExpiresAt);
    }

    @Test
    @DisplayName("BDD Escenario 5: Extensión de closes_at que supera los 2 meses desde published_at -> 400 goal-duration-exceeded (US-9477 / D23)")
    void bddScenario5_extensionExceedingMaxDuration_returns400GoalDurationExceeded() throws Exception {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime publishedAt = now.minusDays(5);
        LocalDateTime originalClosesAt = now.plusDays(10);
        LocalDateTime invalidClosesAt = publishedAt.plusMonths(2).plusDays(2);

        GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title("Meta con aportes")
                .description("Meta comunitaria")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Servidor")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(new BigDecimal("300.00"))
                .confirmedAmount(new BigDecimal("300.00"))
                .contributorsCount(2)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("300.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .publishedAt(publishedAt)
                .closesAt(originalClosesAt)
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
        GoalEntity saved = goalRepository.save(openGoal);
        Long goalId = saved.getId();

        GoalUpdateRequestDto updateRequest = GoalUpdateRequestDto.builder()
                .closesAt(invalidClosesAt)
                .build();

        mockMvc.perform(patch(GOAL_URL, COURSE_ID, goalId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/goal-duration-exceeded"))
                .andExpect(jsonPath("$.errors[0].field").value("closes_at"));

        GoalEntity reloaded = goalRepository.findById(goalId).orElseThrow();
        assertThat(reloaded.getClosesAt()).isEqualTo(originalClosesAt);
        assertThat(reloaded.getPendingClosesAt()).isNull();
    }

    @Test
    @DisplayName("BDD Escenario 6: Dos peticiones concurrentes de extensión sobre la misma meta -> un 202, un 409 y un solo comando publicado (US-9477 / D20)")
    void bddScenario6_concurrentClosesAtExtension_one202One409AndSingleCommand() throws Exception {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime originalClosesAt = now.plusDays(3);
        LocalDateTime extendedClosesAt1 = originalClosesAt.plusWeeks(1);
        LocalDateTime extendedClosesAt2 = originalClosesAt.plusWeeks(2);

        GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title("Meta concurrencia closes_at")
                .description("Meta comunitaria para prueba de concurrencia")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Servidor")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("300.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .publishedAt(now.minusDays(2))
                .closesAt(originalClosesAt)
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
        GoalEntity saved = goalRepository.save(openGoal);
        Long goalId = saved.getId();

        String studentId = TestUsers.id("student-bdd-conc");
        GoalContributionRequestDto contributionRequest = new GoalContributionRequestDto(
                new BigDecimal("150.00"), "idem-key-s6-" + goalId);

        mockMvc.perform(post(BASE_URL + "/{goalId}/contributions", COURSE_ID, goalId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, studentId)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(contributionRequest)))
                .andExpect(status().isAccepted());

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            List<GoalContributionEntity> contributions = goalContributionRepository.findByGoalId(goalId);
            assertThat(contributions).isNotEmpty();
            assertThat(contributions.get(0).getStatus()).isEqualTo(GoalContributionStatus.HELD);
        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch readyGate = new CountDownLatch(2);
        CountDownLatch startGate = new CountDownLatch(1);

        GoalUpdateRequestDto request1 = GoalUpdateRequestDto.builder().closesAt(extendedClosesAt1).build();
        GoalUpdateRequestDto request2 = GoalUpdateRequestDto.builder().closesAt(extendedClosesAt2).build();

        Callable<Integer> patch1 = () -> {
            readyGate.countDown();
            startGate.await(10, TimeUnit.SECONDS);
            MvcResult res = mockMvc.perform(patch(GOAL_URL, COURSE_ID, goalId)
                            .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                            .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                            .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request1)))
                    .andReturn();
            return res.getResponse().getStatus();
        };

        Callable<Integer> patch2 = () -> {
            readyGate.countDown();
            startGate.await(10, TimeUnit.SECONDS);
            MvcResult res = mockMvc.perform(patch(GOAL_URL, COURSE_ID, goalId)
                            .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                            .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                            .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request2)))
                    .andReturn();
            return res.getResponse().getStatus();
        };

        Future<Integer> f1 = pool.submit(patch1);
        Future<Integer> f2 = pool.submit(patch2);

        assertThat(readyGate.await(10, TimeUnit.SECONDS)).isTrue();
        startGate.countDown();

        int status1 = f1.get(10, TimeUnit.SECONDS);
        int status2 = f2.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        List<Integer> statuses = List.of(status1, status2);
        assertThat(statuses).containsExactlyInAnyOrder(202, 409);

        List<OutboxEventEntity> commands = outboxEventRepository.findByAggregateIdAndEventType(
                goalId, "HOLD_EXPIRY_EXTEND_REQUESTED");
        assertThat(commands).hasSize(1);
    }
}
