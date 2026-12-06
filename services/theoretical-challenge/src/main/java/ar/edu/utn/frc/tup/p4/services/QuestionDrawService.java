package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptDrawnItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository.OriginCount;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

/**
 * Bolsa de preguntas: sortea que preguntas recibe cada intento y responde cuales recibio.
 *
 * <p>Es el unico lugar que decide "las preguntas del intento". Un contenido sin reglas de sorteo da a
 * todos todas sus preguntas, sin escribir nada, asi que todo lo que ya existia sigue igual. Con reglas,
 * el sorteo se guarda en {@code attempt_drawn_items} en la transaccion que abre el intento y desde ahi
 * leen la vista del alumno, la nota, la revision y el recalculo.</p>
 */
@Service
public class QuestionDrawService {

    /** Lo que recibio cada intento. */
    private final AttemptDrawnItemRepository drawn;

    /** Para resolver el contenido de la vista del alumno. */
    private final ContentRepository contents;

    /** La fuente de azar del sorteo. */
    private final RandomGenerator random;

    /**
     * Crea el servicio con azar no predecible.
     *
     * @param drawnItems lo que recibio cada intento
     * @param contentRepository los contenidos compuestos
     */
    @Autowired
    public QuestionDrawService(final AttemptDrawnItemRepository drawnItems, final ContentRepository contentRepository) {
        this(drawnItems, contentRepository, new SecureRandom());
    }

    /**
     * Constructor de test: permite fijar el azar.
     *
     * @param drawnItems        lo que recibio cada intento
     * @param contentRepository los contenidos compuestos
     * @param randomSource      la fuente de azar
     */
    QuestionDrawService(final AttemptDrawnItemRepository drawnItems, final ContentRepository contentRepository,
                        final RandomGenerator randomSource) {
        this.drawn = drawnItems;
        this.contents = contentRepository;
        this.random = randomSource;
    }

