package ar.edu.utn.frc.tup.p4.services;

/**
 * Random source of the auction tie-break die (US #8397, Task #12132). It is
 * a port so production rolls with a secure server generator and tests roll
 * the face they need.
 */
@FunctionalInterface
public interface AuctionDrawRandomSource {

    /**
     * Rolls a die with {@code bound} faces.
     * @param bound number of faces, greater than zero
     * @return a value from {@code 0} (inclusive) to {@code bound} (exclusive)
     */
    int nextInt(int bound);
}
