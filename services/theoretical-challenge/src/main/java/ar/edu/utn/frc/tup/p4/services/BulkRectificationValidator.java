package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.BulkCorrectionSettings;
import ar.edu.utn.frc.tup.p4.dtos.corrections.BulkRectifyRequest;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.BulkRectifyMode;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * CI-75 / HU56: Validador de solicitudes de rectificacion masiva de notas.
 * Verifica la obligatoriedad de campos, limites del lote, formato y consistencia del modo y puntaje.
 */
@RequiredArgsConstructor
public class BulkRectificationValidator {

    /** Escala decimal fijada para puntajes (CI-69). */
    private static final int POINTS_SCALE = 2;

    /** Digitos enteros que admite un puntaje NUMERIC(5,2), de 0 a 100 (CI-69). */
    private static final int POINTS_INTEGER_DIGITS = 3;

    /** Configuracion del tope maximo de respuestas por lote. */
    private final BulkCorrectionSettings bulkSettings;

    /**
     * Valida la solicitud completa de rectificacion masiva.
     *
     * @param request solicitud a validar
     * @return lista de identificadores unicos de correccion solicitados
     * @throws FieldRuleViolationException 400 si la solicitud incumple una regla de campo
     * @throws TheoryException 400 si el lote supera el limite configurado
     */
    public List<UUID> validate(final BulkRectifyRequest request) {
        if (request == null) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "request", "correction.bulk.request_required");
        }
        if (request.contentId() == null) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "content_id", "correction.bulk.content_id_required");
        }
        if (request.questionId() == null) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "question_id", "correction.bulk.question_required");
        }
        final List<UUID> requested = request.correctionIds();
        // HU90 (H-05): un null en la lista no es un id; si pasara, el orden del resultado terminaria en 500.
        if (requested == null || requested.isEmpty() || requested.stream().anyMatch(Objects::isNull)) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "correction_ids", "correction.bulk.required");
        }
        final int maxLimit = bulkSettings.bulkMaxSize();
        if (requested.size() > maxLimit) {
            throw new TheoryException(TheoryErrorCode.THEORY_CORRECTION_BULK_TOO_LARGE,
                    "correction_ids: correction.bulk.too_large", Map.of("max", maxLimit));
        }
        final List<UUID> distinctIds = requested.stream().distinct().toList();
        if (distinctIds.size() > maxLimit) {
            throw new TheoryException(TheoryErrorCode.THEORY_CORRECTION_BULK_TOO_LARGE,
                    "correction_ids: correction.bulk.too_large", Map.of("max", maxLimit));
        }
        validateReason(request.reason());
        validateModeAndPoints(request.mode(), request.points());
        return distinctIds;
    }

    private void validateReason(final String reason) {
        // El motivo es opcional (D-J); solo se limita su largo cuando viene.
        if (reason != null
                && reason.codePointCount(0, reason.length()) > CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "reason", "correction.reason.too_long",
                    Map.of("max", CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS),
                    "reason: correction.reason.too_long", null);
        }
    }

    private void validateModeAndPoints(final BulkRectifyMode mode, final BigDecimal points) {
        if (mode == null) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "mode", "correction.bulk.mode_required");
        }
        if (mode != BulkRectifyMode.POINTS && points != null) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "points", "correction.bulk.points_not_allowed");
        }
        if (mode == BulkRectifyMode.POINTS) {
            if (points == null) {
                throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "points", "correction.bulk.points_required");
            }
            // HU90 (H-07): sin el tope de enteros de NUMERIC(5,2) (CI-69), un 1e999999999 pasa el chequeo de
            // escala (es negativa) y el setScale de la rectificacion termina en ArithmeticException. La resta va
            // en long: con 1e2147483647 la escala es -Integer.MAX_VALUE y en int desborda a negativo.
            if (points.compareTo(BigDecimal.ZERO) < 0 || points.scale() > POINTS_SCALE
                    || (long) points.precision() - points.scale() > POINTS_INTEGER_DIGITS) {
                throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "points", "correction.points.invalid",
                        Map.of("min", BigDecimal.ZERO, "integer", POINTS_INTEGER_DIGITS, "fraction", POINTS_SCALE),
                        "points: correction.points.invalid", null);
            }
        }
    }
}
