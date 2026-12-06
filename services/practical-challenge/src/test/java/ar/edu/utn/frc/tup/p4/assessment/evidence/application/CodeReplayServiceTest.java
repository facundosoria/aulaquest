package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.EditActivityEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeReplayResponse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The replay shows the state after each change and says when the recorded diff was cut. */
class CodeReplayServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant BASE = Instant.parse("2026-10-25T10:00:00Z");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final CodeReplayService service = new CodeReplayService(events, JsonMapper.builder().build());

    private static EditActivityEvent change(long seconds, String path, String diffJson) {
        return new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(seconds), "FILE_CHANGED",
                "{\"op\":\"MODIFY\",\"path\":\"" + path + "\",\"linesAdded\":2,\"linesRemoved\":1,"
                        + "\"diff\":" + diffJson + "}");
    }

    @Test
    void theStateAfterAChangeIsTheLinesTheDiffAdds() {
        when(events.findEditActivityEvents(ATTEMPT)).thenReturn(List.of(
                change(1, "A.java", "\"--- a/A.java\\n+++ b/A.java\\n@@ -1,1 +1,2 @@\\n-old\\n+one\\n+two\""),
                new EditActivityEvent(UUID.randomUUID(), SESSION, BASE, "EDITOR_PASTE", "{}")));

        CodeReplayResponse response = service.read(ATTEMPT, null, null);

        assertThat(response.totalSteps()).isEqualTo(1);
        assertThat(response.nextCursor()).isNull();
        assertThat(response.files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo("A.java");
            assertThat(file.steps()).singleElement().satisfies(step -> {
                assertThat(step.content()).isEqualTo("one\ntwo");
                assertThat(step.partial()).isFalse();
                assertThat(step.erased()).isFalse();
                assertThat(step.op()).isEqualTo("MODIFY");
                assertThat(step.linesAdded()).isEqualTo(2);
            });
        });
    }

    @Test
    void aDiffCutAtTheLimitIsMarkedPartial() {
        when(events.findEditActivityEvents(ATTEMPT)).thenReturn(List.of(
                change(1, "A.java", "\"+++ b\\n+one\\n[diff truncated]\"")));

        CodeReplayResponse.Step step = service.read(ATTEMPT, null, null).files().get(0).steps().get(0);

        assertThat(step.partial()).isTrue();
        assertThat(step.content()).isEqualTo("one");
    }

    @Test
    void anErasedOrUnreadableOrDiffLessChangeNeverPretendsToBeComplete() {
        when(events.findEditActivityEvents(ATTEMPT)).thenReturn(List.of(
                new EditActivityEvent(UUID.randomUUID(), SESSION, BASE, "FILE_CHANGED",
                        "{\"erased\":true,\"erasureEventId\":\"x\"}"),
                new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(1), "FILE_CHANGED", "not json"),
                new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(2), "FILE_CHANGED",
                        "{\"op\":\"MODIFY\",\"path\":\"B.java\"}")));

        List<CodeReplayResponse.Step> steps = service.read(ATTEMPT, null, null).files().stream()
                .flatMap(file -> file.steps().stream()).toList();

        assertThat(steps).hasSize(3);
        assertThat(steps.get(0).erased()).isTrue();
        assertThat(steps.get(0).content()).isNull();
        assertThat(steps.get(1).erased()).isTrue();
        assertThat(steps.get(2).partial()).isTrue();
        assertThat(steps.get(2).content()).isNull();
    }

    @Test
    void pagesAreBoundedAndGroupedByFileInOrder() {
        when(events.findEditActivityEvents(ATTEMPT)).thenReturn(List.of(
                change(1, "A.java", "\"+a\""), change(2, "B.java", "\"+b\""), change(3, "A.java", "\"+c\""),
                change(4, "B.java", "\"+d\"")));

        CodeReplayResponse first = service.read(ATTEMPT, null, 3);
        CodeReplayResponse second = service.read(ATTEMPT, first.nextCursor(), 3);

        assertThat(first.totalSteps()).isEqualTo(4);
        assertThat(first.nextCursor()).isEqualTo("3");
        assertThat(first.files()).extracting(CodeReplayResponse.FileReplay::path).containsExactly("A.java", "B.java");
        assertThat(first.files().get(0).steps()).extracting(CodeReplayResponse.Step::content).containsExactly("a", "c");
        assertThat(second.nextCursor()).isNull();
        assertThat(second.files()).singleElement().satisfies(file -> assertThat(file.path()).isEqualTo("B.java"));
        assertThat(service.read(ATTEMPT, "99", 3).files()).isEmpty();
    }

    @Test
    void rejectsAnInvalidCursorOrLimit() {
        assertThatThrownBy(() -> service.read(ATTEMPT, "abc", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.read(ATTEMPT, "-1", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.read(ATTEMPT, null, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.read(ATTEMPT, null, CodeReplayService.MAX_LIMIT + 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(service.read(ATTEMPT, " ", 1).files()).isEmpty();
    }
}
