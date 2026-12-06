package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-to-H2 acceptance of the open-auction listing (US-5347 T04 scenario 4; T05 controlled-clock phase rules). */
@SpringBootTest
class AuctionOpenListAcceptanceTest {

    private static final String COURSE_ID = "T5351_OPEN_AUCTIONS";
    private static final String OTHER_COURSE_ID = "T5351_OTHER_COURSE";
    private static final String URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String TEMPLATE_ID = "t5351-shield";

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private BaseTemplateRepository templates;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionBidRevisionRepository revisions;

    private MockMvc mvc;
    private Long templateId;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        BaseTemplateEntity template = BaseTemplateEntity.builder()
                .templateId(TEMPLATE_ID).itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build();
        templateId = templates.saveAndFlush(template).getId();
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
        templates.deleteById(templateId);
    }

    @Test
    void scenarioFourListsBothOpenAuctionsByNearestCloseWithModeSpecificFacts() throws Exception {
        launch(COURSE_ID, "VISIBLE", 60, 5);
        launch(COURSE_ID, "BLIND", 120, 0);
        repositionEnd(COURSE_ID, AuctionMode.VISIBLE, "2026-10-19T12:05:00");
        repositionEnd(COURSE_ID, AuctionMode.BLIND, "2026-10-19T12:02:00");

        mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].mode").value("BLIND"))
                .andExpect(jsonPath("$[0].id").value(idOf(COURSE_ID, AuctionMode.BLIND)))
                .andExpect(jsonPath("$[0].ends_at").value("2026-10-19T12:02:00"))
                .andExpect(jsonPath("$[0]", not(hasKey("best_bid"))))
                .andExpect(jsonPath("$[0].in_final_phase").value(nullValue()))
                .andExpect(jsonPath("$[1].mode").value("VISIBLE"))
                .andExpect(jsonPath("$[1].id").value(idOf(COURSE_ID, AuctionMode.VISIBLE)))
                .andExpect(jsonPath("$[1].ends_at").value("2026-10-19T12:05:00"))
                .andExpect(jsonPath("$[1]", hasKey("best_bid")))
                .andExpect(jsonPath("$[1].best_bid").value(nullValue()))
                .andExpect(jsonPath("$[1].in_final_phase").value(true));
        verify(memberships).requireStudent(COURSE_ID, TestUsers.id("student-1"));
        verify(market).requireEnabled(COURSE_ID, TestUsers.id("student-1"));
    }

    @Test
    void carriesTheDurationScheduleAndVersionOfEachOpenAuction() throws Exception {
        launch(COURSE_ID, "VISIBLE", 60, 5);

        mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].duration_minutes").value(60))
                .andExpect(jsonPath("$[0]", hasKey("scheduled_start_at")))
                .andExpect(jsonPath("$[0].scheduled_start_at").value(nullValue()))
                .andExpect(jsonPath("$[0].version").value(0));
    }

    @Test
    void visibleAuctionDerivesTheFinalPhaseFromTheClockBeforeAndAfterTheBoundary() throws Exception {
        launch(COURSE_ID, "VISIBLE", 60, 5);
        repositionEnd(COURSE_ID, AuctionMode.VISIBLE, "2026-10-19T13:05:00");
        seedFrozenBids(COURSE_ID, AuctionMode.VISIBLE);

        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T12:00:00Z"));
        listAsStudent().andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0]", hasKey("best_bid")))
                .andExpect(jsonPath("$[0].best_bid").value(15))
                .andExpect(jsonPath("$[0].in_final_phase").value(false));

        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T13:01:00Z"));
        listAsStudent().andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].best_bid").value(40))
                .andExpect(jsonPath("$[0].in_final_phase").value(true));
    }

    @Test
    void staffSeesTheLiveBestOfABlindAuctionThatStudentsNeverSee() throws Exception {
        launch(COURSE_ID, "BLIND", 120, 0);
        seedBids(COURSE_ID, AuctionMode.BLIND);

        mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].mode").value("BLIND"))
                .andExpect(jsonPath("$[0].best_bid").value(15))
                .andExpect(jsonPath("$[0].in_final_phase").value(nullValue()));
        verify(memberships).requireAuctionStaff(eq(COURSE_ID), eq(TestUsers.id("prof-1")), eq(CourseAccessLevel.READ), any());
    }

    @Test
    void studentListingShowsTheFrozenBestInTheFinalPhaseAndNoKeyForABlindAuctionEvenWithBidsSeeded()
            throws Exception {
        launch(COURSE_ID, "BLIND", 120, 0);
        launch(COURSE_ID, "VISIBLE", 60, 5);
        repositionEnd(COURSE_ID, AuctionMode.BLIND, "2026-10-19T12:02:00");
        repositionEnd(COURSE_ID, AuctionMode.VISIBLE, "2026-10-19T12:05:00");
        seedBids(COURSE_ID, AuctionMode.BLIND);
        seedFrozenBids(COURSE_ID, AuctionMode.VISIBLE);

        listAsStudent().andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].mode").value("BLIND"))
                .andExpect(jsonPath("$[0]", not(hasKey("best_bid"))))
                .andExpect(jsonPath("$[1].mode").value("VISIBLE"))
                .andExpect(jsonPath("$[1].in_final_phase").value(true))
                .andExpect(jsonPath("$[1].best_bid").value(40));
        listAsProfessor().andExpect(status().isOk())
                .andExpect(jsonPath("$[0].best_bid").value(15))
                .andExpect(jsonPath("$[1].best_bid").value(15));
    }

    @Test
    void blindAuctionKeepsItsHiddenFactsBeforeAndAfterTheComparableInstant() throws Exception {
        launch(COURSE_ID, "BLIND", 120, 0);
        repositionEnd(COURSE_ID, AuctionMode.BLIND, "2026-10-19T13:05:00");

        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T12:00:00Z"));
        listAsStudent().andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].mode").value("BLIND"))
                .andExpect(jsonPath("$[0]", not(hasKey("best_bid"))))
                .andExpect(jsonPath("$[0].in_final_phase").value(nullValue()));

        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T13:01:00Z"));
        listAsStudent().andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].mode").value("BLIND"))
                .andExpect(jsonPath("$[0]", not(hasKey("best_bid"))))
                .andExpect(jsonPath("$[0].in_final_phase").value(nullValue()));
    }

    @Test
    void excludesExpiredOwnAuctionsAndForeignCourseAuctions() throws Exception {
        launch(COURSE_ID, "BLIND", 120, 0);
        launch(COURSE_ID, "VISIBLE", 60, 5);
        repositionEnd(COURSE_ID, AuctionMode.VISIBLE, "2026-10-19T11:59:00");
        launch(OTHER_COURSE_ID, "VISIBLE", 60, 5);

        mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(idOf(COURSE_ID, AuctionMode.BLIND)));

        List<AuctionEntity> stored = auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())
                        || OTHER_COURSE_ID.equals(auction.getCourseId()))
                .toList();
        assertThat(stored).hasSize(3);
    }

    @Test
    void studentNotEnrolledIsForbidden() throws Exception {
        doThrow(new StudentNotEnrolledException(TestUsers.id("student-x"), COURSE_ID))
                .when(memberships).requireStudent(any(), any());

        mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-x"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        verify(market, never()).requireEnabled(any(), any());
    }

    @Test
    void disabledCourseMarketIsForbiddenForTheConsultation() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID))
                .when(market).requireEnabled(any(), any());

        mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("COURSE_MARKET_DISABLED"));
    }

    @Test
    void missingIdentityIsUnauthorized() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Lists the course auctions as an enrolled student at the clock's current instant.
     *
     * @return the pending GET against the listing route
     */
    private ResultActions listAsStudent() throws Exception {
        return mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT"));
    }

    /**
     * Lists the course auctions as the professor of the course at the clock's current instant.
     *
     * @return the pending GET against the listing route
     */
    private ResultActions listAsProfessor() throws Exception {
        return mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR"));
    }

    /**
     * Launches one auction through the existing POST route.
     *
     * @param courseId        cohort owning the auction
     * @param mode            {@code VISIBLE} or {@code BLIND}
     * @param durationMinutes auction duration in minutes
     * @param finalPhase      final phase in minutes, zero when not informed
     */
    private void launch(String courseId, String mode, int durationMinutes, int finalPhase) throws Exception {
        String body = "{\"lot\":{\"template_id\":\"" + TEMPLATE_ID + "\"},\"mode\":\"" + mode + "\""
                + ",\"duration_minutes\":" + durationMinutes
                + (finalPhase > 0 ? ",\"final_phase_minutes\":" + finalPhase : "") + "}";
        mvc.perform(post("/api/market/courses/" + courseId + "/auctions")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
    }

    /**
     * Moves one auction to a closing time the fixed clock can judge, keeping
     * the rest of the aggregate untouched (ends_at reached, no closure job).
     *
     * @param courseId cohort owning the auction
     * @param mode     mode identifying the single auction of that course
     * @param endsAt   new closing instant
     */
    private void repositionEnd(String courseId, AuctionMode mode, String endsAt) {
        AuctionEntity auction = auctionIn(courseId, mode);
        auction.setEndsAt(LocalDateTime.parse(endsAt));
        auctions.save(auction);
    }

    /**
     * Seeds the shared bids (live best 15) in the single auction of one course and mode.
     *
     * @param courseId cohort owning the auction
     * @param mode     mode identifying the auction
     */
    private void seedBids(String courseId, AuctionMode mode) {
        AuctionBidSeeds.seed(bids, auctionIn(courseId, mode));
    }

    /**
     * Seeds the shared bids and the revisions that fix the frozen best (40) apart from the live best (15)
     * in the single auction of one course and mode.
     *
     * @param courseId cohort owning the auction
     * @param mode     mode identifying the auction
     */
    private void seedFrozenBids(String courseId, AuctionMode mode) {
        AuctionBidSeeds.seedFrozen(bids, attempts, revisions, auctionIn(courseId, mode));
    }

    /**
     * Resolves the single auction of one course and mode.
     *
     * @param courseId cohort owning the auction
     * @param mode     mode identifying the auction
     * @return the stored aggregate
     */
    private AuctionEntity auctionIn(String courseId, AuctionMode mode) {
        return auctions.findAll().stream()
                .filter(auction -> courseId.equals(auction.getCourseId()) && auction.getMode() == mode)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing " + mode + " auction of " + courseId));
    }

    /**
     * Resolves the stored identifier of one auction of the course.
     *
     * @param courseId cohort owning the auction
     * @param mode     mode identifying the auction
     * @return the auction identifier as a string
     */
    private String idOf(String courseId, AuctionMode mode) {
        return auctionIn(courseId, mode).getId().toString();
    }
}
