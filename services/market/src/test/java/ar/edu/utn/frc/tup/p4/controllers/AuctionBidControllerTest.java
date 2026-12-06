package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidWithdrawalResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAttemptInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.services.AuctionBidService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP wire and problem-contract tests for student bid registration. */
@ExtendWith(MockitoExtension.class)
class AuctionBidControllerTest {

    private static final String COURSE = "course-1";
    private static final String STUDENT = "student-1";
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final String URL = "/api/market/courses/{courseId}/auctions/{auctionId}/bids";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";

    @Mock private AuctionBidService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AuctionBidController(service))
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(new LocalValidatorFactoryBean())
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .build();
    }

    @Test
    void eligibleStudentReceivesAcceptedSnakeCaseAttempt() throws Exception {
        AuctionBidRequestDto request = new AuctionBidRequestDto(new BigDecimal("125.00"), "key-1");
        AuctionBidResponseDto response = new AuctionBidResponseDto(17L, AUCTION_ID,
                AuctionBidAttemptStatus.PENDING, new BigDecimal("125.00"), true,
                LocalDateTime.parse("2026-10-21T12:00:00"));
        when(service.register(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT, request)).thenReturn(response);

        mvc.perform(post(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":125.00,\"idempotency_key\":\"key-1\"}"))
                .andExpect(status().isAccepted())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.attempt_id").value(17))
                .andExpect(jsonPath("$.auction_id").value(AUCTION_ID.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.requested_total_amount").value(125.00))
                .andExpect(jsonPath("$.sealed_phase").value(true))
                .andExpect(jsonPath("$.created_at").value("2026-10-21T12:00:00"));

        verify(service).register(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT, request);
    }

    @Test
    void blankIdempotencyKeyIsRejectedBeforeTheService() throws Exception {
        mvc.perform(post(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":125.00,\"idempotency_key\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }

    @Test
    void admissionFailureKeepsItsStatusAndStableCode() throws Exception {
        AuctionBidRequestDto request = new AuctionBidRequestDto(new BigDecimal("5.00"), "key-1");
        when(service.register(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT, request)).thenThrow(
                new AuctionBidAdmissionException(HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_BELOW_BASE,
                        Map.of("baseAmount", new BigDecimal("10.00")),
                        "La primera oferta debe alcanzar el monto base."));

        mvc.perform(post(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":5.00,\"idempotency_key\":\"key-1\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(ERRORS + "auction-bid-rejected"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_BID_BELOW_BASE"))
                .andExpect(jsonPath("$.params.baseAmount").value(10.00));
    }

    @Test
    void excludedStudentAnswersCodedForbiddenProblem() throws Exception {
        AuctionBidRequestDto request = new AuctionBidRequestDto(new BigDecimal("125.00"), "key-1");
        when(service.register(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT, request))
                .thenThrow(new AuctionBidStudentExcludedException(AUCTION_ID));

        mvc.perform(post(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":125.00,\"idempotency_key\":\"key-1\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(ERRORS + "auction-bid-student-excluded"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_BID_STUDENT_EXCLUDED"))
                .andExpect(jsonPath("$.params.auctionId").value(AUCTION_ID.toString()));
    }

    @Test
    void pendingAttemptAnswersCodedConflictProblem() throws Exception {
        AuctionBidRequestDto request = new AuctionBidRequestDto(new BigDecimal("125.00"), "key-2");
        when(service.register(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT, request))
                .thenThrow(new AuctionBidAttemptInProgressException(AUCTION_ID));

        mvc.perform(post(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":125.00,\"idempotency_key\":\"key-2\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(ERRORS + "auction-bid-attempt-in-progress"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS"))
                .andExpect(jsonPath("$.params.auctionId").value(AUCTION_ID.toString()));
    }

    @Test
    void sharedIdempotencyConflictKeepsTheContractOfPurchasesAndContributions() throws Exception {
        AuctionBidRequestDto request = new AuctionBidRequestDto(new BigDecimal("130.00"), "key-1");
        when(service.register(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT, request))
                .thenThrow(new IdempotencyKeyConflictException("key-1", "una oferta distinta"));

        mvc.perform(post(URL, COURSE, AUCTION_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":130.00,\"idempotency_key\":\"key-1\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(ERRORS + "idempotency-key-conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("MARKET_IDEMPOTENCY_KEY_CONFLICT"));
    }

    @Test
    void withdrawalAnswersWithdrawnSnakeCaseBody() throws Exception {
        AuctionBidWithdrawalResponseDto response = new AuctionBidWithdrawalResponseDto(9L, AUCTION_ID,
                AuctionBidStatus.WITHDRAWN, new BigDecimal("125.00"), true,
                LocalDateTime.parse("2026-10-21T12:00:00"));
        when(service.withdraw(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT)).thenReturn(response);

        mvc.perform(delete(URL, COURSE, AUCTION_ID).header(IdentityHeaders.USER_ID, STUDENT))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.bid_id").value(9))
                .andExpect(jsonPath("$.auction_id").value(AUCTION_ID.toString()))
                .andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.amount").value(125.00))
                .andExpect(jsonPath("$.refund_pending").value(true))
                .andExpect(jsonPath("$.withdrawn_at").value("2026-10-21T12:00:00"));

        verify(service).withdraw(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT);
    }

    @Test
    void withdrawalOfAVisibleAuctionKeepsItsModeCode() throws Exception {
        when(service.withdraw(TestOrganizations.ORG_A, COURSE, AUCTION_ID, STUDENT)).thenThrow(new AuctionBidAdmissionException(
                HttpStatus.CONFLICT, MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_MODE_NOT_ALLOWED,
                Map.of("mode", AuctionMode.VISIBLE), "Solo podés retirar tu oferta en una subasta a ciegas."));

        mvc.perform(delete(URL, COURSE, AUCTION_ID).header(IdentityHeaders.USER_ID, STUDENT))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(ERRORS + "auction-bid-rejected"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("MARKET_AUCTION_BID_WITHDRAWAL_MODE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.mode").value("VISIBLE"));
    }

    @Test
    void withdrawalEndpointDeclaresStudentOnlyAuthorization() throws Exception {
        var withdrawal = AuctionBidController.class
                .getMethod("withdraw", String.class, UUID.class, String.class, UUID.class);
        RequirePermission permission = withdrawal.getAnnotation(RequirePermission.class);

        assertThat(permission.value()).isEqualTo(MarketPermissions.AUCTION_BID);
        assertThat(permission.legacyRoles()).containsExactly("STUDENT");
        assertThat(withdrawal.getAnnotation(PreAuthorize.class).value()).isEqualTo(ServiceCallerGuard.PERSONS_ONLY);
    }

    @Test
    void endpointDeclaresStudentOnlyAuthorization() throws Exception {
        var register = AuctionBidController.class
                .getMethod("register", String.class, UUID.class, AuctionBidRequestDto.class, String.class, UUID.class);
        RequirePermission permission = register.getAnnotation(RequirePermission.class);

        assertThat(permission.value()).isEqualTo(MarketPermissions.AUCTION_BID);
        assertThat(permission.legacyRoles()).containsExactly("STUDENT");
        assertThat(register.getAnnotation(PreAuthorize.class).value()).isEqualTo(ServiceCallerGuard.PERSONS_ONLY);
    }
}
