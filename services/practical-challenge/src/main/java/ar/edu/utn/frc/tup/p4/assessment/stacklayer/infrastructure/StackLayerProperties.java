package ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration properties for stack-layer distribution (section 5).
 *
 * @param root server volume path containing manifests and blobs. If null or empty, feature is off.
 * @param maxBytes maximum blob size in bytes served by the backend (default 2 GiB)
 * @param maxBlobBytes maximum blob size accepted from a builder (default 1 GiB)
 */
@ConfigurationProperties(prefix = "app.assessment.stack-layer")
@SuppressWarnings("PMD.CommentSize")
public record StackLayerProperties(
        String root,
        @DefaultValue("2147483648") long maxBytes,
        @DefaultValue("1073741824") long maxBlobBytes
) {
    /**
     * Checks if the stack layer storage feature is enabled.
     *
     * @return true if root directory is configured, false otherwise
     */
    public boolean isEnabled() {
        return root != null && !root.isBlank();
    }
}
