package ar.edu.utn.frc.tup.p4.configs;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Settings of the mass invitation to a Course Cohort, not tied to any one cohort. */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "app.invitations")
public class InvitationProperties {

    /** Entries one invitation event may carry; the contract allows 200. */
    private static final int DEFAULT_BATCH_SIZE = 200;

    /** Minutes an unconfirmed batch waits before the job publishes it again. */
    private static final int DEFAULT_RETRY_AFTER_MINUTES = 5;

    /** Publications after which an unconfirmed entry is given up as FAILED. */
    private static final int DEFAULT_MAX_SEND_ATTEMPTS = 5;

    /** Entries one invitation event carries at most. */
    private int batchSize = DEFAULT_BATCH_SIZE;

    /** Minutes an unconfirmed batch waits before it is published again. */
    private int retryAfterMinutes = DEFAULT_RETRY_AFTER_MINUTES;

    /** Publications after which an unconfirmed entry is given up. */
    private int maxSendAttempts = DEFAULT_MAX_SEND_ATTEMPTS;

    /**
     * Whether the daily job mails the professors about unfinished invitations.
     * Off until Notifications has the template and Users returns the email.
     */
    private boolean alertEnabled;

    /**
     * Link to the invitations panel of the front, with {courseCohortId} where
     * the cohort goes. Without it the alert cannot carry its link and is not sent.
     */
    private String panelUrl = "";
}
