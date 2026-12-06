package ar.edu.utn.frc.tup.p4.community.integration.challenges;

/**
 * Estados posibles de un desafío en el catálogo de tpi-engine-challenge.
 */
public enum ChallengeStatus {

    /** Desafío en borrador, no publicable para resolución por estudiantes. */
    DRAFT,

    /** Desafío publicado y activo en el motor. */
    PUBLISHED,

    /** Desafío archivado. */
    ARCHIVED
}
