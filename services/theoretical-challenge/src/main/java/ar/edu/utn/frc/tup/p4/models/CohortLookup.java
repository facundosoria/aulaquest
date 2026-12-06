package ar.edu.utn.frc.tup.p4.models;

import java.util.Objects;
import java.util.Optional;

/**
 * Issue #169: lo que responde Cursos (Tema 02) al preguntarle por un usuario en una cohorte.
 *
 * <p>Separa los dos "no" que {@link CohortMembership} no distingue: la cohorte no existe para quien
 * pregunta (no existe, esta inactiva o es de otra organizacion, y responde 404) o existe y el usuario no
 * es miembro (responde 403). Asi el resumen del dashboard puede dar el mismo 404 para una cohorte de otra
 * organizacion que para una inexistente.</p>
 *
 * @param outcome el resultado de la consulta
 * @param member  la pertenencia, presente solo si {@code outcome} es {@link Outcome#MEMBER}
 */
public record CohortLookup(Outcome outcome, CohortMembership member) {

    /** El resultado de una cohorte que no existe: no lleva datos, asi que se comparte. */
    private static final CohortLookup MISSING = new CohortLookup(Outcome.MISSING, null);

    /** El resultado de un no miembro: no lleva datos, asi que se comparte. */
    private static final CohortLookup OUTSIDER = new CohortLookup(Outcome.OUTSIDER, null);

    /** Los resultados posibles de la consulta. */
    public enum Outcome {
        /** Cursos respondio 404: la cohorte no existe, esta inactiva o es de otra organizacion. */
        MISSING,
        /** La cohorte existe y el usuario no es miembro. */
        OUTSIDER,
        /** El usuario es miembro de la cohorte. */
        MEMBER
    }

    /**
     * Valida que haya pertenencia solo cuando el usuario es miembro.
     *
     * @param outcome el resultado de la consulta
     * @param member  la pertenencia, o {@code null} si no es miembro
     * @throws IllegalArgumentException si la pertenencia no coincide con el resultado
     */
    public CohortLookup {
        Objects.requireNonNull(outcome, "outcome");
        if (outcome == Outcome.MEMBER != (member != null)) {
            throw new IllegalArgumentException("la pertenencia va solo con un miembro: " + outcome);
        }
    }

    /**
     * La cohorte no existe para quien pregunta.
     *
     * @return el resultado sin cohorte
     */
    public static CohortLookup missing() {
        return MISSING;
    }

    /**
     * La cohorte existe y el usuario no es miembro.
     *
     * @return el resultado sin pertenencia
     */
    public static CohortLookup outsider() {
        return OUTSIDER;
    }

    /**
     * El usuario es miembro de la cohorte.
     *
     * @param membership su pertenencia
     * @return el resultado con la pertenencia
     */
    public static CohortLookup member(final CohortMembership membership) {
        return new CohortLookup(Outcome.MEMBER, Objects.requireNonNull(membership, "membership"));
    }

    /**
     * Si la cohorte existe para quien pregunta.
     *
     * @return {@code false} solo si Cursos respondio 404
     */
    public boolean found() {
        return outcome != Outcome.MISSING;
    }

    /**
     * La pertenencia, como la devuelve {@code G02Port.membershipOf}.
     *
     * @return la pertenencia, o vacio si la cohorte no existe o el usuario no es miembro
     */
    public Optional<CohortMembership> membership() {
        return Optional.ofNullable(member);
    }
}
