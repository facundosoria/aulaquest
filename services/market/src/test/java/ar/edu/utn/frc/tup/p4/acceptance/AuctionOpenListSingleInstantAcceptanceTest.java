package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.hamcrest.Matchers.hasKey;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Single-instant guarantee of the open-auction listing (US-8396 T01 / Task-8415): the phase of every listed
 * auction is judged at the same server-clock instant used to select the open auctions.
 */
@SpringBootTest
class AuctionOpenListSingleInstantAcceptanceTest {

    private static final String COURSE_ID = "T8415_SINGLE_INSTANT";
    private static final String TEMPLATE_ID = "t8415-shield";

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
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
                .forEach(auctions::delete);
        templates.deleteById(templateId);
    }

    @Test
    void visibleAuctionIsJudgedAtTheInstantUsedToSelectItEvenWhenTheClockAdvancesPastTheThreshold() throws Exception {
        mvc.perform(post("/api/market/courses/" + COURSE_ID + "/auctions")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":{\"template_id\":\"" + TEMPLATE_ID + "\"},\"mode\":\"VISIBLE\""
                                + ",\"duration_minutes\":60,\"final_phase_minutes\":5}"))
                .andExpect(status().isCreated());
        AuctionEntity auction = auctions.findAll().stream()
                .filter(stored -> COURSE_ID.equals(stored.getCourseId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing auction of " + COURSE_ID));
        auction.setEndsAt(LocalDateTime.parse("2026-10-19T13:05:00"));
        auctions.save(auction);

        // The final-phase threshold is 13:00:00: the first clock read is just before it, every later read is after it.
        when(clock.instant()).thenReturn(Instant.parse("2026-10-19T12:59:59Z"), Instant.parse("2026-10-19T13:00:01Z"));

        mvc.perform(get("/api/market/courses/" + COURSE_ID + "/auctions")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0]", hasKey("best_bid")))
                .andExpect(jsonPath("$[0].in_final_phase").value(false));
    }
}
