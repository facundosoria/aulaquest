package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.services.OutboxRelayClusterLock;
import ar.edu.utn.frc.tup.p4.services.impl.PostgresAdvisoryOutboxRelayLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.jdbc.support.MetaDataAccessException;

import javax.sql.DataSource;
import java.sql.DatabaseMetaData;

/**
 * Kafka-only choice of the outbox relay lock (Task #14249, design KD5). The
 * database product is read once at startup: PostgreSQL gets the advisory lock,
 * any other database (H2 in tests and dev) gets the pass-through. A database
 * that cannot be read at startup also gets the pass-through, so startup never
 * fails because of the lock.
 */
@Configuration
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
public class OutboxRelayLockConfig {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(OutboxRelayLockConfig.class);

    /**
     * Product name PostgreSQL reports through JDBC metadata.
     */
    private static final String POSTGRESQL = "PostgreSQL";

    /**
     * Builds the relay lock for the application's database.
     *
     * @param dataSource the application data source
     * @return the advisory lock on PostgreSQL, else the pass-through
     */
    @Bean
    public OutboxRelayClusterLock outboxRelayClusterLock(DataSource dataSource) {
        String product;
        try {
            product = JdbcUtils.extractDatabaseMetaData(dataSource, DatabaseMetaData::getDatabaseProductName);
        } catch (MetaDataAccessException ex) {
            LOGGER.warn("Could not read the database product; the outbox relay is exclusive within this "
                    + "instance only: {}", ex.getMessage());
            return OutboxRelayClusterLock.PASS_THROUGH;
        }
        if (POSTGRESQL.equals(product)) {
            LOGGER.info("Outbox relay runs are exclusive across instances (PostgreSQL advisory lock {})",
                    PostgresAdvisoryOutboxRelayLock.RELAY_LOCK_KEY);
            return new PostgresAdvisoryOutboxRelayLock(dataSource);
        }
        LOGGER.info("Outbox relay runs are exclusive within this instance only (database {})", product);
        return OutboxRelayClusterLock.PASS_THROUGH;
    }
}
