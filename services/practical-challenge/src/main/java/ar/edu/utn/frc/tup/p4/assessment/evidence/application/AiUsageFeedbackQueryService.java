package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Autoriza al alumno dueño o al docente del curso con la misma política de lectura de intentos que usa la evaluación de
 * IA, y recién entonces devuelve el feedback formativo. Un intento abierto, ajeno o inexistente no se distingue: en los
 * tres casos no hay respuesta.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AiUsageFeedbackQueryService {

    /** Política de lectura de intentos existente. */
    private final CorrectionQueryService attempts;

    /** Perfil de uso de IA. */
    private final AiUsageProfileService profiles;

    /**
     * Lee el feedback de un intento cerrado que el llamador puede leer.
     * @param attemptId el intento
     * @param callerId quien llama
     * @param student si el llamador está limitado a sus propios intentos
     * @return el feedback, o vacío si el intento sigue abierto
     */
    public Optional<AiUsageFeedbackResponse> find(String attemptId, String callerId, boolean student) {
        AttemptEntity attempt = attempts.authorizedAttempt(attemptId, callerId, student, false);
        if (attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
            return Optional.empty();
        }
        return Optional.of(profiles.feedback(attemptId));
    }
}
