package ar.edu.utn.frc.tup.p4.dtos.integrity.review;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Evidencia de telemetría y alertas para reproducir una evaluación (HU115).
 * @param evaluationId identificador de la evaluación
 * @param challengeId desafío del contenido; el front resuelve su título con el motor
 * @param attemptLabel número de intento para mostrar
 * @param submittedAt instante de entrega
 * @param questions preguntas en el orden histórico del contenido
 * @param studentName nombre público del alumno, o null si Usuarios no responde
 * @param snapshotsPurgedAt cuándo se vaciaron las fotos del texto por retención (HU118), o null si se conservan
 */
public record IntegrityReviewDetail(
        @JsonProperty("evaluation_id") UUID evaluationId,
        @JsonProperty("challenge_id") UUID challengeId,
        @Schema(description = "Número del intento del alumno en el desafío: su orden de entrega entre todas las "
                + "versiones del desafío, no el attempt_number del despacho", example = "Intento 2")
        @JsonProperty("attempt_label") String attemptLabel,
        @JsonProperty("submitted_at") Instant submittedAt,
        List<Question> questions,
        @Schema(description = "Nombre público, solo visible ante una sospecha de integridad", nullable = true)
        @JsonProperty("student_name") String studentName,
        @Schema(description = "Cuándo se vaciaron las fotos del texto por retención (HU118); null si se conservan",
                nullable = true)
        @JsonProperty("snapshots_purged_at") Instant snapshotsPurgedAt) {

    /** Una pregunta del contenido en el orden presentado al alumno.
     * @param itemVersionId versión histórica de la pregunta
     * @param order orden de presentación
     * @param type tipo de pregunta
     * @param statement enunciado histórico
     * @param flags alertas asociadas
     * @param events hechos de telemetría asociados
     * @param snapshots fotos del texto de respuesta
     */
    public record Question(
            @JsonProperty("item_version_id") Long itemVersionId,
            @JsonProperty("order") int order,
            String type,
            String statement,
            List<Flag> flags,
            List<Event> events,
            List<Snapshot> snapshots) {
    }

    /** Alerta persistida y secuencias que la sustentan.
     * @param flagId identificador de la alerta
     * @param code código de detección
     * @param severity severidad
     * @param status estado de revisión
     * @param createdAt fecha de detección
     * @param evidenceSeqs secuencias de evidencia
     */
    public record Flag(
            @JsonProperty("flag_id") UUID flagId,
            String code,
            String severity,
            String status,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("evidence_seqs") List<Long> evidenceSeqs) {
    }

    /** Hecho de telemetría que se reproduce en la línea de tiempo.
     * @param seq secuencia del hecho
     * @param type tipo del hecho
     * @param clientTs fecha informada por el cliente
     * @param data datos del hecho
     */
    public record Event(long seq, String type,
                        @JsonProperty("client_ts") Instant clientTs,
                        Map<String, Object> data) {
    }

    /** Foto del texto capturada durante la respuesta.
     * @param seq secuencia de la foto
     * @param clientTs fecha informada por el cliente
     * @param text texto capturado
     */
    public record Snapshot(long seq,
                           @JsonProperty("client_ts") Instant clientTs,
                           String text) {
    }
}
