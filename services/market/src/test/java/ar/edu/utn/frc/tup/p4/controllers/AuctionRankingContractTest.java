package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionRankingDto;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionRankingService;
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

/** Route, snake_case wire contract and problem answers of the auction ranking read. */
@ExtendWith(MockitoExtension.class)
@DisplayName("GET /courses/{courseId}/auctions/{auctionId}/ranking contract")
class AuctionRankingContractTest {

    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final String URL = "/api/market/courses/course-1/auctions/" + AUCTION_ID + "/ranking";
    private static final LocalDateTime PLACED_AT = LocalDateTime.parse("2026-10-30T14:05:12");

    @Mock private AuctionRankingService service;
    @Mock private PermissionEvaluator permissions;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AuctionRankingController(
                        permissions, new AuthzProperties(), service))
                .setMessageConverters(RestWire.converter())
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("a visible ranking is flat snake_case, without student ids")
    void ranking_should_beSnakeCase_withoutStudentIds() throws Exception {
        when(service.ranking(any(), anyString(), any(), anyString(), any())).thenReturn(new AuctionRankingDto(
                AuctionMode.VISIBLE, 2, 2, new BigDecimal("120.00"), PLACED_AT, 31L, List.of(
                        new AuctionRankingDto.Entry(1, "Valentina C.", new BigDecimal("150.00"), PLACED_AT, false),
                        new AuctionRankingDto.Entry(2, "Ana P.", new BigDecimal("120.00"), PLACED_AT, true))));

        asStudent()
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.mode").value("VISIBLE"))
                .andExpect(jsonPath("$.total_bidders").value(2))
                .andExpect(jsonPath("$.my_position").value(2))
                .andExpect(jsonPath("$.my_amount").value(120.00))
                .andExpect(jsonPath("$.my_placed_at").value("2026-10-30T14:05:12"))
                .andExpect(jsonPath("$.missing_to_lead").value(31))
                .andExpect(jsonPath("$.entries[0].position").value(1))
                .andExpect(jsonPath("$.entries[0].display_name").value("Valentina C."))
                .andExpect(jsonPath("$.entries[0].amount").value(150.00))
                .andExpect(jsonPath("$.entries[0].placed_at").value("2026-10-30T14:05:12"))
                .andExpect(jsonPath("$.entries[0].is_me").value(false))
                .andExpect(jsonPath("$.entries[1].is_me").value(true))
                .andExpect(jsonPath("$.entries[0]", not(hasKey("student_id"))))
                .andExpect(jsonPath("$.entries[0]", not(hasKey("displayName"))))
                .andExpect(jsonPath("$.entries[0]", not(hasKey("isMe"))))
                .andExpect(jsonPath("$", not(hasKey("totalBidders"))))
                .andExpect(jsonPath("$", not(hasKey("missingToLead"))));
        verify(service).ranking(eq(TestOrganizations.ORG_A), eq("course-1"), eq(AUCTION_ID), eq("student-1"),
                eq(Set.of(UserRole.STUDENT)));
    }

    @Test
    @DisplayName("a blind ranking keeps the hidden fields as explicit nulls and only the own row")
    void ranking_should_keepHiddenFieldsAsNulls() throws Exception {
        when(service.ranking(any(), anyString(), any(), anyString(), any())).thenReturn(new AuctionRankingDto(
                AuctionMode.BLIND, null, null, new BigDecimal("120.00"), PLACED_AT, null, List.of(
                        new AuctionRankingDto.Entry(null, "Ana P.", new BigDecimal("120.00"), PLACED_AT, true))));

        asStudent()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("BLIND"))
                .andExpect(jsonPath("$", hasKey("total_bidders")))
                .andExpect(jsonPath("$.total_bidders").value(nullValue()))
                .andExpect(jsonPath("$", hasKey("my_position")))
                .andExpect(jsonPath("$.my_position").value(nullValue()))
                .andExpect(jsonPath("$", hasKey("missing_to_lead")))
                .andExpect(jsonPath("$.missing_to_lead").value(nullValue()))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0]", hasKey("position")))
                .andExpect(jsonPath("$.entries[0].position").value(nullValue()))
                .andExpect(jsonPath("$.entries[0].is_me").value(true));
    }

    @Test
    @DisplayName("an auction that never opened for a student answers the not-found problem")
    void ranking_should_answerNotFoundProblem() throws Exception {
        when(service.ranking(any(), anyString(), any(), anyString(), any()))
                .thenThrow(new AuctionNotFoundException("La subasta no existe en el curso course-1"));

        asStudent()
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_NOT_FOUND"));
    }

    @Test
    @DisplayName("a student that is not a member of the course answers the enrollment problem")
    void ranking_should_answerEnrollmentProblem() throws Exception {
        when(service.ranking(any(), anyString(), any(), anyString(), any()))
                .thenThrow(new StudentNotEnrolledException("student-1", "course-1"));

        asStudent()
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MARKET_STUDENT_NOT_ENROLLED"));
    }

    @Test
    @DisplayName("an auction id that is not a UUID is a bad request")
    void ranking_should_rejectAMalformedId() throws Exception {
        mvc.perform(get("/api/market/courses/course-1/auctions/not-a-uuid/ranking")
                        .principal(student())
                        .header("X-User-Id", "student-1"))
                .andExpect(status().isBadRequest());
    }

    private ResultActions asStudent() throws Exception {
        return mvc.perform(get(URL).principal(student()).header("X-User-Id", "student-1"));
    }

    private static UsernamePasswordAuthenticationToken student() {
        return new UsernamePasswordAuthenticationToken("student-1", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    }
}
