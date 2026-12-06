package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * Corrige emparejamiento aleatorio (HU41) delegando en {@link MatchingCorrector}:
 * {@code RandomMatchingGenerator} (HU37) arma {@code criterion.pairs} con el
 * mismo contrato {@code left}/{@code right} de {@link ItemType#MATCHING}, asi
 * que el mismo puntaje parcial por par aplica sin reimplementarlo.
 *
 * <p><strong>Por que no tiene un criterio propio:</strong> el emparejamiento aleatorio no
 * define una regla de correccion distinta. Solo cambia de donde salen los pares (los arma
 * el generador, no el profesor); una vez armados, corregirlos es exactamente emparejar. Una
 * segunda implementacion del puntaje parcial por par duplicaria la de {@link MatchingCorrector}
 * y habria que mantenerlas en paralelo.</p>
 *
 * <p>No hay un {@code criterion} propio escrito a mano por un profesor (HU37):
 * cada par ya trae, ademas de {@code left}/{@code right}, el
 * {@code source_item_version_id} de la pregunta de respuesta corta de origen, para
 * trazabilidad; {@link MatchingCorrector} lo ignora porque solo lee
 * {@code left}/{@code right}.</p>
 */
@Component
@RequiredArgsConstructor
public class RandomMatchingCorrector implements Corrector {

    /** El corrector de emparejar (HU32), reusado tal cual para el mismo contrato de pares. */
    private final MatchingCorrector matching;

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return el {@link ItemType} soportado
     */
    @Override
    public ItemType supportedType() {
        return ItemType.RANDOM_MATCHING;
    }

    /**
     * Delega la correccion en {@link MatchingCorrector}: mismo contrato de {@code pairs}.
     *
     * @param criterion trae {@code pairs}, cada uno con {@code left} y {@code right} (HU37)
     * @param response  trae {@code pairs} con la misma forma
     * @return pares acertados sobre pares generados, de 0 a 1
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        return matching.score(criterion, response);
    }
}
