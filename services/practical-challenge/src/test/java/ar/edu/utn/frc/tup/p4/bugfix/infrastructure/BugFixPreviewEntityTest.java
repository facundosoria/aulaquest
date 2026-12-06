package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BugFixPreviewEntityTest {

    @Test
    void storesPreviewResultAndClearsDraftWhenFinished() {
        var preview = BugFixPreviewEntity.pending(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun.builder()
                .challengeId("challenge").repositoryUrl("repo").courseId("course").creatorId("teacher")
                .language(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA).testsCommitSha("tests-sha").build(),
                "draft-json", Instant.now());

        preview.complete(new BaselineOutcome(BaselineStatus.READY, List.of("T#fails"), List.of("T#passes"), null),
                Instant.now());

        assertThat(preview.getStatus()).isEqualTo(BugFixPreviewStatus.READY);
        assertThat(preview.failingTestIds()).containsExactly("T#fails");
        assertThat(preview.passingTestIds()).containsExactly("T#passes");
        assertThat(preview.getSourceFiles()).isNull();
        assertThat(preview.getSnapshotRepo()).isNull();
        assertThat(preview.getSnapshotSha()).isNull();
    }

    @Test
    void draftPreviewSplitsVisibleFromPrivateAndNeedsAPrivateFailure() {
        var run = ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun.builder().challengeId("challenge")
                .repositoryUrl("repo").language(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA)
                .testSource(PreviewTestSource.DRAFT).snapshotDigest("d".repeat(64))
                .privateTestClasses(List.of("ar.edu.utn.hidden.HiddenTest")).build();
        var visibleOnly = BugFixPreviewEntity.pending(run, "draft-json", Instant.now());
        var privateFails = BugFixPreviewEntity.pending(run, "draft-json", Instant.now());

        visibleOnly.complete(new BaselineOutcome(BaselineStatus.READY, List.of("ar.edu.utn.visible.VisibleTest#a"),
                List.of("ar.edu.utn.hidden.HiddenTest#b"), null), Instant.now());
        privateFails.complete(new BaselineOutcome(BaselineStatus.READY,
                List.of("ar.edu.utn.hidden.HiddenTest#a", "ar.edu.utn.visible.VisibleTest#a"),
                List.of("ar.edu.utn.hidden.HiddenTest#b"), null), Instant.now());

        assertThat(visibleOnly.getStatus()).isEqualTo(BugFixPreviewStatus.INVALID);
        assertThat(visibleOnly.visibleFailingTestIds()).containsExactly("ar.edu.utn.visible.VisibleTest#a");
        assertThat(visibleOnly.privateFailingTestIds()).isEmpty();
        assertThat(privateFails.getStatus()).isEqualTo(BugFixPreviewStatus.READY);
        assertThat(privateFails.privateFailingTestIds()).containsExactly("ar.edu.utn.hidden.HiddenTest#a");
        assertThat(privateFails.privatePassingTestIds()).containsExactly("ar.edu.utn.hidden.HiddenTest#b");
        assertThat(privateFails.getSnapshotDigest()).isEqualTo("d".repeat(64));
    }

    @Test
    void aSavePreviewRetainsItsRequestDigest() {
        var preview = BugFixPreviewEntity.pending(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun.builder()
                .challengeId("challenge").repositoryUrl("repo")
                .language(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA).testsCommitSha("tests-sha").build(),
                "draft-json", Instant.now());

        preview.forSave("save-1", "a".repeat(64));

        assertThat(preview.getSaveOperationId()).isEqualTo("save-1");
        assertThat(preview.getSaveRequestDigest()).isEqualTo("a".repeat(64));
    }

    @Test
    void savedPreviewTreatsEveryTestAsPrivate() {
        var preview = BugFixPreviewEntity.pending(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun.builder()
                .challengeId("challenge").repositoryUrl("repo")
                .language(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA).testsCommitSha("tests-sha").build(),
                "draft-json", Instant.now());

        preview.complete(new BaselineOutcome(BaselineStatus.READY, List.of("T#fails"), List.of("T#passes"), null),
                Instant.now());

        assertThat(preview.getTestSource()).isEqualTo(PreviewTestSource.SAVED);
        assertThat(preview.privateFailingTestIds()).containsExactly("T#fails");
        assertThat(preview.visibleFailingTestIds()).isEmpty();
    }
}
