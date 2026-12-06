package com.utn.tpi.roadmap.common.web;

/**
 * Códigos de validación por campo del contrato común (#214), en {@code errors[]}.
 * Es el {@code enum} del campo {@code errors[].code} documentado en el OpenAPI.
 */
public enum ValidationErrorCode {

    /** Campo requerido y ausente. */
    VALIDATION_REQUIRED,

    /** Texto más corto que el mínimo. */
    VALIDATION_TOO_SHORT,

    /** Texto más largo que el máximo. */
    VALIDATION_TOO_LONG,

    /** Valor fuera del rango permitido. */
    VALIDATION_OUT_OF_RANGE,

    /** Formato inválido (patrón, email, esquema de URL). */
    VALIDATION_INVALID_FORMAT,

    /** Valor inválido que no encaja en otro código. */
    VALIDATION_INVALID_VALUE;
}
