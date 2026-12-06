package ar.edu.utn.frc.tup.p4.dtos.marketplace;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * HU89 - El motor pide copiar el contenido de un desafio publicado en su marketplace
 * (G09-HU46, issue #82). Es el {@code TheoreticalContentCopyRequest} del motor.
 *
 * @param sourceRevision    la revision que el motor congelo al publicar; si ya no es la vigente, 409
 * @param newChallengeId    el desafio nuevo del motor, identidad estable de la copia
 * @param targetProfessorId el profesor que copia, dueno del contenido nuevo
 * @param destinationCourseCohortId F-01: cohorte destino; si viene, la copia pertenece a la cohorte y no al profesor
 */
@Schema(description = "Copia de un contenido publicado, la pide el motor con su token de servicio")
public record ContentCopyRequest(

        @Schema(description = "Revision del contenido que el motor congelo al publicar",
                example = "sha256:9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08")
        @NotBlank(message = "falta la source_revision")
        @Size(max = ContentCopyRequest.MAX_REVISION_LENGTH, message = "la source_revision es demasiado larga")
        @JsonProperty("source_revision")
        String sourceRevision,

        @Schema(description = "Desafio nuevo del motor que recibe la copia", example = "f3b2c5d4-0000-0000-8000-000000000002")
        @NotNull(message = "falta el new_challenge_id")
        @JsonProperty("new_challenge_id")
        UUID newChallengeId,

        @Schema(description = "Profesor que copia", example = "b6a1b4c3-0000-0000-8000-000000000001")
        @NotNull(message = "falta el target_professor_id")
        @JsonProperty("target_professor_id")
        UUID targetProfessorId,

        @Schema(description = "F-01: cohorte destino de la copia. Si viene, la copia pertenece a la cohorte y "
                + "no aparece en 'Mis cuestionarios' del profesor; si no, queda en su banco personal",
                example = "8f14e45f-ceea-467a-9a36-dedd4b3b7e11")
        @JsonProperty("destination_course_cohort_id")
        UUID destinationCourseCohortId) {

    /** El largo de la columna en la que el motor guarda la revision. */
    public static final int MAX_REVISION_LENGTH = 100;

    /**
     * Una copia al banco personal del profesor, sin cohorte destino.
     *
     * @param revision    la revision verificada
     * @param destination el desafio destino
     * @param professor   el profesor que copia
     */
    public ContentCopyRequest(final String revision, final UUID destination, final UUID professor) {
        this(revision, destination, professor, null);
    }
}
