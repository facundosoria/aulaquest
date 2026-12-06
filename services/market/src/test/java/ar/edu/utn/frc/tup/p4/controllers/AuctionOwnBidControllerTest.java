package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionOwnBidResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOwnBidNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.services.AuctionOwnBidService;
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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tests for {@link AuctionOwnBidController}. */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionOwnBidController tests")
class AuctionOwnBidControllerTest {

    private static final String COURSE = "course-1";
    private static final String STUDENT = "student-1";
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final String URL = "/api/market/courses/{courseId}/auctions/{auctionId}/bids/mine";

    @Mock
    private AuctionOwnBidService service;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AuctionOwnBidController(service))
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(new LocalValidatorFactoryBean())
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .build();
    }

    @Test
    @DisplayName("Returns 200 with snake_case DTO when student has a confirmed bid")
    void getOwnBid_should_return200_withSnakeCaseDto_when_bidExists() throws Exception {
        LocalDateTime createdAt = LocalDateTime.of(2026, 10, 21, 12, 0);
        LocalDateTime expiresAt = LocalDateTime.of(2026, 10, 25, 12, 0);
        AuctionOwnBidResponseDto dto = new AuctionOwnBidResponseDto(
                9L,
                AUCTION_ID,
                AuctionBidStatus.ACTIVE,
                new BigDecimal("125.00"),
                "hld-abc123",
                expiresAt,
                createdAt,
                null
        );

        when(service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT)).thenReturn(dto);

        mvc.perform(get(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.bid_id").value(9))
                .andExpect(jsonPath("$.auction_id").value(AUCTION_ID.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.amount").value(125.00))
                .andExpect(jsonPath("$.hold_id").value("hld-abc123"))
                .andExpect(jsonPath("$.created_at").isNotEmpty())
                .andExpect(jsonPath("$.withdrawn_at").doesNotExist());

        verify(service).getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT);
    }

    @Test
    @DisplayName("Returns 404 problem JSON when the auction is not found")
    void getOwnBid_should_return404_when_auctionNotFound() throws Exception {
        when(service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT))
                .thenThrow(new AuctionNotFoundException("Subasta inexistente"));

        mvc.perform(get(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("Returns 404 problem JSON with coded error when own bid is not found")
    void getOwnBid_should_return404_when_ownBidNotFound() throws Exception {
        when(service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT))
                .thenThrow(new AuctionOwnBidNotFoundException(AUCTION_ID));

        mvc.perform(get(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value(MarketErrorCode.MARKET_AUCTION_OWN_BID_NOT_FOUND.name()));
    }

    @Test
    @DisplayName("Returns 403 problem JSON when student is excluded from auction")
    void getOwnBid_should_return403_when_studentExcluded() throws Exception {
        when(service.getOwnBid(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT))
                .thenThrow(new AuctionBidStudentExcludedException(AUCTION_ID));

        mvc.perform(get(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value(MarketErrorCode.MARKET_AUCTION_BID_STUDENT_EXCLUDED.name()));
    }

    @Test
    @DisplayName("Returns 400 when X-User-Id header is missing")
    void getOwnBid_should_return400_when_missingUserIdHeader() throws Exception {
        mvc.perform(get(URL, COURSE, AUCTION_ID))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("Requires the bid permission, with STUDENT as its legacy role, and no service")
    void getOwnBid_should_requireTheBidPermissionOfStudentsOnly() throws NoSuchMethodException {
        Method method = AuctionOwnBidController.class.getMethod("getOwnBid", String.class, UUID.class, String.class,
                UUID.class);
        RequirePermission permission = method.getAnnotation(RequirePermission.class);
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);

        assertThat(permission.value()).isEqualTo(MarketPermissions.AUCTION_BID);
        assertThat(permission.legacyRoles()).containsExactly("STUDENT");
        assertThat(preAuthorize.value()).isEqualTo(ServiceCallerGuard.PERSONS_ONLY);
    }
}
