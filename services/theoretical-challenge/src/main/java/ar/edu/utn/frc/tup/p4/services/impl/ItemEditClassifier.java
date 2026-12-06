package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.CanonicalItemVersion;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import org.springframework.stereotype.Component;

/**
 * CI-67 - Decide si la edicion de una pregunta es una errata o obliga a recalcular (HU48).
 *
 * <p>Sale solo del diff entre la version nueva y la anterior, en memoria y sin mirar el pedido:
 * ningun campo del body puede declarar la clasificacion. Se compara la clave canonica completa
 * ({@link CanonicalItemVersion#key()}), no una lista de campos conocidos: lo que este diff no
 * entiende cuenta como cambio de clave. Asi un error del clasificador recalcula de mas, que es
 * caro, pero nunca deja una nota injusta sin recalcular.</p>
 *
 * <ul>
 *   <li>{@link EditClassification#ERRATUM}: cambio solo el enunciado, el texto de una opcion (con
 *       el mismo id) o la consigna; o no cambio nada.</li>
 *   <li>{@link EditClassification#RECALCULATION}: cambio el tipo, la clave, los pesos, que opcion es
 *       correcta, la lista de opciones, la rubrica o cualquier otro campo.</li>
 * </ul>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class ItemEditClassifier {

    /**
     * Clasifica una edicion.
     *
     * @param before la version vigente antes de editar
     * @param after  la version nueva, con sus ids de opcion ya completos
     * @return {@link EditClassification#ERRATUM} si la clave canonica no cambio; si no, {@link EditClassification#RECALCULATION}
     */
    public EditClassification classify(final ItemVersionView before, final ItemVersionView after) {
        final boolean sameKey = CanonicalItemVersion.of(before).key().equals(CanonicalItemVersion.of(after).key());
        return sameKey ? EditClassification.ERRATUM : EditClassification.RECALCULATION;
    }
}
