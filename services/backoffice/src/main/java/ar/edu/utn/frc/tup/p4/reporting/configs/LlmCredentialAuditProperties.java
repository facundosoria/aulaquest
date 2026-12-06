package ar.edu.utn.frc.tup.p4.reporting.configs;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Controls T07 provider credential audit projection. */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "audit.llm-credential-events")
public class LlmCredentialAuditProperties {

    /**
     * Enables T07 credential audit projection. Events are not stored in
     * {@code reporting.ingested_event}, so disabling discards them without
     * local replay.
     */
    private boolean enabled = true;
}
