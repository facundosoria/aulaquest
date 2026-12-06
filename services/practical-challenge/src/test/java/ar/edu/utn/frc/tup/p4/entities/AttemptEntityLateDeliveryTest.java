package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AttemptEntityLateDeliveryTest {

    private static final Instant DEADLINE = Instant.parse("2026-11-22T07:35:30Z");
    private static final Duration MARGIN = Duration.ofMinutes(10);
    private static final Instant LATE_UNTIL = DEADLINE.plus(Duration.ofHours(48));

    private static AttemptEntity desktopAttempt() {
        return AttemptEntity.builder().id("attempt-1").deadline(DEADLINE).build();
    }

    @Test
    void markLateOnDesktopSetsLateCloseAtBeforeLateUntil() {
        AttemptEntity attempt = desktopAttempt();

        attempt.recordTimeLimitPolicy("MARK_LATE", LATE_UNTIL, MARGIN);

        assertThat(attempt.getOnTimeLimit()).isEqualTo(AttemptEntity.TIME_LIMIT_MARK_LATE);
        assertThat(attempt.getLateUntil()).isEqualTo(LATE_UNTIL);
        assertThat(attempt.getLateCloseAt()).isEqualTo(LATE_UNTIL.minus(MARGIN));
        assertThat(attempt.acceptsLateDelivery()).isTrue();
        assertThat(attempt.effectiveCloseAt()).isEqualTo(LATE_UNTIL.minus(MARGIN));
    }

    @Test
    void markLateWithoutLateUntilKeepsTodayBehaviour() {
        AttemptEntity attempt = desktopAttempt();

        attempt.recordTimeLimitPolicy("MARK_LATE", null, MARGIN);

        assertThat(attempt.getLateCloseAt()).isNull();
        assertThat(attempt.acceptsLateDelivery()).isFalse();
        assertThat(attempt.effectiveCloseAt()).isEqualTo(DEADLINE);
    }

    @Test
    void markLateWhoseWindowFitsInsideTheMarginHasNoLateWindow() {
        AttemptEntity attempt = desktopAttempt();

        attempt.recordTimeLimitPolicy("MARK_LATE", DEADLINE.plus(Duration.ofMinutes(5)), MARGIN);

        assertThat(attempt.getLateCloseAt()).isNull();
        assertThat(attempt.effectiveCloseAt()).isEqualTo(DEADLINE);
    }

    @Test
    void markLateOnInlineSqlOrVpcrAttemptHasNoLateWindow() {
        AttemptEntity inline = AttemptEntity.builder().id("inline").deadline(DEADLINE)
                .inlineGradingVersionId(UUID.randomUUID()).answerSource(AttemptAnswerSource.INLINE).build();
        AttemptEntity sqlGit = AttemptEntity.builder().id("sql").deadline(DEADLINE)
                .inlineGradingVersionId(UUID.randomUUID()).answerSource(AttemptAnswerSource.GIT).build();
        AttemptEntity vpcr = AttemptEntity.builder().id("vpcr").deadline(DEADLINE)
                .vpcrContentVersionId(UUID.randomUUID()).build();

        for (AttemptEntity attempt : new AttemptEntity[] {inline, sqlGit, vpcr}) {
            attempt.recordTimeLimitPolicy("MARK_LATE", LATE_UNTIL, MARGIN);
            assertThat(attempt.getLateCloseAt()).as(attempt.getId()).isNull();
            assertThat(attempt.acceptsLateDelivery()).as(attempt.getId()).isFalse();
        }
    }

    @Test
    void unknownPolicyIsStoredAsAbsent() {
        AttemptEntity attempt = desktopAttempt();

        attempt.recordTimeLimitPolicy("EXTEND", LATE_UNTIL, MARGIN);

        assertThat(attempt.getOnTimeLimit()).isNull();
        assertThat(attempt.getLateCloseAt()).isNull();
    }

    @Test
    void closePolicyClosesWithoutDelivery() {
        AttemptEntity attempt = desktopAttempt();

        attempt.recordTimeLimitPolicy("CLOSE", null, MARGIN);

        assertThat(attempt.closesWithoutDeliveryAtLimit()).isTrue();
        assertThat(attempt.acceptsLateDelivery()).isFalse();
    }

    @Test
    void submitPolicyNeitherClosesWithoutDeliveryNorOpensALateWindow() {
        AttemptEntity attempt = desktopAttempt();

        attempt.recordTimeLimitPolicy("SUBMIT", LATE_UNTIL, MARGIN);

        assertThat(attempt.closesWithoutDeliveryAtLimit()).isFalse();
        assertThat(attempt.getLateCloseAt()).isNull();
    }

    @Test
    void unlimitedAttemptHasNoLateWindow() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

        attempt.recordTimeLimitPolicy("MARK_LATE", LATE_UNTIL, MARGIN);

        assertThat(attempt.getLateCloseAt()).isNull();
        assertThat(attempt.effectiveCloseAt()).isNull();
    }

    @Test
    void lateCloseRuleIsTheSameBeforeAndAfterPersisting() {
        assertThat(AttemptEntity.lateCloseAtFor(desktopAttempt(), DEADLINE, "MARK_LATE", LATE_UNTIL, MARGIN))
                .isEqualTo(LATE_UNTIL.minus(MARGIN));
        assertThat(AttemptEntity.lateCloseAtFor(desktopAttempt(), DEADLINE, "SUBMIT", LATE_UNTIL, MARGIN)).isNull();
    }

    @Test
    void markLateWindowIsCappedByTheMaximumLateWindow() {
        AttemptEntity attempt = desktopAttempt();

        attempt.recordTimeLimitPolicy("MARK_LATE", LATE_UNTIL, MARGIN, Duration.ofHours(24));

        assertThat(attempt.getLateCloseAt()).isEqualTo(DEADLINE.plus(Duration.ofHours(24)));
        assertThat(attempt.getLateUntil()).isEqualTo(LATE_UNTIL);
    }

    @Test
    void aMaximumLateWindowAboveMotorsWindowLeavesTheMarginRule() {
        AttemptEntity attempt = desktopAttempt();

        attempt.recordTimeLimitPolicy("MARK_LATE", LATE_UNTIL, MARGIN, Duration.ofHours(72));

        assertThat(attempt.getLateCloseAt()).isEqualTo(LATE_UNTIL.minus(MARGIN));
    }
}
