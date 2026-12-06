package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With valid permissions in both directions, A &lt;-&gt; B isolation of auctions: an auction of organization A cannot be listed,
 * read, edited, scheduled or cancelled by organization B, and it answers the very
 * same auction-not-found 404 as one that does not exist. A bid takes the
 * organization of its auction.
 */
@SpringBootTest(properties = "authz.mode=on")
@Import(OrganizationPermissionTestConfig.class)
@ParameterizedClass(name = "owner={0}, foreign={1}")
@MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
@DisplayName("Auctions: organization isolation")
class AuctionOrganizationIsolationAcceptanceTest {

    private static final String COURSE = "COURSE_ORG_ISOLATION_AUCTIONS";
    private static final String BASE_URL = "/api/market/courses/" + COURSE + "/auctions";
    private static final String DRAFTS_URL = BASE_URL + "/drafts";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final String TEMPLATE = "t-org-isolation-shield";
    private static final String DRAFT_BODY = "{\"mode\":\"VISIBLE\",\"lot\":{\"template_id\":\"" + TEMPLATE + "\"},"
            + "\"duration_minutes\":120,\"base_amount\":10}";

    @MockitoBean
    private CourseMembershipService memberships;

    @MockitoBean
    private CourseMarketAvailabilityService market;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private AuctionBidRepository bids;

    @Autowired
    private BaseTemplateRepository templates;

    private final UUID ownerOrganization;
    private final UUID otherOrganization;

    AuctionOrganizationIsolationAcceptanceTest(UUID ownerOrganization, UUID otherOrganization) {
        this.ownerOrganization = ownerOrganization;
        this.otherOrganization = otherOrganization;
    }

    @Autowired
    private OutboxEventRepository outbox;

    private MockMvc mvc;

    private Long templateKey;

    private AuctionEntity ownedDraft;

