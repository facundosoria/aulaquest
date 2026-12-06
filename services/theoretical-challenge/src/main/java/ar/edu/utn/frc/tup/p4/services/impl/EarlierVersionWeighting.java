package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * QA H-01: a que versiones anteriores del cuestionario llega la ponderacion de la version vigente.
 *
 * <p>Cada guardado del compositor crea una version nueva y conserva la anterior mientras tenga entregas. Una
 * version anterior recibe la ponderacion vigente si tiene exactamente las mismas preguntas: cada una, copia de
 * una distinta del vigente ({@link EarlierQuestionCopies}), y estan todas. Una version con bolsa no se toca: su
 * total depende de las reglas. Una con un intento abierto se aplaza: el alumno ya vio sus puntajes (V6), y el
 * barrido ({@link EarlierVersionPointsSync}) se la aplica cuando se cierra.</p>
 */
@Component
@RequiredArgsConstructor
public class EarlierVersionWeighting {

    /** Las copias anteriores de cada pregunta, en versiones con intentos. */
    private final EarlierQuestionCopies earlierCopies;

    /** Las versiones del desafio. */
    private final ContentRepository contents;

    /** Los intentos abiertos de cada version. */
    private final DraftAttemptRepository drafts;

    /**
     * Las versiones anteriores que alcanza una ponderacion de la vigente.
     *
     * @param now      las que se cambian ya, con el puntaje nuevo de cada pregunta por su {@code itemVersionId}
     * @param deferred las que tienen un intento abierto y se cambian cuando se cierre
     */
    public record Reach(Map<ContentEntity, Map<Long, BigDecimal>> now, List<ContentEntity> deferred) {

        /** @return {@code true} si no alcanza ninguna version anterior */
        public boolean isEmpty() {
            return now.isEmpty() && deferred.isEmpty();
        }
    }

    /**
     * Las versiones anteriores a las que llegan los puntajes pedidos para la vigente. Solo si se edita la
     * vigente: un pedido sobre una version vieja cambia solo esa.
     *
     * @param content   la version que se edita
     * @param requested el puntaje pedido de cada pregunta suya, por su {@code itemVersionId}
     * @param lock      {@code true} al guardar, para bloquear cada version como la que se edita
     * @return las versiones alcanzadas; vacio si no es la vigente o ninguna cambia
     */
    public Reach reach(final ContentEntity content, final Map<Long, BigDecimal> requested, final boolean lock) {
        final Map<ContentEntity, Map<Long, BigDecimal>> now = new LinkedHashMap<>();
        final List<ContentEntity> deferred = new ArrayList<>();
        if (content.getChallengeId() == null || !isLatest(content)) {
            return new Reach(now, deferred);
        }
        final Map<Long, Long> latestVersionOfCopy = latestVersionOfEachCopy(content);
        if (latestVersionOfCopy.isEmpty()) {
            return new Reach(now, deferred);
        }
        final int count = activeQuestions(content).size();
        for (final ContentEntity older : earlierVersions(content, lock)) {
            final Map<Long, BigDecimal> points = pointsFor(older, latestVersionOfCopy, requested, count);
            if (points.isEmpty() || !changes(older, points)) {
                continue;
            }
            if (hasOpenAttempt(older.getId())) {
                deferred.add(older);
            } else {
                now.put(older, points);
            }
        }
        return new Reach(now, deferred);
    }

    /**
     * Las otras versiones activas del desafio, sin bolsa.
     *
     * @param content la version vigente
     * @param lock    {@code true} para bloquear cada una
     * @return las versiones anteriores que podrian recibir la ponderacion
     */
    private List<ContentEntity> earlierVersions(final ContentEntity content, final boolean lock) {
        final List<ContentEntity> earlier = new ArrayList<>();
        for (final UUID otherId : contents.findActiveIdsByChallengeIdAndOrganizationId(
                content.getChallengeId(), content.getOrganizationId())) {
            if (otherId.equals(content.getId())) {
                continue;
            }
            (lock ? contents.lockById(otherId) : contents.findById(otherId))
                    .filter(found -> found.getDeletedAt() == null && !found.hasDrawRules())
                    .ifPresent(earlier::add);
        }
        return earlier;
    }

