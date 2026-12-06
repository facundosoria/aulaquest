package com.utn.tpi.roadmap.models;

/**
 * Origen de las unidades de un roadmap (HT-19, T-19.3, P3 acordado con G01): si
 * las sincroniza desde las secciones de Courses o si son propias del profesor.
 * Lo elige el profesor por roadmap (HU-57). Define a qué roadmaps toca el sync
 * de secciones de Courses: solo a los {@code COURSE}, nunca a los {@code OWN}.
 */
public enum SectionSource {

    /**
     * Las unidades espejan las secciones de Courses y las mantiene el sync
     * (por defecto).
     */
    COURSE,

    /** Las unidades las arma el profesor; el sync de Courses no las toca. */
    OWN
}
