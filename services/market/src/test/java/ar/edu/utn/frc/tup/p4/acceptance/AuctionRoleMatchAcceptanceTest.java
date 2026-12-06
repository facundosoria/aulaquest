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
import org.junit.jupiter.params.provider.CsvSource;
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
 * HTTP-to-H2 acceptance of the match between the gateway role and the Cursos membership role on the auction routes
 * (US-8394 T02, Task-8409, DEC-037). The real Cursos membership gate runs; only the Cursos client is stubbed.
 */
@SpringBootTest
@DisplayName("Auctions: the gateway role must match the Cursos membership role (US-8394 T02, DEC-037)")
class AuctionRoleMatchAcceptanceTest {

    private static final String COURSE_ID = "T8409_ROLEMATCH";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String SHIELD = "t8409-rolematch-shield";
    private static final String USER_ID = TestUsers.id("staff-1");
    private static final String LAUNCH = "{\"lot\":{\"template_id\":\"" + SHIELD + "\"},\"mode\":\"VISIBLE\","
            + "\"duration_minutes\":60,\"final_phase_minutes\":5,\"base_amount\":10}";
    private static final String DRAFT = "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"" + SHIELD + "\"}}";
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);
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
    void writingGestor_listsTheOpenAuctionsLikeAProfessor() throws Exception {
        member(MembershipRole.GESTOR, false);
        AuctionEntity open = auctions.saveAndFlush(openAuction());

        send(HttpMethod.GET, BASE_URL, null, "GESTOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(open.getId().toString()))
                .andExpect(jsonPath("$[0].status").value("OPEN"));
    }

    @Test
    void professorWithProfessorMembership_stillListsTheOpenAuctions() throws Exception {
        member(MembershipRole.PROFESSOR, true);
        AuctionEntity open = auctions.saveAndFlush(openAuction());

        send(HttpMethod.GET, BASE_URL, null, "PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(open.getId().toString()));
    }

    @Test
    void student_stillListsTheOpenAuctionsWithAStudentMembership() throws Exception {
        member(MembershipRole.STUDENT, false);
        AuctionEntity open = auctions.saveAndFlush(openAuction());

        send(HttpMethod.GET, BASE_URL, null, "STUDENT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(open.getId().toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"launch", "draft", "patch", "schedule", "cancel", "detail", "list", "open"})
    void professorRoleWithGestorMembership_isRejectedOnEveryRoute(String call) throws Exception {
        member(MembershipRole.GESTOR, true);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        callAs(call, draft, "PROFESSOR")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(NOT_ASSIGNED));
        assertUntouched(draft);
    }

    @ParameterizedTest
    @CsvSource({"PROFESSOR", "PROFESSOR_READ_ONLY"})
    void gestorRoleWithProfessorMembership_isRejectedOnEveryRoute(MembershipRole membership) throws Exception {
        member(membership, true);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        for (String call : List.of("launch", "draft", "patch", "schedule", "cancel", "detail", "list", "open")) {
            callAs(call, draft, "GESTOR")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(NOT_ASSIGNED));
        }
        assertUntouched(draft);
    }

    @Test
    void professorRoleWithReadOnlyMembership_readsButDoesNotWrite() throws Exception {
        member(MembershipRole.PROFESSOR_READ_ONLY, false);
        AuctionEntity draft = auctions.saveAndFlush(completeDraft());

        send(HttpMethod.GET, BASE_URL + "/" + draft.getId(), null, "PROFESSOR").andExpect(status().isOk());
        send(HttpMethod.GET, BASE_URL + "/drafts", null, "PROFESSOR").andExpect(status().isOk());
        send(HttpMethod.POST, BASE_URL + "/drafts", DRAFT, "PROFESSOR")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_READ_ONLY"));
        assertUntouched(draft);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "GESTOR"})
    void bothRoles_areAcceptedWithEitherMembership(String membership) throws Exception {
        member(MembershipRole.valueOf(membership), true);

        send(HttpMethod.POST, BASE_URL + "/drafts", DRAFT, "PROFESSOR,GESTOR")
                .andExpect(status().isCreated());
        send(HttpMethod.GET, BASE_URL + "/drafts", null, "PROFESSOR,GESTOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)));
        send(HttpMethod.GET, BASE_URL, null, "PROFESSOR,GESTOR").andExpect(status().isOk());
        assertThat(stored()).hasSize(1);
    }

    @Test
    void adminRole_stillBypassesTheCourseAssignment() throws Exception {
        member(MembershipRole.STUDENT, false);

        send(HttpMethod.POST, BASE_URL + "/drafts", DRAFT, "ADMIN").andExpect(status().isCreated());
        send(HttpMethod.GET, BASE_URL, null, "ADMIN").andExpect(status().isOk());
        assertThat(stored()).hasSize(1);
    }

    @Test
    void goalsProfessorRoute_stillRejectsAGestor() throws Exception {
        member(MembershipRole.GESTOR, true);

        send(HttpMethod.GET, "/api/market/courses/" + COURSE_ID + "/goals/1/contributors", null, "GESTOR")
                .andExpect(status().isForbidden());
    }

    private void member(MembershipRole role, boolean canWrite) {
        when(cohorts.findMembership(COURSE_ID, USER_ID))
                .thenReturn(new CohortMembership(CohortStatus.ACTIVE, role, true, canWrite));
    }

    private ResultActions callAs(String call, AuctionEntity draft, String roles) throws Exception {
        UUID id = draft.getId();
        return switch (call) {
            case "detail" -> send(HttpMethod.GET, BASE_URL + "/" + id, null, roles);
            case "list" -> send(HttpMethod.GET, BASE_URL + "/drafts", null, roles);
            case "open" -> send(HttpMethod.GET, BASE_URL, null, roles);
            case "launch" -> send(HttpMethod.POST, BASE_URL, LAUNCH, roles);
            case "draft" -> send(HttpMethod.POST, BASE_URL + "/drafts", DRAFT, roles);
            case "patch" -> send(HttpMethod.PATCH, BASE_URL + "/" + id,
                    "{\"base_amount\":20,\"version\":" + draft.getVersion() + "}", roles);
            case "schedule" -> send(HttpMethod.POST, BASE_URL + "/" + id + "/schedule",
                    "{\"scheduled_start_at\":\"" + START + "\",\"version\":" + draft.getVersion() + "}", roles);
            case "cancel" -> send(HttpMethod.POST, BASE_URL + "/" + id + "/cancel",
                    "{\"version\":" + draft.getVersion() + "}", roles);
            default -> throw new IllegalArgumentException(call);
        };
    }

    private ResultActions send(HttpMethod method, String url, String body, String roles) throws Exception {
        var builder = body == null ? get(url) : request(method, url)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(builder.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER_ID)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, roles));
    }

    private void assertUntouched(AuctionEntity draft) {
        List<AuctionEntity> stored = stored();
        assertThat(stored.stream().map(AuctionEntity::getId)).contains(draft.getId());
        AuctionEntity only = stored.stream().filter(a -> a.getId().equals(draft.getId())).findFirst().orElseThrow();
        assertThat(only.getStatus()).isEqualTo(AuctionStatus.DRAFT);
        assertThat(only.getVersion()).isEqualTo(draft.getVersion());
        assertThat(only.getBaseAmount()).isEqualByComparingTo(draft.getBaseAmount());
        assertThat(stored).hasSize(1);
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
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        return auction;
    }

    /** An open auction the fixed clock still sees as running. */
    private static AuctionEntity openAuction() {
        AuctionEntity auction = completeDraft();
        auction.setStartsAt(LocalDateTime.of(2026, 10, 19, 11, 0));
        auction.setEndsAt(LocalDateTime.of(2026, 10, 19, 13, 0));
        auction.transitionTo(AuctionStatus.OPEN);
        return auction;
    }
}
