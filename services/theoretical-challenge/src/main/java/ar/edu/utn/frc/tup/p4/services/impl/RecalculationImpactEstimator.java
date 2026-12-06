package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.AffectedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemImpactResponse;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository.ItemUsage;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository.ImpactCandidate;
import ar.edu.utn.frc.tup.p4.services.GradingService;
import ar.edu.utn.frc.tup.p4.services.RecalculationSelection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * CI-66, CI-72 - Cuantas entregas y que contenidos recalcularia una edicion (HU51, CA1).
 *
 * <p>Usa el mismo criterio de seleccion que el registro del recalculo de HU53 ({@code RecalculationRecorder}):
 * contenidos vivos que usan alguna version de la pregunta y, de ellos, las entregas que toma
 * {@link RecalculationSelection}, la regla que comparten los dos para que el N del aviso coincida con el real.</p>
 *
 * <p>Solo lee, y en dos consultas sin cargar entidades: la vista del impacto responde en menos de 1 s con
 * 2.000 entregas afectadas.</p>
 */
@Component
@RequiredArgsConstructor
public class RecalculationImpactEstimator {

    /** Los contenidos que usan la pregunta. */
    private final ContentRepository contents;

    /** Las entregas de esos contenidos. */
    private final EvaluationRepository evaluations;

    /** La lectura de las respuestas, la misma que corrige (HU32). */
    private final GradingService grading;

    /**
     * Estima el impacto de una edicion ya clasificada.
     *
     * @param itemId         la pregunta
     * @param versionIds     todas las versiones de la pregunta, de cualquier edad
     * @param classification la clasificacion de la edicion propuesta
     * @return el impacto; en una errata, cero entregas y ningun contenido
     */
    public ItemImpactResponse estimate(final Long itemId, final Set<Long> versionIds,
                                       final EditClassification classification) {
        if (classification == EditClassification.ERRATUM) {
            return new ItemImpactResponse(classification, 0, 0, List.of());
        }
        // La cohorte de cada contenido, o null si no tiene: un HashMap admite el null que Collectors.toMap no.
        final Map<UUID, UUID> cohortByContent = new LinkedHashMap<>();
        for (final ItemUsage usage : contents.findActiveUsagesOfItem(itemId)) {
            if (!cohortByContent.containsKey(usage.contentId())) {
                cohortByContent.put(usage.contentId(), usage.courseCohortId());
            }
        }
        if (cohortByContent.isEmpty()) {
            return new ItemImpactResponse(classification, 0, requeuedAnswers(), List.of());
        }
        final Map<UUID, Integer> submissions = new HashMap<>();
        for (final ImpactCandidate candidate : evaluations.findImpactCandidates(cohortByContent.keySet())) {
            if (eligible(candidate) && answered(candidate, itemId, versionIds)) {
                submissions.merge(candidate.contentId(), 1, Integer::sum);
            }
        }
        // CI-72: todos los contenidos que usan la pregunta, tambien los que todavia no tienen entregas que
        // recalcular: la edicion los cambia igual y el profesor tiene que saberlo.
        final List<AffectedContentResponse> affected = cohortByContent.keySet().stream()
                .map(contentId -> new AffectedContentResponse(contentId, cohortByContent.get(contentId),
                        submissions.getOrDefault(contentId, 0)))
                .sorted(Comparator.comparingInt(AffectedContentResponse::submissions).reversed()
                        .thenComparing(AffectedContentResponse::contentId))
                .toList();
        final int total = affected.stream().mapToInt(AffectedContentResponse::submissions).sum();
        return new ItemImpactResponse(classification, total, requeuedAnswers(), affected);
    }

    /**
     * D23 (D-B): el impacto de la copia nombrada junto con el de una copia anterior que el PUT tambien corrige.
     *
     * <p>Cada copia esta en sus propios contenidos, asi que las entregas se suman sin contar dos veces; un
     * contenido que aparece en los dos suma sus entregas. Si cualquiera de las dos recalcula, la edicion
     * recalcula y pide confirmacion, como la pide {@code updateItem} en el PUT.</p>
     *
     * @param first  el impacto acumulado
     * @param second el impacto de otra copia de la misma pregunta
     * @return el impacto de las dos
     */
    static ItemImpactResponse merge(final ItemImpactResponse first, final ItemImpactResponse second) {
        final EditClassification classification =
                first.editClassification() == EditClassification.RECALCULATION
                        || second.editClassification() == EditClassification.RECALCULATION
                        ? EditClassification.RECALCULATION : EditClassification.ERRATUM;
        final Map<UUID, AffectedContentResponse> byContent = Stream.concat(first.affectedContents().stream(),
                        second.affectedContents().stream())
                .collect(Collectors.toMap(AffectedContentResponse::contentId, Function.identity(),
                        RecalculationImpactEstimator::sumSubmissions, LinkedHashMap::new));
        final List<AffectedContentResponse> affected = byContent.values().stream()
                .sorted(Comparator.comparingInt(AffectedContentResponse::submissions).reversed()
                        .thenComparing(AffectedContentResponse::contentId))
                .toList();
        return new ItemImpactResponse(classification,
                first.estimatedSubmissions() + second.estimatedSubmissions(),
                first.requeuedAnswers() + second.requeuedAnswers(), affected);
    }

    /**
     * El mismo contenido con las entregas de las dos copias.
     *
     * @param known el contenido ya contado
     * @param added el mismo contenido, desde otra copia
     * @return el contenido con la suma de sus entregas
     */
    private static AffectedContentResponse sumSubmissions(final AffectedContentResponse known,
                                                          final AffectedContentResponse added) {
        return new AffectedContentResponse(known.contentId(), known.courseCohortId(),
                known.submissions() + added.submissions());
    }

    /**
     * Las respuestas que volverian a la cola de correccion del profesor.
     *
     * <p>Siempre 0 con el recalculo que existe: HU55 ("vuelven a la cola") quedo archivada y HU53 conserva
     * los puntajes manuales; si una pregunta automatica pasa a corregirla un profesor, el recalculo le asigna
     * 0 sin encolarla. Esta en un solo lugar para que, si una historia futura encola, cambie solo aca.</p>
     *
     * @return la cantidad de respuestas que vuelven a la cola
     */
    static int requeuedAnswers() {
        return 0;
    }

    /**
     * La regla compartida con HU53 ({@link RecalculationSelection#eligible}), sobre las columnas de la entrega.
     *
     * @param candidate la entrega, ya sin las dadas de baja
     * @return si el recalculo la tomaria
     */
    static boolean eligible(final ImpactCandidate candidate) {
        return RecalculationSelection.eligible(false, candidate.status(), candidate.grade(),
                candidate.engineExpiredAt(), candidate.engineRejectedAt());
    }

    /**
     * Si la entrega no esta vacia y respondio alguna version de la pregunta ({@link RecalculationSelection#touches}).
     *
     * @param candidate  la entrega
     * @param itemId     la pregunta
     * @param versionIds las versiones de la pregunta
     * @return si la edicion la toca
     */
    private boolean answered(final ImpactCandidate candidate, final Long itemId, final Set<Long> versionIds) {
        return RecalculationSelection.touches(grading.savedResponses(candidate.answersSnapshot()).keySet(), itemId,
                versionIds);
    }
}
