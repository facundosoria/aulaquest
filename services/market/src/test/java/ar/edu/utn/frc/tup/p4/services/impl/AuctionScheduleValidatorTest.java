package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Completeness and cohort window of a scheduled auction (US-8394 T02)")
class AuctionScheduleValidatorTest {

    private static final String COURSE_ID = "course-1";
    /** Now is 2026-10-19T12:00 UTC; the cohort ends 2026-10-31, cut at 2026-11-01T03:00 UTC. */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 19, 12, 0);
    private static final LocalDateTime CUTOFF = LocalDateTime.of(2026, 11, 1, 3, 0);

    @Mock private CourseCohortClient cohorts;
    @Mock private CourseMembershipService memberships;
    @Mock private CourseMarketAvailabilityService market;
    @Mock private AuctionLaunchWriter writer;

    private ValidatorFactory factory;
    private AuctionScheduleValidator validator;

    @BeforeEach
    void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        Clock clock = Clock.fixed(Instant.parse("2026-10-19T12:00:00Z"), ZoneOffset.UTC);
        AuctionLaunchService launchRules = new AuctionLaunchService(memberships, market, writer,
                factory.getValidator(), new LosingBidsPayPolicy(true),
                new AuctionHoldTtlPolicy(java.time.Duration.ofHours(24), java.time.Duration.ofDays(16)));
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16));
        validator = new AuctionScheduleValidator(launchRules, new CohortCutoffResolver(cohorts, clock), clock, policy);
    }

    @AfterEach
    void tearDown() {
        factory.close();
    }

    @Test
    void resolveCutoff_should_cutAtTheEndOfTheCohortDay() {
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.of(LocalDate.of(2026, 10, 31)));

        assertThat(validator.resolveCutoff(COURSE_ID)).isEqualTo(CUTOFF);
    }

    @Test
    void requireWindow_should_accept_when_auctionEndsExactlyAtTheCutoff() {
        assertThatCode(() -> validator.requireWindow(CUTOFF.minusMinutes(120), 120, CUTOFF))
                .doesNotThrowAnyException();
    }

    @Test
    void requireWindow_should_reject_when_auctionEndsAfterTheCutoff() {
        assertInvalid(() -> validator.requireWindow(CUTOFF.minusMinutes(119), 120, CUTOFF),
                "scheduled_start_at", MarketErrorCode.MARKET_AUCTION_ENDS_AFTER_COHORT);
    }

    @Test
    void requireWindow_should_reject_when_requiredHoldTtlExceedsMaxTtl() {
        LocalDateTime farCutoff = NOW.plusDays(30);
        // Bids only exist once it opens: 16 days duration + 1 day margin = 17 days required TTL > 16 days max
        assertInvalid(() -> validator.requireWindow(NOW.plusDays(2), 16 * 24 * 60, farCutoff),
                "duration_minutes", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
    }

    @Test
    void requireWindow_should_accept_a_late_start_whose_duration_fits_the_max_hold() {
        LocalDateTime farCutoff = NOW.plusDays(30);
        // Start in 10 days + 7 days duration: each bid needs only 7 days + 1 day margin <= 16 days max
        assertThatCode(() -> validator.requireWindow(NOW.plusDays(10), 7 * 24 * 60, farCutoff))
                .doesNotThrowAnyException();
    }

    @Test
    void requireWindow_should_accept_when_requiredHoldTtlIsWithinMaxTtl() {
        LocalDateTime farCutoff = NOW.plusDays(30);
        // Start in 1 day + 12 days duration = ends in 13 days + 1 day margin = 14 days required TTL <= 16 days max
        assertThatCode(() -> validator.requireWindow(NOW.plusDays(1), 12 * 24 * 60, farCutoff))
                .doesNotThrowAnyException();
    }

    @Test
    void requireWindow_should_reject_when_startIsNotStrictlyFuture() {
        assertInvalid(() -> validator.requireWindow(NOW, 60, CUTOFF),
                "scheduled_start_at", MarketErrorCode.MARKET_AUCTION_START_NOT_IN_FUTURE);
        assertInvalid(() -> validator.requireWindow(NOW.minusMinutes(1), 60, CUTOFF),
                "scheduled_start_at", MarketErrorCode.MARKET_AUCTION_START_NOT_IN_FUTURE);
        assertInvalid(() -> validator.requireFutureStart(NOW, 60),
                "scheduled_start_at", MarketErrorCode.MARKET_AUCTION_START_NOT_IN_FUTURE);
    }

    @Test
    void requireWindow_should_requireStartAndDuration() {
        assertInvalid(() -> validator.requireWindow(null, 60, CUTOFF),
                "scheduled_start_at", MarketErrorCode.VALIDATION_REQUIRED);
        assertInvalid(() -> validator.requireWindow(NOW.plusDays(1), null, CUTOFF),
                "duration_minutes", MarketErrorCode.VALIDATION_REQUIRED);
        assertInvalid(() -> validator.requireFutureStart(null, 60),
                "scheduled_start_at", MarketErrorCode.VALIDATION_REQUIRED);
        assertInvalid(() -> validator.requireFutureStart(NOW.plusDays(1), null),
                "duration_minutes", MarketErrorCode.VALIDATION_REQUIRED);
    }

    @Test
    void requireOpenWindow_should_returnNow_when_auctionEndsExactlyAtTheCutoff() {
        long minutesLeft = Duration.between(NOW, CUTOFF).toMinutes();

        assertThat(validator.requireOpenWindow((int) minutesLeft, CUTOFF)).isEqualTo(NOW);
    }

    @Test
    void requireOpenWindow_should_reject_when_auctionOpenedNowEndsAfterTheCutoff() {
        int minutesLeft = (int) Duration.between(NOW, CUTOFF).toMinutes();

        assertInvalid(() -> validator.requireOpenWindow(minutesLeft + 1, CUTOFF),
                "duration_minutes", MarketErrorCode.MARKET_AUCTION_ENDS_AFTER_COHORT);
    }

    @Test
    void requireOpenWindow_should_requireTheDuration() {
        assertInvalid(() -> validator.requireOpenWindow(null, CUTOFF),
                "duration_minutes", MarketErrorCode.VALIDATION_REQUIRED);
    }

    @Test
    void requireFutureStart_should_accept_when_startIsFuture_withoutLookingTheCohortUp() {
        assertThatCode(() -> validator.requireFutureStart(NOW.plusMinutes(1), 60)).doesNotThrowAnyException();
        verifyNoInteractions(cohorts);
    }

    @Test
    void resolveCutoff_should_failClosed_when_cohortIsNotActive() {
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> validator.resolveCutoff(COURSE_ID))
                .isInstanceOf(CourseMarketDisabledException.class);
    }

    @Test
    void requireComplete_should_accept_when_everyLaunchFieldIsPresent() {
        assertThatCode(() -> validator.requireComplete(completeVisible())).doesNotThrowAnyException();
    }

    @Test
    void requireComplete_should_nameTheFirstMissingLaunchField() {
        AuctionEntity withoutDuration = completeVisible();
        withoutDuration.setDurationMinutes(null);
        AuctionEntity withoutFinalPhase = completeVisible();
        withoutFinalPhase.setFinalPhaseMinutes(null);
        AuctionEntity withoutLot = completeVisible();
        withoutLot.setItemSnapshot(null);

        assertInvalid(() -> validator.requireComplete(withoutDuration),
                "duration_minutes", MarketErrorCode.VALIDATION_REQUIRED);
        assertInvalid(() -> validator.requireComplete(withoutFinalPhase),
                "final_phase_minutes", MarketErrorCode.MARKET_AUCTION_FINAL_PHASE_INVALID);
        assertInvalid(() -> validator.requireComplete(withoutLot),
                "lot", MarketErrorCode.VALIDATION_REQUIRED);
    }

    @Test
    void requireComplete_should_rejectADraftWithLosingBidsPay_when_theFlagIsOff() {
        AuctionLaunchService gatedRules = new AuctionLaunchService(memberships, market, writer,
                factory.getValidator(), new LosingBidsPayPolicy(false),
                new AuctionHoldTtlPolicy(java.time.Duration.ofHours(24), java.time.Duration.ofDays(16)));
        AuctionHoldTtlPolicy policy = new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16));
        AuctionScheduleValidator gated = new AuctionScheduleValidator(gatedRules,
                new CohortCutoffResolver(cohorts, Clock.systemUTC()), Clock.systemUTC(), policy);
        AuctionEntity charging = completeVisible();
        charging.setLosingBidsPay(true);

        assertInvalid(() -> gated.requireComplete(charging), "losing_bids_pay", MarketErrorCode.VALIDATION_INVALID_VALUE);
        assertThatCode(() -> gated.requireComplete(completeVisible())).doesNotThrowAnyException();
    }

    private static AuctionEntity completeVisible() {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("shield").itemType(ItemType.SHIELD)
                .itemName("Shield").charges(2).applicableChallenges(ChallengeApplicability.ALL).build());
        return auction;
    }

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String field,
                                      MarketErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(InvalidRequestException.class, invalid -> {
            assertThat(invalid.getField()).isEqualTo(field);
            assertThat(invalid.getFieldCode()).isEqualTo(code);
        });
    }
}