    /**
     * Sortea las preguntas de un intento recien abierto y las guarda, en la transaccion de la apertura.
     *
     * <p>Las fijas van siempre; de cada regla salen {@code draw_count} preguntas distintas. El intento
     * las ve en el orden con el que se compuso el contenido; el orden aleatorio de HU100 se aplica
     * despues, sobre lo recibido.</p>
     *
     * <p>Garantia de abiertas: si una regla tiene entre sus miembros preguntas que corrige el profesor
     * (segun la version que se presenta), cada intento recibe al menos una. Se sortea una entre las abiertas
     * de la regla y despues {@code draw_count - 1} entre todas las restantes. Con una sola abierta siempre
     * sale, y con {@code draw_count} 1 y abiertas el alumno recibe una abierta (K=1). El puntaje no cambia
     * (100 / K). Las fijas no cuentan: la garantia es por regla.</p>
     *
     * <p>Reparto equitativo: una regla {@code BALANCED} da las menos recibidas por las entradas del desafio,
     * sumando el desplazamiento de cada pregunta; los empates se resuelven al azar. Si antes de una entrada los
     * conteos difieren a lo sumo en 1, tomar las {@code draw_count} menores lo mantiene, asi que el reparto
     * queda parejo para cualquier {@code draw_count}, salvo en una regla con abiertas.</p>
     *
     * <p>DECISION (equipo, 21/11): en una regla {@code BALANCED} con abiertas, el reparto ya no es parejo entre
     * todas las preguntas. Se prioriza la garantia de al menos una abierta por alumno: la abierta garantizada
     * sale en todos los intentos si es la unica de la regla (con varias, la menos recibida de ellas), y solo
     * el resto de los lugares se balancea entre lo que queda. Ejemplo: 1 abierta y 3 cerradas, K=2: la abierta
     * sale en los n intentos y cada cerrada en cerca de n/3.</p>
     *
     * @param deliveryId el intento
     * @param content    el contenido vigente del desafio
     * @return las preguntas del intento, en orden
     * @throws IllegalStateException si una regla tiene menos preguntas que las que sortea
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ContentItemEntity> drawFor(final UUID deliveryId, final ContentEntity content) {
        if (!content.hasDrawRules()) {
            return content.getItems();
        }
        final Map<Long, Long> received = receivedForBalancedRules(content);
        final List<ContentItemEntity> active = content.getItems().stream().filter(item -> !item.isDeleted()).toList();
        final List<ContentItemEntity> chosen = new ArrayList<>(active.stream()
                .filter(item -> item.getDrawRule() == null).toList());
        final Map<Long, List<ContentItemEntity>> membersByRule = active.stream()
                .filter(item -> item.getDrawRule() != null)
                .collect(Collectors.groupingBy(item -> item.getDrawRule().getId(),
                        Collectors.toCollection(ArrayList::new)));
        for (final ContentDrawRuleEntity rule : content.getDrawRules()) {
            if (rule.isDeleted()) {
                continue;
            }
            // Lista propia de esta llamada: se mezcla en el lugar. Sin miembros no se llega a mezclar,
            // porque draw_count es al menos 1.
            final List<ContentItemEntity> members = membersByRule.getOrDefault(rule.getId(), List.of());
            if (members.size() < rule.getDrawCount()) {
                throw new IllegalStateException("la regla " + rule.getRuleNumber() + " del contenido " + content.getId()
                        + " tiene menos preguntas que las que sortea");
            }
            chosen.addAll(pickFromRule(members, rule, received));
        }
        chosen.sort(Comparator.comparing(ContentItemEntity::getOrder));
        final List<AttemptDrawnItemEntity> rows = new ArrayList<>();
        for (int index = 0; index < chosen.size(); index++) {
            rows.add(new AttemptDrawnItemEntity(deliveryId, chosen.get(index).getId(), index + 1));
        }
        drawn.saveAll(rows);
        return List.copyOf(chosen);
    }

    /**
     * Elige las preguntas de una regla, garantizando una abierta si la regla las tiene.
     *
     * <p>Sin abiertas entre los miembros, mezcla y toma las primeras {@code draw_count} (en una regla
     * equitativa, tras ordenar por conteo), exactamente como antes. Con abiertas, primero sortea una entre
     * ellas y despues completa con {@code draw_count - 1} de todas las restantes de la regla, otras abiertas
     * incluidas.</p>
     *
     * @param members  los miembros activos de la regla; se reordena en el lugar
     * @param rule     la regla
     * @param received lo recibido por pregunta de origen, solo para las reglas equitativas
     * @return las {@code draw_count} preguntas elegidas
     */
    private List<ContentItemEntity> pickFromRule(final List<ContentItemEntity> members,
                                                 final ContentDrawRuleEntity rule,
                                                 final Map<Long, Long> received) {
        final List<ContentItemEntity> open = members.stream()
                .filter(item -> item.getItemVersion().getType().needsTeacherReview())
                .collect(Collectors.toCollection(ArrayList::new));
        final List<ContentItemEntity> picked = new ArrayList<>();
        if (!open.isEmpty()) {
            arrange(open, rule, received);
            final ContentItemEntity guaranteed = open.getFirst();
            picked.add(guaranteed);
            members.remove(guaranteed);
        }
        arrange(members, rule, received);
        picked.addAll(members.subList(0, rule.getDrawCount() - picked.size()));
        return picked;
    }

    /**
     * Mezcla las preguntas y, en una regla equitativa, las ordena por conteo efectivo ascendente.
     *
     * @param items    las preguntas; se reordena en el lugar
     * @param rule     la regla
     * @param received lo recibido por pregunta de origen
     */
    private void arrange(final List<ContentItemEntity> items, final ContentDrawRuleEntity rule,
                         final Map<Long, Long> received) {
        Collections.shuffle(items, random);
        if (rule.isBalanced()) {
            // List.sort es estable: entre las que empatan queda el orden de la mezcla.
            items.sort(Comparator.comparingLong(item -> item.effectiveCount(received)));
        }
    }

    /**
     * Reparto equitativo: cuantas entradas del desafio recibieron cada pregunta de origen.
     *
     * <p>Solo si el contenido tiene una regla equitativa: antes de contar bloquea esas reglas, asi dos entradas
     * simultaneas cuentan de a una. Sin reglas equitativas no bloquea ni consulta nada.</p>
     *
     * @param content el contenido vigente, ya bloqueado en modo compartido por la apertura o el cierre
     * @return lo recibido por pregunta de origen; vacio si no hay reglas equitativas
     */
    private Map<Long, Long> receivedForBalancedRules(final ContentEntity content) {
        if (!content.hasBalancedRules()) {
            return Map.of();
        }
        contents.lockRulesByMode(content.getId(), DistributionMode.BALANCED);
        return drawn.countReceivedByOrigin(content.getChallengeId()).stream()
                .collect(Collectors.toMap(OriginCount::originItemId, OriginCount::received));
    }

