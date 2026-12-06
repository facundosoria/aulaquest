package ar.edu.utn.frc.tup.p4.vpcr.repositories;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Proves the VPCR single-draft and one-submission races against Flyway-migrated PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.jpa.show-sql=false",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class VpcrAuthoringSubmissionConcurrencyPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("vpcr_concurrency").withUsername("vpcr").withPassword("vpcr")
            .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                .withMemory(8L * 1024 * 1024 * 1024)
                .withMemorySwap(10L * 1024 * 1024 * 1024)
                .withNanoCPUs(2_000_000_000L));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private ReviewChallengeJpaRepository challenges;

    @Autowired
    private ReviewContentVersionJpaRepository versions;

    @Autowired
    private ReviewSubmissionJpaRepository submissions;

    @Autowired
    private ReviewCommentJpaRepository comments;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private EntityManager entityManager;

    @Test
    void concurrentDraftVersionsForOneContentLeaveASingleDraft() throws Exception {
        UUID contentId = new TransactionTemplate(transactions).execute(status ->
                challenges.saveAndFlush(ReviewChallengeEntity.builder()
                        .challengeId("concurrent-authoring-" + UUID.randomUUID())
                        .title("Review").description("Statement").diff("[]")
                        .status("DRAFT").versionNumber(1).build()).getId());
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger committed = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> raceDraft(transaction, start, contentId, 1,
                    committed, conflicts));
            var second = executor.submit(() -> raceDraft(transaction, start, contentId, 2,
                    committed, conflicts));
            start.countDown();
            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(committed.get())
                .as("uq_vpcr_one_draft admits exactly one concurrent draft")
                .isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
        assertThat(entityManager.createQuery("select count(v) from ReviewContentVersionEntity v"
                + " where v.content.id = :contentId and v.status = 'DRAFT'", Long.class)
                .setParameter("contentId", contentId).getSingleResult()).isEqualTo(1);
    }

    @Test
    void concurrentSubmissionsForOneAttemptLeaveASingleRow() throws Exception {
        String attemptId = UUID.randomUUID().toString();
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger committed = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> raceSubmission(transaction, start, attemptId,
                    committed, conflicts));
            var second = executor.submit(() -> raceSubmission(transaction, start, attemptId,
                    committed, conflicts));
            start.countDown();
            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(committed.get())
                .as("the unique attempt_id admits exactly one concurrent submission")
                .isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
        assertThat(entityManager.createQuery("select count(s) from ReviewSubmissionEntity s"
                + " where s.attemptId = :attemptId", Long.class)
                .setParameter("attemptId", attemptId).getSingleResult()).isEqualTo(1);
    }

    private void raceDraft(TransactionTemplate transaction, CountDownLatch start, UUID contentId,
            int versionNumber, AtomicInteger committed, AtomicInteger conflicts) {
        try {
            start.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("authoring race was interrupted", exception);
        }
        try {
            transaction.executeWithoutResult(status -> {
                ReviewChallengeEntity content = challenges.findById(contentId).orElseThrow();
                versions.saveAndFlush(ReviewContentVersionEntity.builder()
                        .content(content).versionNumber(versionNumber).status("DRAFT")
                        .title("Review").statement("Statement").language("JAVA")
                        .prNumber(versionNumber).prTitle("PR")
                        .prDescription("Description").prAuthor("Author").prState("OPEN")
                        .prHeadBranch("feature").prBaseBranch("main").diff("[]")
                        .build());
                committed.incrementAndGet();
            });
        } catch (DataIntegrityViolationException exception) {
            conflicts.incrementAndGet();
        }
    }

    private void raceSubmission(TransactionTemplate transaction, CountDownLatch start,
            String attemptId, AtomicInteger committed, AtomicInteger conflicts) {
        try {
            start.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("submission race was interrupted", exception);
        }
        try {
            transaction.executeWithoutResult(status -> {
                ReviewSubmissionEntity submission = submissions.saveAndFlush(ReviewSubmissionEntity
                        .builder().attemptId(attemptId).decision("APPROVE").status("SUBMITTED")
                        .contentHash("a".repeat(64)).submittedAt(Instant.now()).build());
                comments.saveAll(List.of(ReviewCommentEntity.builder()
                        .reviewSubmission(submission).position(0).targetType("FILE")
                        .filePath("src/Main.java").startLine(1).endLine(1).side("NEW")
                        .severity("MAJOR").body("Fix this").build()));
                committed.incrementAndGet();
            });
        } catch (DataIntegrityViolationException exception) {
            conflicts.incrementAndGet();
        }
    }
}
