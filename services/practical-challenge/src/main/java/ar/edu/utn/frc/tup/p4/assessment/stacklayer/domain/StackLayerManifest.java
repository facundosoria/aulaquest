package ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Manifest for the guest VM stack layer (CON-100, spec section 5).
 * Canonical JSON format, with Ed25519 signature over JCS excluding the signature field.
 *
 * @param schema manifest schema version
 * @param stackId stack identifier
 * @param version stack version
 * @param arch architecture (e.g. aarch64, x86_64)
 * @param layer layer reference details
 * @param images associated image digests
 * @param keyId key identifier used for signing
 * @param signature base64 encoded Ed25519 signature
 */
@SuppressWarnings("PMD.CommentSize")
public record StackLayerManifest(
        @JsonProperty("schema") int schema,
        @JsonProperty("stackId") String stackId,
        @JsonProperty("version") String version,
        @JsonProperty("arch") String arch,
        @JsonProperty("layer") Layer layer,
        @JsonProperty("images") List<String> images,
        @JsonProperty("keyId") String keyId,
        @JsonProperty("signature") String signature
) {

    /**
     * Layer reference descriptor containing sha256 digest and size in bytes.
     *
     * @param sha256 64-hex character sha256 digest
     * @param size size of the blob in bytes
     */
    public record Layer(
            @JsonProperty("sha256") String sha256,
            @JsonProperty("size") long size
    ) {
    }
}
