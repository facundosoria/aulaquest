package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.CanonicalItemVersion;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * CI-67 - El id de una opcion es su identidad semantica: detecta cuando una edicion lo reutiliza
 * para decir otra cosa (HU48, CA3, escenario 3).
 *
 * <p>Cambiar solo el texto de una opcion es una errata; cambiar solo su papel en la clave (si es
 * correcta, su peso, su pareja, su posicion) es un recalculo. Cambiar <strong>las dos cosas</strong>
 * a la vez ya no es la misma opcion: la opcion {@code b} "Java compila a bytecode", incorrecta, no
 * puede pasar a ser otra afirmacion correcta. Eso pide una pregunta nueva.</p>
 *
 * <p>Cada id se compara con su <strong>ultima aparicion en todo el historial</strong>, no solo
 * con la version anterior: un id retirado en la version 2 no puede volver en la 3 con otro
 * significado, porque la version 1 la sigue usando algun contenido o borrador. Las versiones de
 * otro tipo no cuentan: cambiar el tipo ya es un recalculo.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class OptionReuseDetector {

    /**
     * Las opciones de la version nueva que reutilizan un id con otro significado.
     *
     * @param history las versiones anteriores, de la mas vieja a la mas nueva
     * @param after   la version nueva, con sus ids de opcion ya completos
     * @return el lugar de cada opcion reutilizada ({@code options/b}), en orden; vacia si no hay ninguna
     */
    public List<String> reusedOptions(final List<ItemVersionView> history, final ItemVersionView after) {
        final Map<String, String> lastText = new HashMap<>();
        final Map<String, JsonNode> lastRole = new HashMap<>();
        for (final ItemVersionView version : history) {
            if (version.type() == after.type()) {
                final CanonicalItemVersion canonical = CanonicalItemVersion.of(version);
                canonical.roles().forEach((place, role) -> {
                    lastRole.put(place, role);
                    lastText.put(place, canonical.texts().get(place));
                });
            }
        }
        final CanonicalItemVersion now = CanonicalItemVersion.of(after);
        return now.roles().keySet().stream()
                .filter(lastRole::containsKey)
                .filter(place -> !Objects.equals(lastText.get(place), now.texts().get(place)))
                .filter(place -> !Objects.equals(lastRole.get(place), now.roles().get(place)))
                .sorted()
                .toList();
    }
}
