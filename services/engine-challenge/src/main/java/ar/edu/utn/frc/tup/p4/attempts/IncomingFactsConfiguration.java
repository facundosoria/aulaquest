package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.attempts.integration.GatewayPracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.GatewayTheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResolutionDuration;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResultPropagationRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Wires incoming fact services and adapters for
 * isolated slices or selected-runtime assembly. */
@Configuration(proxyBeanMethods = false)
@Import({AttemptFactTransitions.class, AttemptGradeRectification.class, AttemptResolutionDuration.class,
        AttemptResultPropagationRecorder.class,
        ChallengeEventEnvelopes.class, EventOrganizationGuard.class,
        GatewayPracticalAttemptFactReader.class, GatewayTheoreticalAttemptFactReader.class,
        PracticalAttemptRecovery.class, TheoreticalAttemptRecovery.class})
public class IncomingFactsConfiguration {
    /** Keeps the remote recovery sweeps off the pool shared by JWKS refresh,
     * expiration and openings. One thread per sweep: practical and theoretical
     * may run concurrently, and neither overlaps itself.
     * @return dedicated scheduler for the attempt recovery workers
     */
    @Bean
    public ThreadPoolTaskScheduler attemptRecoveryTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("attempt-recovery-");
        return scheduler;
    }
}
