package ar.edu.utn.frc.tup.p4.models;

/**
 * Etapa 1 de la audiencia del desafio: a quien se restringe.
 *
 * <p>Los valores se guardan tal cual en {@code challenge_audience_rule.rule_kind}, por eso van en ingles.</p>
 */
public enum AudienceRuleKind {

    /** Un grupo de la cohorte, de Cursos. El {@code ref_id} es el id del grupo. */
    GROUP,

    /** Un alumno suelto de la cohorte. El {@code ref_id} es el id del alumno. */
    STUDENT
}
