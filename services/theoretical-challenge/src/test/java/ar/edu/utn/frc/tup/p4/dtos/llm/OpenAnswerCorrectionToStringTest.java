package ar.edu.utn.frc.tup.p4.dtos.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU91 (review PR #129) - El {@code toString} de los DTOs del corrector no filtra lo que la tarea prohibe
 * loguear (enunciado, respuesta del alumno, rubrica del docente y fundamento). El record los incluiria solo.
 */
class OpenAnswerCorrectionToStringTest {

    @Test
    @DisplayName("review PR #129 - el toString del pedido no expone enunciado, respuesta, rubrica ni criterios (D24)")
    void requestToStringHidesTheSensitiveText() {
        final OpenAnswerCorrectionRequest request = new OpenAnswerCorrectionRequest(
                "Enunciado secreto", "Respuesta del alumno", "Respuesta modelo",
                "Rubrica del docente", new OpenAnswerCorrectionRequest.RubricRef("ensayo", 2), null,
                List.of(new OpenAnswerCorrectionRequest.Criterion("concepto", "Nombre secreto", "Descripcion secreta",
                        new BigDecimal("60")), new OpenAnswerCorrectionRequest.Criterion("ejemplo", "Ejemplo", "Da uno",
                        new BigDecimal("40"))), null, null, null, null);

        assertThat(request.toString())
                .doesNotContain("Enunciado secreto")
                .doesNotContain("Respuesta del alumno")
                .doesNotContain("Respuesta modelo")
                .doesNotContain("Rubrica del docente")
                .doesNotContain("Nombre secreto")
                .doesNotContain("Descripcion secreta")
                .contains("ensayo")
                .contains("criteria=2");
        assertThat(request.criteria().getFirst().toString()).doesNotContain("Nombre secreto").doesNotContain("Descripcion");
    }

    @Test
    @DisplayName("Re-analisis - el toString del pedido no expone la aclaracion del profesor")
    void requestToStringHidesTheTeacherContext() {
        final OpenAnswerCorrectionRequest request = new OpenAnswerCorrectionRequest("Enunciado", "Respuesta", null,
                null, null, null, null, null, null, null, null).withTeacherContext("Aclaracion secreta del profesor");

        assertThat(request.teacherContext()).isEqualTo("Aclaracion secreta del profesor");
        assertThat(request.toString()).doesNotContain("Aclaracion secreta").contains("teacherContext=omitido");
    }

    @Test
    @DisplayName("review PR #129 - el toString de la respuesta no expone la justificacion")
    void responseToStringHidesTheJustification() {
        final OpenAnswerCorrectionResponse response = new OpenAnswerCorrectionResponse(
                true, true, "RUBRIC_MET", "AI", null, null, null, null, false, "open-answer-ai-v2",
                "APPLIED", 0.75, "Fundamento secreto del docente", "p1", "modelo-x", null, null, null, null);

        assertThat(response.toString())
                .doesNotContain("Fundamento secreto del docente")
                .contains("APPLIED");
    }

    @Test
    @DisplayName("D24 - el toString del desglose por criterio no expone nombres ni fundamentos")
    void criteriaScoresToStringHidesTheTexts() {
        final OpenAnswerCorrectionResponse.CriterionScore score = new OpenAnswerCorrectionResponse.CriterionScore(
                "concepto", "Nombre secreto", new BigDecimal("60"), 0.5, "Fundamento secreto del criterio");
        final OpenAnswerCorrectionResponse response = new OpenAnswerCorrectionResponse(
                true, true, "RUBRIC_MET", "AI", null, null, null, null, false, "open-answer-ai-v3",
                "APPLIED", 0.75, "Fundamento", "p1", "modelo-x", List.of(score), null, null, null);

        assertThat(response.toString()).doesNotContain("Fundamento secreto del criterio").doesNotContain("Nombre secreto")
                .contains("criteriaScores=1");
        assertThat(score.toString()).doesNotContain("Fundamento secreto del criterio").doesNotContain("Nombre secreto");
    }
}
