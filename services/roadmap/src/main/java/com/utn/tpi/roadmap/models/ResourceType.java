package com.utn.tpi.roadmap.models;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Tipo de material externo de un nodo de contenido (HU-41, T-41.2): cómo
 * incrusta el front el enlace en el mapa del alumno. Null = sin material.
 */
public enum ResourceType {

    /** Documento PDF. */
    @JsonProperty("pdf")
    PDF,

    /** Video. */
    @JsonProperty("video")
    VIDEO,

    /** Presentación. */
    @JsonProperty("ppt")
    PPT
}
