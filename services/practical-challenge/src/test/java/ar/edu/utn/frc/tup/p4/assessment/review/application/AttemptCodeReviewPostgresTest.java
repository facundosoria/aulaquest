package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.CreateCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.EditCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.SummaryCommand;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewSummaryNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/** Real transactions and V58 constraints: one draft per reviewer, CHECKs, and sealed published rounds. */
@SpringJUnitConfig(AttemptCodeReviewPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class AttemptCodeReviewPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptCodeReviewPostgresTest.class);

    private static final String PROFESSOR = "professor-1";
    private static final String SHA = "c".repeat(40);
    private static final String MAIN = "src/Main.java";
    private static final String CONTENT = "a\nb\nc\n";
    private static final int CONCURRENT_FIRST_COMMENTS = 2;
    private static final long WAIT_SECONDS = 30;
    private static final long POLL_MILLIS = 50;

    @Autowired
    private AttemptCodeReviewService service;
    @Autowired
    private AttemptSubmissionQueryService submissions;
    @Autowired
    private AttemptCodeReviewRepository repository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSourceTransactionManager transactionManager;

    @BeforeEach
    void frozenSubmission() {
        reset(submissions);
        when(submissions.files(anyString(), anyString(), anyBoolean(),
                anyBoolean())).thenAnswer(invocation -> new AttemptSubmissionQueryService.Files(
                        invocation.getArgument(0), SHA, List.of(new WorkspaceFile(MAIN, CONTENT))));
        when(submissions.isSafePath(any())).thenReturn(true);
        when(submissions.metadata(anyString(), anyString(), anyBoolean(), anyBoolean()))
                .thenAnswer(invocation -> new AttemptSubmissionResponse(invocation.getArgument(0), "challenge", SHA,
                        Instant.now(), Instant.now(), 0L, true, null));
        when(submissions.metadataForReview(anyString(), anyString()))
                .thenAnswer(invocation -> new AttemptSubmissionResponse(invocation.getArgument(0), "challenge", SHA,
                        Instant.now(), Instant.now(), 0L, true, null));
    }

    @Test
    void migrationCreatesBothTablesWithTheReviewConstraints() {
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_code_reviews') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_code_comments') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_code_comment_revisions') IS NOT NULL",
                Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_code_review_summaries') IS NOT NULL",
                Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_code_review_summary_comments') IS NOT NULL",
                Boolean.class)).isTrue();
    }

    @Test
    void racingFirstCommentsConvergeOnASingleDraft() throws Exception {
        String attempt = UUID.randomUUID().toString();
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_FIRST_COMMENTS);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<CodeComment>> writes = IntStream.range(0, CONCURRENT_FIRST_COMMENTS)
                    .mapToObj(index -> pool.submit(racingComment(attempt, start))).toList();
            start.countDown();
            for (Future<CodeComment> write : writes) {
                assertThat(write.get(WAIT_SECONDS, TimeUnit.SECONDS)).isNotNull();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT COUNT(*) FROM attempt_code_reviews WHERE attempt_id = ? AND state = 'DRAFT'", attempt))
                .isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM attempt_code_comments c JOIN attempt_code_reviews r"
                + " ON r.review_id = c.review_id WHERE r.attempt_id = ?", attempt)).isEqualTo(CONCURRENT_FIRST_COMMENTS);
    }

    @Test
    void theDatabaseItselfRefusesASecondDraftForTheSameReviewer() {
        String attempt = UUID.randomUUID().toString();
        repository.insertDraftIfAbsent(UUID.randomUUID(), attempt, SHA, PROFESSOR, Instant.now());

        repository.insertDraftIfAbsent(UUID.randomUUID(), attempt, SHA, PROFESSOR, Instant.now());
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_code_reviews (review_id, attempt_id, submission_sha,"
                + " reviewer_id, state, created_at, updated_at) VALUES (?, ?, ?, ?, 'DRAFT', now(), now())",
                UUID.randomUUID(), attempt, SHA, PROFESSOR)).isInstanceOf(DataAccessException.class);
        assertThat(count("SELECT COUNT(*) FROM attempt_code_reviews WHERE attempt_id = ?", attempt)).isEqualTo(1);
    }

    @Test
    void theCommentCheckRefusesInvertedOrNonPositiveRanges() {
        UUID review = openDraft(UUID.randomUUID().toString());

        assertThatThrownBy(() -> insertRaw(review, 0, 1)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRaw(review, 3, 2)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void aPublishedRoundCannotBeEditedDeletedOrExtended() {
        String attempt = UUID.randomUUID().toString();
        CodeComment comment = service.addComment(attempt, PROFESSOR, new CreateCommand(MAIN, 1, 1, "Check this.", null));
        service.publish(attempt, PROFESSOR, "Done.");

        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_code_comments SET body = 'changed' WHERE comment_id = ?",
                comment.commentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM attempt_code_comments WHERE comment_id = ?",
                comment.commentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertRaw(comment.reviewId(), 1, 1)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_code_reviews SET summary = 'changed' WHERE review_id = ?",
                comment.reviewId())).isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT body FROM attempt_code_comments WHERE comment_id = ?", String.class,
                comment.commentId())).isEqualTo("Check this.");
    }

    @Test
    void theServiceRefusesToEditAPublishedCommentThroughTheSameRules() {
        String attempt = UUID.randomUUID().toString();
        CodeComment comment = service.addComment(attempt, PROFESSOR, new CreateCommand(MAIN, 1, 1, "Check this.", null));
        service.publish(attempt, PROFESSOR, null);

        assertThatThrownBy(() -> service.editComment(attempt, PROFESSOR, comment.commentId(),
                new EditCommand(1, 1, "Changed.", null))).isInstanceOf(CodeReviewConflictException.class);
    }

    @Test
    void twoPublicationsWithoutADraftLeaveOneRoundAndAConflict() throws Exception {
        String attempt = UUID.randomUUID().toString();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch firstPublished = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        try {
            Future<?> first = pool.submit(() -> transaction.executeWithoutResult(status -> {
                service.publish(attempt, PROFESSOR, "First.");
                firstPublished.countDown();
                awaitQuietly(releaseFirst);
            }));
            assertThat(firstPublished.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
            Future<?> second = pool.submit(() -> service.publish(attempt, PROFESSOR, "Second."));
            awaitABlockedBackend();
            releaseFirst.countDown();

            first.get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertThatThrownBy(() -> second.get(WAIT_SECONDS, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(CodeReviewConflictException.class);
        } finally {
            releaseFirst.countDown();
            pool.shutdownNow();
        }
        assertThat(count("SELECT COUNT(*) FROM attempt_code_reviews WHERE attempt_id = ? AND state = 'PUBLISHED'",
                attempt)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM attempt_code_reviews WHERE attempt_id = ?", attempt)).isEqualTo(1);
    }

    @Test
    void commentRevisionsTableIsAppendOnlyAndRejectsDraftRevisionsWhileV58StaysSealed() {
        String draftAttempt = UUID.randomUUID().toString();
        CodeComment draftComment = service.addComment(draftAttempt, PROFESSOR,
                new CreateCommand(MAIN, 1, 1, "Draft comment.", null));

        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_code_comment_revisions (revision_id, comment_id,"
                + " revision, action, start_line, end_line, body, editor_id, created_at)"
                + " VALUES (?, ?, 1, 'EDIT', 1, 1, 'Edited.', ?, now())",
                UUID.randomUUID(), draftComment.commentId(), PROFESSOR))
                .isInstanceOf(DataAccessException.class);

        String attempt = UUID.randomUUID().toString();
        CodeComment first = service.addComment(attempt, PROFESSOR,
                new CreateCommand(MAIN, 1, 1, "Original one.", null));
        CodeComment second = service.addComment(attempt, PROFESSOR,
                new CreateCommand(MAIN, 2, 2, "Original two.", null));
        service.publish(attempt, PROFESSOR, "Done.");

        CodeComment edited = service.editPublishedComment(attempt, PROFESSOR, first.commentId(), 0,
                new EditCommand(2, 3, "Effective one.", "int x = 1;"));
        assertThat(edited.revision()).isEqualTo(1);
        assertThat(edited.editedAt()).isNotNull();

        service.retractPublishedComment(attempt, PROFESSOR, second.commentId(), 0);

        // Revisions table is append-only (no UPDATE or DELETE).
        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_code_comment_revisions SET body = 'tampered'"
                + " WHERE comment_id = ?", first.commentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM attempt_code_comment_revisions WHERE comment_id = ?",
                first.commentId())).isInstanceOf(DataAccessException.class);

        // V58 tables remain sealed and original rows are preserved for grading/regrades.
        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_code_comments SET body = 'tampered' WHERE comment_id = ?",
                first.commentId())).isInstanceOf(DataAccessException.class);
        List<CodeComment> originals = repository.findComments(first.reviewId());
        assertThat(originals).extracting(CodeComment::body).containsExactly("Original one.", "Original two.");

        // Teacher view keeps retracted comment flagged; student view omits it.
        var teacherPublished = service.view(attempt, PROFESSOR).published().get(0).comments();
        assertThat(teacherPublished).hasSize(2);
        assertThat(teacherPublished).filteredOn(c -> c.commentId().equals(first.commentId()))
                .singleElement().satisfies(c -> {
                    assertThat(c.body()).isEqualTo("Effective one.");
                    assertThat(c.revision()).isEqualTo(1);
                });
        assertThat(teacherPublished).filteredOn(c -> c.commentId().equals(second.commentId()))
                .singleElement().satisfies(c -> assertThat(c.isRetracted()).isTrue());

        var studentPublished = service.published(attempt).get(0).comments();
        assertThat(studentPublished).extracting(CodeComment::commentId).containsExactly(first.commentId());
        assertThat(studentPublished.get(0).body()).isEqualTo("Effective one.");
    }

    @Test
    void concurrentPublishedEditsWithSameExpectedRevisionYieldOneSuccessAndOneConflict() throws Exception {
        String attempt = UUID.randomUUID().toString();
        CodeComment comment = service.addComment(attempt, PROFESSOR,
                new CreateCommand(MAIN, 1, 1, "Original.", null));
        service.publish(attempt, PROFESSOR, null);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Boolean> attemptEdit = () -> {
                start.await();
                try {
                    service.editPublishedComment(attempt, PROFESSOR, comment.commentId(), 0,
                            new EditCommand(1, 2, "Updated.", null));
                    return true;
                } catch (CodeReviewConflictException conflict) {
                    return false;
                }
            };
            Future<Boolean> first = pool.submit(attemptEdit);
            Future<Boolean> second = pool.submit(attemptEdit);
            start.countDown();
            boolean r1 = first.get(WAIT_SECONDS, TimeUnit.SECONDS);
            boolean r2 = second.get(WAIT_SECONDS, TimeUnit.SECONDS);
            assertThat(r1 ^ r2).isTrue();
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT COUNT(*) FROM attempt_code_comment_revisions WHERE comment_id = ?",
                comment.commentId())).isEqualTo(1);
    }

    @Test
    void hasRevisionsIsTrueOnlyAfterAnEditOrRetraction() {
        String attempt = UUID.randomUUID().toString();
        CodeComment original = service.addComment(attempt, PROFESSOR,
                new CreateCommand(MAIN, 1, 1, "Body.", "int a = 1;"));
        service.publish(attempt, PROFESSOR, "Round 1.");
        assertThat(repository.hasRevisions(original.reviewId())).isFalse();

        service.editPublishedComment(attempt, PROFESSOR, original.commentId(), 0,
                new EditCommand(1, 1, "Edited.", "int a = 2;"));
        assertThat(repository.hasRevisions(original.reviewId())).isTrue();
    }

    @Test
    void successiveEditsFollowedByRetractionPreserveEditedAtAndOriginalsWhileStudentViewOmitsIt() {
        String attempt = UUID.randomUUID().toString();
        CodeComment original = service.addComment(attempt, PROFESSOR,
                new CreateCommand(MAIN, 1, 1, "Initial body.", "int a = 1;"));
        service.publish(attempt, PROFESSOR, "Round 1.");
        assertThat(original.revision()).isZero();

        CodeComment rev1 = service.editPublishedComment(attempt, PROFESSOR, original.commentId(), 0,
                new EditCommand(1, 2, "First edit.", "int a = 2;"));
        assertThat(rev1.revision()).isEqualTo(1);
        assertThat(rev1.editedAt()).isNotNull();
        assertThat(rev1.retractedAt()).isNull();

        CodeComment rev2 = service.editPublishedComment(attempt, PROFESSOR, original.commentId(), 1,
                new EditCommand(2, 3, "Second edit.", null));
        assertThat(rev2.revision()).isEqualTo(2);
        assertThat(rev2.body()).isEqualTo("Second edit.");
        assertThat(rev2.startLine()).isEqualTo(2);
        assertThat(rev2.endLine()).isEqualTo(3);
        assertThat(rev2.suggestion()).isNull();
        assertThat(rev2.editedAt()).isAfterOrEqualTo(rev1.editedAt());
        assertThat(rev2.retractedAt()).isNull();

        service.retractPublishedComment(attempt, PROFESSOR, original.commentId(), 2);

        // Teacher view preserves latest effective values, revision 3, edited_at from rev 2, and retracted_at.
        CodeComment teacherComment = service.view(attempt, PROFESSOR).published().get(0).comments().get(0);
        assertThat(teacherComment.revision()).isEqualTo(3);
        assertThat(teacherComment.startLine()).isEqualTo(2);
        assertThat(teacherComment.endLine()).isEqualTo(3);
        assertThat(teacherComment.body()).isEqualTo("Second edit.");
        assertThat(teacherComment.suggestion()).isNull();
        assertThat(teacherComment.editedAt())
                .isCloseTo(rev2.editedAt(), within(1, java.time.temporal.ChronoUnit.MICROS));
        assertThat(teacherComment.retractedAt()).isNotNull();
        assertThat(teacherComment.isRetracted()).isTrue();

        // Student view omits the retracted comment.
        assertThat(service.published(attempt).get(0).comments()).isEmpty();
        assertThat(service.publishedView(attempt).published().get(0).comments()).isEmpty();

        // Original repository row remains untouched for grading and regrade reproducibility.
        CodeComment storedOriginal = repository.findComments(original.reviewId()).get(0);
        assertThat(storedOriginal.startLine()).isEqualTo(1);
        assertThat(storedOriginal.endLine()).isEqualTo(1);
        assertThat(storedOriginal.body()).isEqualTo("Initial body.");
        assertThat(storedOriginal.suggestion()).isEqualTo("int a = 1;");
        assertThat(storedOriginal.revision()).isZero();
    }

    @Test
    void summariesEnforceConstraintsLogicalDeleteRetentionSubsequentRetractionAndConcurrency() {
        String attempt = "attempt-summaries-pg";
        CodeComment c1 = service.addComment(attempt, PROFESSOR, new CreateCommand(MAIN, 1, 1, "First.", null));
        service.publish(attempt, PROFESSOR, null);
        CodeComment c2 = service.addComment(attempt, "professor-2", new CreateCommand(MAIN, 2, 2, "Second.", null));
        service.publish(attempt, "professor-2", null);
        CodeComment c3 = service.addComment(attempt, PROFESSOR, new CreateCommand(MAIN, 3, 3, "Third.", null));
        service.publish(attempt, PROFESSOR, null);

        // Deletion-pair CHECK, title varchar(120), body length 1..5000, and version >= 1 CHECK.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO attempt_code_review_summaries
                    (summary_id, attempt_id, author_id, title, body, version, created_at, updated_at, deleted_at)
                VALUES (?, ?, ?, 'Bad', 'Body', 1, now(), now(), now())
                """, UUID.randomUUID(), attempt, PROFESSOR)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO attempt_code_review_summaries
                    (summary_id, attempt_id, author_id, title, body, version, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'Body', 1, now(), now())
                """, UUID.randomUUID(), attempt, PROFESSOR, "t".repeat(121))).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO attempt_code_review_summaries
                    (summary_id, attempt_id, author_id, title, body, version, created_at, updated_at)
                VALUES (?, ?, ?, 'Title', '', 1, now(), now())
                """, UUID.randomUUID(), attempt, PROFESSOR)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO attempt_code_review_summaries
                    (summary_id, attempt_id, author_id, title, body, version, created_at, updated_at)
                VALUES (?, ?, ?, 'Title', ?, 1, now(), now())
                """, UUID.randomUUID(), attempt, PROFESSOR, "b".repeat(5001))).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO attempt_code_review_summaries
                    (summary_id, attempt_id, author_id, title, body, version, created_at, updated_at)
                VALUES (?, ?, ?, 'Title', 'Body', 0, now(), now())
                """, UUID.randomUUID(), attempt, PROFESSOR)).isInstanceOf(DataAccessException.class);

        CodeReviewSummary created = service.createSummary(attempt, PROFESSOR,
                new SummaryCommand("Grouped", "Both comments.", List.of(c2.commentId(), c1.commentId())));
        assertThat(created.version()).isEqualTo(1);
        assertThat(created.commentIds()).containsExactly(c2.commentId(), c1.commentId());

        // Link constraints: position >= 0, PK(summary_id, comment_id), UNIQUE(summary_id, position), both FKs.
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO attempt_code_review_summary_comments (summary_id, comment_id, position) VALUES (?, ?, -1)",
                created.summaryId(), c3.commentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO attempt_code_review_summary_comments (summary_id, comment_id, position) VALUES (?, ?, 2)",
                created.summaryId(), c1.commentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO attempt_code_review_summary_comments (summary_id, comment_id, position) VALUES (?, ?, 0)",
                created.summaryId(), c3.commentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO attempt_code_review_summary_comments (summary_id, comment_id, position) VALUES (?, ?, 0)",
                UUID.randomUUID(), c1.commentId())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO attempt_code_review_summary_comments (summary_id, comment_id, position) VALUES (?, ?, 2)",
                created.summaryId(), UUID.randomUUID())).isInstanceOf(DataAccessException.class);

        // Live update replaces and reorders links, bumps version, and persists new text/order.
        CodeReviewSummary updated = service.updateSummary(attempt, PROFESSOR, created.summaryId(), 1,
                new SummaryCommand("Regrouped", "Reordered and replaced.",
                        List.of(c1.commentId(), c3.commentId(), c2.commentId())));
        assertThat(updated.version()).isEqualTo(2);
        assertThat(updated.title()).isEqualTo("Regrouped");
        assertThat(updated.body()).isEqualTo("Reordered and replaced.");
        assertThat(updated.commentIds()).containsExactly(c1.commentId(), c3.commentId(), c2.commentId());
        CodeReviewSummary reloaded = service.view(attempt, PROFESSOR).summaries().get(0);
        assertThat(reloaded.version()).isEqualTo(2);
        assertThat(reloaded.title()).isEqualTo("Regrouped");
        assertThat(reloaded.body()).isEqualTo("Reordered and replaced.");
        assertThat(reloaded.commentIds()).containsExactly(c1.commentId(), c3.commentId(), c2.commentId());

        service.retractPublishedComment(attempt, PROFESSOR, c1.commentId(), 0);

        var teacherView = service.view(attempt, PROFESSOR);
        assertThat(teacherView.summaries()).hasSize(1);
        assertThat(teacherView.summaries().get(0).commentIds())
                .containsExactly(c1.commentId(), c3.commentId(), c2.commentId());

        var studentView = service.publishedView(attempt);
        assertThat(studentView.summaries()).hasSize(1);
        assertThat(studentView.summaries().get(0).commentIds()).containsExactly(c3.commentId(), c2.commentId());

        service.retractPublishedComment(attempt, "professor-2", c2.commentId(), 0);
        service.retractPublishedComment(attempt, PROFESSOR, c3.commentId(), 0);
        assertThat(service.publishedView(attempt).summaries()).hasSize(1);
        assertThat(service.publishedView(attempt).summaries().get(0).commentIds()).isEmpty();
        assertThat(service.publishedSummaries(attempt)).hasSize(1);
        assertThat(service.publishedSummaries(attempt).get(0).commentIds()).isEmpty();

        service.deleteSummary(attempt, PROFESSOR, created.summaryId(), 2);
        assertThat(service.view(attempt, PROFESSOR).summaries()).isEmpty();
        assertThat(service.publishedView(attempt).summaries()).isEmpty();
        assertThat(count("SELECT count(*) FROM attempt_code_review_summaries"
                + " WHERE summary_id = ? AND deleted_at IS NOT NULL AND deleted_by = ?",
                created.summaryId(), PROFESSOR)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM attempt_code_review_summary_comments WHERE summary_id = ?",
                created.summaryId())).isEqualTo(3);
        assertThatThrownBy(() -> service.updateSummary(attempt, PROFESSOR, created.summaryId(), 3,
                new SummaryCommand("After delete", "Body.", List.of(c1.commentId()))))
                .isInstanceOf(CodeReviewSummaryNotFoundException.class);
        assertThatThrownBy(() -> service.deleteSummary(attempt, PROFESSOR, created.summaryId(), 3))
                .isInstanceOf(CodeReviewSummaryNotFoundException.class);
    }

    @Test
    void concurrentSummaryUpdatesResolveWithOneSuccessAndOneConflict() throws Exception {
        String attempt = "attempt-summary-race";
        CodeComment c1 = service.addComment(attempt, PROFESSOR, new CreateCommand(MAIN, 1, 1, "First.", null));
        service.publish(attempt, PROFESSOR, null);
        CodeReviewSummary created = service.createSummary(attempt, PROFESSOR,
                new SummaryCommand("Initial", "Initial body.", List.of(c1.commentId())));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> attemptUpdate = () -> {
            ready.countDown();
            start.await();
            try {
                service.updateSummary(attempt, PROFESSOR, created.summaryId(), 1,
                        new SummaryCommand("Updated", "Race body.", List.of(c1.commentId())));
                return true;
            } catch (CodeReviewConflictException conflict) {
                return false;
            }
        };
        try {
            Future<Boolean> f1 = pool.submit(attemptUpdate);
            Future<Boolean> f2 = pool.submit(attemptUpdate);
            ready.await(WAIT_SECONDS, TimeUnit.SECONDS);
            start.countDown();
            List<Boolean> outcomes = List.of(f1.get(WAIT_SECONDS, TimeUnit.SECONDS),
                    f2.get(WAIT_SECONDS, TimeUnit.SECONDS));
            assertThat(outcomes).containsExactlyInAnyOrder(true, false);
            assertThat(service.view(attempt, PROFESSOR).summaries().get(0).version()).isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    private void awaitABlockedBackend() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (count("SELECT COUNT(*) FROM pg_stat_activity WHERE datname = current_database()"
                + " AND wait_event_type = 'Lock'") == 0) {
            assertThat(System.nanoTime()).as("the second publication never waited").isLessThan(deadline);
            TimeUnit.MILLISECONDS.sleep(POLL_MILLIS);
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private Callable<CodeComment> racingComment(String attempt, CountDownLatch start) {
        return () -> {
            start.await();
            return service.addComment(attempt, PROFESSOR, new CreateCommand(MAIN, 1, 1, "Racing comment.", null));
        };
    }

    private UUID openDraft(String attempt) {
        CodeComment first = service.addComment(attempt, PROFESSOR, new CreateCommand(MAIN, 1, 1, "Seed.", null));
        return first.reviewId();
    }

    private void insertRaw(UUID review, int start, int end) {
        jdbc.update("INSERT INTO attempt_code_comments (comment_id, review_id, path, start_line, end_line, body,"
                + " created_at, updated_at) VALUES (?, ?, ?, ?, ?, 'Raw.', now(), now())",
                UUID.randomUUID(), review, MAIN, start, end);
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Config {

        @Bean
        DataSource dataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        AttemptCodeReviewRepository repository(JdbcTemplate template) {
            return new AttemptCodeReviewRepository(template);
        }

        @Bean
        AttemptSubmissionQueryService submissions() {
            return mock(AttemptSubmissionQueryService.class);
        }

        @Bean
        AttemptCodeReviewService service(AttemptCodeReviewRepository repository,
                AttemptSubmissionQueryService submissions) {
            return new AttemptCodeReviewService(repository, submissions, Clock.systemUTC());
        }
    }
}
