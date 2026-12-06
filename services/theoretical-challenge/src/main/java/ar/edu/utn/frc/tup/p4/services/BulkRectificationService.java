package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.BulkCorrectionSettings;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyItemResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyRequest;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyResponse;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.models.BulkItemError;
import ar.edu.utn.frc.tup.p4.models.BulkRectifyMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.BulkTarget;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * CI-75 / HU56: Servicio para la rectificacion masiva de respuestas con nota asentada.
 * Cada respuesta se procesa en su propia transaccion independiente (REQUIRES_NEW) para
 * garantizar aislamiento por item ante fallos o bloqueos.
 */
@Slf4j
@Service
public class BulkRectificationService {

    /** Escala decimal fijada para puntajes segun CI-69. */
    private static final int POINTS_SCALE = 2;

    /** Repositorio de la cola y las respuestas corregidas. */
    private final ManualCorrectionRepository corrections;

    /** Servicio para actualizar puntajes en la evaluacion. */
    private final ManualGradingService manualGrading;

    /** Servicio de correccion manual para registrar la decision e historial. */
    private final ManualCorrectionService manualCorrectionService;

    /** Validador de solicitudes del lote. */
    private final BulkRectificationValidator validator;

    /** Plantilla de transacciones aisladas por item. */
    private final TransactionTemplate itemTransaction;

    /** Permiso de correccion del curso. */
    private final ContentAccessGuard access;

    /**
     * Construye el servicio de rectificacion masiva con dependencias obligatorias.
     *
     * @param correctionRepo repositorio de correcciones manuales
     * @param gradingService servicio de calificacion manual
     * @param correctionService servicio de correccion manual para auditoria
     * @param settings configuracion del limite de lote
     * @param contentAccess autorizacion del curso
     * @param transactionManager administrador de transacciones para ejecucion aislada
     */
    public BulkRectificationService(final ManualCorrectionRepository correctionRepo,
                                    final ManualGradingService gradingService,
                                    final ManualCorrectionService correctionService,
                                    final BulkCorrectionSettings settings,
                                    final PlatformTransactionManager transactionManager,
                                    final ContentAccessGuard contentAccess) {
        this.access = contentAccess;
        this.corrections = correctionRepo;
        this.manualGrading = gradingService;
        this.manualCorrectionService = correctionService;
        this.validator = new BulkRectificationValidator(settings);
        final TransactionTemplate tt = new TransactionTemplate(transactionManager);
        tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.itemTransaction = tt;
    }

    /**
     * CI-75 / HU56: rectificacion masiva de respuestas con nota asentada, cada una en su propia transaccion.
     * Acota el alcance al contenido y profesor solicitados; respuestas ajenas o inexistentes devuelven NOT_FOUND.
     * Mismo puntaje que el actual produce UNCHANGED sin historial ni eventos (idempotente).
     *
     * @param organizationId organization that owns the requested content
     * @param teacherId profesor autenticado del gateway
     * @param request parametros de la rectificacion masiva
     * @return resultado consolidado con detalle ordenado por correction_id
     */
    public BulkRectifyResponse bulkRectify(final UUID organizationId, final String teacherId,
                                           final BulkRectifyRequest request) {
        final List<UUID> distinctIds = validator.validate(request);
        final Map<UUID, BulkTarget> targetMap = loadTargets(organizationId, distinctIds, request, teacherId);
        final List<BulkRectifyItemResponse> results = processItems(distinctIds, targetMap, request, teacherId);
        return summarizeResults(results);
    }

