package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCategory;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.EditActivityEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.FinishedRun;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EditPaceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.ProcessSignalProperties;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The writing-process heuristics: off by default, and each one with its own threshold. */
class ProcessSignalServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant BASE = Instant.parse("2026-10-25T10:00:00Z");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final EditPaceProperties editPace = new EditPaceProperties(500, Duration.ofSeconds(5),
            Duration.ofSeconds(5), 400, Duration.ofSeconds(60), 3);

    private ProcessSignalService service(boolean linear, boolean firstRun, boolean burst) {
        return new ProcessSignalService(events, new ProcessSignalProperties(
                new ProcessSignalProperties.Linear(linear, 1000, 0.05),
                new ProcessSignalProperties.FirstRun(firstRun, 1000),
                new ProcessSignalProperties.ReturnBurst(burst, Duration.ofMinutes(10), Duration.ofMinutes(2), 500)),
                editPace, JsonMapper.builder().build());
    }

    private static EditActivityEvent edit(long seconds, int added, int removed) {
        StringBuilder diff = new StringBuilder("--- a/A.java\\n+++ b/A.java\\n@@ -1 +1 @@");
        if (added > 0) {
            diff.append("\\n+").append("a".repeat(added));
        }
        if (removed > 0) {
            diff.append("\\n-").append("r".repeat(removed));
        }
        return new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(seconds), "FILE_CHANGED",
                "{\"op\":\"MODIFY\",\"path\":\"A.java\",\"diff\":\"" + diff + "\"}");
    }

    private static EditActivityEvent focus(long seconds, long absenceSeconds) {
        return new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(seconds), "APP_FOCUS_GAINED",
                "{\"durationMs\":" + absenceSeconds * 1000 + "}");
    }

    private static EditActivityEvent paste(long seconds) {
        return new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(seconds), "EDITOR_PASTE", "{}");
    }

    private void stub(List<EditActivityEvent> edits, List<EditActivityEvent> clipboard, List<FinishedRun> runs) {
        when(events.findFirstClientTsBySession(anyString())).thenReturn(List.of(
                new AssessmentEventReadRepository.SessionClientStart(SESSION, BASE)));
        when(events.findEditActivityEvents(ATTEMPT)).thenReturn(edits);
        when(events.findClipboardEvents(ATTEMPT)).thenReturn(clipboard);
        when(events.findFinishedRuns(ATTEMPT)).thenReturn(runs);
    }

    @Test
    void withTheDefaultSettingsNothingIsEvaluatedAndNothingIsRead() {
        ProcessSignalService defaults = new ProcessSignalService(events, new ProcessSignalProperties(
                new ProcessSignalProperties.Linear(false, 2000, 0.05),
                new ProcessSignalProperties.FirstRun(false, 1500),
                new ProcessSignalProperties.ReturnBurst(false, Duration.ofMinutes(10), Duration.ofMinutes(2), 800)),
                editPace, JsonMapper.builder().build());

        assertThat(defaults.analyze(ATTEMPT)).isEmpty();
        verifyNoInteractions(events);
    }

    @Test
    void flagsLinearAuthorshipWhenMuchIsAddedAndAlmostNothingRemoved() {
        stub(List.of(edit(10, 600, 0), edit(20, 700, 20)), List.of(), List.of());

        List<TimelineFlag> flags = service(true, false, false).analyze(ATTEMPT);

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("LINEAR_AUTHORSHIP");
            assertThat(flag.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL.name());
            assertThat(flag.detail().path("addedChars").asLong()).isEqualTo(1300);
            assertThat(flag.detail().path("removedChars").asLong()).isEqualTo(20);
            assertThat(flag.detail().path("caveat").asString()).contains("Uncalibrated");
            assertThat(flag.evidenceEventIds()).hasSize(2);
        });
    }

    @Test
    void doesNotFlagLinearAuthorshipWithRealDeletionsOrTooLittleCode() {
        stub(List.of(edit(10, 600, 0), edit(20, 700, 300)), List.of(), List.of());
        assertThat(service(true, false, false).analyze(ATTEMPT)).isEmpty();

        stub(List.of(edit(10, 300, 0)), List.of(), List.of());
        assertThat(service(true, false, false).analyze(ATTEMPT)).isEmpty();
    }

    @Test
    void aLineRewrittenAsItWasIsNotADeletion() {
        assertThat(ProcessSignalService.removedChars("-same\n+same\n-gone")).isEqualTo(4);
        assertThat(ProcessSignalService.removedChars("--- a\n+++ b\n-x\n-x\n+x")).isEqualTo(1);
    }

    @Test
    void flagsASuccessfulFirstRunOfALargeBodyOfCode() {
        FinishedRun first = new FinishedRun(UUID.randomUUID(), BASE.plusSeconds(100), 0);
        stub(List.of(edit(10, 700, 0), edit(20, 700, 0), edit(200, 900, 0)), List.of(), List.of(first));

        List<TimelineFlag> flags = service(false, true, false).analyze(ATTEMPT);

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("FIRST_RUN_SUCCESS");
            assertThat(flag.detail().path("addedChars").asLong()).isEqualTo(1400);
            assertThat(flag.evidenceEventIds()).startsWith(first.eventId()).hasSize(3);
        });
    }

    @Test
    void doesNotFlagAFailedFirstRunNoRunOrLittleCode() {
        stub(List.of(edit(10, 1400, 0)), List.of(), List.of(
                new FinishedRun(UUID.randomUUID(), BASE.plusSeconds(100), 1),
                new FinishedRun(UUID.randomUUID(), BASE.plusSeconds(200), 0)));
        assertThat(service(false, true, false).analyze(ATTEMPT)).isEmpty();

        stub(List.of(edit(10, 1400, 0)), List.of(), List.of());
        assertThat(service(false, true, false).analyze(ATTEMPT)).isEmpty();

        stub(List.of(edit(10, 100, 0)), List.of(), List.of(new FinishedRun(UUID.randomUUID(), BASE.plusSeconds(50), 0)));
        assertThat(service(false, true, false).analyze(ATTEMPT)).isEmpty();
    }

    @Test
    void aRunWithoutAKnownExitCodeIsSkippedWhenLookingForTheFirstOne() {
        stub(List.of(edit(10, 1400, 0)), List.of(), List.of(
                new FinishedRun(UUID.randomUUID(), BASE.plusSeconds(50), null),
                new FinishedRun(UUID.randomUUID(), BASE.plusSeconds(100), 0)));

        assertThat(service(false, true, false).analyze(ATTEMPT)).singleElement()
                .satisfies(flag -> assertThat(flag.code()).isEqualTo("FIRST_RUN_SUCCESS"));
    }

    @Test
    void flagsAWritingBurstWithNoPasteRightAfterALongAbsence() {
        EditActivityEvent returned = focus(1000, 900);
        stub(List.of(edit(1010, 300, 0), edit(1050, 300, 0), edit(2000, 900, 0)), List.of(returned), List.of());

        List<TimelineFlag> flags = service(false, false, true).analyze(ATTEMPT);

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("RETURN_THEN_BURST");
            assertThat(flag.detail().path("chars").asLong()).isEqualTo(600);
            assertThat(flag.detail().path("absenceSeconds").asLong()).isEqualTo(900);
            assertThat(flag.evidenceEventIds()).startsWith(returned.eventId());
        });
    }

    @Test
    void doesNotFlagABurstAfterAShortAbsenceWithAPasteOrWithLittleWriting() {
        stub(List.of(edit(1010, 600, 0)), List.of(focus(1000, 60)), List.of());
        assertThat(service(false, false, true).analyze(ATTEMPT)).isEmpty();

        stub(List.of(edit(1010, 600, 0)), List.of(focus(1000, 900), paste(1020)), List.of());
        assertThat(service(false, false, true).analyze(ATTEMPT)).isEmpty();

        stub(List.of(edit(1010, 300, 0)), List.of(focus(1000, 900)), List.of());
        assertThat(service(false, false, true).analyze(ATTEMPT)).isEmpty();
    }

    @Test
    void ignoresTheWarmupOfTheSessionAndEditsThatAreNotModifications() {
        EditActivityEvent create = new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(60),
                "FILE_CHANGED", "{\"op\":\"CREATE\",\"diff\":\"+" + "z".repeat(5000) + "\"}");
        EditActivityEvent unreadable = new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(61),
                "FILE_CHANGED", "not json");
        stub(List.of(edit(2, 5000, 0), create, unreadable, paste(62)), List.of(), List.of());

        assertThat(service(true, false, false).analyze(ATTEMPT)).isEmpty();
    }

    @Test
    void theSettingsRejectInvalidValues() {
        assertThatThrownBy(() -> new ProcessSignalProperties.Linear(true, 0, 0.05))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessSignalProperties.Linear(true, 10, 1.5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessSignalProperties.FirstRun(true, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessSignalProperties.ReturnBurst(true, Duration.ofMinutes(1), Duration.ZERO, 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessSignalProperties.ReturnBurst(true, null, Duration.ofMinutes(1), 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProcessSignalProperties.ReturnBurst(true, Duration.ofMinutes(1),
                Duration.ofMinutes(1), 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
