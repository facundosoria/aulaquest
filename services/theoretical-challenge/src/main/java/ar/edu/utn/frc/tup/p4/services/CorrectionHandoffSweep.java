package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionHandoffSettings;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository.FinalizeCandidate;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.HandoffRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * HU96: el barrido del plazo propio del profesor. Corre en cada vuelta del de la HU82, antes de vencer.
 *
 * <ol>
 *   <li><strong>Preaviso</strong> (HU96-CA1): las respuestas entre {@code pre_notice_at} y {@code teacher_due_at}
 *       que todavia no lo recibieron. Solo con los avisos encendidos: con la publicacion apagada no se marca
 *       nada, asi al encenderla salen los avisos que siguen a tiempo (revision de Codex, ronda 8).</li>
 *   <li><strong>Traspaso</strong> (HU96-CA2): desde {@code teacher_due_at} la respuesta pasa a manos de la IA. La
 *       marca de dominio se pone siempre; los avisos, solo encendidos y mientras el profesor todavia puede
 *       cambiar la nota ({@code finalize_at}).</li>
 *   <li><strong>Cierre</strong>: desde {@code finalize_at} el {@link CorrectionHandoffFinalizer} asienta las
 *       sugerencias y publica la nota.</li>
 * </ol>
 *
 * <p>Los avisos se agrupan por profesor y cuestionario y se parten en tandas de {@code group-size}; nunca llevan
 * datos del alumno ni el instante de cada respuesta (HU56, HU82). Cada tanda se confirma en una sola
 * transaccion: se bloquean sus evaluaciones en orden por id (el mismo bloqueo que toma el profesor), se vuelve a
 * mirar cada respuesta, se escriben los avisos en el outbox y se ponen las marcas. Si algo falla no queda nada y
 * la tanda se reintenta en la proxima vuelta; una tanda que falla no frena al resto (HU96-CA3, CA4).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CorrectionHandoffSweep {

    /** El id desde el que se empieza a recorrer el finalizador: menor que cualquier otro. */
    private static final UUID FIRST_ID = new UUID(0L, 0L);

    /** Las evaluaciones, para bloquearlas. */
    private final EvaluationRepository evaluations;

    /** Las preguntas, para ver si siguen sin nota. */
    private final EvaluationItemRepository details;

    /** La cola, con sus marcas y sugerencias. */
    private final ManualCorrectionRepository corrections;

    /** Una transaccion por tanda o por evaluacion. */
    private final TransactionTemplate transactions;

    /** El instante del barrido. */
    private final Clock clock;

    /** Los tamanos y si los avisos estan encendidos. */
    private final CorrectionHandoffSettings settings;

    /** Los avisos al profesor. */
    private final CorrectionNoticeWriter notices;

    /** Que sugerencias se pueden asentar sin el profesor. */
    private final SuggestionPromotionPolicy policy;

    /** El asiento de las sugerencias. */
    private final CorrectionHandoffFinalizer finalizer;

    /** The organizations whose persisted work is swept separately. */
    private final TenantJobOrganizations organizations;

    /**
     * Una vuelta completa, en el orden en que tiene que correr: preaviso, traspaso y cierre.
     */
    public void run() {
        final Instant now = clock.instant();
        preNotices(now);
        handoffs(now);
        finalizeDue(now);
    }

    /**
     * HU96-CA1 - Escribe los preavisos de lo que entro en la ventana.
     *
     * @param now el instante del barrido
     * @return cuantas respuestas quedaron avisadas
     */
    public int preNotices(final Instant now) {
        if (!settings.notificationsEnabled()) {
            return 0;
        }
        int marked = 0;
        for (final UUID organizationId : organizations.findAll()) {
            for (final List<HandoffRow> group
                    : groups(corrections.findPreNoticeCandidates(organizationId, now, batch()))) {
                marked += inTransaction(() -> preNoticeGroup(group), group);
            }
        }
        return marked;
    }

    /**
     * HU96-CA2 - Marca el traspaso de lo que vencio y, con los avisos encendidos, lo avisa.
     *
     * @param now el instante del barrido
     * @return cuantas respuestas se marcaron o avisaron
     */
    public int handoffs(final Instant now) {
        int marked = 0;
        for (final UUID organizationId : organizations.findAll()) {
            for (final List<HandoffRow> group : groups(corrections.findHandoffCandidates(organizationId, now,
                    settings.notificationsEnabled(), batch()))) {
                marked += inTransaction(() -> handoffGroup(group), group);
            }
        }
        return marked;
    }

    /**
     * HU96-CA2 - Asienta las sugerencias de las entregas que llegaron a su corte.
     *
     * @param now el instante del barrido
     * @return cuantas entregas se publicaron
     */
    public int finalizeDue(final Instant now) {
        int finalized = 0;
        for (final UUID organizationId : organizations.findAll()) {
            finalized += finalizeDue(organizationId, now);
        }
        return finalized;
    }

    private int finalizeDue(final UUID organizationId, final Instant now) {
        int finalized = 0;
        Instant afterAt = Instant.EPOCH;
        UUID afterId = FIRST_ID;
        // Revision del PR #108, R1: se recorre todo el conjunto de lote en lote por clave, asi las que el
        // finalizador rechaza (por ejemplo, un JUDGED_CONFIDENT sin needs_review=false) no tapan a las que vienen
        // despues. La clave siempre avanza, asi que termina; y el conjunto es chico: solo las entregas entre su
        // finalize_at y el plazo del motor.
        while (true) {
            final List<FinalizeCandidate> candidates = evaluations.findFinalizeCandidates(organizationId, now,
                    SuggestionStatus.SUGGESTED, promotableReasons(), afterAt, afterId, batch());
            for (final FinalizeCandidate candidate : candidates) {
                finalized += finalizeOne(candidate.id(), now);
            }
            if (candidates.size() < settings.batchSize()) {
                break;
            }
            afterAt = candidates.getLast().finalizeAt();
            afterId = candidates.getLast().id();
        }
        return finalized;
    }

    private int finalizeOne(final UUID id, final Instant now) {
        try {
            return Boolean.TRUE.equals(transactions.execute(status -> evaluations.lockById(id)
                    .map(evaluation -> finalizer.tryFinalize(evaluation, now)).orElse(false))) ? 1 : 0;
        } catch (RuntimeException ex) {
            log.error("[HU96] No se pudo cerrar la entrega, queda para la proxima vuelta | evaluationId={}", id, ex);
            return 0;
        }
    }

    private int preNoticeGroup(final List<HandoffRow> group) {
        final Recheck recheck = recheck(group, (entry, evaluation, current) ->
                entry.getPreNoticeSentAt() == null && evaluation.getPreNoticeAt() != null
                        && !current.isBefore(evaluation.getPreNoticeAt()) && current.isBefore(evaluation.getTeacherDueAt()));
        final List<Eligible> eligible = recheck.eligible();
        if (eligible.isEmpty()) {
            return 0;
        }
        final Instant current = recheck.current();
        final UUID eventId = notices.writeDueSoon(audience(group.getFirst()), eligible.size(),
                earliest(eligible, EvaluationEntity::getTeacherDueAt), current).orElse(null);
        eligible.forEach(item -> item.entry().markPreNoticeSent(current, eventId));
        return eligible.size();
    }

    private int handoffGroup(final List<HandoffRow> group) {
        final Recheck recheck = recheck(group, (entry, evaluation, current) ->
                evaluation.getTeacherDueAt() != null && !current.isBefore(evaluation.getTeacherDueAt()));
        final List<Eligible> eligible = recheck.eligible();
        final Instant current = recheck.current();
        eligible.forEach(item -> item.entry().markHandedToAi(current));
        if (settings.notificationsEnabled()) {
            final List<Eligible> toNotify = eligible.stream()
                    .filter(item -> item.entry().getHandoffNoticeSentAt() == null)
                    .filter(item -> current.isBefore(item.evaluation().getFinalizeAt()))
                    .toList();
            if (!toNotify.isEmpty()) {
                notifyHandoff(audience(group.getFirst()), toNotify, current);
            }
        }
        return eligible.size();
    }

    private void notifyHandoff(final CorrectionNoticeWriter.Audience audience, final List<Eligible> toNotify,
                               final Instant now) {
        final Map<Boolean, List<Eligible>> byPromotable = toNotify.stream()
                .collect(Collectors.partitioningBy(item -> policy.isPromotable(item.entry())));
        final Instant editableUntil = earliest(toNotify, EvaluationEntity::getFinalizeAt);
        final List<Eligible> withSuggestion = byPromotable.get(true);
        final List<Eligible> withoutSuggestion = byPromotable.get(false);
        if (!withSuggestion.isEmpty()) {
            final UUID eventId = notices.writeHandedToAi(audience, withSuggestion.size(), editableUntil, now).orElse(null);
            withSuggestion.forEach(item -> item.entry().markHandoffNoticeSent(now, eventId));
        }
        if (!withoutSuggestion.isEmpty()) {
            final UUID eventId = notices.writeWithoutSuggestion(audience, withoutSuggestion.size(), editableUntil, now)
                    .orElse(null);
            withoutSuggestion.forEach(item -> item.entry().markHandoffNoticeSent(now, eventId));
        }
    }

    // Las evaluaciones de la tanda se bloquean en orden por id: dos tandas, o una tanda y el profesor, que
    // tocan las mismas evaluaciones las toman siempre en el mismo orden y no se traban entre si. Con los
    // bloqueos tomados se vuelve a mirar cada respuesta: el profesor pudo corregirla, el barrido de la HU82
    // vencer la evaluacion u otra vuelta marcarla entre la busqueda y el bloqueo (HU96-CA3, CA4).
    // La hora se vuelve a leer recien con los bloqueos tomados (revision de Codex de la implementacion, R04): una
    // tanda que espero al profesor no puede avisar fuera de la ventana con la hora con la que se la eligio.
    private Recheck recheck(final List<HandoffRow> group, final EligibleUnderLock rule) {
        final Map<UUID, EvaluationEntity> locked = new LinkedHashMap<>();
        group.stream().map(HandoffRow::evaluationId).distinct().sorted(Comparator.naturalOrder())
                .forEach(id -> evaluations.lockById(id).ifPresent(evaluation -> locked.put(id, evaluation)));
        final Instant current = clock.instant();
        final Map<UUID, ManualCorrectionEntity> entries = corrections.findByIdIn(
                        group.stream().map(HandoffRow::correctionId).toList()).stream()
                .collect(Collectors.toMap(ManualCorrectionEntity::getId, Function.identity()));
        final List<Eligible> eligible = new ArrayList<>();
        for (final HandoffRow row : group) {
            final EvaluationEntity evaluation = locked.get(row.evaluationId());
            final ManualCorrectionEntity entry = entries.get(row.correctionId());
            if (evaluation != null && entry != null && entry.getDeletedAt() == null
                    && EvaluationStatus.PENDING.equals(evaluation.getStatus()) && stillWaiting(entry)
                    && rule.test(entry, evaluation, current)) {
                eligible.add(new Eligible(entry, evaluation));
            }
        }
        return new Recheck(eligible, current);
    }

    private boolean stillWaiting(final ManualCorrectionEntity entry) {
        return details.findById(entry.getEvaluationItemId())
                .filter(item -> item.getDeletedAt() == null)
                .filter(item -> EvaluationStatus.PENDING.equals(item.getStatus()))
                .filter(item -> item.getPointsObtained() == null)
                .isPresent();
    }

    private static Instant earliest(final List<Eligible> eligible, final Function<EvaluationEntity, Instant> field) {
        return eligible.stream().map(item -> field.apply(item.evaluation()))
                .filter(Objects::nonNull).min(Comparator.naturalOrder()).orElseThrow();
    }

    private static CorrectionNoticeWriter.Audience audience(final HandoffRow row) {
        return new CorrectionNoticeWriter.Audience(row.authorId(), row.challengeId(), row.contentId(),
                row.organizationId());
    }

    // Agrupa por profesor y cuestionario, conservando el orden de la consulta, y parte cada grupo en tandas.
    private List<List<HandoffRow>> groups(final List<HandoffRow> rows) {
        final Map<String, List<HandoffRow>> byAudience = rows.stream().collect(Collectors.groupingBy(
                row -> row.authorId() + "|" + row.contentId(), LinkedHashMap::new, Collectors.toList()));
        final List<List<HandoffRow>> batches = new ArrayList<>();
        for (final List<HandoffRow> rowsOfAudience : byAudience.values()) {
            for (int start = 0; start < rowsOfAudience.size(); start += settings.groupSize()) {
                batches.add(rowsOfAudience.subList(start, Math.min(start + settings.groupSize(), rowsOfAudience.size())));
            }
        }
        return batches;
    }

    private int inTransaction(final GroupWork work, final List<HandoffRow> group) {
        try {
            return Optional.ofNullable(transactions.execute(status -> work.run())).orElse(0);
        } catch (RuntimeException ex) {
            log.error("[HU96] No se pudo procesar la tanda, queda para la proxima vuelta | contentId={} respuestas={}",
                    group.getFirst().contentId(), group.size(), ex);
            return 0;
        }
    }

    private List<String> promotableReasons() {
        return settings.autoPromoteReasons().stream().map(ReviewReason::name).sorted().toList();
    }

    private PageRequest batch() {
        return PageRequest.of(0, settings.batchSize());
    }

    /**
     * Una respuesta que sigue entrando en la fase, con su evaluacion ya bloqueada.
     *
     * @param entry      la entrada de la cola
     * @param evaluation su evaluacion
     */
    private record Eligible(ManualCorrectionEntity entry, EvaluationEntity evaluation) {
    }

    /**
     * Lo que sigue entrando en la fase con los bloqueos tomados, y la hora leida en ese momento.
     *
     * @param eligible las respuestas
     * @param current  la hora con la que se miraron
     */
    private record Recheck(List<Eligible> eligible, Instant current) {
    }

    /** Lo que hace una tanda dentro de su transaccion. */
    @FunctionalInterface
    private interface GroupWork {

        /**
         * Procesa la tanda.
         *
         * @return cuantas respuestas marco
         */
        int run();
    }

    /** La condicion de cada fase, mirada con la evaluacion ya bloqueada. */
    @FunctionalInterface
    private interface EligibleUnderLock {

        /**
         * Si la respuesta sigue entrando en la fase.
         *
         * @param entry      la entrada de la cola
         * @param evaluation su evaluacion, bloqueada
         * @param current    la hora leida con los bloqueos ya tomados
         * @return {@code true} si se procesa
         */
        boolean test(ManualCorrectionEntity entry, EvaluationEntity evaluation, Instant current);
    }
}
