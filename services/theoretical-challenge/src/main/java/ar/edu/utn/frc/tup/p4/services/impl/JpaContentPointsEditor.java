package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionPointsRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.UpdateContentPointsRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.events.ContentPointsChanged;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import ar.edu.utn.frc.tup.p4.services.ChallengeHistoryService;
import ar.edu.utn.frc.tup.p4.services.RecalculationRecorder;
import ar.edu.utn.frc.tup.p4.models.ChallengeOperation;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPointsImpactResponse;
import ar.edu.utn.frc.tup.p4.services.ContentPointsEditor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Edita los puntajes de un contenido ya compuesto (HU49).
 *
 * <p>Todo o nada, como la composicion: la transaccion abarca la validacion y el
 * guardado, asi que un pedido rechazado no cambia ni un puntaje (CA2).</p>
 *
 * <p>HU53: una ponderacion distinta encola el recalculo de las entregas en la misma
 * transaccion. La nota vigente se conserva mientras se prepara la nueva. Los intentos
 * abiertos siguen respondiendo 409: el alumno ya vio sus puntajes (V6).</p>
 *
 * <p>Las preguntas se nombran con el {@code itemVersionId} del contenido, el de la
 * vista del profesor: desde HU50 es la version de la copia, no la del banco.</p>
 *
 * <p>QA H-01: los puntajes de la version vigente llegan tambien a las versiones anteriores con las mismas
 * preguntas ({@link EarlierVersionWeighting}), como ya llega una clave corregida. Una con un intento abierto
 * queda marcada y la completa el barrido ({@link EarlierVersionPointsSync}). El aviso previo cuenta las dos.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class JpaContentPointsEditor implements ContentPointsEditor {

    /** HU49: el contenido ya tiene intentos abiertos o entregas, la clave sola: el texto va en los diccionarios del front. */
    static final String HAS_ATTEMPTS = "content.points.has_attempts";

    /** HU49: el pedido no trae exactamente las preguntas del contenido. */
    static final String QUESTIONS_MISMATCH = "items: content.points.questions_mismatch";

    /** Bolsa de preguntas: los puntajes de un contenido con reglas se cambian recomponiendolo. */
    static final String POINTS_EDIT_UNSUPPORTED = "items: content.draw_rule.points_edit_unsupported";

    /** Permisos del curso del cuestionario. */
    private final ContentAccessGuard access;

    /** Serializacion con la baja definitiva. */
    private final ChallengeLifecycleService lifecycle;

    /** Auditoria de los puntajes antes y despues. */
    private final ChallengeHistoryService history;

    /** Filtro comun con el recalculo durable. */
    private final RecalculationRecorder recalculation;

    /** Donde se leen y se guardan el contenido y sus preguntas. */
    private final ContentRepository contentRepository;

    /** Los intentos abiertos del contenido. */
    private final DraftAttemptRepository draftAttemptRepository;

    /** HU53: registra el trabajo dentro de esta transaccion. */
    private final ApplicationEventPublisher events;

    /** Instante original del cambio. */
    private final Clock clock;

    /** QA H-01: las versiones anteriores a las que llega la ponderacion de la vigente. */
    private final EarlierVersionWeighting earlierVersions;

    /**
     * Valida y guarda los puntajes nuevos.
     *
     * @param teacherId el profesor que trae el gateway
     * @param contentId el contenido
     * @param request   el puntaje nuevo de cada pregunta
     * @return el contenido con su puntaje total, su correccion y su escala
     */
    @Override
    public ComposedContentResponse updatePoints(final String teacherId, final UUID contentId,
                                                final UpdateContentPointsRequest request) {
        // Antes del lock no se carga la entidad: Hibernate devolveria esa instancia sin releerla.
        contentRepository.findChallengeIdById(contentId).ifPresent(lifecycle::requireActive);
        final ContentEntity content = contentRepository.lockById(contentId)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido"));
        // HU11, D8: un docente de otra cohorte recibe 404 y no se entera de que el contenido existe.
        access.requireContentEditor(content, teacherId);
        // Bolsa de preguntas: el total depende de las reglas, que esta ruta no conoce. Se recompone.
        if (content.hasDrawRules()) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_DRAW_RULE_INVALID, POINTS_EDIT_UNSUPPORTED);
        }

        final Map<Long, BigDecimal> requested = validatedPoints(content, request);
        final List<ContentItemEntity> questions = content.getItems().stream()
                .filter(question -> question.getDeletedAt() == null).toList();
        final BigDecimal total = FullScoreRule.requireFullScore(List.copyOf(requested.values()));
        final Map<String, ?> before = ChallengeHistoryService.snapshot(content);
        // HU53 permite entregas anteriores; un intento aun abierto conserva sus puntajes.
        if (draftAttemptRepository.existsByContentIdAndClosedFalseAndDeletedAtIsNull(contentId)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_POINTS_HAS_ATTEMPTS, HAS_ATTEMPTS);
        }

        // Antes de cambiar el vigente: cada version anterior se compara con sus propios puntajes.
        final EarlierVersionWeighting.Reach earlier = earlierVersions.reach(content, requested, true);
        final boolean changed = EarlierVersionWeighting.changes(content, requested);
        questions.forEach(question -> question.setPoints(requested.get(question.getItemVersion().getId())));
        content.setTotalPoints(total);
        // F-01: la edicion de puntajes no crea version, pero deja registrado quien la hizo.
        content.markEditedBy(teacherId);
        // Si esta version tenia una sincronizacion pendiente, la ponderacion explicita la reemplaza.
        content.setPointsSyncRequestedBy(null);
        content.setPointsSyncRequestedAt(null);
        final ContentEntity saved = contentRepository.save(content);
        long affected = 0;
        if (changed) {
            affected += pointsChanged(contentId, teacherId);
        }
        for (final Map.Entry<ContentEntity, Map<Long, BigDecimal>> version : earlier.now().entrySet()) {
            final ContentEntity older = version.getKey();
            final Map<String, ?> olderBefore = ChallengeHistoryService.snapshot(older);
            EarlierVersionWeighting.apply(older, version.getValue());
            older.setTotalPoints(total);
            older.markEditedBy(teacherId);
            older.setPointsSyncRequestedBy(null);
            older.setPointsSyncRequestedAt(null);
            final ContentEntity savedOlder = contentRepository.save(older);
            affected += pointsChanged(older.getId(), teacherId);
            // Como el barrido: la version anterior guarda su propio antes y despues.
            history.record(savedOlder, ChallengeOperation.EDIT_POINTS, teacherId, null,
                    Map.of("before", olderBefore,
                            "after", ChallengeHistoryService.snapshot(savedOlder), "deferred_sync", false));
        }
        // Con un intento abierto, la version queda marcada: el barrido le aplica la vigente cuando se cierre.
        for (final ContentEntity older : earlier.deferred()) {
            older.setPointsSyncRequestedBy(teacherId);
            older.setPointsSyncRequestedAt(clock.instant());
            contentRepository.save(older);
            affected += recalculation.pointsImpact(older.getId());
        }
        if (changed || !earlier.isEmpty()) {
            history.record(saved, ChallengeOperation.EDIT_POINTS, teacherId, null,
                    Map.of("before", before, "after", ChallengeHistoryService.snapshot(saved),
                            "affected_count", affected,
                            "earlier_content_ids", idsOf(earlier.now().keySet()),
                            "deferred_content_ids", idsOf(earlier.deferred())));
        }
        return new ComposedContentResponse(saved.getId(), saved.getTotalPoints(), saved.getCorrection(),
                saved.getGradeScale(), saved.getQuizMode(), saved.getPresentationMode(), saved.getNavigation(),
                saved.getLevelKind());
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public ContentPointsImpactResponse impact(final String teacherId, final UUID contentId,
                                              final UpdateContentPointsRequest request) {
        final ContentEntity content = access.content(contentId);
        access.requireContentEditor(content, teacherId);
        final Map<Long, BigDecimal> requested = validatedPoints(content, request);
        long affected = EarlierVersionWeighting.changes(content, requested) ? recalculation.pointsImpact(contentId) : 0;
        if (!content.hasDrawRules()) {
            // Las aplazadas tambien se recalculan, cuando se cierre su intento abierto.
            final EarlierVersionWeighting.Reach earlier = earlierVersions.reach(content, requested, false);
            for (final ContentEntity older : earlier.now().keySet()) {
                affected += recalculation.pointsImpact(older.getId());
            }
            for (final ContentEntity older : earlier.deferred()) {
                affected += recalculation.pointsImpact(older.getId());
            }
        }
        return new ContentPointsImpactResponse(affected);
    }

    private static List<String> idsOf(final Collection<ContentEntity> versions) {
        return versions.stream().map(version -> version.getId().toString()).toList();
    }

    /**
     * HU53: encola el recalculo de un contenido cuyos puntajes cambiaron, en esta transaccion.
     *
     * @param contentId el contenido
     * @param teacherId quien cambio los puntajes
     * @return las entregas que se recalculan
     */
    private long pointsChanged(final UUID contentId, final String teacherId) {
        events.publishEvent(new ContentPointsChanged(contentId, teacherId, clock.instant()));
        return recalculation.pointsImpact(contentId);
    }

    private static Map<Long, BigDecimal> validatedPoints(final ContentEntity content,
                                                       final UpdateContentPointsRequest request) {
        final Map<Long, BigDecimal> requested = request.items().stream()
                .collect(Collectors.toMap(QuestionPointsRequest::itemVersionId, QuestionPointsRequest::points));
        final List<ContentItemEntity> questions = content.getItems().stream()
                .filter(question -> question.getDeletedAt() == null)
                .toList();
        final Set<Long> composed = questions.stream()
                .map(question -> question.getItemVersion().getId())
                .collect(Collectors.toSet());
        if (!composed.equals(requested.keySet())) {
            throw new TheoryException(TheoryErrorCode.THEORY_CONTENT_POINTS_QUESTIONS_MISMATCH, QUESTIONS_MISMATCH);
        }
        FullScoreRule.requireFullScore(List.copyOf(requested.values()));
        return requested;
    }
}
