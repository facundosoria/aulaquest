package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingPepperNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.SecretStore;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Hashes pairing codes with HMAC-SHA-256 keyed by a pepper that only the secret
 * store knows (CON-302). The 40 bit codes could be brute forced from a plain
 * hash; with the pepper a leaked table is useless.
 */
@Slf4j
@Component
public class PairingCodeHasher {

    /** Algorithm of the keyed hash. */
    private static final String ALGORITHM = "HmacSHA256";

    /** Where the pepper comes from. */
    private final SecretStore secretStore;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /**
     * Creates the hasher.
     * @param pepperStore resolver of the pepper
     * @param assessmentProperties module configuration
     */
    public PairingCodeHasher(SecretStore pepperStore, AssessmentProperties assessmentProperties) {
        this.secretStore = pepperStore;
        this.properties = assessmentProperties;
    }

    /**
     * Hashes a normalized code.
     * @param normalizedCode the 8 symbols of the code
     * @return the hex encoded HMAC
     * @throws PairingPepperNotConfiguredException when the pepper cannot be resolved
     */
    public String hash(String normalizedCode) {
        String pepper = resolvePepper();
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(pepper.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(normalizedCode.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA-256 is not available", e);
        }
    }

    /**
     * Reads the pepper. A store that cannot resolve it fails with its own exception
     * type; both that and an empty answer end as the same configuration error. The
     * log names the failure type but never the reference nor the cause message,
     * which could hold the secret or the path of its file.
     * @return the pepper
     */
    @SuppressWarnings("PMD.PreserveStackTrace")
    private String resolvePepper() {
        Optional<String> pepper;
        try {
            pepper = secretStore.read(properties.pairingPepperRef());
        } catch (WorkspaceException e) {
            log.error("Pairing code pepper could not be read from the secret store ({}); "
                    + "pairing codes are unavailable", e.getClass().getSimpleName());
            throw new PairingPepperNotConfiguredException();
        }
        return pepper.filter(value -> !value.isBlank()).orElseThrow(() -> {
            log.error("Pairing code pepper is not configured (app.assessment.pairing-pepper-ref resolves to "
                    + "nothing); pairing codes are unavailable");
            return new PairingPepperNotConfiguredException();
        });
    }
}
