package ar.edu.utn.frc.tup.p4.models;

/**
 * Issue #169: si el resumen de Teoricos de una cohorte tiene algo que mostrar.
 *
 * <p>Backoffice pidio separar "todavia no hay nada" de "hay, y no queda nada pendiente": el bloque del front muestra
 * un estado vacio para el primero y ceros para el segundo.</p>
 */
public enum CohortSummaryStatus {

    /** La cohorte tiene contenidos o entregas teoricas: los conteos valen, aunque sean cero. */
    OK,

    /** La cohorte no tiene contenidos ni entregas teoricas: los conteos van en null. */
    NO_DATA
}
