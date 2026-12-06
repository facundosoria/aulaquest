package ar.edu.utn.frc.tup.p4.bootstrap;

import ar.edu.utn.frc.tup.p4.attempts.events.AccountingRejectionListener;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.worker.AttemptExpirationWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.AutoEvaluationTimeoutWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalAttemptRecoveryWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.TheoreticalAttemptRecoveryWorker;
import ar.edu.utn.frc.tup.p4.challenges.worker.ChallengeOpeningWorker;
import ar.edu.utn.frc.tup.p4.challenges.worker.ChallengeCopyRecoveryWorker;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Explicit listener and worker ownership for the engine. */
@Configuration(proxyBeanMethods = false)
@Import({ChallengeEventListener.class, AccountingRejectionListener.class, AttemptExpirationWorker.class,
        AutoEvaluationTimeoutWorker.class,
        PracticalAttemptRecoveryWorker.class, PracticalProvisioningWorker.class, TheoreticalAttemptRecoveryWorker.class,
        ChallengeOpeningWorker.class, ChallengeCopyRecoveryWorker.class})
public class EngineBackground {
}
