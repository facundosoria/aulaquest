package ar.edu.utn.frc.tup.p4.support;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Builds unsigned JWT-shaped strings for tests of the service token: header {@code {"alg":"none"}}, the given
 * payload and a fixed {@code signature} part, each Base64URL-encoded without padding. The provider reads only the
 * {@code exp} claim of the payload and never checks the signature, so this is enough to stand in for a token issued
 * by users-service.
 */
public final class UnsignedJwt {

    private UnsignedJwt() {
    }

    /**
     * Builds a token with the given payload.
     *
     * @param payloadJson payload as written, not validated (tests use broken payloads on purpose)
     * @return {@code header.payload.signature}
     */
    public static String withPayload(String payloadJson) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8))
                + ".signature";
    }

    /**
     * Builds a token whose payload carries only {@code exp}.
     *
     * @param exp expiry, in seconds since the epoch
     * @return {@code header.payload.signature}
     */
    public static String withExp(long exp) {
        return withPayload("{\"exp\":" + exp + "}");
    }
}
