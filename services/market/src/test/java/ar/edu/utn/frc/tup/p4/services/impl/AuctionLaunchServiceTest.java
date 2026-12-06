package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import tools.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Authorization and semantic-precedence contract of the launch facade. */
@ExtendWith(MockitoExtension.class)
class AuctionLaunchServiceTest {

    @Mock private CourseMembershipService memberships;
    @Mock private CourseMarketAvailabilityService market;
    @Mock private AuctionLaunchWriter writer;

    private ValidatorFactory factory;
    private ObjectMapper mapper;
    private AuctionLaunchService service;

    @BeforeEach
    void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        mapper = new ObjectMapper();
        service = new AuctionLaunchService(memberships, market, writer, factory.getValidator(),
                new LosingBidsPayPolicy(true),
                new AuctionHoldTtlPolicy(java.time.Duration.ofHours(24), java.time.Duration.ofDays(16)));
    }

    @AfterEach
    void tearDown() {
        factory.close();
    }

    @Test
    void student_isForbiddenBeforeMalformedLotAndNeverWrites() throws Exception {
        assertThatThrownBy(() -> service.launch(TestOrganizations.ORG_A, "course-1", "student-1", Set.of(UserRole.STUDENT),
                mapper.readTree("{\"lot\":null}")))
                .isInstanceOf(AccessDeniedException.class);
        verify(writer, never()).create(any(), any(), any(), any());
        verify(market, never()).requireEnabled(any(), any());
    }

    @Test
    void professorRequiresWriteBeforeValidation() throws Exception {
        org.mockito.Mockito.doThrow(new AccessDeniedException("read only"))
                .when(memberships).requireAuctionStaff(eq("course-1"), eq("prof-1"), any(), any());
        assertThatThrownBy(() -> service.launch(TestOrganizations.ORG_A, "course-1", "prof-1", Set.of(UserRole.PROFESSOR),
                mapper.readTree("{\"lot\":null}")))
                .isInstanceOf(AccessDeniedException.class);
        verify(writer, never()).create(any(), any(), any(), any());
    }

    @Test
    void adminBypassesAssignmentButRequiresEnabledMarket() throws Exception {
        AuctionResponseDto response = org.mockito.Mockito.mock(AuctionResponseDto.class);
        when(writer.create(eq(TestOrganizations.ORG_A), eq("course-1"), eq("admin-1"), any(AuctionLaunchDto.class)))
                .thenReturn(response);
        service.launch(TestOrganizations.ORG_A, "course-1", "admin-1", Set.of(UserRole.ADMIN), mapper.readTree(
                "{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\","
                + "\"duration_minutes\":60,\"final_phase_minutes\":5}"));
        verify(memberships, never()).requireAuctionStaff(any(), any(), any(), any());
        verify(market).requireEnabled("course-1", "admin-1");
        verify(writer).create(eq(TestOrganizations.ORG_A), eq("course-1"), eq("admin-1"), any(AuctionLaunchDto.class));
    }

    @Test
    void invalidDurationReportsExactWireFieldAfterAdminAuthorization() throws Exception {
        assertThatThrownBy(() -> service.launch(TestOrganizations.ORG_A, "course-1", "admin-1", Set.of(UserRole.ADMIN),
                mapper.readTree("{\"lot\":{\"template_id\":\"shield\"},"
                        + "\"mode\":\"VISIBLE\",\"duration_minutes\":59,"
                        + "\"final_phase_minutes\":5}")))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(error -> {
                    InvalidRequestException invalid = (InvalidRequestException) error;
                    org.assertj.core.api.Assertions.assertThat(invalid.getField()).isEqualTo("duration_minutes");
                    org.assertj.core.api.Assertions.assertThat(invalid.getFieldCode())
                            .isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                });
        verify(writer, never()).create(any(), any(), any(), any());
    }

    @Test
    void invalidModeReportsModeFieldAfterAuthorization() throws Exception {
        assertThatThrownBy(() -> service.launch(TestOrganizations.ORG_A, "course-1", "admin-1", Set.of(UserRole.ADMIN),
                mapper.readTree("{\"lot\":{\"template_id\":\"shield\"},"
                        + "\"mode\":\"UNKNOWN\",\"duration_minutes\":60}")))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(error -> {
                    InvalidRequestException invalid = (InvalidRequestException) error;
                    org.assertj.core.api.Assertions.assertThat(invalid.getField()).isEqualTo("mode");
                    org.assertj.core.api.Assertions.assertThat(invalid.getFieldCode())
                            .isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
                });
        verify(writer, never()).create(any(), any(), any(), any());
    }

    @Test
    void severalViolationsAlwaysReportTheFirstFieldInRequestOrder() throws Exception {
        for (int attempt = 0; attempt < 20; attempt++) {
            assertThatThrownBy(() -> service.launch(TestOrganizations.ORG_A, "course-1", "admin-1", Set.of(UserRole.ADMIN),
                    mapper.readTree("{\"lot\":{\"template_id\":\"shield\"},"
                            + "\"duration_minutes\":59,\"base_amount\":-1}")))
                    .isInstanceOf(InvalidRequestException.class)
                    .extracting("field").isEqualTo("mode");
        }
        verify(writer, never()).create(any(), any(), any(), any());
    }

    @Test
    void launchStillRequiresEveryCompleteFieldThatADraftMayOmit() throws Exception {
        assertThatThrownBy(() -> service.launch(TestOrganizations.ORG_A, "course-1", "admin-1", Set.of(UserRole.ADMIN),
                mapper.readTree("{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\"}")))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(error -> {
                    InvalidRequestException invalid = (InvalidRequestException) error;
                    org.assertj.core.api.Assertions.assertThat(invalid.getField()).isEqualTo("duration_minutes");
                    org.assertj.core.api.Assertions.assertThat(invalid.getFieldCode())
                            .isEqualTo(MarketErrorCode.VALIDATION_REQUIRED);
                });
        assertThatThrownBy(() -> service.launch(TestOrganizations.ORG_A, "course-1", "admin-1", Set.of(UserRole.ADMIN),
                mapper.readTree("{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\","
                        + "\"duration_minutes\":60}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("final_phase_minutes");
        verify(writer, never()).create(any(), any(), any(), any());
    }

    @Test
    void partialParseAcceptsMissingOptionalFieldsButKeepsLaunchRules() throws Exception {
        AuctionLaunchDto draft = service.parsePartial(mapper.readTree(
                "{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\"}"));
        org.assertj.core.api.Assertions.assertThat(draft.getDurationMinutes()).isNull();
        org.assertj.core.api.Assertions.assertThat(draft.getFinalPhaseMinutes()).isNull();
        assertThatThrownBy(() -> service.parsePartial(mapper.readTree(
                "{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\",\"min_increment\":0}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("min_increment");
        assertThatThrownBy(() -> service.parsePartial(mapper.readTree("{\"mode\":\"VISIBLE\"}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("lot");
    }

    @Test
    void launch_should_rejectLosingBidsPay_beforeWriting_when_theFlagIsOff() throws Exception {
        AuctionLaunchService gated = new AuctionLaunchService(memberships, market, writer, factory.getValidator(),
                new LosingBidsPayPolicy(false),
                new AuctionHoldTtlPolicy(java.time.Duration.ofHours(24), java.time.Duration.ofDays(16)));

        assertThatThrownBy(() -> gated.launch(TestOrganizations.ORG_A, "course-1", "admin-1", Set.of(UserRole.ADMIN),
                mapper.readTree("{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\","
                        + "\"duration_minutes\":60,\"final_phase_minutes\":5,\"losing_bids_pay\":true}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("losing_bids_pay");
        verify(writer, never()).create(any(), any(), any(), any());
    }

    @Test
    void parsePartial_should_rejectADraftWithLosingBidsPay_when_theFlagIsOff() {
        AuctionLaunchService gated = new AuctionLaunchService(memberships, market, writer, factory.getValidator(),
                new LosingBidsPayPolicy(false),
                new AuctionHoldTtlPolicy(java.time.Duration.ofHours(24), java.time.Duration.ofDays(16)));

        assertThatThrownBy(() -> gated.parsePartial(mapper.readTree(
                "{\"lot\":{\"template_id\":\"shield\"},\"mode\":\"VISIBLE\",\"losing_bids_pay\":true}")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("losing_bids_pay");
    }
}