    /**
     * La ponderacion vigente llevada a una version anterior, para el barrido.
     *
     * @param older la version anterior
     * @return el puntaje nuevo de cada pregunta suya; vacio si ya la tiene, si no tiene las mismas preguntas
     *         que la vigente o si es la vigente
     */
    public Map<Long, BigDecimal> latestPointsFor(final ContentEntity older) {
        if (older.getChallengeId() == null || older.hasDrawRules()) {
            return Map.of();
        }
        final Optional<ContentEntity> latest = contents
                .findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(older.getChallengeId())
                .filter(found -> !found.getId().equals(older.getId()) && !found.hasDrawRules());
        if (latest.isEmpty()) {
            return Map.of();
        }
        final Map<Long, BigDecimal> latestPoints = new HashMap<>();
        activeQuestions(latest.get()).forEach(question ->
                latestPoints.put(question.getItemVersion().getId(), question.getPoints()));
        final Map<Long, BigDecimal> points = pointsFor(older, latestVersionOfEachCopy(latest.get()), latestPoints,
                latestPoints.size());
        return !points.isEmpty() && changes(older, points) ? points : Map.of();
    }

    /**
     * Si una version tiene un intento abierto: mientras lo tenga, sus puntajes no se tocan (V6).
     *
     * @param contentId la version
     * @return {@code true} si algun alumno la esta rindiendo
     */
    public boolean hasOpenAttempt(final UUID contentId) {
        return drafts.existsByContentIdAndClosedFalseAndDeletedAtIsNull(contentId);
    }

    /**
     * Si los puntajes dados cambian alguno de los de un contenido.
     *
     * @param content el contenido
     * @param points  el puntaje de cada pregunta, por su {@code itemVersionId}
     * @return {@code true} si alguno cambia
     */
    static boolean changes(final ContentEntity content, final Map<Long, BigDecimal> points) {
        return activeQuestions(content).stream()
                .anyMatch(question -> question.getPoints().compareTo(points.get(question.getItemVersion().getId())) != 0);
    }

    /**
     * Pone los puntajes dados en las preguntas de un contenido.
     *
     * @param content el contenido
     * @param points  el puntaje de cada pregunta, por su {@code itemVersionId}
     */
    static void apply(final ContentEntity content, final Map<Long, BigDecimal> points) {
        activeQuestions(content).forEach(question -> question.setPoints(points.get(question.getItemVersion().getId())));
    }

    /**
     * Cada copia anterior, con la pregunta de la vigente que desciende de ella.
     *
     * @param latest la version vigente
     * @return la {@code itemVersionId} de la vigente por cada copia anterior con intentos
     */
    private Map<Long, Long> latestVersionOfEachCopy(final ContentEntity latest) {
        final Map<Long, Long> latestVersionOfCopy = new HashMap<>();
        for (final ContentItemEntity question : activeQuestions(latest)) {
            earlierCopies.withAttempts(latest.getOrganizationId(), question.getItemVersion().getItem())
                    .forEach(copy -> latestVersionOfCopy.putIfAbsent(copy.getId(), question.getItemVersion().getId()));
        }
        return latestVersionOfCopy;
    }

    /**
     * El puntaje nuevo de cada pregunta de una version anterior; vacio si no tiene exactamente las mismas
     * preguntas que la vigente.
     *
     * @param older               la version anterior
     * @param latestVersionOfCopy la pregunta de la vigente de cada copia anterior
     * @param requested           el puntaje de cada pregunta de la vigente
     * @param latestCount         cuantas preguntas tiene la vigente
     * @return el puntaje por {@code itemVersionId} de la version anterior, o vacio
     */
    private static Map<Long, BigDecimal> pointsFor(final ContentEntity older, final Map<Long, Long> latestVersionOfCopy,
                                                   final Map<Long, BigDecimal> requested, final int latestCount) {
        final List<ContentItemEntity> questions = activeQuestions(older);
        if (questions.size() != latestCount) {
            return Map.of();
        }
        final Map<Long, BigDecimal> points = new HashMap<>();
        final Set<Long> matched = new HashSet<>();
        for (final ContentItemEntity question : questions) {
            final Long target = latestVersionOfCopy.get(question.getItemVersion().getItem().getId());
            if (target == null || !matched.add(target) || requested.get(target) == null) {
                return Map.of();
            }
            points.put(question.getItemVersion().getId(), requested.get(target));
        }
        return points;
    }

    private static List<ContentItemEntity> activeQuestions(final ContentEntity content) {
        return content.getItems().stream().filter(question -> question.getDeletedAt() == null).toList();
    }

    private boolean isLatest(final ContentEntity content) {
        return contents.findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(content.getChallengeId())
                .map(latest -> latest.getId().equals(content.getId()))
                .orElse(false);
    }
}
