package ar.edu.utn.frc.tup.p4.models;

/**
 * CI-67 - Que obliga una edicion de una pregunta: nada o recalcular las notas (HU48).
 *
 * <p>La decide siempre el servicio comparando la version nueva con la anterior; nunca la
 * declara el cliente. Si el front pudiera decir "esto es una errata", un bug dejaria notas
 * injustas sin recalcular (misma idea que CI-17: por construccion, no por disciplina). Los
 * valores son los del contrato y van en ingles, como {@link CorrectionMode}.</p>
 */
public enum EditClassification {

    /** Cambio solo el texto (enunciado o texto de una opcion): ninguna nota se mueve. */
    ERRATUM,

    /** Cambio la clave o algo que la afecta: hay que recalcular las entregas (HU53). */
    RECALCULATION
}
