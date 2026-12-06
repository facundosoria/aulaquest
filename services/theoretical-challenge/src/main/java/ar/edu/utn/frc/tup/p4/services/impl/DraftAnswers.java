package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.DraftLimits;
import ar.edu.utn.frc.tup.p4.dtos.contents.SaveDraftRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.validation.impl.ItemPayloadNormalizer;
import ar.edu.utn.frc.tup.p4.validation.impl.KeyCollisions;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HU47, HU7281 y HU79 - El formato y los limites de las respuestas del borrador.
 *
 * <p>Como se guarda cada respuesta (sin claves que colisionen, en snake_case y dentro de su tope)
 * y cuanto puede ocupar el borrador entero. Lo usan el guardado comun, que reemplaza todas las
 * respuestas, y la confirmacion del mago, que agrega una sola: asi las dos guardan exactamente lo
 * mismo y el cierre corrige igual las dos. El estado del intento (bloqueo, plazo, versiones) es de
 * {@link DraftService}.</p>
 */
@Component
@RequiredArgsConstructor
public class DraftAnswers {

    /** Serializacion de las respuestas. */
    private final JsonMapper mapper;

    /** Cuanto puede ocupar una respuesta y el borrador entero. */
    private final DraftLimits limits;

    /** H-06: el tipo de cada version, que fija la forma de su respuesta. */
    private final ItemVersionRepository itemVersions;

    /**
     * Las respuestas guardadas en un borrador.
     *
     * @param answersJson el texto de {@code draft_attempt.answers}, o {@code null}
     * @return las respuestas, vacio si no hay ninguna
     */
    public List<StoredAnswer> read(final String answersJson) {
        return answersJson == null ? List.of() : mapper.readValue(answersJson, new TypeReference<>() { });
    }

