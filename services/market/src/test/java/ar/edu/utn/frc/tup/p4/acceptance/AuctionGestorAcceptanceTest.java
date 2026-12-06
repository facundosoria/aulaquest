package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-to-H2 acceptance of the course GESTOR acting as a professor on auctions (US-8394 T02, Task-8409,
 * DEC-037). The real Cursos membership gate runs; only the Cursos client is stubbed.
 */
@SpringBootTest
@DisplayName("Auctions: the course GESTOR acts as a professor (US-8394 T02, DEC-037)")
class AuctionGestorAcceptanceTest {

    private static final String COURSE_ID = "T8409_GESTOR";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String SHIELD = "t8409-gestor-shield";
    private static final String GESTOR_ID = TestUsers.id("gestor-1");
    private static final String GESTOR = "GESTOR";
    private static final String LAUNCH = "{\"lot\":{\"template_id\":\"" + SHIELD + "\"},\"mode\":\"VISIBLE\","
            + "\"duration_minutes\":60,\"final_phase_minutes\":5,\"base_amount\":10}";
    private static final String DRAFT = "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"" + SHIELD + "\"}}";
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final String READ_ONLY = "MARKET_PROFESSOR_READ_ONLY";
    private static final String NOT_ASSIGNED = "MARKET_PROFESSOR_NOT_ASSIGNED";

    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private BaseTemplateRepository templates;
    @Autowired private AuctionRepository auctions;

