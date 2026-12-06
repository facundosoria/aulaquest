package com.utn.socialnotifications.bienestar.api;

/**
 * Optional comparison of a metric against a reference value.
 *
 * @param valor comparison value.
 * @param unidad unit of the value, for example {@code PORCENTAJE}.
 * @param referencia reference used for the comparison, for example {@code PROMEDIO_CURSO}.
 */
@SuppressWarnings("PMD.CommentSize")
public record WellbeingComparisonView(Double valor, String unidad, String referencia) {
}
