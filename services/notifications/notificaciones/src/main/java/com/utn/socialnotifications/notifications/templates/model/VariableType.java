package com.utn.socialnotifications.notifications.templates.model;

/**
 * Expected type of a template variable (G02-T06). Every declared variable has
 * a type, {@link #STRING} by default, so templates created before typing
 * existed keep rendering unchanged.
 */
public enum VariableType {

    /** Free text. Any non-null payload value is accepted as-is. */
    STRING,

    /** Numeric value, formatted consistently before substitution. */
    NUMBER,

    /** Date or timestamp, formatted as dd/MM/yyyy before substitution. */
    DATE
}
