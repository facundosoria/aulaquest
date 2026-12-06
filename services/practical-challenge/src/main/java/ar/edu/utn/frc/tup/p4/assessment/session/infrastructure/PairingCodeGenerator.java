package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PairingCodeFormat;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Generates pairing codes from a cryptographically strong source.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class PairingCodeGenerator {

    /** Source of randomness. */
    private final SecureRandom random = new SecureRandom();

    /**
     * Generates a new code.
     * @return the 8 symbols of the code, without separator
     */
    public String generate() {
        StringBuilder code = new StringBuilder(PairingCodeFormat.CODE_LENGTH);
        for (int i = 0; i < PairingCodeFormat.CODE_LENGTH; i++) {
            code.append(PairingCodeFormat.ALPHABET.charAt(random.nextInt(PairingCodeFormat.ALPHABET.length())));
        }
        return code.toString();
    }
}
