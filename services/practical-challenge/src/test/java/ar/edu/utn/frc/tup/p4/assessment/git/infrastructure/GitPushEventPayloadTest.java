package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushDelta;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdateKind;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class GitPushEventPayloadTest {
    private final RefUpdate update = new RefUpdate("refs/heads/main", "a".repeat(40), "b".repeat(40), RefUpdateKind.UPDATE);

    @Test
    void preservesSignedFieldsAndAllObservedDiffFacts() throws Exception {
        var delta = new GitPushDelta(2, List.of("src/Main.java"),
                List.of(new GitPushDelta.FileDelta("src/Main.java", 7, 3)), 7, 3, true);
        var receipt = new ObjectMapper().readTree("{\"pack_bytes\":123,\"client_trigger\":\"SAVE\"}");
        var payload = GitPushEventPayload.build(update, delta, receipt);
        assertThat(payload.path("oldSha").asText()).isEqualTo(update.oldSha());
        assertThat(payload.path("newSha").asText()).isEqualTo(update.newSha());
        assertThat(payload.path("commitCount").asLong()).isEqualTo(2);
        assertThat(payload.path("packBytes").asLong()).isEqualTo(123);
        assertThat(payload.path("addedLines").asLong()).isEqualTo(7);
        assertThat(payload.path("removedLines").asLong()).isEqualTo(3);
        assertThat(payload.path("diffComplete").asBoolean()).isTrue();
        assertThat(payload.path("changedFiles").get(0).asText()).isEqualTo("src/Main.java");
        assertThat(payload.path("fileDeltas").get(0).path("addedLines").asLong()).isEqualTo(7);
        assertThat(payload.path("clientTrigger").asText()).isEqualTo("SAVE");
        assertThat(payload.has("old_sha")).isFalse();
    }

    @Test
    void omitsAnAbsentTriggerAndPreservesUnavailableDiff() throws Exception {
        var payload = GitPushEventPayload.build(update, GitPushDelta.unavailable(),
                new ObjectMapper().readTree("{\"pack_bytes\":0}"));
        assertThat(payload.has("clientTrigger")).isFalse();
        assertThat(payload.path("diffComplete").asBoolean()).isFalse();
        assertThat(payload.path("changedFiles").size()).isZero();
        assertThat(payload.path("fileDeltas").size()).isZero();
    }
}
