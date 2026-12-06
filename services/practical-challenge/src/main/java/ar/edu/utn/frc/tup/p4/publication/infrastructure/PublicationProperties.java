package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Publication settings from {@code app.publication}. The freeze is off by default, so a deployment must opt in
 * explicitly; runtime digests are empty by default, so nothing is frozen until an operator verified them.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.publication")
@SuppressWarnings("PMD.CommentSize")
public class PublicationProperties {

    /** Whether the Motor-facing freeze endpoint does anything. */
    private boolean freezeEnabled;

    /** Verified digest of each approved runtime, keyed by runtime ref, as {@code sha256:<64 hex>}. */
    private Map<String, String> runtimeDigests = new HashMap<>();
}
