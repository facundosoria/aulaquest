package ar.edu.utn.frc.tup.p4.configs;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Lets one replica at a time run each scheduled task. The lock lives in
 * administration.shedlock (V169) and uses the database clock, so replicas
 * with skewed clocks agree on when a lock expires. Switch it off with
 * app.scheduling.lock.enabled=false (the unit and H2 tests do).
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
@ConditionalOnProperty(name = "app.scheduling.lock.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulerLockConfig {

    /** Table that holds the lock rows, schema included. */
    static final String LOCK_TABLE = "administration.shedlock";

    /**
     * Builds the JDBC lock provider over the main datasource.
     *
     * @param dataSource datasource shared with the rest of the service
     * @return the provider ShedLock uses to take and release locks
     */
    @Bean
    public LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .withTableName(LOCK_TABLE)
                .usingDbTime()
                .build());
    }
}
