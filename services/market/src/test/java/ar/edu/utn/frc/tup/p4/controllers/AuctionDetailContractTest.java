package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultStepDto;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultState;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionQueryService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.node.NullNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Route, snake_case wire contract and problem answers of the single-auction read (US-8397 / Task-12134). */
@ExtendWith(MockitoExtension.class)
@DisplayName("GET /courses/{courseId}/auctions/{auctionId}/detail contract")
class AuctionDetailContractTest {

    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final String URL = "/api/market/courses/course-1/auctions/" + AUCTION_ID + "/detail";

    @Mock private AuctionQueryService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AuctionQueryController(service))
                .setMessageConverters(RestWire.converter())
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("an open visible auction is flat snake_case with the listing facts and a null result")
    void detail_should_beFlatSnakeCase_withListingFactsAndNullResult() throws Exception {
        when(service.getById(any(), anyString(), any(), anyString(), any())).thenReturn(new AuctionDetailDto(
                response(AuctionStatus.OPEN, AuctionMode.VISIBLE, 5), NullNode.getInstance(), Boolean.TRUE, null));

        asStudent()
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(AUCTION_ID.toString()))
                .andExpect(jsonPath("$.course_id").value("course-1"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.mode").value("VISIBLE"))
                .andExpect(jsonPath("$.starts_at").value("2026-10-19T12:00:00"))
                .andExpect(jsonPath("$.ends_at").value("2026-10-19T14:00:00"))
                .andExpect(jsonPath("$.final_phase_minutes").value(5))
                .andExpect(jsonPath("$.min_increment").value(1))
                .andExpect(jsonPath("$.base_amount").value(10))
                .andExpect(jsonPath("$.lot.template_id").value("shield"))
                .andExpect(jsonPath("$.lot.configuration.charges").value(2))
                .andExpect(jsonPath("$", hasKey("best_bid")))
                .andExpect(jsonPath("$.best_bid").value(nullValue()))
                .andExpect(jsonPath("$.in_final_phase").value(true))
                .andExpect(jsonPath("$", hasKey("result")))
                .andExpect(jsonPath("$.result").value(nullValue()))
                .andExpect(jsonPath("$", not(hasKey("winner_bid_id"))))
                .andExpect(jsonPath("$", not(hasKey("final_amount"))));
        verify(service).getById(eq(TestOrganizations.ORG_A), eq("course-1"), eq(AUCTION_ID), eq("student-1"),
                eq(Set.of(UserRole.STUDENT)));
    }

    @Test
    @DisplayName("an ended auction carries its state without a best offer")
    void detail_should_carryAnEndedState_withoutBestBid() throws Exception {
        when(service.getById(any(), anyString(), any(), anyString(), any())).thenReturn(new AuctionDetailDto(
                response(AuctionStatus.MARKED_DESERTED, AuctionMode.BLIND, null), null, null,
                AuctionResultDto.builder().state(AuctionResultState.DESERTED).build()));

        asStudent()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MARKED_DESERTED"))
                .andExpect(jsonPath("$", not(hasKey("best_bid"))))
                .andExpect(jsonPath("$.in_final_phase").value(nullValue()))
                .andExpect(jsonPath("$.result.state").value("DESERTED"))
                .andExpect(jsonPath("$.result", not(hasKey("outcome"))))
                .andExpect(jsonPath("$.result", not(hasKey("steps"))));
    }

    @Test
    @DisplayName("a closing auction carries the staff result in snake_case, with no hold or event ids")
    void detail_should_carryTheStaffResult() throws Exception {
        when(service.getById(any(), anyString(), any(), anyString(), any())).thenReturn(new AuctionDetailDto(
                response(AuctionStatus.RELEASING_LOSERS, AuctionMode.VISIBLE, 5), null, null,
                AuctionResultDto.builder().state(AuctionResultState.CLOSING).winnerBidId(7L)
                        .winnerStudentId("student-2").finalAmount(new BigDecimal("50.00"))
                        .steps(List.of(new AuctionResultStepDto(AuctionSettlementStepType.LEDGER_CONFIRM,
                                AuctionResultStepStatus.CONFIRMED))).build()));

        asStudent()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.state").value("CLOSING"))
                .andExpect(jsonPath("$.result.winner_bid_id").value(7))
                .andExpect(jsonPath("$.result.winner_student_id").value("student-2"))
                .andExpect(jsonPath("$.result.final_amount").value(50.00))
                .andExpect(jsonPath("$.result.steps[0].step_type").value("LEDGER_CONFIRM"))
                .andExpect(jsonPath("$.result.steps[0].bid_id").doesNotExist())
                .andExpect(jsonPath("$.result.steps[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.result.steps[0]", not(hasKey("hold_id"))))
                .andExpect(jsonPath("$.result", not(hasKey("hold_id"))));
    }

    @Test
    @DisplayName("an auction outside the course answers the not-found problem")
    void detail_should_answerNotFoundProblem() throws Exception {
        when(service.getById(any(), anyString(), any(), anyString(), any()))
                .thenThrow(new AuctionNotFoundException("La subasta no existe en el curso course-1"));

        asStudent()
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
    }

    @Test
    @DisplayName("a student of another cohort answers the enrollment problem")
    void detail_should_answerEnrollmentProblem() throws Exception {
        when(service.getById(any(), anyString(), any(), anyString(), any()))
                .thenThrow(new StudentNotEnrolledException("student-1", "course-1"));

        asStudent()
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MARKET_STUDENT_NOT_ENROLLED"));
    }

    @Test
    @DisplayName("a cohort whose market is disabled answers COURSE_MARKET_DISABLED")
    void detail_should_answerMarketDisabledProblem() throws Exception {
        when(service.getById(any(), anyString(), any(), anyString(), any()))
                .thenThrow(new CourseMarketDisabledException("course-1"));

        asStudent()
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("COURSE_MARKET_DISABLED"));
    }

    @Test
    @DisplayName("an auction id that is not a UUID is a bad request")
    void detail_should_rejectAMalformedId() throws Exception {
        mvc.perform(get("/api/market/courses/course-1/auctions/not-a-uuid/detail")
                        .principal(student())
                        .header("X-User-Id", "student-1"))
                .andExpect(status().isBadRequest());
    }

    /**
     * Performs the read as an enrolled student.
     *
     * @return the pending result
     */
    private ResultActions asStudent() throws Exception {
        return mvc.perform(get(URL).principal(student()).header("X-User-Id", "student-1"));
    }

    /**
     * Builds the gateway principal of a student.
     *
     * @return the authentication
     */
    private static UsernamePasswordAuthenticationToken student() {
        return new UsernamePasswordAuthenticationToken("student-1", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    }

    /**
     * Builds one flat response base.
     *
     * @param state lifecycle state
     * @param mode  bidding mode
     * @param phase final phase minutes, null in a blind auction
     * @return the response the detail extends
     */
    private static AuctionResponseDto response(AuctionStatus state, AuctionMode mode, Integer phase) {
        AuctionResponseDto.Configuration configuration = new AuctionResponseDto.Configuration(2,
                ChallengeApplicability.ALL, false, null, null, null, null, null, null);
        return new AuctionResponseDto(AUCTION_ID, "course-1", "prof-1", state, mode,
                LocalDateTime.parse("2026-10-19T12:00:00"), LocalDateTime.parse("2026-10-19T14:00:00"), phase,
                BigDecimal.ONE, BigDecimal.TEN, null, true,
                new AuctionResponseDto.Lot("shield", ItemType.SHIELD, "Shield", null, configuration, 2, "default"));
    }
}
