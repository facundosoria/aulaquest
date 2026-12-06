package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.ChallengeResultRectifiedPayload;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import org.springframework.context.MessageSource;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Verifica evidencia del resultado sin recalcular veredicto ni recursos. */
public final class AttemptResultEvidence {

    /** Escala histórica cuando el cierre no informa max_score. */
    private static final int LEGACY_MAX_SCORE = 100;

    /** Clase utilitaria sin instancias. */
    private AttemptResultEvidence() {
    }

    /** Rechaza una aprobación contradictoria antes de producir cualquier efecto.
     * @param attemptId intento
     * @param approved veredicto institucional
     * @param minimums mínimos efectivos conocidos
     * @param messages textos del servicio
     */
    public static void requireConsistentVerdict(UUID attemptId, boolean approved, Boolean minimums, MessageSource messages) {
        requireConsistentVerdict(attemptId, approved, minimums, false, messages);
    }

    /** Rechaza una aprobación contradictoria, salvo dispensa del profesor.
     * @param attemptId intento
     * @param approved veredicto institucional
     * @param minimums mínimos efectivos conocidos
     * @param waived la revisión dispensa los mínimos obligatorios
     * @param messages textos del servicio
     */
    public static void requireConsistentVerdict(UUID attemptId, boolean approved, Boolean minimums, boolean waived,
                                                MessageSource messages) {
        require(!approved || waived || !Boolean.FALSE.equals(minimums), attemptId, "verdict", messages);
    }

    /** Comprueba un reenvío del cierre, incluso bajo otra identidad de envelope.
     * @param stored cierre ya aplicado
     * @param result cierre recibido
     * @param messages textos del servicio
     */
    public static void verifyClosure(XpMovementEntity stored, ChallengeResult result, MessageSource messages) {
        UUID attemptId = result.attemptId();
        require(sameIdentity(stored, result.studentId(), result.courseCohortId(), result.challengeId(), attemptId)
                && (result.nodeIdHint() == null || Objects.equals(stored.getNodeId(), result.nodeIdHint()))
                && (attemptId == null || Integer.valueOf(1).equals(stored.getResultRevision())),
                attemptId, "closure-identity", messages);
        require(Objects.equals(stored.getStatus(), result.status())
                && Objects.equals(stored.getScore(), result.score())
                && Objects.equals(stored.getAttemptNumber(), result.attemptNumber())
                && compatible(stored.getRequiredMinimumsMet(), result.requiredMinimumsMet())
                && compatible(stored.getMaxScore(), result.maxScore())
                && (stored.getTargetExperience() == null || stored.getTargetExperience() == result.xp()),
                attemptId, "initial-result", messages);
    }

    /** Comprueba que la revisión pertenezca al cierre local.
     * @param closure cierre aplicado
     * @param payload revisión recibida
     * @param messages textos del servicio
     */
    public static void verifyIdentity(XpMovementEntity closure, ChallengeResultRectifiedPayload payload, MessageSource messages) {
        require(sameIdentity(closure, payload.userId(), payload.courseId(), payload.challengeId(), payload.attemptId())
                && (payload.closureEventId() == null || payload.closureEventId().equals(closure.getEventId())),
                payload.attemptId(), "rectification-identity", messages);
    }

    /** Una revisión de negocio repetida no puede traer otro resultado ni recursos.
     * @param stored revisión aplicada
     * @param payload reenvío
     * @param messages textos del servicio
     */
    public static void verifyRevision(XpMovementEntity stored, ChallengeResultRectifiedPayload payload, MessageSource messages) {
        require(Objects.equals(stored.getResultRevision(), payload.resultRevision())
                && Objects.equals(stored.getStatus(), payload.status())
                && Objects.equals(stored.getScore(), payload.score())
                && compatible(stored.getRequiredMinimumsMet(), payload.requiredMinimumsMet())
                && sameWaiver(stored.getMinimumsWaived(), payload.minimumsWaived())
                && compatible(stored.getMaxScore(), payload.maxScore())
                && compatible(stored.getPreviousResultRevision(), payload.previousResultRevision())
                && compatible(stored.getSourceRevision(), payload.sourceRevision())
                && (stored.getTargetExperience() == null
                    || stored.getTargetExperience().equals(payload.targetExperience())),
                payload.attemptId(), "revision", messages);
    }

