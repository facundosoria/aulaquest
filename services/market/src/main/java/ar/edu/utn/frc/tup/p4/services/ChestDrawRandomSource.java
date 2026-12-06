package ar.edu.utn.frc.tup.p4.services;

/**
 * Random source of the chest draw (US #12004, Task #12017). It is a port so
 * production draws with a secure server generator and tests draw with a
 * fixed seed or the exact rolls they need.
 */
@FunctionalInterface
public interface ChestDrawRandomSource {

    /**
     * Rolls a value below {@code bound}.
     * @param bound number of values, greater than zero
     * @return a value from {@code 0} (inclusive) to {@code bound} (exclusive)
     */
    int nextInt(int bound);
}
