package ar.edu.utn.frc.tup.p4.models;

/**
 * F-01: a quien pertenece un contenido teorico.
 *
 * <p>{@link #COHORT} es un contenido de un desafio publicado en una cohorte: lo edita el cuerpo docente de esa
 * cohorte y no aparece en "Mis cuestionarios" de un profesor. {@link #TEACHER} es el banco personal o la copia
 * privada del profesor. Las filas anteriores a F-01 no tienen valor y se leen como {@code TEACHER}.</p>
 */
public enum ContentOwnerType {

    /** El contenido pertenece a una cohorte de Cursos; {@code owner_id} es su {@code course_cohort_id}. */
    COHORT,

    /** El contenido pertenece al profesor autor; {@code owner_id} es su id. */
    TEACHER
}
