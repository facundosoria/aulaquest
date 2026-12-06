package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionFrozenBestBid;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of the single-auction read per state and per access (US-8397 / Task-12134). */
@SpringBootTest
@DisplayName("Auction detail by id: states and access (US-8397 / Task-12134)")
class AuctionDetailAcceptanceTest {

    private static final String COURSE_ID = "T12134_DETAIL";
    private static final String OTHER_COURSE_ID = "T12134_DETAIL_OTHER";
    private static final String BASE_URL = "/api/market/courses/" + COURSE_ID + "/auctions/";
    private static final String STUDENT = "STUDENT";
    private static final String STUDENT_ID = TestUsers.id("student-1");
    /** Clock instant: 12:00, inside the final phase of an auction ending at 12:03. */
    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");
    private static final LocalDateTime STARTS_AT = LocalDateTime.parse("2026-10-19T10:00:00");
    private static final LocalDateTime ENDS_AT = LocalDateTime.parse("2026-10-19T12:03:00");

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionBidRevisionRepository revisions;
    @Autowired private AuctionFrozenBestBid frozenBestBid;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanUp() {
        List<AuctionEntity> seeded = auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())
                        || OTHER_COURSE_ID.equals(auction.getCourseId()))
                .toList();
        List<UUID> seededIds = seeded.stream().map(AuctionEntity::getId).toList();
        revisions.findAll().stream()
                .filter(revision -> seededIds.contains(revision.getAuctionId()))
                .forEach(revisions::delete);
        attempts.findAll().stream()
                .filter(attempt -> seededIds.contains(attempt.getAuctionId()))
                .forEach(attempts::delete);
        bids.findAll().stream()
                .filter(bid -> seededIds.contains(bid.getAuctionId()))
                .forEach(bids::delete);
        seeded.forEach(auctions::delete);
    }

    @Nested
    @DisplayName("per state, as an enrolled student")
    class PerState {

        @Test
        @DisplayName("OPEN visible in its final phase: the listing facts, an empty frozen best and the OPEN result")
        void open_should_carryTheListingFacts() throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.VISIBLE);

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(saved.getId().toString()))
                    .andExpect(jsonPath("$.course_id").value(COURSE_ID))
                    .andExpect(jsonPath("$.status").value("OPEN"))
                    .andExpect(jsonPath("$.mode").value("VISIBLE"))
                    .andExpect(jsonPath("$.ends_at").value("2026-10-19T12:03:00"))
                    .andExpect(jsonPath("$.base_amount").value(10))
                    .andExpect(jsonPath("$.min_increment").value(1))
                    .andExpect(jsonPath("$.lot.template_id").value("t12134-shield"))
                    .andExpect(jsonPath("$", hasKey("best_bid")))
                    .andExpect(jsonPath("$.best_bid").value(nullValue()))
                    .andExpect(jsonPath("$.in_final_phase").value(true))
                    .andExpect(jsonPath("$.result.state").value("OPEN"))
                    .andExpect(jsonPath("$.result", not(hasKey("outcome"))));
            verify(memberships).requireStudent(COURSE_ID, STUDENT_ID);
            verify(market).requireEnabled(COURSE_ID, STUDENT_ID);
        }

        @Test
        @DisplayName("OPEN visible before its final phase: the student reads the live best")
        void openVisible_should_showTheLiveBestToAStudent() throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.VISIBLE);
            AuctionBidSeeds.seed(bids, saved);
            when(clock.instant()).thenReturn(Instant.parse("2026-10-19T11:00:00Z"));

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.best_bid").value(15))
                    .andExpect(jsonPath("$.in_final_phase").value(false));
        }

        @Test
        @DisplayName("OPEN blind: course staff read the live best that students never see")
        void openBlind_should_showTheLiveBestToStaff() throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.BLIND);
            AuctionBidSeeds.seed(bids, saved);

            detailAs(saved.getId(), TestUsers.id("prof-1"), "PROFESSOR")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.best_bid").value(15))
                    .andExpect(jsonPath("$.in_final_phase").value(nullValue()));
        }

        @ParameterizedTest
        @EnumSource(value = AuctionMode.class, names = "BLIND")
        @DisplayName("blind mode with bids seeded: a student never gets the best_bid key")
        void blind_should_neverShowTheBestBidToAStudent(AuctionMode mode) throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, mode);
            AuctionBidSeeds.seed(bids, saved);

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", not(hasKey("best_bid"))));
        }

        @Test
        @DisplayName("OPEN visible in its final phase: the student reads the frozen best, staff the live one")
        void openVisibleInFinalPhase_should_showTheFrozenBestToAStudentAndTheLiveBestToStaff() throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.VISIBLE);
            AuctionBidSeeds.seedFrozen(bids, attempts, revisions, saved);

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.best_bid").value(40))
                    .andExpect(jsonPath("$.in_final_phase").value(true));
            detailAs(saved.getId(), TestUsers.id("gestor-1"), "GESTOR")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.best_bid").value(15));
            assertThat(frozenBestBid.of(saved)).hasValueSatisfying(best -> assertThat(best).isEqualByComparingTo("40"));
        }

        @Test
        @DisplayName("OPEN blind: no best offer and no final phase, as in the listing")
        void openBlind_should_hideTheBestBid() throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.BLIND);

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.mode").value("BLIND"))
                    .andExpect(jsonPath("$", not(hasKey("best_bid"))))
                    .andExpect(jsonPath("$.in_final_phase").value(nullValue()));
        }

        @ParameterizedTest
        @CsvSource({"MARKED_DESERTED,DESERTED", "CANCELLED,CANCELLED"})
        @DisplayName("no longer open: still readable, with its public result state only")
        void ended_should_stayReadable(AuctionStatus state, String resultState) throws Exception {
            AuctionEntity saved = seed(COURSE_ID, state, AuctionMode.VISIBLE);

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value(state.name()))
                    .andExpect(jsonPath("$", not(hasKey("best_bid"))))
                    .andExpect(jsonPath("$.in_final_phase").value(nullValue()))
                    .andExpect(jsonPath("$.result.state").value(resultState))
                    .andExpect(jsonPath("$", not(hasKey("winner_bid_id"))))
                    .andExpect(jsonPath("$", not(hasKey("final_amount"))));
        }

        @ParameterizedTest
        @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED"})
        @DisplayName("cancelled before it ever opened: not found for a student, readable by staff")
        void cancelledBeforeOpening_should_beNotFoundForAStudent(AuctionStatus from) throws Exception {
            AuctionEntity saved = seed(COURSE_ID, from, AuctionMode.VISIBLE);
            saved.transitionTo(AuctionStatus.CANCELLED);
            auctions.saveAndFlush(saved);

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
            detailAs(saved.getId(), TestUsers.id("prof-1"), "PROFESSOR")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));
        }

        @ParameterizedTest
        @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED"})
        @DisplayName("in preparation: not found for a student")
        void preparation_should_beNotFoundForAStudent(AuctionStatus state) throws Exception {
            AuctionEntity saved = seed(COURSE_ID, state, AuctionMode.VISIBLE);

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        }
    }

    @Nested
    @DisplayName("per access")
    class PerAccess {

        @Test
        @DisplayName("401 without a gateway identity")
        void anonymous_should_beUnauthorized() throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.VISIBLE);

            mvc.perform(get(BASE_URL + saved.getId() + "/detail")).andExpect(status().isUnauthorized());
            verifyNoInteractions(memberships, market);
        }

        @Test
        @DisplayName("403 for a student without membership or of another cohort")
        void foreignStudent_should_beForbidden() throws Exception {
            doThrow(new StudentNotEnrolledException(TestUsers.id("student-x"), COURSE_ID))
                    .when(memberships).requireStudent(any(), any());
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.CANCELLED, AuctionMode.VISIBLE);

            detailAs(saved.getId(), TestUsers.id("student-x"), STUDENT)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("MARKET_STUDENT_NOT_ENROLLED"));
            verify(market, never()).requireEnabled(any(), any());
        }

        @Test
        @DisplayName("403 for a professor not assigned to the course")
        void foreignProfessor_should_beForbidden() throws Exception {
            doThrow(new ProfessorNotAssignedToCourseException("Not assigned", Map.of()))
                    .when(memberships).requireAuctionStaff(any(), any(), any(), any());
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.VISIBLE);

            detailAs(saved.getId(), "prof-9", "PROFESSOR").andExpect(status().isForbidden());
            verify(market, never()).requireEnabled(any(), any());
        }

        @Test
        @DisplayName("403 COURSE_MARKET_DISABLED when the cohort is not ACTIVE (archived included)")
        void disabledMarket_should_beForbidden() throws Exception {
            doThrow(new CourseMarketDisabledException(COURSE_ID)).when(market).requireEnabled(any(), any());
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.CANCELLED, AuctionMode.VISIBLE);

            detailAs(saved.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("COURSE_MARKET_DISABLED"));
        }

        @Test
        @DisplayName("404 for an auction of another course")
        void foreignAuction_should_beNotFound() throws Exception {
            AuctionEntity foreign = seed(OTHER_COURSE_ID, AuctionStatus.OPEN, AuctionMode.VISIBLE);

            detailAs(foreign.getId(), STUDENT_ID, STUDENT)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        }

        @Test
        @DisplayName("404 for an unknown auction")
        void unknownAuction_should_beNotFound() throws Exception {
            detailAs(UUID.randomUUID(), STUDENT_ID, STUDENT)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"PROFESSOR", "GESTOR"})
        @DisplayName("course staff read a draft with read access")
        void staff_should_readADraft(String role) throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.DRAFT, AuctionMode.VISIBLE);

            detailAs(saved.getId(), TestUsers.id("staff-1"), role)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("DRAFT"))
                    .andExpect(jsonPath("$.result").value(nullValue()));
            verify(memberships).requireAuctionStaff(COURSE_ID, TestUsers.id("staff-1"), CourseAccessLevel.READ,
                    Set.of(UserRole.valueOf(role)));
        }

        @Test
        @DisplayName("ADMIN reads without a course assignment")
        void admin_should_readWithoutAssignment() throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.MARKED_DESERTED, AuctionMode.VISIBLE);

            detailAs(saved.getId(), TestUsers.id("admin-1"), "ADMIN")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("MARKED_DESERTED"));
            verifyNoInteractions(memberships);
        }

        @Test
        @DisplayName("the staff detail route keeps forbidding students")
        void staffRoute_should_stayForbiddenForStudents() throws Exception {
            AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.VISIBLE);

            mvc.perform(get(BASE_URL + saved.getId()).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                            .header(IdentityHeaders.USER_ID, STUDENT_ID)
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                            .header(IdentityHeaders.USER_ROLES, STUDENT))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("an expired open auction is read as stored: no state change, no closure, identical answers")
    void repeatedReads_should_neitherChangeNorCloseTheAuction() throws Exception {
        AuctionEntity saved = seed(COURSE_ID, AuctionStatus.OPEN, AuctionMode.VISIBLE);
        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T13:00:00Z"));
        Map<String, Object> before = row(saved.getId());

        String first = detailAs(saved.getId(), STUDENT_ID, STUDENT).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andReturn().getResponse().getContentAsString();
        String second = detailAs(saved.getId(), STUDENT_ID, STUDENT).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertThat(row(saved.getId())).isEqualTo(before);
    }

    @Test
    @DisplayName("OpenAPI documents result as a nullable AuctionResultDto, without Jackson node internals")
    void openApi_should_documentResultAsANullableObject() throws Exception {
        String contract = mvc.perform(get("/api/market/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode schemas = JsonMapper.builder().build().readTree(contract).path("components").path("schemas");
        JsonNode result = schemas.path("AuctionDetailDto").path("properties").path("result");

        assertThat(result.isMissingNode()).as("result property").isFalse();
        assertThat(result.toString()).as("result must reference the result schema").contains("AuctionResultDto");
        JsonNode resultSchema = schemas.path("AuctionResultDto");
        assertThat(resultSchema.path("type").isArray()).as("nullable object type union").isTrue();
        assertThat(resultSchema.path("type").toString()).contains("object", "null");
        assertThat(resultSchema.has("oneOf")).isFalse();
        assertThat(resultSchema.has("allOf")).isFalse();
        assertThat(resultSchema.path("required").toString()).contains("state");
        assertThat(result.has("oneOf")).as("a non-null object reference in oneOf would reject null").isFalse();
        assertThat(result.toString()).as("no Jackson node in result").doesNotContain("Node");
        assertThat(schemas.path("AuctionResultDto").path("properties").propertyNames()).containsExactlyInAnyOrder(
                "state", "outcome", "final_amount", "charge_status", "delivery_status", "release_status",
                "winner_bid_id", "winner_student_id", "steps");
        assertThat(schemas.path("AuctionResultStepDto").path("properties").propertyNames())
                .containsExactlyInAnyOrder("step_type", "status");
    }

    @Test
    @DisplayName("OpenAPI documents best_bid as a nullable number, without Jackson node internals")
    void openApi_should_documentBestBidAsANullableNumber() throws Exception {
        String contract = mvc.perform(get("/api/market/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode bestBid = JsonMapper.builder().build().readTree(contract)
                .path("components").path("schemas").path("AuctionListItemDto").path("properties").path("best_bid");

        assertThat(bestBid.isMissingNode()).as("best_bid property").isFalse();
        assertThat(bestBid.has("$ref")).as("best_bid must not reference a Java type schema: " + bestBid).isFalse();
        List<String> types = bestBid.path("type").valueStream().map(JsonNode::asString).toList();
        assertThat(types).containsExactlyInAnyOrder("number", "null");
    }

    /**
     * Reads one auction of the course through the detail route.
     *
     * @param auctionId auction identifier
     * @param userId    gateway identity
     * @param roles     gateway roles header
     * @return the pending result
     */
    private ResultActions detailAs(UUID auctionId, String userId, String roles) throws Exception {
        return mvc.perform(get(BASE_URL + auctionId + "/detail")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, roles));
    }

    /**
     * Reads the stored state, version and audit instant of one auction.
     *
     * @param auctionId auction identifier
     * @return the persisted columns
     */
    private Map<String, Object> row(UUID auctionId) {
        return jdbc.queryForMap("select status, version, updated_at, ends_at from auctions where id = ?",
                auctionId);
    }

    /**
     * Persists an auction of the course in the given state. A cancelled one
     * is opened and persisted first, then cancelled, as the cancel route does
     * (OPEN to CANCELLED). A terminal state without a defined transition
     * (deserted) is written directly to the opened row, as the closure job
     * would leave it.
     *
     * @param courseId cohort owning the auction
     * @param state    target lifecycle state
     * @param mode     bidding mode
     * @return the stored aggregate
     */
    private AuctionEntity seed(String courseId, AuctionStatus state, AuctionMode mode) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(courseId);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(mode);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(mode == AuctionMode.VISIBLE ? 5 : null);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t12134-shield").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        switch (state) {
            case SCHEDULED -> auction.schedule(STARTS_AT.plusDays(30));
            case OPEN, CANCELLED, MARKED_DESERTED -> {
                auction.setStartsAt(STARTS_AT);
                auction.setEndsAt(ENDS_AT);
                auction.transitionTo(AuctionStatus.OPEN);
            }
            default -> { }
        }
        AuctionEntity saved = auctions.saveAndFlush(auction);
        if (state == AuctionStatus.CANCELLED) {
            saved.transitionTo(AuctionStatus.CANCELLED);
            saved = auctions.saveAndFlush(saved);
        }
        if (state == AuctionStatus.MARKED_DESERTED) {
            jdbc.update("update auctions set status = ? where id = ?", state.name(), saved.getId());
        }
        return saved;
    }
}
