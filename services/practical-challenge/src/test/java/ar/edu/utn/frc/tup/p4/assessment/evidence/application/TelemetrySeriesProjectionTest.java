package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Aggregate;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Batch;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.START;
import static org.assertj.core.api.Assertions.assertThat;

class TelemetrySeriesProjectionTest {
    @Test
    void retainsStreamOriginAndAllTutorOutcomesAtTheOriginalBucket() {
        var events = List.of(new Aggregate(START, "RUN_FINISHED", "CLIENT", "RUNNER", null, 2),
                new Aggregate(START, "RUN_FINISHED", "SERVER", "ENGINE", null, 2),
                new Aggregate(START.plusSeconds(10), "RUN_FINISHED", "CLIENT", "RUNNER", null, 1));
        var tutor = java.util.Arrays.stream(ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome.values())
                .map(outcome -> new Aggregate(START, "TUTOR_INTERACTION", "STORE", "TUTOR", outcome.name(), 1)).toList();
        var result = TelemetrySeriesProjection.project(events, tutor, List.of(), new Range(START, START.plusSeconds(20)), 10);
        assertThat(result).hasSize(2 + tutor.size());
        assertThat(result.getFirst().points()).hasSize(2);
        assertThat(result.get(1).stream()).isEqualTo("SERVER");
        assertThat(result.stream().filter(series -> "AI".equals(series.group())).toList()).hasSize(tutor.size());
    }

    @Test
    void countsAcceptedBatchesOnceAndShowsSignedAndAbsoluteSkewWithHalfOpenClipping() {
        UUID session = UUID.randomUUID();
        var batches = List.of(new Batch(session, UUID.randomUUID(), START, -6000, 1, 1),
                new Batch(session, UUID.randomUUID(), START.plusSeconds(1), 4000, 2, 2),
                new Batch(session, UUID.randomUUID(), START.plusSeconds(20), 99000, 3, 3));
        var result = TelemetrySeriesProjection.project(List.of(), List.of(), batches,
                new Range(START, START.plusSeconds(20)), 10);
        assertThat(result).hasSize(3);
        assertThat(result.getFirst().points().getFirst().value()).isEqualTo(2);
        assertThat(result.get(1).points().getFirst().value()).isEqualTo(-1);
        assertThat(result.get(2).points().getFirst().value()).isEqualTo(6);
        assertThat(result.get(2).unit()).isEqualTo("seconds");
    }

    @Test
    void versionedGroupsHaveSafeUnknownFallback() {
        assertThat(TelemetrySeriesProjection.group("SESSION_STARTED")).isEqualTo("CONNECTION");
        assertThat(TelemetrySeriesProjection.group("FILE_CHANGED")).isEqualTo("WORKSPACE");
        assertThat(TelemetrySeriesProjection.group("RUN_STARTED")).isEqualTo("EXECUTION");
        assertThat(TelemetrySeriesProjection.group("AI_RESPONSE")).isEqualTo("AI");
        assertThat(TelemetrySeriesProjection.group("CAPTURE_INTERRUPTED")).isEqualTo("QUALITY");
        assertThat(TelemetrySeriesProjection.group("NEW_HISTORICAL_TYPE")).isEqualTo("QUALITY");
    }

    @Test
    void aLargeInsertionLandsInTheWorkspaceGroupWithThePastes() {
        assertThat(TelemetrySeriesProjection.group("EDITOR_INSERTION")).isEqualTo("WORKSPACE");
    }

    @Test
    void previewWindowEventsLandInTheGroupThatExplainsThem() {
        for (String type : new String[] {"PREVIEW_WINDOW_OPENED", "PREVIEW_WINDOW_CLOSED", "DEVTOOLS_OPENED",
            "DEVTOOLS_CLOSED"}) {
            assertThat(TelemetrySeriesProjection.group(type)).as(type).isEqualTo("WORKSPACE");
        }
        assertThat(TelemetrySeriesProjection.group("BROWSER_CONSOLE_SUMMARY")).isEqualTo("EXECUTION");
        assertThat(TelemetrySeriesProjection.group("BROWSER_CONSOLE_LOG")).isEqualTo("EXECUTION");
        assertThat(TelemetrySeriesProjection.group("DEVTOOLS_CONSOLE_COMMAND")).isEqualTo("EXECUTION");
        assertThat(TelemetrySeriesProjection.group("APP_QUIT")).isEqualTo("CONNECTION");
    }
}
