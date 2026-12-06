package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Configuration of the teacher template write guard and recovery.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.authoring.git")
public class AuthoringGitProperties {

    /** Default write guard lifetime in minutes. */
    private static final int DEFAULT_LEASE_MINUTES = 5;

    /** Default recovery batch size. */
    private static final int DEFAULT_RECOVERY_BATCH = 50;

    /** Default recovery interval in seconds. */
    private static final int DEFAULT_RECOVERY_SECONDS = 60;

    /** How long an acquired write guard stays valid without renewal. */
    private Duration writeLeaseTtl = Duration.ofMinutes(DEFAULT_LEASE_MINUTES);

    /** Maximum expired pending writes reconciled by one sweep. */
    private int recoveryBatchSize = DEFAULT_RECOVERY_BATCH;

    /** Delay between scheduled recovery sweeps. */
    private Duration recoveryInterval = Duration.ofSeconds(DEFAULT_RECOVERY_SECONDS);
}
