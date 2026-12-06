package com.utn.tpi.roadmap.models;

/**
 * Cómo combina un nodo sus aristas de prerrequisito (D-01, RF-CUR-06
 * reescrito). Lo elige el profesor por nodo.
 */
public enum PrerequisiteMode {

    /** Exige todos los prerrequisitos (valor por defecto). */
    AND,

    /** Alcanza con uno de los prerrequisitos. */
    OR
}