    private Map<UUID, BulkTarget> loadTargets(final UUID organizationId, final List<UUID> distinctIds, final BulkRectifyRequest request,
                                              final String teacherId) {
        final var content = access.content(request.contentId());
        if (!organizationId.equals(content.getOrganizationId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido");
        }
        access.requireCorrector(content, teacherId);
        final List<ItemType> types = List.of(ItemType.OPEN_ANSWER, ItemType.SHORT_ANSWER);
        final List<BulkTarget> targets = content.getCourseCohortId() == null
                ? corrections.findBulkTargets(organizationId, distinctIds, request.contentId(),
                        request.questionId(), teacherId, types)
                : corrections.findBulkTargetsInCourse(organizationId, distinctIds, request.contentId(),
                        request.questionId(), content.getCourseCohortId(), types);
        return targets.stream().collect(Collectors.toMap(BulkTarget::correctionId, Function.identity()));
    }

    private List<BulkRectifyItemResponse> processItems(final List<UUID> distinctIds,
                                                       final Map<UUID, BulkTarget> targetMap,
                                                       final BulkRectifyRequest request,
                                                       final String teacherId) {
        final List<BulkRectifyItemResponse> results = new ArrayList<>(distinctIds.size());
        for (final UUID id : distinctIds) {
            final BulkTarget target = targetMap.get(id);
            if (target == null) {
                results.add(BulkRectifyItemResponse.failed(id, BulkItemError.NOT_FOUND));
            } else {
                results.add(processSingleItem(id, target, request.mode(), request.points(), request.reason(), teacherId));
            }
        }
        results.sort(Comparator.comparing(BulkRectifyItemResponse::correctionId));
        return results;
    }

    private BulkRectifyItemResponse processSingleItem(final UUID id, final BulkTarget target,
                                                      final BulkRectifyMode mode, final BigDecimal points,
                                                      final String reason, final String teacherId) {
        final BigDecimal targetScore = mode == BulkRectifyMode.ZERO ? BigDecimal.ZERO.setScale(POINTS_SCALE) : points;
        try {
            return executeInTransaction(id, target, mode, targetScore, reason, teacherId);
        } catch (ConcurrencyFailureException conflict) {
            // Otro cambio gano la carrera (bloqueo optimista o pesimista): es un conflicto, no una falla tecnica.
            log.warn("[INF-03] Correccion modificada en paralelo durante la rectificacion masiva | correctionId={}", id);
            return BulkRectifyItemResponse.failed(id, BulkItemError.THEORY_CORRECTION_STATE_CONFLICT);
        } catch (DataAccessException | TransactionException failure) {
            log.error("[INF-03] Falla tecnica al rectificar un item del lote; el lote sigue | correctionId={}", id, failure);
            return BulkRectifyItemResponse.failed(id, BulkItemError.TECHNICAL_FAILURE);
        }
    }

    private BulkRectifyItemResponse executeInTransaction(final UUID id, final BulkTarget target,
                                                         final BulkRectifyMode mode, final BigDecimal targetScore, final String reason,
                                                         final String teacherId) {
        return itemTransaction.execute(status -> {
            try {
                return executeItem(id, target, mode, targetScore, reason, teacherId);
            } catch (ResponseStatusException ex) {
                status.setRollbackOnly();
                return mapResponseStatusException(id, ex);
            } catch (IllegalArgumentException ex) {
                status.setRollbackOnly();
                return BulkRectifyItemResponse.failed(id, BulkItemError.THEORY_CORRECTION_INVALID_REQUEST);
            }
        });
    }

    private BulkRectifyItemResponse executeItem(final UUID id, final BulkTarget target,
                                                final BulkRectifyMode mode, final BigDecimal requestedScore,
                                                final String reason, final String teacherId) {
        final ManualGradingService.ManualCorrectionUpdate update = mode == BulkRectifyMode.FULL_SCORE
                ? manualGrading.updateFullScore(target.evaluationId(), target.contentItemId(), reason, teacherId)
                : manualGrading.updateScore(target.evaluationId(), target.contentItemId(), requestedScore, reason, teacherId);
        final BigDecimal targetScore = update.pointsObtained();
        if (!update.modified()) {
            return BulkRectifyItemResponse.unchanged(id, targetScore);
        }
        manualCorrectionService.recordDecision(teacherId, id, update.evaluation(), update.previousPoints(), targetScore, reason);
        return BulkRectifyItemResponse.updated(id, targetScore);
    }

    private static BulkRectifyItemResponse mapResponseStatusException(final UUID id, final ResponseStatusException ex) {
        if (ex instanceof TheoryException theory
                && theory.code() == TheoryErrorCode.THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED) {
            return BulkRectifyItemResponse.failed(id, BulkItemError.RECALCULATION_PENDING);
        }
        if (ex.getStatusCode() == HttpStatus.CONFLICT) {
            final BulkItemError code = ex instanceof TheoryException theory
                    && theory.code() == TheoryErrorCode.THEORY_CORRECTION_DEADLINE_PASSED
                    ? BulkItemError.EXPIRED : BulkItemError.THEORY_CORRECTION_STATE_CONFLICT;
            return BulkRectifyItemResponse.failed(id, code);
        }
        if (ex.getStatusCode() == HttpStatus.NOT_FOUND) {
            return BulkRectifyItemResponse.failed(id, BulkItemError.NOT_FOUND);
        }
        if (ex.getStatusCode() == HttpStatus.BAD_REQUEST) {
            final BulkItemError code = ex instanceof FieldRuleViolationException rejection && "points".equals(rejection.field())
                    ? BulkItemError.INVALID_POINTS : BulkItemError.THEORY_CORRECTION_INVALID_REQUEST;
            return BulkRectifyItemResponse.failed(id, code);
        }
        throw ex;
    }

    private static BulkRectifyResponse summarizeResults(final List<BulkRectifyItemResponse> results) {
        int updated = 0;
        int unchanged = 0;
        int failed = 0;
        for (final BulkRectifyItemResponse r : results) {
            switch (r.status()) {
                case UPDATED -> updated++;
                case UNCHANGED -> unchanged++;
                case FAILED -> failed++;
                default -> { }
            }
        }
        return new BulkRectifyResponse(results.size(), updated, unchanged, failed, results);
    }
}
