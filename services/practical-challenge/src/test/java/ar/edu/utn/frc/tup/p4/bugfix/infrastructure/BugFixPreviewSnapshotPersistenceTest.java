package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class BugFixPreviewSnapshotPersistenceTest {

    @Autowired
    private BugFixPreviewRepository previews;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ApplicationContext context;

    @Test
    void recordsTheFirstSnapshotAndAcceptsOnlyAnExactRepeat() {
        BugFixPreviewEntity preview = pendingPreview();
        commitAndRestart();

        assertThat(previews.recordSnapshot(preview.getId(), BugFixPreviewStatus.PENDING,
                "org/drafts", "a".repeat(40))).isEqualTo(1);
        entityManager.flush();
        entityManager.clear();

        BugFixPreviewEntity stored = previews.findById(preview.getId()).orElseThrow();
        assertThat(stored.getSnapshotRepo()).isEqualTo("org/drafts");
        assertThat(stored.getSnapshotSha()).isEqualTo("a".repeat(40));

        assertThat(previews.recordSnapshot(preview.getId(), BugFixPreviewStatus.PENDING,
                "org/drafts", "a".repeat(40))).isEqualTo(1);
        assertThat(previews.recordSnapshot(preview.getId(), BugFixPreviewStatus.PENDING,
                "org/drafts", "b".repeat(40))).isZero();
        entityManager.flush();
        entityManager.clear();

        BugFixPreviewEntity unchanged = previews.findById(preview.getId()).orElseThrow();
        assertThat(unchanged.getSnapshotRepo()).isEqualTo("org/drafts");
        assertThat(unchanged.getSnapshotSha()).isEqualTo("a".repeat(40));
    }

    @Test
    void refusesToRecordForACompletedPreview() {
        BugFixPreviewEntity preview = pendingPreview();
        preview.complete(new ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome(
                ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus.READY, List.of(), List.of(), null),
                Instant.now());
        previews.saveAndFlush(preview);
        commitAndRestart();

        assertThat(previews.recordSnapshot(preview.getId(), BugFixPreviewStatus.PENDING,
                "org/drafts", "a".repeat(40))).isZero();
    }

    @Test
    void recordsAndCommitsTheSnapshotFromAnAfterCommitCallback() {
        BugFixPreviewEntity preview = pendingPreview();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                assertThat(previews.recordSnapshot(preview.getId(), BugFixPreviewStatus.PENDING,
                        "org/drafts", "a".repeat(40))).isEqualTo(1);
            }
        });
        TestTransaction.flagForCommit();
        TestTransaction.end();
        TestTransaction.start();
        entityManager.clear();

        BugFixPreviewEntity stored = previews.findById(preview.getId()).orElseThrow();
        assertThat(stored.getSnapshotRepo()).isEqualTo("org/drafts");
        assertThat(stored.getSnapshotSha()).isEqualTo("a".repeat(40));
    }

    private void commitAndRestart() {
        TestTransaction.flagForCommit();
        TestTransaction.end();
        TestTransaction.start();
    }

    private BugFixPreviewEntity pendingPreview() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-1");
        BugFixPreviewEntity preview = BugFixPreviewEntity.pending(BugFixPreviewRun.builder()
                .challengeId(attempt.getPracticalChallenge().getId())
                .repositoryUrl(attempt.getPracticalChallenge().getRepositoryUrl())
                .courseId("course-1").courseCohortId("cohort-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).testsCommitSha("b".repeat(40)).build(), "[]", Instant.now());
        return previews.saveAndFlush(preview);
    }
}
