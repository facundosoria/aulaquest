package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Period;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.time.Duration;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.START;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelemetryWindowTest {
    @Test
    void historicalDefaultsAnchorAtClosurePlusGraceNotAtNow() {
        var window = TelemetryWindow.resolve(null, null, new Period(START, START.plusSeconds(7200), null),
                START.plusSeconds(86400), Duration.ofMinutes(10));
        assertThat(window.applied()).isEqualTo(new Range(START.plusSeconds(600), START.plusSeconds(7800)));
        assertThat(window.seconds()).isEqualTo(15);
        assertThat(window.buckets()).hasSize(480);
    }

    @Test
    void clipsNormalGrafanaOvershootAndDeclaresPartialEdges() {
        var range = new Range(START.minusSeconds(5), START.plusSeconds(200));
        var window = TelemetryWindow.resolve(range, 60, new Period(START.plusSeconds(1), null, null),
                START.plusSeconds(100), Duration.ofMinutes(10));
        assertThat(window.requested()).isEqualTo(range);
        assertThat(window.applied()).isEqualTo(new Range(START.plusSeconds(1), START.plusSeconds(100)));
        assertThat(window.buckets()).hasSize(2).allMatch(bucket -> bucket.partial());
    }

    @Test
    void handlesBothSidesOfAnEmptyIntersectionAndShortPeriod() {
        var period = new Period(START, START.plusSeconds(60), START.plusSeconds(30));
        var before = TelemetryWindow.resolve(new Range(START.minusSeconds(10), START.minusSeconds(1)), 1,
                period, START.plusSeconds(1000), Duration.ofSeconds(10));
        var after = TelemetryWindow.resolve(new Range(START.plusSeconds(100), START.plusSeconds(110)), 1,
                period, START.plusSeconds(1000), Duration.ofSeconds(10));
        assertThat(before.applied()).isEqualTo(new Range(START, START));
        assertThat(after.applied()).isEqualTo(new Range(START.plusSeconds(40), START.plusSeconds(40)));
        assertThat(before.buckets()).isEmpty();
        assertThat(TelemetryWindow.resolve(null, null, period, START.plusSeconds(1000), Duration.ofSeconds(10))
                .applied()).isEqualTo(new Range(START, START.plusSeconds(40)));
    }

    @ParameterizedTest
    @CsvSource(value = {"null|2026-10-01T10:00:00Z", "2026-10-01T10:00:00Z|null",
        "bad|2026-10-01T10:00:00Z", "2026-10-01T10:00:00+00:00|2026-10-01T11:00:00Z",
        "2026-10-01T11:00:00Z|2026-10-01T10:00:00Z",
        "2026-10-01T10:00:00Z|2026-10-02T10:00:01Z"}, delimiter = '|', nullValues = "null")
    void rejectsMalformedUnpairedReversedAndOversizedRanges(String from, String to) {
        assertThatThrownBy(() -> TelemetryWindow.validate(from, to)).isInstanceOf(TelemetryQueryException.class);
    }

    @Test
    void validatesCatalogAndCountsBothPartialGridEdges() {
        assertThat(TelemetryWindow.validate(null, null)).isNull();
        assertThat(TelemetryWindow.validate(START.toString(), START.toString()).empty()).isTrue();
        assertThat(TelemetryWindow.validate(START.toString(), START.plusSeconds(86400).toString())).isNotNull();
        TelemetryWindow.validateBucket(null);
        TelemetryWindow.BUCKET_SECONDS.forEach(TelemetryWindow::validateBucket);
        assertThatThrownBy(() -> TelemetryWindow.validateBucket(2)).isInstanceOf(TelemetryQueryException.class);
        var period = new Period(START, null, null);
        assertThatThrownBy(() -> TelemetryWindow.resolve(new Range(START.plusNanos(1), START.plusSeconds(500)
                .plusNanos(1)), 1, period, START.plusSeconds(1000), Duration.ofSeconds(1)))
                .isInstanceOf(TelemetryQueryException.class);
        assertThat(TelemetryWindow.grid(START.minusNanos(1), 60)).isEqualTo(START.minusSeconds(60));
    }
}
