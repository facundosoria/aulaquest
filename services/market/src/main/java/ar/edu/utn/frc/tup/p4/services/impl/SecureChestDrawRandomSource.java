package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.ChestDrawRandomSource;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * Secure server random source of the chest draw (US #12004, Task #12017;
 * same reason as DEC-014): a {@link SecureRandom} seeded by the platform, so
 * no student can predict or influence the prize.
 */
@Component
public class SecureChestDrawRandomSource implements ChestDrawRandomSource {

    /** Platform secure generator; thread safe. */
    private final SecureRandom random;

    /** Creates the source with a platform seeded generator. */
    public SecureChestDrawRandomSource() {
        this.random = new SecureRandom();
    }

    /**
     * Rolls a value below {@code bound}, without modulo bias.
     * @param bound number of values, greater than zero
     * @return a value from {@code 0} (inclusive) to {@code bound} (exclusive)
     */
    @Override
    public int nextInt(int bound) {
        return random.nextInt(bound);
    }
}
