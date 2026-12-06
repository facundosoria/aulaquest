package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cuanto puede ocupar el borrador de un alumno (HU47, HU61).
 *
 * <p>Cada respuesta es un JSON libre que se guarda tal cual en JSONB, y el autoguardado se llama
 * seguido: sin limite, un solo alumno podia guardar megas por pedido. Los valores entran por
 * {@code app.drafts.*} y se validan al arrancar: uno invalido frena el servicio nombrando la
 * propiedad.</p>
 *
 * @param maxResponseChars largo maximo de una respuesta, serializada
 * @param maxDraftChars    largo maximo del borrador entero, serializado
 */
@ConfigurationProperties(prefix = "app.drafts")
public record DraftLimits(int maxResponseChars, int maxDraftChars) {

    /**
     * Valida los limites.
     *
     * @param maxResponseChars largo maximo de una respuesta
     * @param maxDraftChars    largo maximo del borrador
     * @throws IllegalArgumentException si alguno no es positivo o si una respuesta puede superar al borrador
     */
    public DraftLimits {
        if (maxResponseChars <= 0 || maxDraftChars <= 0) {
            throw new IllegalArgumentException("app.drafts.max-response-chars y app.drafts.max-draft-chars "
                    + "tienen que ser positivos");
        }
        if (maxResponseChars > maxDraftChars) {
            throw new IllegalArgumentException("app.drafts.max-response-chars no puede superar a app.drafts.max-draft-chars");
        }
    }
}
