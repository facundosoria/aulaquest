package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;

/**
 * Component responsible for generating collision-free invitation codes
 * for Course Cohorts.
 */
@Component
public class InvitationCodeGenerator {

    /**
     * Characters used to build invitation codes, without ambiguous glyphs.
     */
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    /**
     * Number of characters of a generated invitation code.
     */
    private static final int CODE_LENGTH = 10;

    /**
     * Attempts to find a free invitation code before giving up.
     */
    private static final int MAX_CODE_ATTEMPTS = 10;

    /**
     * Source of randomness for invitation codes.
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Persistence repository for Course Cohort entities.
     */
    private final CourseCohortRepository courseCohortRepository;

    /**
     * Creates the generator with its repository dependency.
     * @param cohortRepository persistence for Course Cohorts
     */
    public InvitationCodeGenerator(CourseCohortRepository cohortRepository) {
        this.courseCohortRepository = cohortRepository;
    }

    /**
     * Generates a collision-free unique invitation code.
     * @return unique invitation code
     */
    public String generateUniqueCode() {
        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String candidate = randomCode();
            if (courseCohortRepository.findByInvitationCodeAndActiveTrue(candidate).isEmpty()) {
                return candidate;
            }
        }
        throw new ResponseStatusException(
                HttpStatus.CONFLICT, "Could not generate a free invitation code, please retry");
    }

    private String randomCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return code.toString();
    }
}
