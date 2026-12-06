package ar.edu.utn.frc.tup.p4.security;

/**
 * The extra proof of origin a closure dispatch (HU16) must carry, beyond the
 * gateway identity headers and the scope checked by the controller.
 *
 * <p>CI-77 - the identity headers only assert who <em>claims</em> to be calling.
 * That was a real gap in {@code backend_net}, where any other service could write
 * them by hand. On the platform's Tailscale mesh it is closed by the platform
 * instead: the micro publishes no port, the tagged ACLs only let the gateway
 * reach it, and the gateway strips and re-injects the headers from a token issued
 * for our audience. What each profile demands on top of that:</p>
 * <ul>
 *   <li>{@code prod}: nothing more ({@link ServiceTokenDispatchValidator});</li>
 *   <li>{@code dev} and {@code test}: a non-blank {@code X-Firma-Despacho}
 *       ({@link DispatchSignatureValidatorStub}), kept so HU16-CA3 stays covered.</li>
 * </ul>
 */
public interface DispatchSignatureValidator {

    /**
     * Validates the dispatch signature.
     *
     * <p>Throws {@code InvalidDispatchSignatureException} if the signature is absent or invalid.</p>
     *
     * @param signatureHeader value of the {@code X-Firma-Despacho} request header
     * @param deliveryId      UUID of the delivery included in the signed payload
     * @param bodyHash        SHA-256 of the request body, base64-encoded
     */
    void validate(String signatureHeader, String deliveryId, String bodyHash);

}
