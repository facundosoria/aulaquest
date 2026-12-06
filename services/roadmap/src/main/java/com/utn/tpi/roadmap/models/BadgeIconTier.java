package com.utn.tpi.roadmap.models;

/**
 * Metal con el que el profesor pinta el ícono de su insignia.
 * Es una clave y no un color suelto: todos los cursos usan los mismos
 * tonos y el front puede garantizar el contraste. Es opcional: sin metal
 * el ícono conserva sus colores. Un valor fuera de esta lista no se
 * deserializa y responde 400, igual que un criterio desconocido.
 */
public enum BadgeIconTier {
    /** Bronce. */
    BRONZE,
    /** Plata. */
    SILVER,
    /** Oro. */
    GOLD,
    /** Platino. */
    PLATINUM,
    /** Esmeralda. */
    EMERALD,
    /** Rubí. */
    RUBY
}
