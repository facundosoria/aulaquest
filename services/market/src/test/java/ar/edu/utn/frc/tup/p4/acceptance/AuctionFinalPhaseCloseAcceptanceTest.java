package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fixed-close regression (US-8396 CA2 / BDD 3, Task-8414): crossing the final-phase
 * threshold and persisting a bid inside the final phase never move {@code ends_at}.
 */
@SpringBootTest
class AuctionFinalPhaseCloseAcceptanceTest {

    private static final String COURSE_ID = "T8414_FIXED_CLOSE";
    private static final String URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String TEMPLATE_ID = "t8414-shield";
    private static final String ENDS_AT = "2026-10-19T13:05:00";

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoBean private Clock clock;

    @Autowired private WebApplicationContext context;
    @Autowired private BaseTemplateRepository templates;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;

    private MockMvc mvc;
    private Long templateId;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        setNow("2026-10-19T12:00:00Z");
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
        auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId()))
                .forEach(auction -> {
                    bids.findAll().stream()
                            .filter(bid -> auction.getId().equals(bid.getAuctionId()))
                            .forEach(bids::delete);
                    auctions.delete(auction);
                });
        templates.deleteById(templateId);
    }

    @Test
    void visibleAuctionKeepsItsCloseBeforeAtAndInsideTheFinalPhase() throws Exception {
        launch("VISIBLE", 60, 5);
        repositionEnd(AuctionMode.VISIBLE);

        for (String now : new String[] {"2026-10-19T12:00:00Z", "2026-10-19T12:59:59Z",
                "2026-10-19T13:00:00Z", "2026-10-19T13:04:59Z"}) {
            setNow(now);
            listAsStudent().andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].ends_at").value(ENDS_AT));
            assertThat(auctionIn(AuctionMode.VISIBLE).getEndsAt()).isEqualTo(LocalDateTime.parse(ENDS_AT));
        }
    }

    @Test
    void blindAuctionKeepsItsCloseAcrossItsWholeLifetime() throws Exception {
        launch("BLIND", 120, 0);
        repositionEnd(AuctionMode.BLIND);

        for (String now : new String[] {"2026-10-19T12:00:00Z", "2026-10-19T13:00:00Z",
                "2026-10-19T13:04:59Z"}) {
            setNow(now);
            listAsStudent().andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].mode").value("BLIND"))
                    .andExpect(jsonPath("$[0].ends_at").value(ENDS_AT));
            assertThat(auctionIn(AuctionMode.BLIND).getEndsAt()).isEqualTo(LocalDateTime.parse(ENDS_AT));
        }
    }

    @Test
    void bidPersistedInTheFinalPhaseDoesNotExtendTheClose() throws Exception {
        launch("VISIBLE", 60, 5);
        repositionEnd(AuctionMode.VISIBLE);
        setNow("2026-10-19T13:02:00Z");
        AuctionEntity auction = auctionIn(AuctionMode.VISIBLE);

        bids.saveAndFlush(AuctionBidEntity.place(auction, "student-bidder", BigDecimal.valueOf(150)));

        listAsStudent().andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].in_final_phase").value(true))
                .andExpect(jsonPath("$[0].ends_at").value(ENDS_AT));
        assertThat(bids.findAll().stream().filter(bid -> auction.getId().equals(bid.getAuctionId())))
                .hasSize(1);
        assertThat(auctionIn(AuctionMode.VISIBLE).getEndsAt()).isEqualTo(LocalDateTime.parse(ENDS_AT));
    }

    /**
     * Moves the fixed clock.
     *
     * @param instant new current instant, in UTC ISO-8601
     */
    private void setNow(String instant) {
        when(clock.instant()).thenReturn(Instant.parse(instant));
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
     * Launches one auction through the existing POST route.
     *
     * @param mode            {@code VISIBLE} or {@code BLIND}
     * @param durationMinutes auction duration in minutes
     * @param finalPhase      final phase in minutes, zero when not informed
     */
    private void launch(String mode, int durationMinutes, int finalPhase) throws Exception {
        String body = "{\"lot\":{\"template_id\":\"" + TEMPLATE_ID + "\"},\"mode\":\"" + mode + "\""
                + ",\"duration_minutes\":" + durationMinutes
                + (finalPhase > 0 ? ",\"final_phase_minutes\":" + finalPhase : "") + "}";
        mvc.perform(post(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
    }

    /**
     * Pins the auction close to a known instant so the controlled clock can cross its phases.
     *
     * @param mode mode identifying the single auction of the course
     */
    private void repositionEnd(AuctionMode mode) {
        AuctionEntity auction = auctionIn(mode);
        auction.setEndsAt(LocalDateTime.parse(ENDS_AT));
        auctions.save(auction);
    }

    /**
     * Resolves the single auction of the course and mode.
     *
     * @param mode mode identifying the auction
     * @return the stored aggregate
     */
    private AuctionEntity auctionIn(AuctionMode mode) {
        return auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId()) && auction.getMode() == mode)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing " + mode + " auction of " + COURSE_ID));
    }
}
