package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionListItemDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionQueryService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.node.NullNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Actual query route, flat list wire contract and problem answers. */
@ExtendWith(MockitoExtension.class)
class AuctionQueryContractTest {

    @Mock private AuctionQueryService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AuctionQueryController(service))
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void listIsFlatSnakeCaseWithModeSpecificBestOfferAndFinalPhase() throws Exception {
        AuctionListItemDto blind = new AuctionListItemDto(
                response(AuctionMode.BLIND, LocalDateTime.parse("2026-10-19T12:02:00"), null), null, null);
        AuctionListItemDto visible = new AuctionListItemDto(
                response(AuctionMode.VISIBLE, LocalDateTime.parse("2026-10-19T12:05:00"), 5),
                NullNode.getInstance(), Boolean.TRUE);
        when(service.listOpen(any(), anyString(), anyString(), any())).thenReturn(List.of(blind, visible));

        mvc.perform(get("/api/market/courses/course-1/auctions")
                        .principal(new UsernamePasswordAuthenticationToken("student-1", "n/a",
                                List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))))
                        .header("X-User-Id", "student-1")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].course_id").value("course-1"))
                .andExpect(jsonPath("$[0].mode").value("BLIND"))
                .andExpect(jsonPath("$[0].ends_at").value("2026-10-19T12:02:00"))
                .andExpect(jsonPath("$[0]", not(hasKey("best_bid"))))
                .andExpect(jsonPath("$[0].in_final_phase").value(nullValue()))
                .andExpect(jsonPath("$[1].mode").value("VISIBLE"))
                .andExpect(jsonPath("$[1].final_phase_minutes").value(5))
                .andExpect(jsonPath("$[1]", hasKey("best_bid")))
                .andExpect(jsonPath("$[1].best_bid").value(nullValue()))
                .andExpect(jsonPath("$[1].in_final_phase").value(true))
                .andExpect(jsonPath("$[1].lot.template_id").value("shield"))
                .andExpect(jsonPath("$[1].lot.configuration.charges").value(2));
    }

    @Test
    void enrollmentFailureKeepsTheExistingProblemContract() throws Exception {
        when(service.listOpen(any(), anyString(), anyString(), any()))
                .thenThrow(new StudentNotEnrolledException("student-1", "course-1"));

        mvc.perform(get("/api/market/courses/course-1/auctions")
                        .principal(new UsernamePasswordAuthenticationToken("student-1", "n/a",
                                List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))))
                        .header("X-User-Id", "student-1")
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString()))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MARKET_STUDENT_NOT_ENROLLED"));
    }

    /**
     * Builds one flat response base for the list-only fields.
     *
     * @param mode   bidding mode
     * @param endsAt closing instant
     * @param phase  final phase minutes, null in a blind auction
     * @return the response the list item extends
     */
    private static AuctionResponseDto response(AuctionMode mode, LocalDateTime endsAt, Integer phase) {
        AuctionResponseDto.Configuration configuration = new AuctionResponseDto.Configuration(2,
                ChallengeApplicability.ALL, false, null, null, null, null, null, null);
        return new AuctionResponseDto(UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831"),
                "course-1", "prof-1", AuctionStatus.OPEN, mode,
                LocalDateTime.parse("2026-10-19T12:00:00"), endsAt, phase, BigDecimal.ONE,
                BigDecimal.TEN, null, true,
                new AuctionResponseDto.Lot("shield", ItemType.SHIELD, "Shield", null, configuration, 2, "default"));
    }
}
