package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptAnnulmentController;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptDeliveryRejectionController;
import ar.edu.utn.frc.tup.p4.attempts.controller.AiEvaluationController;
import ar.edu.utn.frc.tup.p4.attempts.controller.CorrectionCallbackController;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptReversalController;
import ar.edu.utn.frc.tup.p4.attempts.controller.ManualGradingController;
import ar.edu.utn.frc.tup.p4.attempts.events.AccountingLifeLedgerHandler;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptReversalEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingLifeHoldReleaseRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingRejectionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAiWaitProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AutoEvaluationTimeoutSweep;
import ar.edu.utn.frc.tup.p4.attempts.service.SilentAiWaitExpiration;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExperienceBreakdownStore;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingReversalRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingLifeDepletionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.RectificationPublication;
import ar.edu.utn.frc.tup.p4.attempts.service.RectificationBacklogMetrics;
import ar.edu.utn.frc.tup.p4.attempts.service.ProvisioningResumeMetrics;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAiEvaluationService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardFinalizer;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAnnulment;
import ar.edu.utn.frc.tup.p4.attempts.service.LegacyDailyStreakClaims;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakScopeLock;
import ar.edu.utn.frc.tup.p4.attempts.service.StreakService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptDeliveryRejection;
import ar.edu.utn.frc.tup.p4.attempts.service.DeferredCorrectionRetention;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationSweep;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptTimeoutTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReversal;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardEligibility;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOutcomeCalculator;
import ar.edu.utn.frc.tup.p4.attempts.service.FrozenRetryPenalty;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReevaluationPreviewService;
import ar.edu.utn.frc.tup.p4.attempts.service.ManualGradingService;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotReader;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalCorrectionReconciler;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.persistence.ProgressScopeLock;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Wires completion and exceptional closure.
 * Used by isolated slices and the selected runtime.
 */
@Configuration(proxyBeanMethods = false)
@Import({AttemptAnnulmentController.class, AttemptDeliveryRejectionController.class,
        AiEvaluationController.class, AttemptReversalController.class,
        CorrectionCallbackController.class, ManualGradingController.class,
        AttemptClosureEventAssembler.class, AttemptReversalEventAssembler.class,
        AttemptRewardRules.class, AttemptRewardEligibility.class, RewardSnapshotReader.class,
        AttemptAiEvaluationService.class, AttemptRewardFinalizer.class,
        LegacyDailyStreakClaims.class, StreakScopeLock.class, StreakService.class,
        AttemptAnnulment.class, AttemptCompletionService.class, DeferredCorrectionRetention.class,
        AttemptDeliveryRejection.class,
        AttemptReversal.class, ManualGradingService.class, AttemptExceptionalClosure.class,
        AccountingRejectionRecorder.class, AccountingReversalRecorder.class,
        AccountingSettlementRecorder.class, AccountingLifeDepletionRecorder.class, AccountingLifeLedgerHandler.class,
        AccountingLifeHoldReleaseRecorder.class, RectificationPublication.class, RectificationBacklogMetrics.class,
        ProvisioningResumeMetrics.class,
        AttemptExpirationSweep.class, AttemptClosureOutbox.class, ProgressProjectionService.class, ProgressScopeLock.class,
        AttemptTimeoutTransitions.class, AttemptExpirationProperties.class, AttemptAiWaitProperties.class,
        SilentAiWaitExpiration.class, AutoEvaluationTimeoutSweep.class, TheoreticalCorrectionReconciler.class,
        AttemptOutcomeCalculator.class,
        FrozenRetryPenalty.class,
        AttemptExperienceBreakdownStore.class,
        AttemptReevaluationPreviewService.class})
public class AttemptClosureConfiguration {
}
