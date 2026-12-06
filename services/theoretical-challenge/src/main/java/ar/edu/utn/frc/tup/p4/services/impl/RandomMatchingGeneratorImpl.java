package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.GeneratedRandomMatching;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.RandomMatchingGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Implementacion del generador de emparejamiento aleatorio (HU37).
 *
 * <p>El {@code right} de cada pregunta de origen es la primera respuesta
 * valida de su {@code criterion.answers}: la que el profesor cargo como
 * principal al dar de alta esa pregunta de respuesta corta. El orden visible
 * de {@code right} se sortea aparte del de {@code left}, para que no queden
 * alineados por posicion; la clave real vive en {@code criterion.pairs},
 * ajena a ese orden visible.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RandomMatchingGeneratorImpl implements RandomMatchingGenerator {

    /** Repositorio de items para leer el banco del profesor. */
    private final ItemRepository itemRepository;

    /** Para leer el {@code criterion} de cada pregunta de origen, guardado como texto JSON. */
    private final ObjectMapper objectMapper;

    /** Cantidad minima de pares para que el emparejamiento tenga sentido. */
    private static final int MIN_QUANTITY = 1;

    /**
     * {@inheritDoc}
     */
    @Override
    public GeneratedRandomMatching generate(final String authorId, final int quantity) {
        if (quantity < MIN_QUANTITY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cantidad debe ser mayor a cero");
        }

        final List<ItemEntity> candidates = shortAnswerCandidates(authorId);
        if (candidates.size() < quantity) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "no hay suficientes preguntas de respuesta corta activas: se pidieron " + quantity
                            + " y el banco tiene " + candidates.size());
        }

        Collections.shuffle(candidates);
        final List<ItemEntity> selected = candidates.subList(0, quantity);

        final List<Integer> rightOrder = new ArrayList<>();
        for (int i = 0; i < quantity; i++) {
            rightOrder.add(i);
        }
        Collections.shuffle(rightOrder);

        return build(selected, rightOrder);
    }

    /**
     * Los items activos del profesor cuya version vigente es de respuesta corta.
     *
     * <p>Solo los del banco: una copia de un contenido (HU50) repetiria la pregunta
     * original y el emparejamiento podria salir con dos filas iguales. Tampoco las preguntas unicas de un
     * cuestionario ({@code in_bank = false}): no son del banco del profesor, asi que no se reusan en otro desafio.</p>
     *
     * @param authorId el profesor dueno del banco
     * @return los items candidatos, en una lista mutable propia
     */
    private List<ItemEntity> shortAnswerCandidates(final String authorId) {
        final List<ItemEntity> items = new ArrayList<>(
                itemRepository.findAllByAuthorIdAndDeletedAtIsNullAndSourceItemIdIsNull(authorId));
        items.removeIf(item -> !item.isInBank() || item.getLatestVersion() == null
                || item.getLatestVersion().getType() != ItemType.SHORT_ANSWER);
        return items;
    }

    /**
     * Arma el payload (left/right visibles) y el criterion (pares con su origen) del emparejamiento.
     *
     * @param selected   las preguntas de respuesta corta elegidas, en el orden del lado izquierdo
     * @param rightOrder una permutacion de {@code [0, selected.size())} para el orden visible del lado derecho
     * @return el payload y el criterion generados
     */
    private GeneratedRandomMatching build(final List<ItemEntity> selected, final List<Integer> rightOrder) {
        final JsonNodeFactory factory = JsonNodeFactory.instance;
        final List<String> answers = new ArrayList<>();
        final ArrayNode left = factory.arrayNode();
        for (final ItemEntity item : selected) {
            final ItemVersionEntity version = item.getLatestVersion();
            left.add(version.getStatement());
            answers.add(firstAnswer(version));
        }

        final ArrayNode right = factory.arrayNode();
        final ArrayNode pairs = factory.arrayNode();
        for (int leftIndex = 0; leftIndex < selected.size(); leftIndex++) {
            right.add(answers.get(rightOrder.get(leftIndex)));

            final ObjectNode pair = factory.objectNode();
            pair.put("left", selected.get(leftIndex).getLatestVersion().getStatement());
            pair.put("right", answers.get(leftIndex));
            pair.put("source_item_version_id", selected.get(leftIndex).getLatestVersion().getId());
            pairs.add(pair);
        }

        final ObjectNode payload = factory.objectNode();
        payload.set("left", left);
        payload.set("right", right);

        final ObjectNode criterion = factory.objectNode();
        criterion.set("pairs", pairs);

        return new GeneratedRandomMatching(payload, criterion);
    }

    /**
     * La primera respuesta valida del criterion de una pregunta de respuesta corta.
     *
     * @param version la version de respuesta corta de origen
     * @return el texto de su primera respuesta aceptada
     */
    private String firstAnswer(final ItemVersionEntity version) {
        final JsonNode criterion = objectMapper.readTree(version.getCriterion());
        return criterion.path("answers").get(0).asText();
    }
}
