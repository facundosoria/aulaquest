package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Transaction helper for the work that must run after a remote check. */
@Configuration
public class TransactionConfig {

    /**
     * Creates the template used to keep database writes out of remote calls.
     *
     * @param transactionManager platform transaction manager
     * @return template bound to the platform manager
     */
    @Bean
    public TransactionTemplate transactionTemplate(PlatformTransactionManager transactionManager) {
        return new TransactionTemplate(transactionManager);
    }
}
