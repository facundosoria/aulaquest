package com.utn.socialnotifications.bienestar.api;

/**
 * Suggested action of one metric that needs attention.
 *
 * @param tipo action key the frontend maps to a screen, in snake_case.
 * @param etiqueta button label.
 */
public record WellbeingActionView(String tipo, String etiqueta) {
}
