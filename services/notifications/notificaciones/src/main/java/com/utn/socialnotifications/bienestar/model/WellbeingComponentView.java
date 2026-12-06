package com.utn.socialnotifications.bienestar.model;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Published shape of one component, shared by the stored JSON and the read API.
 *
 * @param clave component key.
 * @param peso configured weight.
 * @param nota component note; null when the component was excluded.
 * @param aporte contribution to the total; null when the component was excluded.
 * @param excluido true when the component could not be calculated.
 * @param detalle input detail of the component.
 */
@SuppressWarnings("PMD.CommentSize")
public record WellbeingComponentView(
        String clave,
        BigDecimal peso,
        Double nota,
        BigDecimal aporte,
        boolean excluido,
        Map<String, Object> detalle) {
}
