package ar.edu.utn.frc.tup.p4.workspace.support;

import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningJob;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningMetrics;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningWaiter;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningJob;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ProvisioningRetryLimiter;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import org.mockito.Mockito;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.time.Clock;

/**
 * Wires the real challenge provisioning machinery into a slice test with a
 * same-thread executor: the background job runs inside {@code submit}, so a
 * test that creates a challenge finds it READY right after the call, with the
 * Git provider seams mocked by the test itself.
 */
@TestConfiguration
@Import({ChallengeProvisioningJob.class, ChallengeProvisioningProperties.class, ChallengeProvisioningService.class,
        ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer.class,
        ar.edu.utn.frc.tup.p4.workspace.provisioning.PoolBaseContentCopier.class,
        ar.edu.utn.frc.tup.p4.services.LlmGradingVersionService.class,
        ar.edu.utn.frc.tup.p4.services.GradingPlanActivation.class,
        ar.edu.utn.frc.tup.p4.services.GradingPlanPromptApprovals.class,
        ar.edu.utn.frc.tup.p4.services.LlmGradingPromptReviewService.class,
        ar.edu.utn.frc.tup.p4.services.LlmGradingPromptApprovalService.class,
        ChallengeProvisioningGuard.class, ProvisioningRetryLimiter.class, TemplateSnapshotService.class,
        ProvisioningTimings.class, AttemptProvisioningJob.class, AttemptProvisioningProperties.class,
        AttemptProvisioningWaiter.class, AttemptProvisioningMetrics.class,
        ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotProperties.class})
public class InlineProvisioningConfiguration {

    /**
     * Provides the time source.
     * @return the system UTC clock
     */
    @Bean
    Clock inlineProvisioningClock() {
        return Clock.systemUTC();
    }

    /**
     * Provides a template ledger that records nothing: the slice tests of provisioning never inspect the ledger, and
     * an unstubbed mock answers the baseline request with an empty result.
     * @return the template write coordinator double
     */
    @Bean
    TemplateWriteCoordinator inlineTemplateWriteCoordinator() {
        return Mockito.mock(TemplateWriteCoordinator.class);
    }

    /**
     * Provides the dispatcher that runs the job on the calling thread.
     * @param job the provisioning job
     * @return the dispatcher
     */
    @Bean
    ChallengeProvisioningDispatcher inlineChallengeProvisioningDispatcher(ChallengeProvisioningJob job) {
        return new ChallengeProvisioningDispatcher(job, Runnable::run) {
            @Override
            public void submitAfterCommit(String challengeId) {
                // The slice test never commits its transaction, so the after-commit hook would not fire.
                submit(challengeId);
            }
        };
    }

    /**
     * Provides the attempt dispatcher that runs the job on the calling thread.
     * @param job the provisioning job
     * @return the dispatcher
     */
    @Bean
    AttemptProvisioningDispatcher inlineAttemptProvisioningDispatcher(AttemptProvisioningJob job) {
        return new AttemptProvisioningDispatcher(job, Runnable::run) {
            @Override
            public void submitAfterCommit(String attemptId) {
                submit(attemptId);
            }
        };
    }
}
