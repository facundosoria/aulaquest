package com.utn.tpi.roadmap.models;

/**
 * Ámbito del XP de un roadmap (HT-17, T-17.3, DEC-017 P2): a dónde suma lo
 * que el alumno gana en él, y por lo tanto contra qué se mide su nivel y su
 * ranking. Lo elige el profesor (HU-57); las vidas y las insignias siguen
 * siendo del curso en los dos modos.
 */
public enum ProgressScope {

    /** Suma al total del curso, compartido con los demás roadmaps COURSE (por defecto). */
    COURSE,

    /** Queda propio del roadmap: no suma al curso, tiene su nivel y su ranking. */
    ROADMAP
}
