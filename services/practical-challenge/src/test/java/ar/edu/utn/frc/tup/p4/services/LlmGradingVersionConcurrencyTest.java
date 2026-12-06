package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false",
        "spring.datasource.name=llm-rubric-concurrency"})
@Import({LlmGradingVersionService.class, LlmGradingPromptReviewService.class, LlmGradingPromptApprovalService.class,
        GradingPlanActivation.class, GradingPlanPromptApprovals.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LlmGradingVersionConcurrencyTest {

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort memberships;

    @Autowired
    private LlmGradingVersionService service;
    @Autowired
    private LlmGradingPromptReviewService reviews;
    @Autowired
    private PracticalChallengeJpaRepository challenges;
    @Autowired
    private EntityManager em;
    @Autowired
    private PlatformTransactionManager manager;

    @Test
    void concurrentEditsAllocateDistinctSequentialVersionsUnderTheChallengeLock() throws Exception {
        String challengeId = fixture();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                await(start);
                return service.select(challengeId, "teacher", DefaultGradingRubric.create());
            });
            var second = workers.submit(() -> {
                await(start);
                return service.select(challengeId, "teacher", custom());
            });
            start.countDown();
            var left = first.get(15, TimeUnit.SECONDS);
            var right = second.get(15, TimeUnit.SECONDS);

            assertThat(List.of(left.version(), right.version())).containsExactlyInAnyOrder(1, 2);
            assertThat(left.versionId()).isNotEqualTo(right.versionId());
            assertThat(service.find(left.versionId())).isEqualTo(left);
            assertThat(service.find(right.versionId())).isEqualTo(right);
        }
    }

    @Test
    void committedStartRetainsItsVersionWhileTeacherEditWaitsForTheSameLock() throws Exception {
        String challengeId = fixture();
        var original = service.select(challengeId, "teacher", DefaultGradingRubric.create());
        approve(challengeId);
        service.selectEvaluator(challengeId, "teacher", ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        var inserted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var editStarted = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var start = workers.submit(() -> new TransactionTemplate(manager).execute(status -> {
                var challenge = challenges.findById(challengeId).orElseThrow();
                var attempt = service.persistNewAttempt(AttemptEntity.builder().id(id()).practicalChallenge(challenge)
                        .creationDatetime(Instant.now()).provisioningStatus(ProvisioningStatus.PROVISIONING).build());
                inserted.countDown();
                await(release);
                return attempt.getId();
            }));
            try {
                await(inserted);
                var edit = workers.submit(() -> {
                    editStarted.countDown();
                    return service.select(challengeId, "teacher", custom());
                });
                await(editStarted);
                assertThat(edit.isDone()).isFalse();
                release.countDown();
                String attemptId = start.get(15, TimeUnit.SECONDS);
                var edited = edit.get(15, TimeUnit.SECONDS);

                assertThat(edited.version()).isEqualTo(2);
                assertThat(service.forAttempt(attemptId)).contains(original);
            } finally {
                release.countDown();
            }
        }
    }

    private void approve(String challengeId) {
        var preview = service.prompt(challengeId, "teacher").orElseThrow();
        service.approvePrompt(challengeId, "teacher", new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(
                preview.rubricVersionId(), preview.previewSha256()));
    }

    @Test
    void concurrentAcknowledgementsRetainTheSameFirstApproval() throws Exception {
        String challengeId = fixture();
        service.select(challengeId, "teacher", DefaultGradingRubric.create());
        var preview = service.prompt(challengeId, "teacher").orElseThrow();
        var request = new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(
                preview.rubricVersionId(), preview.previewSha256());
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var left = workers.submit(() -> {
                await(start);
                return service.approvePrompt(challengeId, "teacher", request);
            });
            var right = workers.submit(() -> {
                await(start);
                return reviews.approve(challengeId, "teacher", request);
            });
            start.countDown();
            assertThat(left.get(15, TimeUnit.SECONDS)).isEqualTo(right.get(15, TimeUnit.SECONDS));
        }
    }

    @Test
    void approvalWaitingBehindAnEditCannotApproveTheSupersededVersion() throws Exception {
        String challengeId = fixture();
        service.select(challengeId, "teacher", DefaultGradingRubric.create());
        var preview = service.prompt(challengeId, "teacher").orElseThrow();
        var edited = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var edit = workers.submit(() -> new TransactionTemplate(manager).execute(status -> {
                var version = service.select(challengeId, "teacher", custom());
                edited.countDown();
                await(release);
                return version;
            }));
            await(edited);
            var approval = workers.submit(() -> service.approvePrompt(challengeId, "teacher",
                    new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(preview.rubricVersionId(), preview.previewSha256())));
            try {
                release.countDown();
                edit.get(15, TimeUnit.SECONDS);
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> approval.get(15, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
                assertThat(service.prompt(challengeId, "teacher").orElseThrow().approvalStatus()).isEqualTo("PENDING");
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void anExactApprovalGateMustJoinTheCallersTransaction() {
        String challengeId = fixture();
        var version = service.select(challengeId, "teacher", DefaultGradingRubric.create());
        approve(challengeId);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reviews.requireApproved(challengeId, version.versionId()))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        var guarded = new TransactionTemplate(manager)
                .execute(status -> reviews.requireApproved(challengeId, version.versionId()).versionId());
        assertThat(guarded).isEqualTo(version.versionId());
    }

    private String fixture() {
        return new TransactionTemplate(manager).execute(status -> {
            String typeId = "java-algorithms-auto-tests-v1";
            var type = em.find(ChallengeTypeEntity.class, typeId);
            if (type == null) {
                var language = LanguageEntity.builder().id(id()).name("JAVA").build();
                em.persist(language);
                var profile = ProfileEntity.builder().id(id()).name("technical").language(language).version(1).active(true).build();
                em.persist(profile);
                type = ChallengeTypeEntity.builder().id(typeId).profile(profile).active(true).version(1)
                        .modificationDatetime(Instant.now()).build();
                em.persist(type);
            }
            return challenges.saveAndFlush(PracticalChallengeEntity.builder().id(id()).challengeType(type)
                    .statement("Implement addition.").repositoryUrl("local://template").userCreatorId("teacher")
                    .creationDatetime(Instant.now()).version(1).build()).getId();
        });
    }

    @Test
    void preloadedChallengeCannotBypassApprovalAfterAnotherTransactionEditsTheRubric() throws Exception {
        String challengeId = fixture();
        service.select(challengeId, "teacher", DefaultGradingRubric.create());
        approve(challengeId);
        service.selectEvaluator(challengeId, "teacher", ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        var loaded = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var worker = Executors.newSingleThreadExecutor()) {
            var insertion = worker.submit(() -> new TransactionTemplate(manager).execute(status -> {
                var staleChallenge = challenges.findById(challengeId).orElseThrow();
                loaded.countDown();
                await(release);
                return service.persistNewAttempt(AttemptEntity.builder().id(id()).practicalChallenge(staleChallenge)
                        .creationDatetime(Instant.now()).provisioningStatus(ProvisioningStatus.PROVISIONING).build());
            }));
            try {
                await(loaded);
                service.select(challengeId, "teacher", custom());
                release.countDown();
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> insertion.get(15, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
            } finally {
                release.countDown();
            }
        }
    }

    private static GradingRubric custom() {
        return new GradingRubric(List.of(new GradingRubric.Criterion("design", "Design", "Maintainability.",
                new BigDecimal("100"))), List.of());
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while coordinating grading test transactions", interrupted);
        }
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
