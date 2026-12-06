package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.EditActivityEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EditPaceProperties;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The sudden-completion and typing-pace rules. */
class EditPaceSignalServiceTest {

    private static final String ATTEMPT_ID = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant BASE = Instant.parse("2026-10-25T10:00:00Z");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final EditPaceSignalService service = new EditPaceSignalService(events,
            new EditPaceProperties(500, Duration.ofSeconds(5), Duration.ofSeconds(5), 400,
                    Duration.ofSeconds(60), 3), JsonMapper.builder().build(), new AgentEditCorrelationService(events, new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties(new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties.AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5), Duration.ofSeconds(10)), null, null, null),
                    JsonMapper.builder().build()));

    private static EditActivityEvent edit(long seconds, String op, int chars) {
        String diff = "--- a/Main.java\\n+++ b/Main.java\\n@@ -1,0 +1,1 @@\\n+" + "x".repeat(chars);
        return new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(seconds), "FILE_CHANGED",
                "{\"op\":\"" + op + "\",\"path\":\"Main.java\",\"diff\":\"" + diff + "\"}");
    }

    private static EditActivityEvent edit(long seconds, String op, String path, String... addedLines) {
        StringBuilder diff = new StringBuilder("--- a/" + path + "\\n+++ b/" + path + "\\n@@ -0,0 +1 @@");
        for (String line : addedLines) {
            diff.append("\\n+").append(line);
        }
        return new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(seconds), "FILE_CHANGED",
                "{\"op\":\"" + op + "\",\"path\":\"" + path + "\",\"diff\":\"" + diff + "\"}");
    }

    private static EditActivityEvent paste(long seconds) {
        return new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(seconds), "EDITOR_PASTE", "{}");
    }

    private List<TimelineFlag> run(EditActivityEvent... stored) {
        return runFrom(BASE, stored);
    }

    private List<TimelineFlag> runFrom(Instant firstClientEvent, EditActivityEvent... stored) {
        when(events.findFirstClientTsBySession(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.SessionClientStart(SESSION, firstClientEvent)));
        when(events.findEditActivityEvents(ATTEMPT_ID)).thenReturn(List.of(stored));
        return service.analyze(ATTEMPT_ID);
    }

    @Test
    void countsOnlyTheAddedCharactersOfAUnifiedDiff() {
        assertThat(EditPaceSignalService.newChars("--- a/x\n+++ b/x\n@@ -1 +1 @@\n-old\n+abc\n+de\n context"))
                .isEqualTo(5);
    }

    @Test
    void aLineRemovedAndAddedBackUnchangedIsNotNewText() {
        String rewrite = "--- a/p\n+++ b/p\n@@ -1,3 +1,4 @@\n-{\"name\": \"app\",\r\n-  \"version\": 1\n"
                + "+{\"name\": \"app\",\n+  \"version\": 1\n+  \"private\": true";
        assertThat(EditPaceSignalService.newChars(rewrite)).isEqualTo("  \"private\": true".length());
    }

    @Test
    void aRepeatedAddedLineIsConsumedOnceByOneRemovedLine() {
        assertThat(EditPaceSignalService.newChars("-same\n+same\n+same")).isEqualTo(4);
    }

    @Test
    void flagsAnEditThatAddsALargeBlockWithNoPasteAround() {
        assertThat(run(edit(30, "MODIFY", 800))).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("SUDDEN_COMPLETION");
            assertThat(flag.detail().path("chars").asLong()).isEqualTo(800);
        });
    }

    @Test
    void leavesAnEditNextToAPasteToThePasteSignals() {
        assertThat(run(paste(29), edit(30, "MODIFY", 800))).isEmpty();
    }

    @Test
    void ignoresSmallEditsAndTheStartOfTheSession() {
        assertThat(run(edit(40, "MODIFY", 499), edit(2, "MODIFY", 900))).isEmpty();
    }

    @Test
    void aCreateThatReadsTheStarterAgainIsNeverASuddenCompletion() {
        String line = "x".repeat(900);
        assertThat(run(edit(1, "CREATE", "Main.java", line), edit(30, "CREATE", "Main.java", line))).isEmpty();
    }

    @Test
    void aCreateCountsOnlyTheLinesTheSessionBaselineDidNotHold() {
        List<TimelineFlag> flags = run(edit(1, "CREATE", "Main.java", "class Main {", "}"),
                edit(30, "CREATE", "Main.java", "class Main {", "y".repeat(800), "}"));

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("SUDDEN_COMPLETION");
            assertThat(flag.detail().path("chars").asLong()).isEqualTo(800);
            assertThat(flag.detail().path("op").asString()).isEqualTo("CREATE");
        });
    }

    @Test
    void aNewFileWithNoBaselineCountsWholeButNeverFeedsThePace() {
        List<TimelineFlag> flags = run(edit(30, "CREATE", "Helper.java", "z".repeat(900)));

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("SUDDEN_COMPLETION");
            assertThat(flag.detail().path("chars").asLong()).isEqualTo(900);
        });
        assertThat(run(edit(10, "CREATE", "A.java", "a".repeat(150)), edit(25, "CREATE", "B.java", "b".repeat(150)),
                edit(40, "CREATE", "C.java", "c".repeat(150)), edit(55, "CREATE", "D.java", "d".repeat(150))))
                .isEmpty();
    }

    @Test
    void aCreateWithoutAKnownSessionStartHasNoBaselineAndCountsNothing() {
        when(events.findFirstClientTsBySession(ATTEMPT_ID)).thenReturn(List.of());
        when(events.findEditActivityEvents(ATTEMPT_ID)).thenReturn(List.of(edit(30, "CREATE", "Main.java",
                "q".repeat(900))));

        assertThat(service.analyze(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void ignoresAnEditWithAnUnknownOperationOrAnUnreadablePayload() {
        assertThat(run(edit(30, "DELETE", 900), new EditActivityEvent(UUID.randomUUID(), SESSION,
                BASE.plusSeconds(31), "FILE_CHANGED", "not json"))).isEmpty();
    }

    @Test
    void aBaselineIsKeptPerSession() {
        UUID other = UUID.fromString("33333333-3333-3333-3333-333333333333");
        String line = "k".repeat(900);
        EditActivityEvent loadedElsewhere = new EditActivityEvent(UUID.randomUUID(), other, BASE.plusSeconds(1),
                "FILE_CHANGED", "{\"op\":\"CREATE\",\"path\":\"Main.java\",\"diff\":\"+" + line + "\"}");
        when(events.findFirstClientTsBySession(ATTEMPT_ID)).thenReturn(List.of(
                new AssessmentEventReadRepository.SessionClientStart(SESSION, BASE),
                new AssessmentEventReadRepository.SessionClientStart(other, BASE)));
        when(events.findEditActivityEvents(ATTEMPT_ID)).thenReturn(List.of(loadedElsewhere,
                edit(30, "CREATE", "Main.java", line)));

        assertThat(service.analyze(ATTEMPT_ID)).singleElement()
                .satisfies(flag -> assertThat(flag.code()).isEqualTo("SUDDEN_COMPLETION"));
    }

    @Test
    void flagsASustainedPaceAboveTheLimitOnce() {
        List<TimelineFlag> flags = run(edit(10, "MODIFY", 150), edit(25, "MODIFY", 150), edit(40, "MODIFY", 150),
                edit(55, "MODIFY", 150));

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("TYPING_PACE_EXCEEDED");
            assertThat(flag.evidenceEventIds()).hasSize(4);
            assertThat(flag.detail().path("charsPerMinute").asLong()).isEqualTo(600);
        });
    }

    @Test
    void doesNotFlagAHumanPaceOrTooFewEdits() {
        assertThat(run(edit(10, "MODIFY", 100), edit(30, "MODIFY", 100), edit(50, "MODIFY", 100))).isEmpty();
        assertThat(run(edit(10, "MODIFY", 250), edit(20, "MODIFY", 250))).isEmpty();
    }

    @Test
    void measuresTheWarmupFromTheFirstClientEventOfTheSession() {
        List<TimelineFlag> flags = runFrom(BASE.plusSeconds(100), edit(102, "MODIFY", 900), edit(120, "MODIFY", 900));

        assertThat(flags).singleElement().satisfies(flag ->
                assertThat(flag.detail().path("editAt").asString()).isEqualTo(BASE.plusSeconds(120).toString()));
    }

    @Test
    void doesNotWarmUpAnEditOfASessionWithoutAKnownStart() {
        when(events.findFirstClientTsBySession(ATTEMPT_ID)).thenReturn(List.of());
        when(events.findEditActivityEvents(ATTEMPT_ID)).thenReturn(List.of(edit(2, "MODIFY", 900)));

        assertThat(service.analyze(ATTEMPT_ID)).extracting(TimelineFlag::code).containsExactly("SUDDEN_COMPLETION");
    }

    @Test
    void skipsUnreadablePayloads() {
        assertThat(run(new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(30), "FILE_CHANGED",
                "not json"))).isEmpty();
    }

    @Test
    void buildOutputIsNeverASuddenCompletion() {
        String report = "x".repeat(2000);
        assertThat(runFrom(BASE,
                edit(60, "CREATE", "components/api/target/surefire-reports/TEST-Student.xml", report),
                edit(120, "MODIFY", "components/api/target/surefire-reports/TEST-Student.xml", report),
                edit(121, "CREATE", "node_modules/pkg/index.js", report))).isEmpty();
    }

    @Test
    void buildOutputIsNeverTypingPace() {
        assertThat(runFrom(BASE,
                edit(60, "MODIFY", "target/classes/a.txt", "y".repeat(450)),
                edit(61, "MODIFY", "target/classes/b.txt", "y".repeat(450)),
                edit(62, "MODIFY", "target/classes/c.txt", "y".repeat(450)))).isEmpty();
    }

    @Test
    void aSourceFileWhoseNameLooksLikeBuildOutputIsStillMeasured() {
        assertThat(runFrom(BASE, edit(60, "MODIFY", "src/main/java/ar/edu/utn/targets/Plan.java", "z".repeat(600)),
                edit(70, "MODIFY", "src/dist-utils.ts", "z".repeat(600))))
                .extracting(TimelineFlag::code)
                .containsExactly(FlagCode.SUDDEN_COMPLETION.name(), FlagCode.SUDDEN_COMPLETION.name());
    }
}
