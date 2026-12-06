package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalProvisioningContinuation;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalProvisioningSweep;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalProvisioningTransactions;
import ar.edu.utn.frc.tup.p4.progress.persistence.ProgressScopeLock;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Explicit composition for persisted asynchronous practical openings. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AsyncProvisioningProperties.class)
@Import({PracticalProvisioningTransactions.class, PracticalProvisioningContinuation.class,
        PracticalProvisioningSweep.class, AttemptExceptionalClosure.class, ProgressProjectionService.class,
        ProgressScopeLock.class})
public class PracticalProvisioningConfiguration {
    /** Isolates provisioning HTTP reads from expiration, correction and publication.
     * @return scheduler that also drains pending work after a feature rollback
     */
    @Bean
    public ThreadPoolTaskScheduler practicalProvisioningTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("practical-provisioning-");
        return scheduler;
    }
}