    private AuctionEntity ownedOpen;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        templateKey = templates.saveAndFlush(BaseTemplateEntity.builder().templateId(TEMPLATE)
                .itemType(ItemType.SHIELD).name("Shield").description("Shield").defaultCoinPrice(100)
                .defaultCharges(2).defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build()).getId();
        ownedDraft = save(ownerOrganization, AuctionStatus.DRAFT);
        ownedOpen = save(ownerOrganization, AuctionStatus.OPEN);
    }

    @AfterEach
    void cleanUp() {
        bids.deleteAll();
        auctions.findAll().stream().filter(auction -> COURSE.equals(auction.getCourseId()))
                .forEach(auctions::delete);
        templates.deleteById(templateKey);
    }

    @Test
    @DisplayName("the open list shows only the auctions of the caller's organization")
    void openListIsScopedByOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(get(BASE_URL), ownerOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(BASE_URL), otherOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("the draft list shows only the auctions of the caller's organization")
    void draftListIsScopedByOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(get(DRAFTS_URL), ownerOrganization, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(DRAFTS_URL), otherOrganization, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)));
        for (String sort : new String[] {"schedule", "updated_desc", "created_desc"}) {
            mvc.perform(IsolationHttp.as(get(DRAFTS_URL).param("sort", sort), otherOrganization, TestUsers.id("prof-1"),
                    "PROFESSOR")).andExpect(jsonPath("$.content", hasSize(0)));
        }
    }

    @Test
    @DisplayName("the detail of a foreign auction is the 404 of a missing one")
    void detailIsNotFound() throws Exception {
        String url = BASE_URL + "/" + ownedDraft.getId();
        mvc.perform(IsolationHttp.as(get(url), ownerOrganization, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(status().isOk());

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(url), otherOrganization, TestUsers.id("prof-1"),
                "PROFESSOR"), ownedDraft, () -> { });
    }

    @Test
    @DisplayName("the bid history of a foreign auction is the 404 of a missing one")
    void bidHistoryIsNotFound() throws Exception {
        String url = BASE_URL + "/" + ownedOpen.getId() + "/bids";
        mvc.perform(IsolationHttp.as(get(url), ownerOrganization, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(status().isOk());

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(url), otherOrganization, TestUsers.id("prof-1"),
                "PROFESSOR"), ownedOpen, () -> { });
    }

    @Test
    @DisplayName("the single-auction read of a foreign auction is the 404 of a missing one, for every role")
    void singleAuctionReadIsNotFound() throws Exception {
        String url = BASE_URL + "/" + ownedOpen.getId() + "/detail";
        mvc.perform(IsolationHttp.as(get(url), ownerOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(ownedOpen.getId().toString()));

        for (String role : new String[] {"STUDENT", "PROFESSOR", "GESTOR", "ADMIN"}) {
            mvc.perform(IsolationHttp.as(get(url), otherOrganization, TestUsers.id("user-b"), role))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value(ERRORS + "auction-not-found"));
        }
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(url), otherOrganization, TestUsers.id("student-1"),
                "STUDENT"), ownedOpen, () -> { });
    }

    @Test
    @DisplayName("a foreign auction cannot be edited and keeps its base amount")
    void editIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(patch(BASE_URL + "/" + ownedDraft.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"base_amount\":99}"),
                otherOrganization, TestUsers.id("prof-1"), "PROFESSOR"), ownedDraft,
                () -> assertThat(auctions.findById(ownedDraft.getId()).orElseThrow().getBaseAmount())
                        .isEqualByComparingTo(BigDecimal.TEN));
    }

    @Test
    @DisplayName("a foreign draft cannot be scheduled and stays a draft")
    void scheduleIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(post(BASE_URL + "/" + ownedDraft.getId() + "/schedule")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0,\"scheduled_start_at\":\"2099-01-01T10:00:00\"}"),
                otherOrganization, TestUsers.id("prof-1"), "PROFESSOR"), ownedDraft,
                () -> assertThat(auctions.findById(ownedDraft.getId()).orElseThrow().getStatus())
                        .isEqualTo(AuctionStatus.DRAFT));
    }

    @Test
    @DisplayName("a foreign draft cannot be cancelled and stays a draft")
    void cancelIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(post(BASE_URL + "/" + ownedDraft.getId() + "/cancel")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"),
                otherOrganization, TestUsers.id("prof-1"), "PROFESSOR"), ownedDraft,
                () -> assertThat(auctions.findById(ownedDraft.getId()).orElseThrow().getStatus())
                        .isEqualTo(AuctionStatus.DRAFT));
    }

    @Test
    @DisplayName("a draft created by a person of B belongs to B and only B sees it")
    void createdDraftBelongsToTheCreatorOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(post(DRAFTS_URL)
                        .contentType(MediaType.APPLICATION_JSON).content(DRAFT_BODY),
                otherOrganization, TestUsers.id("prof-1"), "PROFESSOR")).andExpect(status().isCreated());

        assertThat(auctions.findAll().stream().filter(auction -> COURSE.equals(auction.getCourseId()))
                .filter(auction -> auction.getStatus() == AuctionStatus.DRAFT)
                .map(AuctionEntity::getOrganizationId)).containsExactlyInAnyOrder(ownerOrganization,
                otherOrganization);
        mvc.perform(IsolationHttp.as(get(DRAFTS_URL), ownerOrganization, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(jsonPath("$.content", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(DRAFTS_URL), otherOrganization, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(jsonPath("$.content", hasSize(1)));
    }

    @Test
    @DisplayName("a direct launch belongs to its caller, even with the same course in another organization")
    void launchedAuctionBelongsToTheCreatorOrganization() throws Exception {
        String body = "{\"lot\":{\"template_id\":\"" + TEMPLATE + "\"},\"mode\":\"VISIBLE\","
                + "\"duration_minutes\":60,\"final_phase_minutes\":5,\"base_amount\":10}";

        mvc.perform(IsolationHttp.as(post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(body),
                otherOrganization, TestUsers.id("prof-1"), "PROFESSOR"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("OPEN"));

        assertThat(auctions.findAll().stream().filter(auction -> COURSE.equals(auction.getCourseId()))
                .filter(auction -> auction.getStatus() == AuctionStatus.OPEN)
                .map(AuctionEntity::getOrganizationId)).containsExactlyInAnyOrder(ownerOrganization, otherOrganization);
        mvc.perform(IsolationHttp.as(get(BASE_URL), ownerOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(BASE_URL), otherOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    @DisplayName("a bid takes the organization of its auction")
    void bidTakesTheOrganizationOfItsAuction() {
        AuctionEntity ofB = save(otherOrganization, AuctionStatus.OPEN);

        AuctionBidEntity bid = bids.saveAndFlush(AuctionBidEntity.place(ofB, TestUsers.id("student-1"), BigDecimal.TEN));

        assertThat(bid.getOrganizationId()).isEqualTo(otherOrganization);
    }

    @Test
    @DisplayName("without an organization every auction route answers the 404 of an unknown route")
    void withoutOrganizationEveryRouteIsRouteNotFound() throws Exception {
        String auction = BASE_URL + "/" + ownedDraft.getId();
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                get(BASE_URL), get(DRAFTS_URL), get(auction), get(auction + "/detail"), get(auction + "/bids"),
                post(BASE_URL).contentType(MediaType.APPLICATION_JSON).content(DRAFT_BODY),
                post(DRAFTS_URL).contentType(MediaType.APPLICATION_JSON).content(DRAFT_BODY),
                patch(auction).contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"),
                post(auction + "/schedule").contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"),
                post(auction + "/cancel").contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}")}) {
            mvc.perform(IsolationHttp.as(request, null, TestUsers.id("prof-1"), "PROFESSOR"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value(ERRORS + "route-not-found"));
        }
        assertThat(auctions.findById(ownedDraft.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.DRAFT);
    }

    private AuctionEntity save(java.util.UUID organizationId, AuctionStatus status) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(organizationId);
        auction.setCourseId(COURSE);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(TEMPLATE).itemType(ItemType.SHIELD)
                .itemName("Shield").charges(2).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        if (status == AuctionStatus.OPEN) {
            LocalDateTime now = LocalDateTime.now();
            auction.setStartsAt(now.minusHours(1));
            auction.setEndsAt(now.plusHours(1));
            auction.transitionTo(AuctionStatus.OPEN);
        }
        return auctions.saveAndFlush(auction);
    }

    /**
     * Sends the foreign request, removes the auction so it truly does not exist, sends it again, and
     * requires both answers to be the same 404.
     */
    private void assertForeignAnswersLikeMissing(Supplier<MockHttpServletRequestBuilder> request,
                                                 AuctionEntity auction, Runnable unchangedCheck) throws Exception {
        long outboxBefore = outbox.count();
        MvcResult foreign = mvc.perform(request.get()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "auction-not-found")).andReturn();
        unchangedCheck.run();
        assertThat(outbox.count()).as("foreign request emits nothing").isEqualTo(outboxBefore);

        auctions.deleteById(auction.getId());
        MvcResult missing = mvc.perform(request.get()).andExpect(status().isNotFound()).andReturn();

        assertThat(outbox.count()).as("missing request emits nothing").isEqualTo(outboxBefore);
        assertThat(IsolationHttp.comparable(foreign.getResponse().getContentAsString(StandardCharsets.UTF_8)))
                .isEqualTo(IsolationHttp.comparable(missing.getResponse().getContentAsString(StandardCharsets.UTF_8)));
    }
}