    /**
     * Las preguntas que recibio un intento, en el orden en que se le muestran.
     *
     * @param deliveryId el intento
     * @param content    el contenido del intento
     * @return todas las del contenido si no tiene reglas; si las tiene, las que salieron en el sorteo
     * @throws IllegalStateException si el contenido tiene reglas y el intento no tiene sorteo
     */
    public List<ContentItemEntity> questionsOf(final UUID deliveryId, final ContentEntity content) {
        if (!content.hasDrawRules()) {
            return content.getItems();
        }
        final List<AttemptDrawnItemEntity> rows = drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(deliveryId);
        if (rows.isEmpty()) {
            throw new IllegalStateException("el intento " + deliveryId + " no tiene sorteo de preguntas");
        }
        return questionsFrom(deliveryId, content, rows);
    }

    /**
     * Las preguntas que recibio un intento, solo si el sorteo ya esta guardado. No sortea ni escribe nada.
     *
     * <p>Lo usa el criterio de revision docente del cierre en los caminos que hoy no sortean (un despacho
     * sin borrador, una entrega sin respuestas): si el intento nunca sorteo, no hay preguntas que consultar
     * y el cierre mantiene lo que hacia antes.</p>
     *
     * @param deliveryId el intento
     * @param content    el contenido del intento
     * @return todas las del contenido si no tiene reglas; si las tiene y el sorteo esta guardado, las que
     *         salieron; vacio si las tiene y el intento nunca sorteo
     */
    @Transactional(readOnly = true)
    public Optional<List<ContentItemEntity>> questionsIfDrawn(final UUID deliveryId, final ContentEntity content) {
        if (!content.hasDrawRules()) {
            return Optional.of(content.getItems());
        }
        final List<AttemptDrawnItemEntity> rows = drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(deliveryId);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(questionsFrom(deliveryId, content, rows));
    }

    /**
     * Resuelve las filas del sorteo contra las preguntas del contenido, en el orden del sorteo.
     *
     * @param deliveryId el intento, para el mensaje de error
     * @param content    el contenido del intento
     * @param rows       las filas guardadas del sorteo
     * @return las preguntas recibidas
     * @throws IllegalStateException si una fila nombra una pregunta que no es del contenido
     */
    private static List<ContentItemEntity> questionsFrom(final UUID deliveryId, final ContentEntity content,
                                                         final List<AttemptDrawnItemEntity> rows) {
        final Map<Long, ContentItemEntity> byId = content.getItems().stream()
                .collect(Collectors.toMap(ContentItemEntity::getId, Function.identity()));
        return rows.stream().map(row -> {
            final ContentItemEntity item = byId.get(row.getContentItemId());
            if (item == null) {
                throw new IllegalStateException("el sorteo del intento " + deliveryId + " nombra una pregunta ajena");
            }
            return item;
        }).toList();
    }

    /**
     * Las preguntas con las que se corrige el cierre de un intento.
     *
     * <p>El despacho de HU16 puede cerrar un intento que nunca se abrio: no tiene sorteo y se sortea
     * ahora, en la transaccion del cierre, para que la nota y la revision usen las mismas preguntas.</p>
     *
     * @param deliveryId el intento
     * @param content    el contenido del intento
     * @return las preguntas del intento, en orden
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ContentItemEntity> questionsForClosure(final UUID deliveryId, final ContentEntity content) {
        if (content.hasDrawRules() && drawn.findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(deliveryId).isEmpty()) {
            return drawFor(deliveryId, content);
        }
        return questionsOf(deliveryId, content);
    }

    /**
     * Las versiones que recibio un intento, para la vista del alumno.
     *
     * @param deliveryId el intento
     * @param contentId  el contenido del intento
     * @return vacio si el contenido no tiene reglas (recibe todas); si las tiene, las versiones en orden
     */
    @Transactional(readOnly = true)
    public Optional<List<Long>> drawnVersionIds(final UUID deliveryId, final UUID contentId) {
        final ContentEntity content = contents.findById(contentId).orElseThrow(() ->
                new IllegalStateException("el intento " + deliveryId + " apunta a un contenido que no existe"));
        if (!content.hasDrawRules()) {
            return Optional.empty();
        }
        return Optional.of(questionsOf(deliveryId, content).stream()
                .map(item -> item.getItemVersion().getId()).toList());
    }
}
