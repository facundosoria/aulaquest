package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.AttemptRegradeService;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeInputs;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeRunner;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.instructortests.TemplateInstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceSolutionSnapshotProvider;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CSharpRegradeTest {

    @Test
    @SuppressWarnings("unchecked")
    void teacherRegradeReachesSandboxWithoutJavaFilteringAndKeepsGitReferences() {
        String sourceSha = "c".repeat(40);
        String testsSha = "d".repeat(40);
        var challenge = PracticalChallengeEntity.builder().id("challenge")
                .repositoryUrl("https://github.com/Acme/tests").testsVersionCommitSha(testsSha).build();
        var attempt = AttemptEntity.builder().id("attempt").studentId("student")
                .courseCohortId("cohort").practicalChallenge(challenge).build();
        attempt.recordSubmission(sourceSha);
        var workspace = mock(WorkspaceService.class);
        var files = mock(WorkspaceSolutionSnapshotProvider.class);
        var rubrics = mock(EvaluationRubricService.class);
        var profile = EvaluationProfile.builder().language(ProgrammingLanguage.CSHARP).build();
        var inputs = new RegradeInputs(files, new TemplateInstructorTestFilesProvider(workspace), rubrics,
                mock(EngineCorrectionJpaRepository.class), mock(AttemptTemplateBindingService.class),
                mock(BugFixGrading.class));
        when(files.findFiles("attempt")).thenReturn(Optional.of(List.of(SourceFile.builder()
                .path("src/Exercise/Solution.cs").content("return left - right;\n").build())));
        when(rubrics.pinnedProfileReadOnly(attempt)).thenReturn(Optional.of(profile));
        assertThatThrownBy(() -> inputs.tests(attempt, profile)).isInstanceOf(RegradeUnavailableException.class);
        var regrades = mock(AttemptRegradeRepository.class);
        var snapshots = mock(RegradeSnapshotStore.class);
        var sandbox = mock(SandboxExecutionClient.class);
        when(snapshots.publish(eq(attempt), any(), any()))
                .thenReturn(new RegradeSnapshot("Acme/copies", "e".repeat(40)));
        when(regrades.recordSnapshot(any(), any())).thenReturn(true);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec").build());
        var runner = new SandboxRegradeRunner(snapshots, regrades, sandbox, new SandboxClientProperties(), registry(),
                ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch.disabled(),
                unpinned -> java.util.Optional.empty());
        ObjectProvider<RegradeRunner> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(runner);
        var reviews = mock(AttemptCodeReviewRepository.class);
        var attempts = mock(AttemptJpaRepository.class);
        UUID reviewId = UUID.randomUUID();
        Instant now = Instant.now();
        when(attempts.findById("attempt")).thenReturn(Optional.of(attempt));
        when(reviews.findInAttempt("attempt", reviewId)).thenReturn(Optional.of(new CodeReview(reviewId,
                "attempt", sourceSha, "teacher", CodeReview.State.PUBLISHED, null, now, now, now)));
        when(reviews.findComments(reviewId)).thenReturn(List.of(new CodeComment(UUID.randomUUID(), reviewId,
                "src/Exercise/Solution.cs", 1, 1, "Fix addition", "return left + right;", now, now)));
        when(regrades.find(eq("attempt"), any())).thenReturn(Optional.of(new AttemptRegrade(UUID.randomUUID(),
                "attempt", reviewId, null, sourceSha, List.of(), null, RegradeStatus.PENDING, null, null,
                List.of(), null, "teacher", now, null)));
        var service = new AttemptRegradeService(regrades, reviews, attempts, inputs, provider, Clock.systemUTC(), 30);
        assertThat(service.request("attempt", "teacher", reviewId).status()).isEqualTo(RegradeStatus.PENDING);
        var sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue().getProfileId()).isEqualTo("dotnet-test-contract");
        assertThat(sent.getValue().getSourceRepo()).isEqualTo("Acme/copies");
        assertThat(sent.getValue().getSourceSha()).isEqualTo("e".repeat(40));
        assertThat(sent.getValue().getTestsRepo()).isEqualTo("Acme/tests");
        assertThat(sent.getValue().getTestsSha()).isEqualTo(testsSha);
        assertThat(sent.getValue().getIdempotencyKey()).isEqualTo(sent.getValue().getAttemptId());
        assertThat(attempt.getSubmittedSha()).isEqualTo(sourceSha);
        verifyNoInteractions(workspace);
    }

    private static ToolchainRegistry registry() {
        var environment = new MockEnvironment().withProperty("app.toolchain.csharp.enabled", "true")
                .withProperty("app.toolchain.csharp.sandbox-profile-id", "dotnet-test-contract")
                .withProperty("app.toolchain.csharp.base-template-repository", "https://github.com/Acme/template")
                .withProperty("app.toolchain.csharp.base-template-commit-sha", "a".repeat(40));
        return new ToolchainRegistry(List.of(new JavaToolchainModule(), new CSharpToolchainModule()),
                ToolchainProperties.from(environment));
    }
}