    /**
     * Valida el pedido completo del guardado comun y lo devuelve serializado, sin tocar el borrador
     * anterior si falla.
     *
     * @param request el pedido
     * @param allowed las versiones compuestas y presentadas
     * @param current las respuestas ya guardadas en el borrador: una que llega identica no se vuelve a validar,
     *                para que un borrador con una forma vieja no trabe el autoguardado del resto
     * @return las respuestas como texto JSON
     * @throws ResponseStatusException 400 si falta, si una version es desconocida, ajena, repetida o no
     *                                 presentada, si una respuesta no tiene la forma de su tipo, o si una
     *                                 respuesta o el borrador superan su tope
     */
    public String replaceAll(final SaveDraftRequest request, final Set<Long> allowed,
                             final List<StoredAnswer> current) {
        if (request == null || request.answers() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "answers: es obligatorio");
        }
        final Map<Long, ItemVersionEntity> versions = versionsOf(allowed);
        final Map<Long, JsonNode> saved = new HashMap<>();
        current.forEach(stored -> saved.put(stored.itemVersionId(), stored.response()));
        final Set<Long> seen = new HashSet<>();
        final List<StoredAnswer> normalized = new ArrayList<>();
        for (final StudentContentResponse.Answer answer : request.answers()) {
            if (answer == null || answer.itemVersionId() == null || !versions.containsKey(answer.itemVersionId())
                    || !seen.add(answer.itemVersionId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "answers: version desconocida, ajena, repetida o no presentada");
            }
            normalized.add(new StoredAnswer(answer.itemVersionId(),
                    normalize(answer.itemVersionId(), versions.get(answer.itemVersionId()), answer.response(),
                            saved.get(answer.itemVersionId()))));
        }
        return serialize(normalized);
    }

    /**
     * La respuesta a una version como se guarda: sin claves que colisionen, en snake_case (HU7281)
     * y dentro del tope por respuesta.
     *
     * @param itemVersionId la version que contesta, para el mensaje
     * @param response      la respuesta como llego
     * @return la respuesta normalizada
     * @throws ResponseStatusException 400 si la version no existe, si tiene claves que colisionan, si no tiene la
     *                                 forma de su tipo o si supera el tope
     */
    public JsonNode normalize(final Long itemVersionId, final JsonNode response) {
        return normalize(itemVersionId, response, null);
    }

    /**
     * H-06: igual que {@link #normalize(Long, JsonNode)}, pero una respuesta identica a la ya guardada no se vuelve a
     * validar. La usa la confirmacion del mago: reconfirmar una respuesta guardada antes de validar la forma tiene que
     * seguir siendo idempotente (HU79) y no un 400.
     *
     * @param itemVersionId la version que contesta, para el mensaje
     * @param response      la respuesta como llego
     * @param saved         la respuesta ya guardada para esta version, o {@code null} si no hay
     * @return la respuesta normalizada
     * @throws ResponseStatusException 400 si la version no existe, si tiene claves que colisionan, si no tiene la
     *                                 forma de su tipo (salvo que sea la ya guardada) o si supera el tope
     */
    public JsonNode normalize(final Long itemVersionId, final JsonNode response, final JsonNode saved) {
        final ItemVersionEntity version = versionsOf(Set.of(itemVersionId)).get(itemVersionId);
        if (version == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "answers: version desconocida, ajena, repetida o no presentada");
        }
        return normalize(itemVersionId, version, response, saved);
    }

    /**
     * H-06: la version de cada id pedido. Una version que no existe o no tiene tipo queda afuera.
     *
     * @param versions las versiones
     * @return la version de cada una que existe
     */
    private Map<Long, ItemVersionEntity> versionsOf(final Set<Long> versions) {
        final Map<Long, ItemVersionEntity> found = new HashMap<>();
        if (versions.isEmpty()) {
            return found;
        }
        for (final ItemVersionEntity version : itemVersions.findAllById(versions)) {
            if (version.getType() != null) {
                found.put(version.getId(), version);
            }
        }
        return found;
    }

    /**
     * La respuesta de una version como se guarda: normalizada, con la forma de su tipo y dentro del tope.
     *
     * @param itemVersionId la version que contesta
     * @param version       la version: su tipo y, en un Cloze, su clave
     * @param response      la respuesta como llego
     * @param saved         la respuesta ya guardada para esta version, o {@code null}: si la nueva es identica no
     *                      se valida su forma, porque ya era del borrador
     * @return la respuesta normalizada
     * @throws ResponseStatusException 400 si tiene claves que colisionan, si no tiene la forma de su tipo o si supera el tope
     */
    private JsonNode normalize(final Long itemVersionId, final ItemVersionEntity version, final JsonNode response,
                               final JsonNode saved) {
        if (KeyCollisions.present(response)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "answers: la respuesta contiene claves que colisionan");
        }
        final JsonNode normalized = ItemPayloadNormalizer.normalize(response);
        if (!normalized.equals(saved)) {
            final JsonNode criterion = version.getType() == ItemType.CLOZE && version.getCriterion() != null
                    ? mapper.readTree(version.getCriterion()) : null;
            AnswerShapes.require(itemVersionId, version.getType(), criterion, normalized);
        }
        if (mapper.writeValueAsString(normalized).length() > limits.maxResponseChars()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "answers: la respuesta a la version " + itemVersionId
                    + " supera los " + limits.maxResponseChars() + " caracteres");
        }
        return normalized;
    }

    /**
     * Las respuestas como texto JSON, si el borrador entero no supera su tope.
     *
     * @param answers las respuestas
     * @return el texto de {@code draft_attempt.answers}
     * @throws ResponseStatusException 400 si el borrador supera el tope
     */
    public String serialize(final List<StoredAnswer> answers) {
        final String json = mapper.writeValueAsString(answers);
        if (json.length() > limits.maxDraftChars()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "answers: el borrador supera los " + limits.maxDraftChars() + " caracteres");
        }
        return json;
    }

    /**
     * La respuesta guardada en {@code draft_attempt.answers}: tanto el identificador como
     * el JSON libre usan snake_case. El cierre copia esa misma forma a {@code answers_snapshot}.
     *
     * @param itemVersionId la version de pregunta que contesta
     * @param response      la respuesta parcial en JSON
     */
    public record StoredAnswer(@JsonProperty("item_version_id") Long itemVersionId, JsonNode response) {
    }
}
