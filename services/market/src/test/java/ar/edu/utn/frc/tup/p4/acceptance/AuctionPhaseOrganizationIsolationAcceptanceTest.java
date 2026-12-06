package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Organization isolation of the auction phase policy (US-8396 T01): the phase and the bid visibility
 * flags of the listing and of the single-auction read are derived per auction, so an auction of one
 * organization neither leaks into the listing of another one nor changes the phase another one reports,
 * even when both share the same course identifier.
 */
@SpringBootTest(properties = "authz.mode=on")
@Import(OrganizationPermissionTestConfig.class)
@ParameterizedClass(name = "owner={0}, foreign={1}")
@MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
@DisplayName("Auction phase: organization isolation")
class AuctionPhaseOrganizationIsolationAcceptanceTest {

    private static final String COURSE = "COURSE_ORG_ISOLATION_PHASE";
    private static final String URL = "/api/market/courses/" + COURSE + "/auctions";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 19, 12, 0);

    @MockitoBean
    private CourseMembershipService memberships;

    @MockitoBean
    private CourseMarketAvailabilityService market;

    @MockitoBean
    private Clock clock;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AuctionRepository auctions;

    private final UUID ownerOrganization;
    private final UUID otherOrganization;

    private MockMvc mvc;
    private AuctionEntity ownerFinalBlind;
    private AuctionEntity ownerBlind;
    private AuctionEntity otherVisible;

    AuctionPhaseOrganizationIsolationAcceptanceTest(UUID ownerOrganization, UUID otherOrganization) {
        this.ownerOrganization = ownerOrganization;
        this.otherOrganization = otherOrganization;
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        ownerFinalBlind = open(ownerOrganization, AuctionMode.VISIBLE, NOW.plusMinutes(3));
        ownerBlind = open(ownerOrganization, AuctionMode.BLIND, NOW.plusMinutes(30));
        otherVisible = open(otherOrganization, AuctionMode.VISIBLE, NOW.plusHours(2));
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream().filter(auction -> COURSE.equals(auction.getCourseId()))
                .forEach(auctions::delete);
    }

    @Test
    @DisplayName("the owner lists only its own auctions, each with its own phase facts")
    void ownerListsItsOwnPhases() throws Exception {
        mvc.perform(IsolationHttp.as(get(URL), ownerOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(ownerFinalBlind.getId().toString()))
                .andExpect(jsonPath("$[0]", hasKey("best_bid")))
                .andExpect(jsonPath("$[0].best_bid").value(nullValue()))
                .andExpect(jsonPath("$[0].in_final_phase").value(true))
                .andExpect(jsonPath("$[1].id").value(ownerBlind.getId().toString()))
                .andExpect(jsonPath("$[1]", not(hasKey("best_bid"))))
                .andExpect(jsonPath("$[1].in_final_phase").value(nullValue()));
    }

    @Test
    @DisplayName("the foreign organization lists only its own auction and its phase is not the owner's")
    void foreignListsItsOwnPhase() throws Exception {
        mvc.perform(IsolationHttp.as(get(URL), otherOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(otherVisible.getId().toString()))
                .andExpect(jsonPath("$[0].in_final_phase").value(false));
    }

    @Test
    @DisplayName("the single-auction read reports the phase of its own organization only")
    void detailReportsOwnPhase() throws Exception {
        mvc.perform(IsolationHttp.as(get(URL + "/" + ownerFinalBlind.getId() + "/detail"), ownerOrganization,
                        TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.in_final_phase").value(true));
        mvc.perform(IsolationHttp.as(get(URL + "/" + otherVisible.getId() + "/detail"), otherOrganization,
                        TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.in_final_phase").value(false));
    }

    @Test
    @DisplayName("a foreign auction in its final phase answers the 404 of a missing one and exposes no phase")
    void foreignDetailIsTheNotFoundOfAMissingAuction() throws Exception {
        String url = URL + "/" + ownerFinalBlind.getId() + "/detail";

        MvcResult foreign = mvc.perform(IsolationHttp.as(get(url), otherOrganization, TestUsers.id("student-1"),
                        "STUDENT"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + "auction-not-found"))
                .andExpect(jsonPath("$.in_final_phase").doesNotExist())
                .andExpect(jsonPath("$.best_bid").doesNotExist()).andReturn();
        auctions.deleteById(ownerFinalBlind.getId());
        MvcResult missing = mvc.perform(IsolationHttp.as(get(url), otherOrganization, TestUsers.id("student-1"),
                "STUDENT")).andExpect(status().isNotFound()).andReturn();

        assertThat(IsolationHttp.comparable(foreign.getResponse().getContentAsString(StandardCharsets.UTF_8)))
                .isEqualTo(IsolationHttp.comparable(missing.getResponse().getContentAsString(StandardCharsets.UTF_8)));
    }

    private AuctionEntity open(UUID organizationId, AuctionMode mode, LocalDateTime endsAt) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(organizationId);
        auction.setCourseId(COURSE);
        auction.setCreatedBy(TestUsers.id("prof-1"));
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(mode);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(mode == AuctionMode.VISIBLE ? 5 : null);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t-phase-isolation")
                .itemType(ItemType.SHIELD).itemName("Shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.setStartsAt(NOW.minusHours(1));
        auction.setEndsAt(endsAt);
        auction.transitionTo(AuctionStatus.OPEN);
        return auctions.saveAndFlush(auction);
    }
}
