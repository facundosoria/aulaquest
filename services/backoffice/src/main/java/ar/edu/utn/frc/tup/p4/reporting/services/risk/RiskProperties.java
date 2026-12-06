package ar.edu.utn.frc.tup.p4.reporting.services.risk;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for academic risk calculation.
 */
@Component
@ConfigurationProperties(prefix = "reporting.risk")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class RiskProperties {

    /** Default days of inactivity for RED risk. */
    private static final int DEFAULT_RED_INACTIVITY_DAYS = 10;

    /** Default days of inactivity for YELLOW risk. */
    private static final int DEFAULT_YELLOW_INACTIVITY_DAYS = 5;

    /** Default failure rate percentage for RED risk. */
    private static final double DEFAULT_RED_FAILURE_RATE = 60.0;

    /** Default failure rate percentage for YELLOW risk. */
    private static final double DEFAULT_YELLOW_FAILURE_RATE = 40.0;

    /** Default approval rate percentage for GREEN risk. */
    private static final double DEFAULT_GREEN_APPROVAL_RATE = 70.0;

    /** Default minimum attempts required to evaluate rates. */
    private static final int DEFAULT_MIN_ATTEMPTS = 3;

    /** Days of inactivity to trigger RED risk level. */
    private int redInactivityDays = DEFAULT_RED_INACTIVITY_DAYS;

    /** Days of inactivity to trigger YELLOW risk level. */
    private int yellowInactivityDays = DEFAULT_YELLOW_INACTIVITY_DAYS;

    /** Failure rate percentage to trigger RED risk level. */
    private double redFailureRate = DEFAULT_RED_FAILURE_RATE;

    /** Failure rate percentage to trigger YELLOW risk level. */
    private double yellowFailureRate = DEFAULT_YELLOW_FAILURE_RATE;

    /** Approval rate percentage to qualify for GREEN risk level. */
    private double greenApprovalRate = DEFAULT_GREEN_APPROVAL_RATE;

    /**
     * Minimum settled challenges (passed, or failed with no attempts left) to
     * evaluate the rates. The name keeps the reporting.risk.min-attempts key.
     */
    private int minAttempts = DEFAULT_MIN_ATTEMPTS;

    /** Flag to enable evaluation of lives exhausted. */
    private boolean livesExhaustedEnabled;

    /** Destination topic for notification events. */
    private String notificationEventsTopic = "notifications.events";
}
