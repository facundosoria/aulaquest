package ar.edu.utn.frc.tup.p4.administration.services.audit;

import jakarta.validation.constraints.Pattern;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

// A blank topic falls back to the default (it would otherwise send the audit
// to administration.events); a non-blank one must be a valid Kafka topic
// name, or the startup fails naming app.audit.topic. There is no getter on
// purpose: resolvedTopic() is the only way to read it, default included.
/**
 * Settings of the administrative audit stream (app.audit prefix, 06B-T4).
 * The topic is the one ratified with T01 and T11 (CONTRATOS_MAPEO_TOPICS v3).
 */
@Setter
@NoArgsConstructor
@Validated
@Component
@ConfigurationProperties(prefix = "app.audit")
public class AuditProperties {

    /** Topic shared with T01 when app.audit.topic is missing or blank. */
    public static final String DEFAULT_TOPIC = "identity.audit.events";

    /** Blank, or a Kafka topic name ([A-Za-z0-9._-], up to 249). */
    static final String TOPIC_FORMAT = "\\s*|\\s*[A-Za-z0-9._-]{1,249}\\s*";

    /** Kafka topic of the administrative audit events. */
    @Pattern(regexp = TOPIC_FORMAT, message = "must be a Kafka topic name: A-Z, a-z, 0-9, '.', '_' or '-', "
            + "up to 249 characters")
    private String topic = DEFAULT_TOPIC;

    /**
     * Topic to publish to; a blank value never reaches the outbox, which
     * would otherwise fall back to administration.events.
     *
     * @return the configured topic, trimmed, or the default one
     */
    public String resolvedTopic() {
        return StringUtils.hasText(topic) ? topic.trim() : DEFAULT_TOPIC;
    }
}
