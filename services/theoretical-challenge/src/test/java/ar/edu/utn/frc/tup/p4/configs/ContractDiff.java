package ar.edu.utn.frc.tup.p4.configs;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * HU30: las diferencias entre el contrato publicado y el generado, como punteros JSON.
 *
 * <p>Un {@code assertEquals} sobre dos JSON de cientos de lineas dice "no son iguales" y nada mas. Para
 * que quien rompe el build sepa que cambio sin abrir los dos archivos, se lista cada diferencia con su
 * ubicacion ({@code /paths/~1api~1.../get/responses/404}) y que paso: si falta, si sobra o si cambio.</p>
 *
 * <p>Compara la estructura y no el texto: el orden de las claves de un objeto, la sangria y el fin de
 * linea no son diferencias (el archivo se escribe con sangria y el servicio lo sirve en una linea). El
 * orden de los elementos de un arreglo si lo es, porque en OpenAPI suele tener significado (los
 * parametros, los valores de un enum).</p>
 */
final class ContractDiff {

    /** Mas diferencias que estas no se listan: con muchas, el problema es otro (archivo viejo o vacio). */
    static final int MAX_LISTED = 25;

    private ContractDiff() {
    }

    /**
     * Las diferencias entre los dos contratos.
     *
     * @param published el que esta en {@code docs/api_doc/swagger.json}
     * @param generated el que sirve el servicio ahora
     * @return una linea por diferencia, vacia si son iguales
     */
    static List<String> between(final JsonNode published, final JsonNode generated) {
        final List<String> differences = new ArrayList<>();
        compare("", published, generated, differences);
        return differences;
    }

    /**
     * El mensaje para el assert: cuantas diferencias hay, las primeras y como se arregla.
     *
     * @param differences lo que devolvio {@link #between}
     * @return el texto que se muestra cuando falla el test
     */
    static String report(final List<String> differences) {
        final StringBuilder text = new StringBuilder()
                .append("El contrato publicado (docs/api_doc/swagger.json) no es el que genera el servicio: ")
                .append(differences.size()).append(" diferencia(s).\n");
        differences.stream().limit(MAX_LISTED).forEach(line -> text.append("  ").append(line).append('\n'));
        if (differences.size() > MAX_LISTED) {
            text.append("  ... y ").append(differences.size() - MAX_LISTED).append(" mas\n");
        }
        return text.append("Si el cambio de la API es intencional, regeneralo con\n")
                .append("  ./mvnw test -Dtest=PublishedContractTest -D").append(PublishedContractTest.UPDATE)
                .append("=true\n")
                .append("y commitea docs/api_doc/swagger.json junto con el cambio (AGENTS.md §9).")
                .toString();
    }

    private static void compare(final String pointer, final JsonNode published, final JsonNode generated,
                                final List<String> differences) {
        if (published.isObject() && generated.isObject()) {
            compareObjects(pointer, published, generated, differences);
        } else if (published.isArray() && generated.isArray()) {
            compareArrays(pointer, published, generated, differences);
        } else if (!published.equals(generated)) {
            differences.add(location(pointer) + ": cambio de " + shorten(published) + " a " + shorten(generated));
        }
    }

    private static void compareObjects(final String pointer, final JsonNode published, final JsonNode generated,
                                       final List<String> differences) {
        final Set<String> names = new TreeSet<>(published.propertyNames());
        names.addAll(generated.propertyNames());
        for (final String name : names) {
            final String child = pointer + "/" + escape(name);
            if (!generated.has(name)) {
                differences.add(location(child) + ": esta publicado pero el servicio ya no lo genera");
            } else if (!published.has(name)) {
                differences.add(location(child) + ": lo genera el servicio pero no esta publicado");
            } else {
                compare(child, published.get(name), generated.get(name), differences);
            }
        }
    }

    private static void compareArrays(final String pointer, final JsonNode published, final JsonNode generated,
                                      final List<String> differences) {
        if (published.size() != generated.size()) {
            differences.add(location(pointer) + ": tenia " + published.size() + " elemento(s) y ahora tiene "
                    + generated.size());
            return;
        }
        for (int index = 0; index < published.size(); index++) {
            compare(pointer + "/" + index, published.get(index), generated.get(index), differences);
        }
    }

    /**
     * Escapa una clave como pide RFC 6901: los paths de OpenAPI tienen barras.
     *
     * @param name la clave
     * @return la clave lista para un puntero JSON
     */
    private static String escape(final String name) {
        return name.replace("~", "~0").replace("/", "~1");
    }

    private static String location(final String pointer) {
        return pointer.isEmpty() ? "/" : pointer;
    }

    /** Un valor largo (una descripcion entera) no ayuda a encontrar el cambio. */
    private static String shorten(final JsonNode value) {
        final String text = value.toString();
        final int max = 80;
        return text.length() <= max ? text : text.substring(0, max) + "...";
    }
}
