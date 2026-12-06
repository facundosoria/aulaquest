package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionAboveStudentMaxException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionBelowMinimumException;
import ar.edu.utn.frc.tup.p4.exceptions.FixedContributionAlreadyMadeException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalAlreadyFundedException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.goals.GoalContributionCalculation;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode.FIXED;
import static ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode.FREE;
import static ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus.HELD;
import static ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus.HOLD_REQUESTED;
import static ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus.REJECTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link GoalContributionCalculator}: trimming (D13), fixed
 * contributions (D8), the first-contribution minimum (D14) and whole coins
 * (US-9473 T02, proposal section 3.2).
 */
@DisplayName("GoalContributionCalculator: effective amount and business rejections")
class GoalContributionCalculatorTest {

    private static final long GOAL_ID = 7L;

    private final GoalContributionCalculator calculator = new GoalContributionCalculator();

    private static BigDecimal coins(long value) {
        return BigDecimal.valueOf(value);
    }

    private static BigDecimal coinsOrNull(Long value) {
        return value == null ? null : coins(value);
    }

    private static GoalEntity freeGoal(long committed, long target, Long min, Long max) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .contributionMode(FREE)
                .targetAmount(coins(target))
                .committedAmount(coins(committed))
                .confirmedAmount(coins(committed))
                .minContribution(coinsOrNull(min))
                .maxPerStudent(coinsOrNull(max))
                .build();
    }

    private static GoalEntity fixedGoal(long committed, long target, long fixed) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .contributionMode(FIXED)
                .targetAmount(coins(target))
                .committedAmount(coins(committed))
                .confirmedAmount(coins(committed))
                .fixedAmount(coins(fixed))
                .build();
    }

    private static GoalContributionEntity contribution(GoalContributionStatus status, long confirmed, long pending) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID)
                .studentId("student-1")
                .status(status)
                .confirmedAmount(coins(confirmed))
                .pendingAmount(coins(pending))
                .build();
    }

    private static GoalContributionEntity heldWith(long confirmed) {
        return contribution(HELD, confirmed, 0);
    }

    static Stream<Arguments> proposalExamples() {
        return Stream.of(
                Arguments.of("FIXED 500, asks 500", fixedGoal(1000, 1200, 500), null, 500L, 200L),
                Arguments.of("FREE cap 1000, already 800, asks 500",
                        freeGoal(1000, 1200, null, 1000L), heldWith(800), 500L, 200L),
                Arguments.of("FREE without cap, asks 500", freeGoal(1000, 1200, null, null), null, 500L, 200L),
                Arguments.of("FREE goal already at 1200, asks 100",
                        freeGoal(1200, 1200, null, null), null, 100L, null),
                Arguments.of("FIXED goal already at 1200, asks 100", fixedGoal(1200, 1200, 500), null, 100L, null));
    }

    @ParameterizedTest(name = "{0} -> {4}")
    @MethodSource("proposalExamples")
    @DisplayName("CA1: the example table of section 3.2 (goal at 1000 / 1200)")
    void proposalExampleTable(String label, GoalEntity goal, GoalContributionEntity existing,
                              Long requested, Long expectedEffective) {
        if (expectedEffective == null) {
            assertThatThrownBy(() -> calculator.calculate(goal, existing, coins(requested)))
                    .isInstanceOf(GoalAlreadyFundedException.class);
        } else {
            assertThat(calculator.calculate(goal, existing, coins(requested)).effective())
                    .isEqualByComparingTo(coins(expectedEffective));
        }
    }

    @Nested
    @DisplayName("Goal already funded")
    class AlreadyFunded {

        @Test
        @DisplayName("Takes precedence over fixed-contribution-already-made")
        void fundedWinsOverFixedAlreadyMade() {
            assertThatThrownBy(() -> calculator.calculate(fixedGoal(1200, 1200, 500), heldWith(500), coins(500)))
                    .isInstanceOf(GoalAlreadyFundedException.class)
                    .hasMessageContaining("'7'");
        }

        @Test
        @DisplayName("Committed above the target is also funded, never a negative amount")
        void committedAboveTargetIsFunded() {
            assertThatThrownBy(() -> calculator.calculate(freeGoal(1300, 1200, null, null), null, coins(50)))
                    .isInstanceOf(GoalAlreadyFundedException.class);
        }
    }

    @Nested
    @DisplayName("FREE contribution is trimmed (D13)")
    class FreeTrimming {

        @Test
        @DisplayName("A request below every limit is paid in full")
        void requestBelowEveryLimit() {
            GoalContributionCalculation result = calculator.calculate(freeGoal(1000, 1200, null, null), null, coins(150));

            assertThat(result.requested()).isEqualByComparingTo("150");
            assertThat(result.effective()).isEqualByComparingTo("150");
        }

        @Test
        @DisplayName("Asking exactly what is left of the cap pays it in full")
        void exactlyTheCapLeft() {
            assertThat(calculator.calculate(freeGoal(100, 1200, null, 300L), heldWith(100), coins(200)).effective())
                    .isEqualByComparingTo("200");
        }

        @Test
        @DisplayName("The cap trims a larger request")
        void capTrimsTheRequest() {
            assertThat(calculator.calculate(freeGoal(100, 1200, null, 300L), heldWith(100), coins(500)).effective())
                    .isEqualByComparingTo("200");
        }

        @Test
        @DisplayName("Cap already reached is contribution-above-student-max with the cap in params")
        void capAlreadyReached() {
            assertThatThrownBy(() -> calculator.calculate(freeGoal(300, 1200, null, 300L), heldWith(300), coins(50)))
                    .isInstanceOfSatisfying(ContributionAboveStudentMaxException.class, ex ->
                            assertThat(ex.getParams()).containsExactly(Map.entry("max", BigInteger.valueOf(300))));
        }
    }

    @Nested
    @DisplayName("FIXED contribution (D8)")
    class Fixed {

        @Test
        @DisplayName("The requested amount is ignored and reported as sent")
        void requestIsIgnored() {
            GoalContributionCalculation result = calculator.calculate(fixedGoal(0, 1200, 500), null, coins(100));

            assertThat(result.requested()).isEqualByComparingTo("100");
            assertThat(result.effective()).isEqualByComparingTo("500");
        }

        @Test
        @DisplayName("When less than the fee is missing, the last student pays only what is missing")
        void lastFixedPaysWhatIsMissing() {
            assertThat(calculator.calculate(fixedGoal(1100, 1200, 500), null, coins(500)).effective())
                    .isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("A confirmed fee is fixed-contribution-already-made")
        void confirmedFeeAlreadyMade() {
            assertThatThrownBy(() -> calculator.calculate(fixedGoal(500, 1200, 500), heldWith(500), coins(500)))
                    .isInstanceOf(FixedContributionAlreadyMadeException.class);
        }

        @Test
        @DisplayName("A pending fee is fixed-contribution-already-made")
        void pendingFeeAlreadyMade() {
            GoalContributionEntity pending = contribution(HOLD_REQUESTED, 0, 500);

            assertThatThrownBy(() -> calculator.calculate(fixedGoal(500, 1200, 500), pending, coins(500)))
                    .isInstanceOf(FixedContributionAlreadyMadeException.class);
        }

        @Test
        @DisplayName("A rejected first fee can be retried")
        void rejectedFeeCanBeRetried() {
            GoalContributionCalculation result =
                    calculator.calculate(fixedGoal(0, 1200, 500), contribution(REJECTED, 0, 0), coins(500));

            assertThat(result.effective()).isEqualByComparingTo("500");
            assertThat(result.firstContribution()).isTrue();
        }
    }

    @Nested
    @DisplayName("Minimum first contribution (D14)")
    class Minimum {

        @Test
        @DisplayName("A first contribution below the minimum is contribution-below-minimum with min in params")
        void firstBelowMinimum() {
            assertThatThrownBy(() -> calculator.calculate(freeGoal(0, 1200, 100L, null), null, coins(50)))
                    .isInstanceOfSatisfying(ContributionBelowMinimumException.class, ex ->
                            assertThat(ex.getParams()).containsExactly(Map.entry("min", BigInteger.valueOf(100))));
        }

        @Test
        @DisplayName("A first contribution of exactly the minimum is accepted")
        void firstAtMinimum() {
            assertThat(calculator.calculate(freeGoal(0, 1200, 100L, null), null, coins(100)).effective())
                    .isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("The last contribution is exempt when less than the minimum is missing")
        void lastContributionIsExempt() {
            assertThat(calculator.calculate(freeGoal(1150, 1200, 100L, null), null, coins(100)).effective())
                    .isEqualByComparingTo("50");
        }

        @Test
        @DisplayName("A later contribution below the minimum is accepted (R2)")
        void laterContributionIsNotChecked() {
            assertThat(calculator.calculate(freeGoal(300, 1200, 100L, null), heldWith(100), coins(10)).effective())
                    .isEqualByComparingTo("10");
        }

        @Test
        @DisplayName("A retry after a rejected first hold is still a first contribution")
        void rejectedRetryIsChecked() {
            GoalContributionEntity rejected = contribution(REJECTED, 0, 0);

            assertThatThrownBy(() -> calculator.calculate(freeGoal(0, 1200, 100L, null), rejected, coins(50)))
                    .isInstanceOf(ContributionBelowMinimumException.class);
        }
    }

    @Nested
    @DisplayName("Calculation result")
    class Result {

        @Test
        @DisplayName("No contribution row is a first contribution")
        void noRowIsFirst() {
            assertThat(calculator.calculate(freeGoal(0, 1200, null, null), null, coins(10)).firstContribution())
                    .isTrue();
        }

        @Test
        @DisplayName("A rejected row is a first contribution")
        void rejectedRowIsFirst() {
            GoalContributionEntity rejected = contribution(REJECTED, 0, 0);

            assertThat(calculator.calculate(freeGoal(0, 1200, null, null), rejected, coins(10)).firstContribution())
                    .isTrue();
        }

        @Test
        @DisplayName("A held row is an increase")
        void heldRowIsIncrease() {
            assertThat(calculator.calculate(freeGoal(100, 1200, null, null), heldWith(100), coins(10))
                    .firstContribution()).isFalse();
        }

        @Test
        @DisplayName("Amounts are at the goal amount scale")
        void amountsAtGoalScale() {
            GoalContributionCalculation result = calculator.calculate(freeGoal(0, 1200, null, null), null, coins(10));

            assertThat(result.requested()).isEqualTo(new BigDecimal("10.00"));
            assertThat(result.effective()).isEqualTo(new BigDecimal("10.00"));
        }

        @Test
        @DisplayName("Missing contribution amounts count as zero")
        void missingAmountsCountAsZero() {
            GoalContributionEntity blank = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).status(HELD).build();

            assertThat(calculator.calculate(freeGoal(0, 1200, null, 300L), blank, coins(500)).effective())
                    .isEqualByComparingTo("300");
        }
    }

    @Nested
    @DisplayName("Whole coins")
    class WholeCoins {

        @Test
        @DisplayName("A fractional request is a programming error")
        void fractionalRequestIsRejected() {
            GoalEntity goal = freeGoal(0, 1200, null, null);
            BigDecimal fractional = new BigDecimal("150.5");

            assertThatThrownBy(() -> calculator.calculate(goal, null, fractional))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("150.5");
        }

        @Test
        @DisplayName("A whole request with trailing zeros is accepted")
        void trailingZerosAreAccepted() {
            assertThat(calculator.calculate(freeGoal(0, 1200, null, null), null, new BigDecimal("200.00")).effective())
                    .isEqualByComparingTo("200");
        }
    }

    static Stream<Arguments> grid() {
        List<Arguments> cases = new ArrayList<>();
        for (long target : new long[] {100, 1200}) {
            for (long committed : new long[] {0, 50, target - 1, target}) {
                for (long contributed : new long[] {0, 100, 300}) {
                    if (contributed > committed) {
                        continue;
                    }
                    GoalContributionEntity existing = contributed == 0 ? null : heldWith(contributed);
                    addFreeCases(cases, target, committed, existing);
                    for (long fixed : new long[] {50, 500}) {
                        if (fixed <= target) {
                            cases.add(Arguments.of(fixedGoal(committed, target, fixed), existing, coins(50)));
                        }
                    }
                }
            }
        }
        return cases.stream();
    }

    private static void addFreeCases(List<Arguments> cases, long target, long committed,
                                     GoalContributionEntity existing) {
        long contributed = existing == null ? 0 : existing.getConfirmedAmount().longValue();
        for (Long max : Arrays.asList(null, 100L, 300L)) {
            for (Long min : Arrays.asList(null, 100L)) {
                boolean valid = (max == null || contributed <= max && (min == null || min <= max))
                        && (min == null || min <= target);
                if (!valid) {
                    continue;
                }
                for (long requested : new long[] {1, 50, 500}) {
                    cases.add(Arguments.of(freeGoal(committed, target, min, max), existing, coins(requested)));
                }
            }
        }
    }

    @ParameterizedTest(name = "[{index}]")
    @MethodSource("grid")
    @DisplayName("Invariants hold for every accepted result and every rejection matches its rule")
    void invariantsOverGrid(GoalEntity goal, GoalContributionEntity existing, BigDecimal requested) {
        BigDecimal remaining = goal.getTargetAmount().subtract(goal.getCommittedAmount());
        BigDecimal contributed = existing == null ? BigDecimal.ZERO : existing.getConfirmedAmount();
        BigDecimal max = goal.getMaxPerStudent();
        boolean free = goal.getContributionMode() == GoalContributionMode.FREE;
        try {
            BigDecimal effective = calculator.calculate(goal, existing, requested).effective();

            assertThat(effective).isPositive().isLessThanOrEqualTo(remaining);
            assertThat(effective.stripTrailingZeros().scale()).isLessThanOrEqualTo(0);
            assertThat(goal.getCommittedAmount().add(effective)).isLessThanOrEqualTo(goal.getTargetAmount());
            if (free) {
                assertThat(effective).isLessThanOrEqualTo(requested);
                if (max != null) {
                    assertThat(contributed.add(effective)).isLessThanOrEqualTo(max);
                }
            } else {
                assertThat(effective).isLessThanOrEqualTo(goal.getFixedAmount());
            }
        } catch (MarketException ex) {
            assertRejectionMatchesRule(ex, goal, existing, remaining, contributed);
        }
    }

    @Test
    @DisplayName("The grid reaches every outcome, so the invariants are not vacuous")
    void gridCoversEveryOutcome() {
        Set<String> outcomes = new HashSet<>();
        grid().forEach(arguments -> {
            Object[] values = arguments.get();
            try {
                calculator.calculate((GoalEntity) values[0], (GoalContributionEntity) values[1],
                        (BigDecimal) values[2]);
                outcomes.add("accepted");
            } catch (MarketException ex) {
                outcomes.add(ex.getClass().getSimpleName());
            }
        });

        assertThat(outcomes).containsExactlyInAnyOrder("accepted",
                GoalAlreadyFundedException.class.getSimpleName(),
                FixedContributionAlreadyMadeException.class.getSimpleName(),
                ContributionAboveStudentMaxException.class.getSimpleName(),
                ContributionBelowMinimumException.class.getSimpleName());
    }

    private static void assertRejectionMatchesRule(MarketException ex, GoalEntity goal,
                                                   GoalContributionEntity existing,
                                                   BigDecimal remaining, BigDecimal contributed) {
        boolean funded = remaining.signum() <= 0;
        BigDecimal min = goal.getMinContribution();
        BigDecimal max = goal.getMaxPerStudent();
        switch (ex) {
            case GoalAlreadyFundedException e -> assertThat(funded).isTrue();
            case FixedContributionAlreadyMadeException e -> assertThat(!funded
                    && goal.getContributionMode() == FIXED && contributed.signum() > 0).isTrue();
            case ContributionAboveStudentMaxException e -> assertThat(!funded
                    && max != null && max.compareTo(contributed) <= 0).isTrue();
            case ContributionBelowMinimumException e -> assertThat(!funded
                    && existing == null && min != null && remaining.compareTo(min) >= 0).isTrue();
            default -> throw new AssertionError("Unexpected rejection " + ex);
        }
    }
}
