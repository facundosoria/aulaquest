package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidDispatchSignatureException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Development and test stub for {@link DispatchSignatureValidator}.
 *
 * <p>Intentionally permissive: it accepts any non-blank {@code X-Firma-Despacho}
 * and only rejects a missing or empty one. Production does not use a signature
 * at all; see {@link ServiceTokenDispatchValidator}.</p>
 */
@Component
@Profile({"dev", "test"})
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class DispatchSignatureValidatorStub implements DispatchSignatureValidator {

    /**
     * Accepts any non-blank signature value.
     *
     * @param signatureHeader value of {@code X-Firma-Despacho}
     * @param deliveryId      UUID of the delivery (ignored by the stub)
     * @param bodyHash        SHA-256 body hash (ignored by the stub)
     * @throws InvalidDispatchSignatureException if the header is null or blank
     */
    @Override
    public void validate(final String signatureHeader,
                         final String deliveryId,
                         final String bodyHash) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw new InvalidDispatchSignatureException(
                    "falta el header X-Firma-Despacho");
        }
        // Stub: any non-blank value passes. No cryptographic verification.
    }

}
