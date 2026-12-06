package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.grading.RoscoPolicy;
import ar.edu.utn.frc.tup.p4.grading.SeenResponseTranslator;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.GradingResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Corrige una entrega completa contra la clave de cada pregunta (HU32).
 *
 * <p>Por pregunta, lo obtenido es {@code puntos x fraccion acertada}, redondeado
 * {@code HALF_UP} a 2 decimales. La nota es la suma de lo obtenido: no hace falta
 * normalizar porque CI-69 garantiza que los puntos de un contenido suman 100,00.</p>
 *
 * <p>Una pregunta con penalizacion ({@code scoring.floor = -100}) le resta al alumno
 * hasta lo que vale si la contesta mal: su fraccion llega a -1 y lo obtenido, a
 * menos sus puntos. Con eso la suma puede quedar por debajo de 0, asi que la nota se
 * recorta a 0..100, que es el rango que el motor espera en {@code CHALLENGE_CORRECTED}.
 * El detalle por pregunta no se recorta: el profesor ve donde resto.</p>
 *
 * <p>No calcula el aprobado: el umbral lo conoce el G09. Nosotros devolvemos la nota
 * y el decide si con eso aprueba.</p>
 *
 * <p>Las respuestas son las del borrador de HU47: un arreglo
 * {@code [{item_version_id, response}]}. Se cruzan con las preguntas por
 * {@code item_version_id}, que es unico dentro de un contenido. Una pregunta sin
 * respuesta, o con una respuesta mal formada, obtiene cero sin romper al resto
 * (HU32-CA8).</p>
 *
 * <p>Una pregunta de un tipo sin {@link Corrector}, en cambio, no se pone en cero: la
 * correccion falla de forma explicita y queda en el log (HU41-CA3).</p>
 *
 * <p>Una calculada (HU38) se corrige con el sorteo guardado de ese intento; si no
 * lo tiene, la correccion tambien falla de forma explicita en vez de poner una nota
 * inventada (#3100).</p>
 *
 * <p>CI-68 (HU52): cada pregunta se corrige con el criterio de su version <strong>vigente</strong>,
 * no con el de la version que vio el alumno. La respuesta se sigue cruzando por la version
 * vista, y se traduce a la vigente con {@link SeenResponseTranslator}. Hoy la aplican el cierre
 * del intento ({@link #grade}) y la confirmacion del mago ({@link #scoreQuestion}, HU79). El
 * recalculo de HU53 usa {@link #scoreAtVersion} con la clave congelada de cada pedido,
 * conservando la misma traduccion de respuestas y los sorteos originales.</p>
 */
@Slf4j
@Service
public class GradingService {

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_SCALE = 2;

    /** Mensaje del 500 sin sorteo: sin ids internos, que van solo al log. */
    private static final String NO_DRAW = "No se puede corregir: falta el sorteo de una pregunta calculada del intento";

    /** Un corrector por tipo, indexado para el despacho. */
    private final Map<ItemType, Corrector> correctorsByType;

    /** Para leer las respuestas y las claves, guardadas como texto JSON. */
    private final JsonMapper mapper;

    /** El sorteo de cada pregunta calculada del intento (HU38, #3100). */
    private final CalculatedDrawService draws;

    /**
     * Arma el despacho por tipo y falla al arrancar si a algun {@link ItemType}
     * autocorregible le falta su {@link Corrector}.
     *
     * @param correctors  todos los {@link Corrector} que Spring conoce
     * @param jsonMapper  el mapper de la aplicacion
     * @param drawService los sorteos de las preguntas calculadas
     * @throws IllegalStateException si algun tipo autocorregible no tiene corrector
     */
    @Autowired
    public GradingService(final List<Corrector> correctors, final JsonMapper jsonMapper,
                          final CalculatedDrawService drawService) {
        this(correctors, jsonMapper, drawService, true);
    }

    /**
     * Constructor de test: permite armar el servicio con un subconjunto de
     * correctores, sin la garantia de completitud.
     *
     * <p>Visibilidad de paquete a proposito: no es API de produccion. La
     * garantia de completitud ya la ejercita cualquier {@code @SpringBootTest}
     * real, asi que un test que solo quiere calificar un puñado de tipos no
     * necesita conocer a los demas para instanciar esta clase.</p>
     *
     * @param correctors      los {@link Corrector} que le interesan al test
     * @param jsonMapper      el mapper de la aplicacion
     * @param drawService     los sorteos de las preguntas calculadas; nunca {@code null},
     *                        para que una calculada no se corrija sin su sorteo
     * @param requireComplete si {@code true}, falla si falta algun {@link ItemType} autocorregible
     * @throws IllegalStateException si {@code requireComplete} es {@code true} y falta algun tipo
     */
    GradingService(final List<Corrector> correctors, final JsonMapper jsonMapper,
                   final CalculatedDrawService drawService, final boolean requireComplete) {
        this.correctorsByType = correctors.stream()
                .collect(Collectors.toMap(Corrector::supportedType, Function.identity()));
        if (requireComplete) {
            // Un tipo que corrige un profesor (HU13) no tiene Corrector y no le falta:
            // su contenido se compone DEFERRED y este servicio deja ese item pendiente.
            final Set<ItemType> missing = EnumSet.allOf(ItemType.class);
            missing.removeIf(ItemType::needsTeacherReview);
            missing.removeAll(correctorsByType.keySet());
            if (!missing.isEmpty()) {
                throw new IllegalStateException("Falta un Corrector para: " + missing);
            }
        }
        this.mapper = jsonMapper;
        this.draws = Objects.requireNonNull(drawService, "drawService");
    }

    /**
     * Corrige todas las preguntas de un contenido con las respuestas de un intento.
     *
     * @param content     el contenido compuesto, con sus preguntas y sus puntos
     * @param answersJson las respuestas del borrador como texto JSON, o {@code null}
     * @param deliveryId  el intento: de ahi sale el sorteo de las preguntas calculadas
     * @return detalle por pregunta; nota null si al menos una requiere correccion humana
     * @throws ResponseStatusException 500 si alguna pregunta es de un tipo sin {@link Corrector} (HU41-CA3)
     *                                 o si una calculada no tiene sorteo en ese intento (HU38, #3100)
     */
    public GradingResult grade(final ContentEntity content, final String answersJson, final UUID deliveryId) {
        return grade(content, content.getItems(), answersJson, deliveryId);
    }

    /**
     * Bolsa de preguntas: corrige solo las preguntas que recibio el intento. Las que no le tocaron
     * no entran ni en lo obtenido ni en lo posible.
     *
     * @param content     el contenido compuesto
     * @param questions   las preguntas del intento, todas del contenido
     * @param answersJson las respuestas del borrador como texto JSON, o {@code null}
     * @param deliveryId  el intento: de ahi sale el sorteo de las preguntas calculadas
     * @return detalle por pregunta recibida; nota null si al menos una requiere correccion humana
     * @throws ResponseStatusException 500 como {@link #grade(ContentEntity, String, UUID)}
     */
    public GradingResult grade(final ContentEntity content, final List<ContentItemEntity> questions,
                               final String answersJson, final UUID deliveryId) {
        final Map<Long, JsonNode> responses = responsesByVersion(answersJson);
        final List<GradingResult.ItemScore> scores = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO.setScale(POINTS_SCALE);
        // D-G: la nota es lo obtenido sobre lo posible, no sobre un 100 fijo.
        BigDecimal possible = BigDecimal.ZERO;
        for (final ContentItemEntity item : questions) {
            // Quien corrige lo decide la version vista: es la que fijo el modo del contenido (CI-73)
            // y el estado de la evaluacion; con la vigente, una abierta convertida quedaria sin cola.
            if (item.getItemVersion().getType().needsTeacherReview()) {
                scores.add(new GradingResult.ItemScore(item.getId(), item.getPoints(), null));
                continue;
            }
            possible = possible.add(item.getPoints());
            final JsonNode response = responses.getOrDefault(item.getItemVersion().getId(), MissingNode.getInstance());
            final BigDecimal fraction = fractionOf(content, item, response, deliveryId);
            final BigDecimal obtained = item.getPoints().multiply(fraction).setScale(POINTS_SCALE, RoundingMode.HALF_UP);
            scores.add(new GradingResult.ItemScore(item.getId(), item.getPoints(), obtained));
            total = total.add(obtained);
        }
        final boolean pending = scores.stream().anyMatch(score -> score.obtained() == null);
        return new GradingResult(pending ? null : GradeConsolidator.normalize(total, possible), List.copyOf(scores));
    }

    /**
     * HU79: la fraccion que obtiene una sola pregunta, con el mismo corrector y la misma clave que
     * usa {@link #grade} al cerrar el intento: las dos pasan por la misma regla de CI-68 (HU52), asi
     * que lo que se le informa al alumno al confirmar coincide con la nota del cierre.
     *
     * <p>Para que no cambie la clave entre la confirmacion y el cierre (HU52, opcion C elegida por el
     * grupo), no se puede editar la correccion de una pregunta que un intento abierto ya confirmo
     * ({@code WizardContentGuard}), y la confirmacion corrige con la pregunta bloqueada en modo
     * compartido ({@code WizardAttemptService}). Repetir una confirmacion de un intento ya cerrado
     * devuelve lo que quedo en la nota, sin volver a corregir.</p>
     *
     * @param content       el contenido del intento
     * @param itemVersionId la version de la pregunta dentro del contenido
     * @param response      la respuesta, ya normalizada como se guarda
     * @param deliveryId    el intento: de ahi sale el sorteo de las calculadas
     * @return la fraccion obtenida, de 0 a 1 (o el piso de la pregunta)
     * @throws ResponseStatusException 404 si la version no es de ese contenido
     */
    public BigDecimal scoreQuestion(final ContentEntity content, final Long itemVersionId, final JsonNode response,
                                    final UUID deliveryId) {
        final ContentItemEntity item = content.getItems().stream()
                .filter(candidate -> candidate.getItemVersion().getId().equals(itemVersionId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "la pregunta " + itemVersionId + " no es del contenido"));
        return fractionOf(content, item, response, deliveryId);
    }

    /**
     * CI-68 (HU52) - La fraccion de una pregunta que corrige el servicio, con el criterio de su
     * version vigente. Es el unico lugar donde se aplica la regla, para que el cierre ({@link #grade})
     * y la confirmacion del mago ({@link #scoreQuestion}) no puedan dar notas distintas.
     *
     * <p>La respuesta se dio sobre la version vista. Si la pregunta cambio de tipo despues, contesta
     * otra pregunta y obtiene 0: no hay una clave vigente con la que compararla.</p>
     *
     * @param content    el contenido, para el log
     * @param item       la pregunta del contenido; su version es la que vio el alumno
     * @param given      la respuesta guardada, sobre la version vista
     * @param deliveryId el intento: de ahi sale el sorteo de las calculadas
     * @return la fraccion obtenida, de 0 a 1 (o el piso de la pregunta)
     * @throws ResponseStatusException 500 si el tipo no tiene {@link Corrector} o una calculada no tiene sorteo
     */
    private BigDecimal fractionOf(final ContentEntity content, final ContentItemEntity item, final JsonNode given,
                                  final UUID deliveryId) {
        return scoreAtVersion(content, item, item.getItemVersion().gradingVersion(), given, deliveryId);
    }

    /**
     * HU53: usa una clave congelada en el pedido, con la traduccion y sorteo originales de HU52.
     * @param content contenido original
     * @param item pregunta vista
     * @param current version inmutable que corresponde a este pedido
     * @param given respuesta guardada
     * @param deliveryId intento del sorteo
     * @return fraccion automatica
     */
    public BigDecimal scoreAtVersion(final ContentEntity content, final ContentItemEntity item,
                                     final ItemVersionEntity current, final JsonNode given, final UUID deliveryId) {
        final ItemVersionEntity seen = item.getItemVersion();
        if (current.getType() != seen.getType()) {
            log.info("[HU52] La pregunta cambio de tipo despues de mostrarse: obtiene 0 | contentId={} "
                    + "seenVersionId={} currentVersionId={}", content.getId(), seen.getId(), current.getId());
            return BigDecimal.ZERO;
        }
        final Resolved resolved = resolve(content, seen, current, given, deliveryId);
        return correctorFor(content, resolved.key()).score(RoscoPolicy.forGrading(resolved.key().getType().name(),
                read(resolved.key().getPayload()), resolved.criterion()), resolved.response());
    }

    /**
     * HU74 (tarea #8195) - La clave y la respuesta tal como las usa la correccion, para que la revision
     * del alumno muestre lo mismo con lo que se puntuo: la clave de la version que corrigio (CI-68),
     * con el sorteo del intento en una calculada, y la respuesta traducida a esa version.
     *
     * @param content    el contenido, para el log
     * @param item       la pregunta del contenido
     * @param given      la respuesta guardada sobre la version vista
     * @param deliveryId el intento: de ahi sale el sorteo de las calculadas
     * @return la clave y la respuesta; vacio si la pregunta cambio de tipo despues de mostrarse, porque
     *         entonces no hay una clave con la que comparar (obtuvo 0, ver {@link #fractionOf})
     * @throws ResponseStatusException 500 si es calculada y no tiene sorteo
     */
    public Optional<KeyedAnswer> keyedAnswer(final ContentEntity content, final ContentItemEntity item,
                                             final JsonNode given, final UUID deliveryId) {
        final ItemVersionEntity seen = item.getItemVersion();
        final ItemVersionEntity current = seen.gradingVersion();
        if (current.getType() != seen.getType()) {
            return Optional.empty();
        }
        final Resolved resolved = resolve(content, seen, current, given, deliveryId);
        return Optional.of(new KeyedAnswer(resolved.key(), resolved.criterion(), resolved.response()));
    }

    /**
     * HU74 (tarea #8195) - Las respuestas guardadas de una entrega, por version de pregunta.
     *
     * @param answersJson el arreglo {@code [{item_version_id, response}]} congelado en la evaluacion
     * @return la respuesta de cada version contestada; vacio si el texto no se puede leer
     */
    public Map<Long, JsonNode> savedResponses(final String answersJson) {
        return responsesByVersion(answersJson);
    }

    /**
     * La clave de una pregunta lista para un corrector y la respuesta sobre esa misma version.
     *
     * @param content    el contenido, para el log
     * @param seen       la version que vio el alumno
     * @param current    la version vigente, del mismo tipo que la vista
     * @param given      la respuesta guardada sobre la version vista
     * @param deliveryId el intento
     * @return la version de la clave, su criterio con el sorteo y la respuesta traducida
     */
    private Resolved resolve(final ContentEntity content, final ItemVersionEntity seen, final ItemVersionEntity current,
                             final JsonNode given, final UUID deliveryId) {
        final ItemVersionEntity key = keyFor(content, seen, current);
        // Sin edicion posterior la respuesta ya esta sobre la version de la clave: corregir como siempre.
        final JsonNode response = key.equals(seen) ? given
                : SeenResponseTranslator.toCurrent(key.getType(), read(seen.getPayload()), read(key.getPayload()), given);
        return new Resolved(key, criterionFor(seen, key, deliveryId), response);
    }

    /**
     * La clave de una pregunta y la respuesta que se le compara.
     *
     * @param version   la version con cuya clave se corrigio
     * @param criterion la clave, con el sorteo del intento si la pregunta es calculada
     * @param response  la respuesta del alumno, sobre la version de la clave
     */
    public record KeyedAnswer(ItemVersionEntity version, JsonNode criterion, JsonNode response) {
    }

    private record Resolved(ItemVersionEntity key, JsonNode criterion, JsonNode response) {
    }

    /**
     * CI-68 (HU52) - La version con cuya clave se corrige una pregunta del mismo tipo: la vigente,
     * salvo que la respuesta no se pueda leer sobre ella.
     *
     * <p>Un tipo sin ids de opcion (palabra perdida, cloze, arrastrar y soltar, calculadas...)
     * guarda la respuesta por posicion o contra el sorteo de lo que vio el alumno, sin una
     * identidad que permita llevarla a otra version. Si la edicion cambio eso, aplicar la clave
     * vigente leeria la respuesta sobre opciones distintas: una respuesta correcta podria dar 0 y
     * una incorrecta, puntaje completo. Ahi se corrige con la version vista, la unica sobre la que
     * la respuesta tiene sentido.</p>
     *
     * @param content el contenido, para el log
     * @param seen    la version que vio el alumno
     * @param current la version vigente, del mismo tipo
     * @return {@code current} si la respuesta se puede leer sobre ella; {@code seen} si no
     */
    private ItemVersionEntity keyFor(final ContentEntity content, final ItemVersionEntity seen,
                                     final ItemVersionEntity current) {
        if (current.equals(seen)
                || SeenResponseTranslator.carriesOver(current.getType(), read(seen.getPayload()), read(current.getPayload()))) {
            return current;
        }
        log.info("[HU52] La edicion cambio las opciones de un tipo sin ids: se corrige con la version vista | "
                + "contentId={} seenVersionId={} currentVersionId={}", content.getId(), seen.getId(), current.getId());
        return seen;
    }

    /**
     * La clave con la que se corrige una pregunta: la de la version vigente (CI-68). En una
     * calculada, esa clave mas el sorteo del intento: los valores en {@code values} y, en la
     * opcion multiple, las opciones en {@code options}. Asi el corrector sigue siendo una
     * funcion pura de {@code (criterion, response)}.
     *
     * <p>El sorteo es el de la version vista: el alumno respondio sobre esos valores y esas
     * opciones. La formula y la tolerancia, en cambio, son las vigentes.</p>
     *
     * <p>Sin sorteo la correccion falla en vez de poner un cero o sortear de nuevo: el
     * alumno respondio sobre unos valores y corregir con otros daria una nota inventada.
     * El sorteo se crea al abrir el intento, asi que faltar es un dato roto, no un caso
     * normal (#3100).</p>
     *
     * @param seen       la version que vio el alumno, la del sorteo
     * @param current    la version vigente, la de la clave
     * @param deliveryId el intento
     * @return la clave lista para el corrector
     * @throws ResponseStatusException 500 si es calculada y no tiene sorteo
     */
    private JsonNode criterionFor(final ItemVersionEntity seen, final ItemVersionEntity current,
                                  final UUID deliveryId) {
        final JsonNode criterion = read(current.getCriterion());
        if (!current.getType().isCalculated()) {
            return criterion;
        }
        final Long versionId = seen.getId();
        final Optional<CalculatedDrawResult> draw = deliveryId == null ? Optional.empty() : draws.find(deliveryId, versionId);
        if (draw.isEmpty() || !criterion.isObject()) {
            log.error("[HU38] Correccion abortada: la pregunta calculada no tiene sorteo | deliveryId={} itemVersionId={}",
                    deliveryId, versionId);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, NO_DRAW);
        }
        final ObjectNode withDraw = (ObjectNode) criterion.deepCopy();
        draw.get().writeInto(withDraw);
        return withDraw;
    }

    /**
     * El corrector del tipo de una pregunta, o un fallo explicito si no hay (HU41-CA3).
     *
     * @param content el contenido que se esta corrigiendo, para el log
     * @param version la version con la que se corrige
     * @return el corrector registrado para su tipo
     * @throws ResponseStatusException 500 si el tipo no tiene {@link Corrector}
     */
    private Corrector correctorFor(final ContentEntity content, final ItemVersionEntity version) {
        final ItemType type = version.getType();
        final Corrector corrector = correctorsByType.get(type);
        if (corrector == null) {
            log.error("[HU41] Correccion abortada: no hay Corrector para el tipo {} | contentId={} itemVersionId={}",
                    type, content.getId(), version.getId());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "No hay un Corrector registrado para el tipo " + type
                            + " (itemVersionId=" + version.getId() + ")");
        }
        return corrector;
    }

    /**
     * Indexa las respuestas por la version de pregunta que contestan.
     *
     * @param answersJson el arreglo {@code [{item_version_id, response}]}, o {@code null}
     * @return las respuestas por {@code item_version_id}; vacio si el texto esta mal formado
     */
    private Map<Long, JsonNode> responsesByVersion(final String answersJson) {
        final Map<Long, JsonNode> responses = new HashMap<>();
        final JsonNode answers = read(answersJson);
        if (!answers.isArray()) {
            return responses;
        }
        for (final JsonNode answer : answers) {
            final JsonNode version = answer.path("item_version_id");
            if (version.canConvertToLong()) {
                responses.putIfAbsent(version.asLong(), answer.path("response"));
            }
        }
        return responses;
    }

    /**
     * Lee un texto JSON sin lanzar.
     *
     * @param json el texto, o {@code null}
     * @return el arbol, o un nodo ausente si no hay texto o esta mal formado
     */
    private JsonNode read(final String json) {
        if (json == null) {
            return MissingNode.getInstance();
        }
        try {
            return mapper.readTree(json);
        } catch (JacksonException ex) {
            return MissingNode.getInstance();
        }
    }
}
