package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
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
class RefactoringPreviewSnapshotPersistenceTest {

    @Autowired
    private RefactoringPreviewRepository previews;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ApplicationContext context;

    @Test
    void recordsTheFirstSnapshotAndAcceptsOnlyAnExactRepeat() {
        RefactoringPreviewEntity preview = pendingPreview();
        commitAndRestart();

        assertThat(previews.recordSnapshot(preview.getId(), BaselineStatus.PENDING,
                "org/drafts", "a".repeat(40))).isEqualTo(1);
        entityManager.flush();
        entityManager.clear();

        RefactoringPreviewEntity stored = previews.findById(preview.getId()).orElseThrow();
        assertThat(stored.getSnapshotRepo()).isEqualTo("org/drafts");
        assertThat(stored.getSnapshotSha()).isEqualTo("a".repeat(40));

        assertThat(previews.recordSnapshot(preview.getId(), BaselineStatus.PENDING,
                "org/drafts", "a".repeat(40))).isEqualTo(1);
        assertThat(previews.recordSnapshot(preview.getId(), BaselineStatus.PENDING,
                "org/drafts", "b".repeat(40))).isZero();
        entityManager.flush();
        entityManager.clear();

        RefactoringPreviewEntity unchanged = previews.findById(preview.getId()).orElseThrow();
        assertThat(unchanged.getSnapshotRepo()).isEqualTo("org/drafts");
        assertThat(unchanged.getSnapshotSha()).isEqualTo("a".repeat(40));
    }

    @Test
    void refusesToRecordForACompletedPreview() {
        RefactoringPreviewEntity preview = pendingPreview();
        preview.complete(new BaselineOutcome(BaselineStatus.READY, List.of(), List.of(), null, null),
                Instant.now());
        previews.saveAndFlush(preview);
        commitAndRestart();

        assertThat(previews.recordSnapshot(preview.getId(), BaselineStatus.PENDING,
                "org/drafts", "a".repeat(40))).isZero();
    }

    @Test
    void recordsAndCommitsTheSnapshotFromAnAfterCommitCallback() {
        RefactoringPreviewEntity preview = pendingPreview();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                assertThat(previews.recordSnapshot(preview.getId(), BaselineStatus.PENDING,
                        "org/drafts", "a".repeat(40))).isEqualTo(1);
            }
        });
        TestTransaction.flagForCommit();
        TestTransaction.end();
        TestTransaction.start();
        entityManager.clear();

        RefactoringPreviewEntity stored = previews.findById(preview.getId()).orElseThrow();
        assertThat(stored.getSnapshotRepo()).isEqualTo("org/drafts");
        assertThat(stored.getSnapshotSha()).isEqualTo("a".repeat(40));
    }

    private void commitAndRestart() {
        TestTransaction.flagForCommit();
        TestTransaction.end();
        TestTransaction.start();
    }

    private RefactoringPreviewEntity pendingPreview() {
        AttemptEntity attempt = new AttemptFixture(context).createAttempt("student-1");
        RefactoringPreviewEntity preview = RefactoringPreviewEntity.pending(RefactoringPreviewRun.builder()
                .challengeId(attempt.getPracticalChallenge().getId())
                .repositoryUrl(attempt.getPracticalChallenge().getRepositoryUrl())
                .courseId("course-1").courseCohortId("cohort-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).templateCommitSha("a".repeat(40))
                .testsCommitSha("b".repeat(40)).build(), "[]", "f".repeat(64),
                "NAMING,LONG_METHOD,DUPLICATE_LITERAL", Instant.now());
        return previews.saveAndFlush(preview);
    }
}
