package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-to-H2 acceptance of direct auction creation and authorization: covers
 * scenarios 1 to 3 of US-5347 and the out-of-rule launches of its CA3, and
 * checks every rejection against the example the published contract
 * documents for it (Taiga #5353).
 */
@SpringBootTest
class AuctionLaunchAcceptanceTest {

    private static final String COURSE_ID = "T5350_DIRECT_AUCTION";
    private static final String URL = "/api/market/courses/" + COURSE_ID + "/auctions";
    private static final String API_DOCS = "/api/market/v3/api-docs";
    private static final String VALID_VISIBLE_LAUNCH = "{\"lot\":{\"template_id\":\"t5350-shield\"},"
            + "\"mode\":\"VISIBLE\",\"duration_minutes\":4320,\"final_phase_minutes\":30,\"min_increment\":5}";
    private static final ObjectMapper MAPPER = new ObjectMapper();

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
                .templateId("t5350-shield").itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build();
        templateId = templates.saveAndFlush(template).getId();
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream().filter(auction -> COURSE_ID.equals(auction.getCourseId()))
                .forEach(auctions::delete);
        templates.deleteById(templateId);
    }

    @Test
    void professorLaunchPersistsOneFrozenLotWithoutOffer() throws Exception {
        mvc.perform(post(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":{\"template_id\":\"t5350-shield\","
                                + "\"configuration\":{\"charges\":4}},\"mode\":\"VISIBLE\","
                                + "\"duration_minutes\":60,\"final_phase_minutes\":5,"
                                + "\"base_amount\":10}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.snapshot_frozen").value(true))
                .andExpect(jsonPath("$.lot.configuration.charges").value(4))
                .andExpect(jsonPath("$.source_catalog_offer_id")
                        .value(org.hamcrest.Matchers.nullValue()));
        List<AuctionEntity> stored = auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())).toList();
        assertThat(stored).hasSize(1);
        AuctionEntity auction = stored.getFirst();
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(auction.isSnapshotFrozen()).isTrue();
        assertThat(auction.getSourceOfferId()).isNull();
        assertThat(auction.getItemSnapshot().getCharges()).isEqualTo(4);
        verify(memberships).requireAuctionStaff(any(), any(), any(), any());
    }

    @Test
    void studentWithInvalidLotIsForbiddenBeforeTemplateAccessAndWrites() throws Exception {
        long before = auctions.count();
        mvc.perform(post(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":null}"))
                .andExpect(status().isForbidden());
        assertThat(auctions.count()).isEqualTo(before);
        verify(market, never()).requireEnabled(any(), any());
    }

    @Test
    void missingIdentityIsUnauthorizedWithoutWrites() throws Exception {
        long before = auctions.count();
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":null}"))
                .andExpect(status().isUnauthorized());
        assertThat(auctions.count()).isEqualTo(before);
    }

    @Test
    void readOnlyProfessorIsForbiddenBeforeMalformedLotIsInspected() throws Exception {
        doThrow(new ProfessorReadOnlyException("Read-only professor"))
                .when(memberships).requireAuctionStaff(any(), any(), any(), any());
        long before = auctions.count();
        mvc.perform(post(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":null}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MARKET_PROFESSOR_READ_ONLY"));
        assertThat(auctions.count()).isEqualTo(before);
        verify(market, never()).requireEnabled(any(), any());
    }

    @Test
    void launch_should_keepLosingBidsPay_when_theProfessorEnablesIt() throws Exception {
        mvc.perform(asProfessor(post(URL)).content("{\"lot\":{\"template_id\":\"t5350-shield\"},"
                        + "\"mode\":\"BLIND\",\"duration_minutes\":60,\"losing_bids_pay\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("BLIND"))
                .andExpect(jsonPath("$.losing_bids_pay").value(true));
        assertThat(storedAuctions()).singleElement()
                .satisfies(auction -> assertThat(auction.isLosingBidsPay()).isTrue());
    }

    @Test
    void launch_should_keepAllowRebidAfterWithdrawal_when_theProfessorEnablesItInABlindAuction() throws Exception {
        mvc.perform(asProfessor(post(URL)).content("{\"lot\":{\"template_id\":\"t5350-shield\"},"
                        + "\"mode\":\"BLIND\",\"duration_minutes\":60,\"allow_rebid_after_withdrawal\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("BLIND"))
                .andExpect(jsonPath("$.allow_rebid_after_withdrawal").value(true))
                .andExpect(jsonPath("$.losing_bids_pay").value(false));
        assertThat(storedAuctions()).singleElement().satisfies(auction -> {
            assertThat(auction.isAllowRebidAfterWithdrawal()).isTrue();
            assertThat(auction.isLosingBidsPay()).isFalse();
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("falseOrAbsentRebidFlags")
    void launch_should_defaultAllowRebidToFalse_when_absentNullOrFalse(String name, String flag) throws Exception {
        mvc.perform(asProfessor(post(URL)).content("{\"lot\":{\"template_id\":\"t5350-shield\"},"
                        + "\"mode\":\"BLIND\",\"duration_minutes\":60" + flag + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.allow_rebid_after_withdrawal").value(false));
        assertThat(storedAuctions()).singleElement()
                .satisfies(auction -> assertThat(auction.isAllowRebidAfterWithdrawal()).isFalse());
    }

    static Stream<Arguments> falseOrAbsentRebidFlags() {
        return Stream.of(
                Arguments.of("absent", ""),
                Arguments.of("null", ",\"allow_rebid_after_withdrawal\":null"),
                Arguments.of("false", ",\"allow_rebid_after_withdrawal\":false"));
    }

    @Test
    void scenarioOneOpensAThreeDayVisibleShieldAuctionWithItsSnapshot() throws Exception {
        mvc.perform(asProfessor(post(URL)).content("{\"lot\":{\"template_id\":\"t5350-shield\"},"
                        + "\"mode\":\"VISIBLE\",\"duration_minutes\":4320,\"final_phase_minutes\":30,"
                        + "\"min_increment\":5}"))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.mode").value("VISIBLE"))
                .andExpect(jsonPath("$.starts_at").value("2026-10-19T12:00:00"))
                .andExpect(jsonPath("$.ends_at").value("2026-10-22T12:00:00"))
                .andExpect(jsonPath("$.final_phase_minutes").value(30))
                .andExpect(jsonPath("$.min_increment").value(5))
                .andExpect(jsonPath("$.losing_bids_pay").value(false))
                .andExpect(jsonPath("$.allow_rebid_after_withdrawal").value(false))
                .andExpect(jsonPath("$.snapshot_frozen").value(true))
                .andExpect(jsonPath("$.lot.template_id").value("t5350-shield"))
                .andExpect(jsonPath("$.lot.item_type").value("SHIELD"))
                .andExpect(jsonPath("$.lot.name").value("Template shield"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(2))
                .andExpect(jsonPath("$.lot.configuration.applicable_challenges").value("ALL"));
        List<AuctionEntity> stored = storedAuctions();
        assertThat(stored).hasSize(1);
        AuctionEntity auction = stored.getFirst();
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(auction.getMode()).isEqualTo(AuctionMode.VISIBLE);
        assertThat(auction.getFinalPhaseMinutes()).isEqualTo(30);
        assertThat(auction.getMinIncrement()).isEqualByComparingTo("5");
        assertThat(auction.isLosingBidsPay()).isFalse();
        assertThat(auction.isAllowRebidAfterWithdrawal()).isFalse();
        assertThat(auction.getItemSnapshot().getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(auction.getItemSnapshot().getCharges()).isEqualTo(2);
    }

    @Test
    void scenarioTwoStudentLaunchIsForbiddenAsProblemJsonWithoutWrites() throws Exception {
        long before = auctions.count();
        MvcResult result = mvc.perform(post(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("student-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_VISIBLE_LAUNCH))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn();
        assertMatchesDocumentedExample(result, OpenApiExamples.FORBIDDEN_403, false);
        assertThat(auctions.count()).isEqualTo(before);
        verify(memberships, never()).requireProfessor(any(), any(), any());
    }

    @Test
    void scenarioThreeFifteenDayAuctionIsRejectedWithTheFourteenDayMaximum() throws Exception {
        long before = auctions.count();
        MvcResult result = mvc.perform(asProfessor(post(URL)).content("{\"lot\":{\"template_id\":\"t5350-shield\"},"
                        + "\"mode\":\"VISIBLE\",\"duration_minutes\":21600,\"final_phase_minutes\":30}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("duration_minutes"))
                .andExpect(jsonPath("$.errors[0].params.max").value(AuctionLaunchDto.MAX_DURATION_MINUTES))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("La duración no puede superar los 20160 minutos (14 días)."))
                .andReturn();
        assertMatchesDocumentedExample(result, OpenApiExamples.AUCTION_DURATION_OUT_OF_RANGE_400, true);
        assertThat(auctions.count()).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedLaunches")
    void outOfRuleLaunchIsRejectedAsDocumentedWithoutWrites(String exampleName, String payload, boolean withDetail)
            throws Exception {
        BaseTemplateEntity life = templates.saveAndFlush(BaseTemplateEntity.builder()
                .templateId("t5353-life").itemType(ItemType.LIFE)
                .name("Template life").description("Template description")
                .defaultCoinPrice(900).defaultLivesGranted(1).active(true).deleted(false).build());
        try {
            long before = auctions.count();
            MvcResult result = mvc.perform(asProfessor(post(URL)).content(payload))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andReturn();
            assertMatchesDocumentedExample(result, exampleName, withDetail);
            assertThat(auctions.count()).isEqualTo(before);
        } finally {
            templates.deleteById(life.getId());
        }
    }

    static Stream<Arguments> rejectedLaunches() {
        String shield = "{\"lot\":{\"template_id\":\"t5350-shield\"},\"mode\":\"VISIBLE\",";
        return Stream.of(
                Arguments.of(OpenApiExamples.AUCTION_FINAL_PHASE_INVALID_400,
                        shield + "\"duration_minutes\":60,\"final_phase_minutes\":60}", true),
                Arguments.of(OpenApiExamples.AUCTION_MIN_INCREMENT_INVALID_400,
                        shield + "\"duration_minutes\":60,\"final_phase_minutes\":5,\"min_increment\":0}", true),
                Arguments.of(OpenApiExamples.AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400,
                        shield + "\"duration_minutes\":60,\"final_phase_minutes\":5,"
                                + "\"allow_rebid_after_withdrawal\":true}", true),
                Arguments.of(OpenApiExamples.AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400,
                        "{\"lot\":{\"template_id\":\"t5350-shield\"},\"mode\":\"BLIND\",\"duration_minutes\":60,"
                                + "\"losing_bids_pay\":true,\"allow_rebid_after_withdrawal\":true}", true),
                Arguments.of(OpenApiExamples.AUCTION_OFFER_TYPE_NOT_ALLOWED_400,
                        "{\"lot\":{\"template_id\":\"t5353-life\"},\"mode\":\"BLIND\","
                                + "\"duration_minutes\":60}", false));
    }

    private MockHttpServletRequestBuilder asProfessor(MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, TestUsers.id("prof-1"))
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON);
    }

    private List<AuctionEntity> storedAuctions() {
        return auctions.findAll().stream().filter(auction -> COURSE_ID.equals(auction.getCourseId())).toList();
    }

    /**
     * Compares a real problem response with the example the published
     * contract documents for it, so the contract cannot drift from the code.
     *
     * @param result real response
     * @param exampleName registered OpenAPI example
     * @param withDetail whether the messages do not depend on request data
     *     (course or template), so they must match the example verbatim
     */
    private void assertMatchesDocumentedExample(MvcResult result, String exampleName, boolean withDetail)
            throws Exception {
        String contract = mvc.perform(get(API_DOCS)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode example = MAPPER.readTree(MAPPER.readTree(contract).path("components").path("examples")
                .path(exampleName).path("value").asText());
        JsonNode actual = MAPPER.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        List<String> fields = withDetail
                ? List.of("type", "title", "status", "error", "code", "params", "detail", "errors")
                : List.of("type", "title", "status", "error", "code");
        fields.forEach(field -> assertThat(actual.path(field))
                .as(exampleName + " " + field).isEqualTo(example.path(field)));
        assertThat(actual.path("errors").findValuesAsText("field")).as(exampleName + " error fields")
                .isEqualTo(example.path("errors").findValuesAsText("field"));
        assertThat(actual.path("errors").findValuesAsText("code")).as(exampleName + " error codes")
                .isEqualTo(example.path("errors").findValuesAsText("code"));
    }
}