    private MockMvc mvc;
    private Long templateId;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.of(COHORT_END));
        templateId = templates.saveAndFlush(BaseTemplateEntity.builder()
                .templateId(SHIELD).itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream().filter(auction -> COURSE_ID.equals(auction.getCourseId()))
                .forEach(auctions::delete);
        templates.deleteById(templateId);
    }

    @Test
    void writingGestor_launchesAnAuctionDirectly() throws Exception {
        member(MembershipRole.GESTOR, true);

        send(HttpMethod.POST, BASE_URL, LAUNCH, GESTOR)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"));
        AuctionEntity stored = onlyStored();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(stored.isSnapshotFrozen()).isTrue();
    }

    @Test
    void writingGestor_createsADraft() throws Exception {
        member(MembershipRole.GESTOR, true);

        send(HttpMethod.POST, BASE_URL + "/drafts", DRAFT, GESTOR)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"));
        AuctionEntity stored = onlyStored();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(stored.getCreatedBy()).isEqualTo(GESTOR_ID);
    }

    @Test
    void writingGestor_editsADraft() throws Exception {
        member(MembershipRole.GESTOR, true);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        send(HttpMethod.PATCH, BASE_URL + "/" + draft.getId(),
                "{\"base_amount\":20,\"version\":" + draft.getVersion() + "}", GESTOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base_amount").value(20));
        AuctionEntity stored = auctions.findById(draft.getId()).orElseThrow();
        assertThat(stored.getBaseAmount()).isEqualByComparingTo("20");
        assertThat(stored.getVersion()).isEqualTo(draft.getVersion() + 1);
    }

    @Test
    void writingGestor_schedulesADraft() throws Exception {
        member(MembershipRole.GESTOR, true);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        send(HttpMethod.POST, BASE_URL + "/" + draft.getId() + "/schedule", scheduleBody(draft), GESTOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"));
        AuctionEntity stored = auctions.findById(draft.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.SCHEDULED);
        assertThat(stored.getScheduledStartAt()).isEqualTo(START);
    }

    @Test
    void writingGestor_cancelsADraft() throws Exception {
        member(MembershipRole.GESTOR, true);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        send(HttpMethod.POST, BASE_URL + "/" + draft.getId() + "/cancel",
                "{\"version\":" + draft.getVersion() + "}", GESTOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(auctions.findById(draft.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"launch", "draft", "patch", "schedule", "cancel"})
    void gestorWithoutWriteFlag_isReadOnlyOnEveryWrite(String write) throws Exception {
        member(MembershipRole.GESTOR, false);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        writeAs(write, draft, GESTOR)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(READ_ONLY));
        assertUntouched(draft);
    }

    @Test
    void gestorWithUnknownWriteFlag_isReadOnly() throws Exception {
        when(cohorts.findMembership(COURSE_ID, GESTOR_ID))
                .thenReturn(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.GESTOR, true, null));

        send(HttpMethod.POST, BASE_URL + "/drafts", DRAFT, GESTOR)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(READ_ONLY));
        assertThat(stored()).isEmpty();
    }

    @Test
    void readOnlyGestor_readsTheDetailOfAnAuction() throws Exception {
        member(MembershipRole.GESTOR, false);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        send(HttpMethod.GET, BASE_URL + "/" + draft.getId(), null, GESTOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(draft.getId().toString()))
                .andExpect(jsonPath("$.version").value(draft.getVersion()));
    }

    @Test
    void readOnlyGestor_listsTheDraftsOfTheCourse() throws Exception {
        member(MembershipRole.GESTOR, false);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        send(HttpMethod.GET, BASE_URL + "/drafts", null, GESTOR)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(draft.getId().toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"launch", "draft", "patch", "schedule", "cancel", "detail", "list"})
    void gestorRoleWithoutCursosMembership_isRejected(String call) throws Exception {
        when(cohorts.findMembership(COURSE_ID, GESTOR_ID)).thenReturn(CohortMembership.none());
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        callAs(call, draft, GESTOR)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(NOT_ASSIGNED));
        assertUntouched(draft);
    }

    @ParameterizedTest
    @ValueSource(strings = {"launch", "draft", "patch", "schedule", "cancel", "detail", "list"})
    void gestorRole_neverBypassesTheCourseLikeAdmin(String call) throws Exception {
        member(MembershipRole.STUDENT, false);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        callAs(call, draft, GESTOR)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(NOT_ASSIGNED));
        assertUntouched(draft);
    }

    @Test
    void adminRole_stillBypassesTheCourseAssignment() throws Exception {
        member(MembershipRole.STUDENT, false);

        send(HttpMethod.POST, BASE_URL + "/drafts", DRAFT, "ADMIN")
                .andExpect(status().isCreated());
        assertThat(stored()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"draft", "detail", "list"})
    void studentRole_isStillRejected(String call) throws Exception {
        when(cohorts.findMembership(COURSE_ID, GESTOR_ID))
                .thenReturn(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, false));
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        callAs(call, draft, "STUDENT").andExpect(status().isForbidden());
        assertUntouched(draft);
    }

    @ParameterizedTest
    @ValueSource(strings = {"draft", "detail", "list"})
    void professorRoleWithStudentMembership_isStillRejected(String call) throws Exception {
        when(cohorts.findMembership(COURSE_ID, GESTOR_ID))
                .thenReturn(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, false));
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        callAs(call, draft, "PROFESSOR")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(NOT_ASSIGNED));
        assertUntouched(draft);
    }

    private void member(MembershipRole role, boolean canWrite) {
        when(cohorts.findMembership(COURSE_ID, GESTOR_ID))
                .thenReturn(new CohortMembership(CohortStatus.ACTIVE, role, true, canWrite));
    }

    private ResultActions callAs(String call, AuctionEntity draft, String roles) throws Exception {
        return switch (call) {
            case "detail" -> send(HttpMethod.GET, BASE_URL + "/" + draft.getId(), null, roles);
            case "list" -> send(HttpMethod.GET, BASE_URL + "/drafts", null, roles);
            default -> writeAs(call, draft, roles);
        };
    }

    private ResultActions writeAs(String write, AuctionEntity draft, String roles) throws Exception {
        UUID id = draft.getId();
        String version = "{\"version\":" + draft.getVersion() + "}";
        return switch (write) {
            case "launch" -> send(HttpMethod.POST, BASE_URL, LAUNCH, roles);
            case "draft" -> send(HttpMethod.POST, BASE_URL + "/drafts", DRAFT, roles);
            case "patch" -> send(HttpMethod.PATCH, BASE_URL + "/" + id,
                    "{\"base_amount\":20,\"version\":" + draft.getVersion() + "}", roles);
            case "schedule" -> send(HttpMethod.POST, BASE_URL + "/" + id + "/schedule", scheduleBody(draft), roles);
            case "cancel" -> send(HttpMethod.POST, BASE_URL + "/" + id + "/cancel", version, roles);
            default -> throw new IllegalArgumentException(write);
        };
    }

    private ResultActions send(HttpMethod method, String url, String body, String roles) throws Exception {
        var builder = body == null ? get(url) : request(method, url)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(builder.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, GESTOR_ID)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, roles));
    }

    private static String scheduleBody(AuctionEntity draft) {
        return "{\"scheduled_start_at\":\"" + START + "\",\"version\":" + draft.getVersion() + "}";
    }

    private void assertUntouched(AuctionEntity draft) {
        List<AuctionEntity> stored = stored();
        assertThat(stored).hasSize(1);
        AuctionEntity only = stored.getFirst();
        assertThat(only.getId()).isEqualTo(draft.getId());
        assertThat(only.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(only.getVersion()).isEqualTo(draft.getVersion());
        assertThat(only.getBaseAmount()).isEqualByComparingTo(draft.getBaseAmount());
    }

    private AuctionEntity onlyStored() {
        List<AuctionEntity> stored = stored();
        assertThat(stored).hasSize(1);
        return stored.getFirst();
    }

    private List<AuctionEntity> stored() {
        return auctions.findAll().stream().filter(auction -> COURSE_ID.equals(auction.getCourseId())).toList();
    }

    private static AuctionEntity completeDraft() {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(SHIELD).itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).build());
        return auction;
    }
}