    /** La ausencia legacy nunca levanta un mínimo incumplido.
     * @param attempt movimientos ordenados
     * @param received valor recibido
     * @param messages textos del servicio
     * @return indicador efectivo
     */
    public static Boolean minimums(List<XpMovementEntity> attempt, Boolean received, MessageSource messages) {
        boolean restricted = attempt.stream().anyMatch(m -> Boolean.FALSE.equals(m.getRequiredMinimumsMet()));
        if (restricted) {
            require(!Boolean.TRUE.equals(received), attempt.getFirst().getAttemptId(), "minimums-override", messages);
            return Boolean.FALSE;
        }
        return received != null ? received : attempt.getLast().getRequiredMinimumsMet();
    }

    /** Incorpora una escala desconocida solo en una revisión nueva.
     * @param attempt historial del intento
     * @param received escala recibida
     * @param messages textos del servicio
     * @return escala explícita o heredada; null si sigue sin conocerse
     */
    public static Integer scale(List<XpMovementEntity> attempt, Integer received, MessageSource messages) {
        Integer known = attempt.stream().map(XpMovementEntity::getMaxScore).filter(Objects::nonNull)
                .reduce((previous, current) -> current).orElse(null);
        require(known == null || compatible(known, received), attempt.getFirst().getAttemptId(), "scale-changed", messages);
        return received != null ? received : known;
    }

    /** Admite saltos de snapshots sin permitir una cadena que retroceda.
     * @param last última revisión aplicada
     * @param payload revisión nueva
     * @param messages textos del servicio
     */
    public static void verifyPreviousRevision(XpMovementEntity last, ChallengeResultRectifiedPayload payload,
                                              MessageSource messages) {
        require(payload.previousResultRevision() == null || payload.previousResultRevision() >= last.getResultRevision(),
                payload.attemptId(), "previous-revision", messages);
    }

    /** Valida la nota en la escala conocida, sin usarla para aprobar.
     * @param attemptId intento
     * @param score nota
     * @param maxScore escala explícita o null legacy
     * @param messages textos del servicio
     */
    public static void verifyScore(UUID attemptId, Integer score, Integer maxScore, MessageSource messages) {
        int maximum = maxScore == null ? LEGACY_MAX_SCORE : maxScore;
        require(maximum > 0 && (score == null || score >= 0 && score <= maximum), attemptId, "score-scale", messages);
    }

    private static boolean sameIdentity(XpMovementEntity stored, UUID studentId, UUID courseId,
                                        UUID challengeId, UUID attemptId) {
        return Objects.equals(stored.getStudentId(), studentId) && Objects.equals(stored.getCourseCohortId(), courseId)
                && Objects.equals(stored.getChallengeId(), challengeId) && Objects.equals(stored.getAttemptId(), attemptId);
    }

    /** Ausente y false son lo mismo: no hay dispensa.
     * @param stored dispensa guardada
     * @param received dispensa recibida
     * @return true si no se contradicen
     */
    private static boolean sameWaiver(Boolean stored, Boolean received) {
        return Boolean.TRUE.equals(stored) == Boolean.TRUE.equals(received);
    }

    private static boolean compatible(Object known, Object received) {
        return received == null || Objects.equals(known, received);
    }

    private static void require(boolean valid, UUID attemptId, String reason, MessageSource messages) {
        if (!valid) {
            throw new NonRetryableEventException(messages.getMessage("error.event.result-conflict." + reason,
                    new Object[] {attemptId}, Locale.getDefault()));
        }
    }
}
