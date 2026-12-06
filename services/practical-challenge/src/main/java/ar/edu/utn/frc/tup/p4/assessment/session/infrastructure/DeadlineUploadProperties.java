package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the automatic Desktop submission at the academic deadline, under
 * {@code app.assessment.deadline-upload}. Off by default until the backend and the desktop are verified together.
 *
 * @param enabled whether an opted-in desktop may claim a deadline upload
 * @param window how long after the deadline the sealed commit may still be claimed; never longer than the flush
 *        grace of the session
 */
@ConfigurationProperties(prefix = "app.assessment.deadline-upload")
@SuppressWarnings("PMD.CommentSize")
public record DeadlineUploadProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("PT180S") Duration window) {

    /** Validates the settings at startup. */
    @ConstructorBinding
    public DeadlineUploadProperties {
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("app.assessment.deadline-upload.window must be positive");
        }
    }
}
