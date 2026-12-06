package ar.edu.utn.frc.tup.p4.platform.config;

import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Enables background jobs separately from outbox publication. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class SchedulingConfig {
    /** Preserves Boot's settings for unqualified jobs.
     * @param builder Boot-configured scheduler builder
     * @return scheduler for jobs without an explicit qualifier
     */
    @Bean
    public ThreadPoolTaskScheduler taskScheduler(ThreadPoolTaskSchedulerBuilder builder) {
        return builder.build();
    }
}
