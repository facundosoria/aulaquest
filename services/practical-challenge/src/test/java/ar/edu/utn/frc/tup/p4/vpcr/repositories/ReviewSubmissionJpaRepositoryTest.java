package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ReviewSubmissionJpaRepositoryTest {
    @Autowired
    private ReviewSubmissionJpaRepository repository;

    @Autowired
    private ReviewCommentJpaRepository commentRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanSubmissions() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            entityManager.createQuery("delete from ReviewCommentEntity").executeUpdate();
            entityManager.createQuery("delete from ReviewSubmissionEntity").executeUpdate();
        });
    }

    @Test
    void fetchesPersistedCommentsWithSubmission() {
        ReviewSubmissionEntity submission = submission("attempt-1");
        repository.saveAndFlush(submission);
        commentRepository.saveAll(List.of(ReviewCommentEntity.builder().reviewSubmission(submission).position(0)
                .targetType("FILE").filePath("src/Main.java").startLine(1).endLine(1).side("NEW")
                .severity("MAJOR").body("Fix this").build()));

        ReviewSubmissionEntity loaded = repository.findByAttemptIdWithComments("attempt-1").orElseThrow();
        assertEquals(1, loaded.getComments().size());
        assertEquals("src/Main.java", loaded.getComments().getFirst().getFilePath());
    }

    @Test
    void persistsFilePrMessageAndBranchCommentTargets() {
        ReviewSubmissionEntity submission = submission("attempt-targets");
        repository.saveAndFlush(submission);
        commentRepository.saveAll(List.of(
                ReviewCommentEntity.builder().reviewSubmission(submission).position(0)
                        .targetType("FILE").filePath("src/Main.java").startLine(1).endLine(1).side("NEW")
                        .severity("MAJOR").body("Fix the file").build(),
                ReviewCommentEntity.builder().reviewSubmission(submission).position(1)
                        .targetType("PR_MESSAGE").prPart("DESCRIPTION")
                        .severity("MINOR").body("Clarify the description").build(),
                ReviewCommentEntity.builder().reviewSubmission(submission).position(2)
                        .targetType("PR_MESSAGE").prPart("BRANCH").branchRole("HEAD")
                        .severity("SUGGESTION").body("Rename the branch").build()));

        ReviewSubmissionEntity loaded = repository.findByAttemptIdWithComments("attempt-targets").orElseThrow();
        assertEquals(3, loaded.getComments().size());
        ReviewCommentEntity file = loaded.getComments().get(0);
        ReviewCommentEntity message = loaded.getComments().get(1);
        ReviewCommentEntity branch = loaded.getComments().get(2);
        assertEquals("src/Main.java", file.getFilePath());
        assertNull(message.getFilePath());
        assertEquals("DESCRIPTION", message.getPrPart());
        assertNull(branch.getFilePath());
        assertEquals("BRANCH", branch.getPrPart());
        assertEquals("HEAD", branch.getBranchRole());
    }

    @Test
    void attemptIdIsUniqueAtDatabaseBoundary() {
        repository.saveAndFlush(submission("attempt-1"));
        assertThrows(DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(submission("attempt-1")));
    }

    @Test
    void dirtyingALoadedSubmissionNeverWritesAnUpdate() throws Exception {
        repository.saveAndFlush(submission("attempt-immutable"));
        var decisionField = ReviewSubmissionEntity.class.getDeclaredField("decision");
        decisionField.setAccessible(true);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            ReviewSubmissionEntity loaded = repository.findByAttemptIdWithComments("attempt-immutable")
                    .orElseThrow();
            try {
                decisionField.set(loaded, "REJECT");
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException(exception);
            }
            entityManager.flush();
        });

        assertEquals("APPROVE", entityManager.createQuery(
                "select s.decision from ReviewSubmissionEntity s where s.attemptId = :attemptId",
                String.class).setParameter("attemptId", "attempt-immutable").getSingleResult());
    }

    @Test
    void rollbackRemovesSubmissionAndCascadedCommentsTogether() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            ReviewSubmissionEntity submission = submission("attempt-rollback");
            repository.saveAndFlush(submission);
            commentRepository.saveAll(List.of(ReviewCommentEntity.builder().reviewSubmission(submission).position(0)
                    .targetType("FILE").filePath("Main.java").startLine(1).endLine(1).side("NEW")
                    .severity("MAJOR").body("rollback me").build()));
            throw new IllegalStateException("simulated freeze failure");
        }));

        assertEquals(0, entityManager.createQuery("select count(s) from ReviewSubmissionEntity s", Long.class)
                .getSingleResult());
    }

    @Test
    void concurrentFirstWritesLeaveOneSubmissionAndOneConflict() throws Exception {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successfulWrites = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> writeConcurrently(transaction, start, successfulWrites, conflicts));
            var second = executor.submit(() -> writeConcurrently(transaction, start, successfulWrites, conflicts));
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, successfulWrites.get());
        assertEquals(1, conflicts.get());
        assertEquals(1, entityManager.createQuery(
                    "select count(s) from ReviewSubmissionEntity s where s.attemptId = :attemptId", Long.class)
                    .setParameter("attemptId", "attempt-concurrent").getSingleResult());
    }

    private void writeConcurrently(TransactionTemplate transaction, CountDownLatch start,
            AtomicInteger successfulWrites, AtomicInteger conflicts) {
        try {
            start.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("concurrent test was interrupted", exception);
        }
        try {
            transaction.executeWithoutResult(status -> {
                repository.saveAndFlush(submission("attempt-concurrent"));
                successfulWrites.incrementAndGet();
            });
        } catch (DataIntegrityViolationException exception) {
            conflicts.incrementAndGet();
        }
    }

    private ReviewSubmissionEntity submission(String attemptId) {
        return ReviewSubmissionEntity.builder().attemptId(attemptId).decision("APPROVE")
                .contentHash("a".repeat(64)).submittedAt(Instant.parse("2026-10-24T12:00:00Z"))
                .build();
    }
}
