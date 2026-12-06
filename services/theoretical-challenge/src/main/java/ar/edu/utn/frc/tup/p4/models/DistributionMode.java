package ar.edu.utn.frc.tup.p4.models;

/**
 * Reparto equitativo: como elige una regla de sorteo las preguntas de cada entrada al desafio.
 */
public enum DistributionMode {

    /** Al azar, como siempre: el valor de las reglas anteriores al reparto equitativo. */
    RANDOM,

    /**
     * Las menos recibidas primero, contando todas las entradas del desafio. La diferencia entre la mas
     * y la menos recibida no pasa de 1.
     */
    BALANCED;

    /**
     * El modo pedido, o el de siempre si no vino.
     *
     * @param requested el modo del pedido, puede ser {@code null}
     * @return {@link #RANDOM} si no vino
     */
    public static DistributionMode orDefault(final DistributionMode requested) {
        return requested == null ? RANDOM : requested;
    }
}
