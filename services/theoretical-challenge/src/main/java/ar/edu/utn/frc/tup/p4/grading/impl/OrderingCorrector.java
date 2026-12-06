package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Corrige ordenar (HU32-CA3): solo la secuencia completa y exacta puntua. Una
 * secuencia con dos elementos invertidos obtiene cero, igual que una vacia.
 *
 * <p>Se compara por el texto de cada elemento y no por su posicion en el payload:
 * asi mezclar los elementos al mostrarlos no cambia la correccion.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class OrderingCorrector implements Corrector {

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return el {@link ItemType} soportado
     */
    @Override
    public ItemType supportedType() {
        return ItemType.ORDERING;
    }

    /**
     * Compara la secuencia del alumno con la de la clave.
     *
     * @param criterion trae {@code order}, la secuencia correcta
     * @param response  trae {@code order}, la secuencia del alumno
     * @return 1 si son identicas, 0 en cualquier otro caso
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        if (response == null || !response.isObject()) {
            return BigDecimal.ZERO;
        }
        final Optional<List<String>> given = strings(response.path("order"));
        final Optional<List<String>> expected = strings(criterion.path("order"));
        final boolean hit = given.isPresent() && expected.isPresent()
                && !expected.get().isEmpty() && given.get().equals(expected.get());
        return hit ? BigDecimal.ONE : BigDecimal.ZERO;
    }

    /**
     * Los textos de un arreglo, o vacio si no es un arreglo de textos.
     *
     * @param node el nodo a leer
     * @return los textos en orden, o {@link Optional#empty()} si el nodo esta mal formado
     */
    private static Optional<List<String>> strings(final JsonNode node) {
        if (!node.isArray()) {
            return Optional.empty();
        }
        final List<String> values = new ArrayList<>();
        for (final JsonNode element : node) {
            if (!element.isString()) {
                return Optional.empty();
            }
            values.add(element.stringValue());
        }
        return Optional.of(values);
    }
}
