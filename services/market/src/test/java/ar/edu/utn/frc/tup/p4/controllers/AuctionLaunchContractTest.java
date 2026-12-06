package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOfferTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionHoldTtlPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLaunchService;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLaunchWriter;
import ar.edu.utn.frc.tup.p4.services.impl.LosingBidsPayPolicy;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Actual launch route, flat success response and problem wire contract. */
@ExtendWith(MockitoExtension.class)
class AuctionLaunchContractTest {

    @Mock private AuctionLaunchService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AuctionLaunchController(service))
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void createReturnsFlatSnakeCaseFrozenLot() throws Exception {
        AuctionResponseDto.Configuration config = new AuctionResponseDto.Configuration(3,
                ChallengeApplicability.ALL, false, null, null, null, null, null, null);
        AuctionResponseDto response = new AuctionResponseDto(UUID.randomUUID(), "course-1", "prof-1",
                AuctionStatus.OPEN, AuctionMode.VISIBLE, LocalDateTime.parse("2026-10-19T12:00:00"),
                LocalDateTime.parse("2026-10-19T13:00:00"), 5, BigDecimal.ONE,
                BigDecimal.TEN, null, true,
                new AuctionResponseDto.Lot("shield", ItemType.SHIELD, "Shield", null, config, 2, "default"));
        when(service.launch(any(), anyString(), anyString(), any(), any())).thenReturn(response);

        mvc.perform(post("/api/market/courses/course-1/auctions")
                        .principal(new UsernamePasswordAuthenticationToken("prof-1", "n/a",
                                List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))))
                        .header("X-User-Id", "prof-1")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\","
                                + "\"duration_minutes\":60,\"final_phase_minutes\":5}"))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.course_id").value("course-1"))
                .andExpect(jsonPath("$.created_by").value("prof-1"))
                .andExpect(jsonPath("$.snapshot_frozen").value(true))
                .andExpect(jsonPath("$.source_catalog_offer_id").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.lot.template_id").value("shield"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(3))
                .andExpect(jsonPath("$.lot.configuration.boost_mode").doesNotExist())
                .andExpect(jsonPath("$.warnings").doesNotExist());
    }

    @Test
    void invalidSelectionUsesExistingProblemContract() throws Exception {
        when(service.launch(any(), anyString(), anyString(), any(), any())).thenThrow(
                new InvalidRequestException("lot.template_id", "Missing template",
                        MarketErrorCode.MARKET_TEMPLATE_NOT_FOUND, Map.of()));
        mvc.perform(post("/api/market/courses/course-1/auctions")
                        .principal(new UsernamePasswordAuthenticationToken("prof-1", "n/a",
                                List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))))
                        .header("X-User-Id", "prof-1")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":{\"template_id\":\"missing\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("lot.template_id"));
    }

    @Test
    void lifeLotKeepsTheStableAuctionTypeCode() throws Exception {
        when(service.launch(any(), anyString(), anyString(), any(), any())).thenThrow(
                new AuctionOfferTypeNotAllowedException("La plantilla life es una vida y no puede subastarse."));
        mvc.perform(post("/api/market/courses/course-1/auctions")
                        .principal(new UsernamePasswordAuthenticationToken("prof-1", "n/a",
                                List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))))
                        .header("X-User-Id", "prof-1")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lot\":{\"template_id\":\"life\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.errors[0].field").value("lot.template_id"))
                .andExpect(jsonPath("$.errors[0].code").value("MARKET_AUCTION_OFFER_TYPE_NOT_ALLOWED"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBiddingRules")
    void biddingValidationKeepsWireFieldCodeAndProblemShape(String caseName, String payload,
                                                             String field, String fieldCode) throws Exception {
        CourseMembershipService memberships = org.mockito.Mockito.mock(CourseMembershipService.class);
        CourseMarketAvailabilityService market = org.mockito.Mockito.mock(CourseMarketAvailabilityService.class);
        AuctionLaunchWriter writer = org.mockito.Mockito.mock(AuctionLaunchWriter.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            AuctionLaunchService validatingService = new AuctionLaunchService(memberships, market, writer, validator,
                    new LosingBidsPayPolicy(true),
                    new AuctionHoldTtlPolicy(java.time.Duration.ofHours(24), java.time.Duration.ofDays(16)));
            MockMvc validatingMvc = MockMvcBuilders.standaloneSetup(new AuctionLaunchController(validatingService))
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                    .setMessageConverters(RestWire.converter())
                    .setControllerAdvice(new GlobalExceptionHandler()).build();

            validatingMvc.perform(post("/api/market/courses/course-1/auctions")
                            .principal(new UsernamePasswordAuthenticationToken("prof-1", "n/a",
                                    List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                            .header("X-User-Id", "prof-1")
                            .header("X-Organization-Id", TestOrganizations.ORG_A.toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors.length()").value(1))
                    .andExpect(jsonPath("$.errors[0].field").value(field))
                    .andExpect(jsonPath("$.errors[0].code").value(fieldCode));
        }
    }

    private static Stream<Arguments> invalidBiddingRules() {
        String prefix = "{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\",";
        return Stream.of(
                Arguments.of("final phase", prefix
                                + "\"duration_minutes\":60,\"final_phase_minutes\":0}",
                        "final_phase_minutes", "MARKET_AUCTION_FINAL_PHASE_INVALID"),
                Arguments.of("minimum increment", prefix
                                + "\"duration_minutes\":60,\"final_phase_minutes\":5,\"min_increment\":0}",
                        "min_increment", "MARKET_AUCTION_MIN_INCREMENT_INVALID"),
                Arguments.of("rebid in a visible auction", prefix
                                + "\"duration_minutes\":60,\"final_phase_minutes\":5,"
                                + "\"allow_rebid_after_withdrawal\":true}",
                        "allow_rebid_after_withdrawal", "MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID"),
                Arguments.of("rebid while the losing bids pay",
                        "{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"BLIND\",\"duration_minutes\":60,"
                                + "\"losing_bids_pay\":true,\"allow_rebid_after_withdrawal\":true}",
                        "allow_rebid_after_withdrawal", "MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID"),
                Arguments.of("maximum duration", prefix
                                + "\"duration_minutes\":20161,\"final_phase_minutes\":5}",
                        "duration_minutes", "VALIDATION_OUT_OF_RANGE"),
                Arguments.of("negative base amount", prefix
                                + "\"duration_minutes\":60,\"final_phase_minutes\":5,\"base_amount\":-1}",
                        "base_amount", "VALIDATION_OUT_OF_RANGE"));
    }
}
