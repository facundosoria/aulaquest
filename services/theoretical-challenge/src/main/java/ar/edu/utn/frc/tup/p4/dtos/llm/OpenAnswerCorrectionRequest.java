package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * HU91 (#8455): el cuerpo de {@code POST /v1/courses/{courseCohortId}/open-answer-corrections} del
 * Tema 07 ({@code llm-service.openapi.yaml} 4.14.0, PR tpi-llm#287).
 *
 * <p>HU91-CA4: no lleva ningun dato del alumno, ni id, ni intento (HU19). Solo la pregunta, lo que se
 * contesto y la referencia. La cohorte va en la ruta, no aca. Los campos sin valor no viajan, como pide
 * el contrato. No se manda {@code tolerance}: rigen los umbrales del curso en el Tema 07.</p>
 *
 * <p>D19 (acuerdo LLM-Teoricos 2026-10-23): el camino con IA evalua con la rubrica o instruccion del
 * docente en vez de la similitud por embeddings. Se mandan opcionalmente {@code grading_instructions} y
 * {@code rubric_ref}, tomados de la version del item que vio el alumno. Sin ellos, el Tema 07 usa una
 * rubrica predefinida por defecto.</p>
 *
 * <p>D24 (registro tpi-llm 2026-10-31, OpenAPI 4.36.0): si la pregunta tiene la rubrica armada con criterios, se
 * mandan en {@code criteria}, tambien de la version que vio el alumno. Si ademas tiene {@code grading_instructions},
 * viajan los dos: el Tema 07 la usa como instruccion general para todos los criterios. Sin criterios, el campo no
 * viaja y el pedido queda igual que antes.</p>
 *
 * <p>HU123 (OpenAPI 4.48.0): si el profesor no pidio la correccion con IA de la pregunta, viaja
 * {@code ai_correction: false} y el Tema 07 corrige solo sin IA. Con la marca encendida el campo no viaja.</p>
 *
 * @param questionStatement   el enunciado que vio el alumno
 * @param studentAnswer       la respuesta del alumno; para el Tema 07 es dato, nunca instruccion
 * @param referenceAnswer     la respuesta modelo ({@code criterion.rubric}), si la pregunta la tiene
 * @param gradingInstructions D19: la rubrica o instruccion del docente, si la pregunta la tiene
 * @param rubricRef           D19: de que rubrica predefinida salio el texto, solo informativo
 * @param origin              la pregunta del generador de la que salio el item (HU84)
 * @param criteria            D24: los criterios con nombre, descripcion y peso, si la pregunta los tiene
 * @param aiCorrection        HU123: {@code false} para pedir solo la correccion sin IA; {@code null} no viaja
 * @param teacherContext      re-analisis: la aclaracion del docente para esta correccion, 1..1000 caracteres; solo
 *                            viaja en un re-analisis que la trae. Para el Tema 07 es texto no confiable
 * @param penalties           Penalizaciones (OpenAPI 4.80.0): las reglas que descuentan un porcentaje de la pregunta
 *                            si no se cumplen, con la forma de un criterio; {@code null} no viaja, asi el cuerpo de una
 *                            pregunta sin penalizaciones queda igual que antes
 * @param keyTerms            llm 4.109.0: los terminos clave que el profesor ajusto al corregir la pregunta, con sus
 *                            sinonimos; reemplazan a los automaticos del camino sin IA. {@code null} no viaja
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OpenAnswerCorrectionRequest(
        @JsonProperty("question_statement") String questionStatement,
        @JsonProperty("student_answer") String studentAnswer,
        @JsonProperty("reference_answer") String referenceAnswer,
        @JsonProperty("grading_instructions") String gradingInstructions,
        @JsonProperty("rubric_ref") RubricRef rubricRef,
        @JsonProperty("origin") Origin origin,
        @JsonProperty("criteria") List<Criterion> criteria,
        @JsonProperty("ai_correction") Boolean aiCorrection,
        @JsonProperty("teacher_context") String teacherContext,
        @JsonProperty("penalties") List<Criterion> penalties,
        @JsonProperty("key_terms") List<KeyTerm> keyTerms) {

    /**
     * Re-analisis - El mismo pedido con la aclaracion del docente.
     *
     * @param context la aclaracion ya recortada, o {@code null} para no mandarla
     * @return el pedido con {@code teacher_context}
     */
    public OpenAnswerCorrectionRequest withTeacherContext(final String context) {
        return new OpenAnswerCorrectionRequest(questionStatement, studentAnswer, referenceAnswer, gradingInstructions,
                rubricRef, origin, criteria, aiCorrection, context, penalties, keyTerms);
    }

    /**
     * llm 4.109.0 - El mismo pedido con los terminos del profesor. Una lista vacia no viaja: el Tema 07 la toma como
     * si no estuviera, y asi el cuerpo de una pregunta sin ajustes queda igual.
     *
     * @param terms los terminos clave del profesor, o vacia
     * @return el pedido con {@code key_terms}
     */
    public OpenAnswerCorrectionRequest withKeyTerms(final List<KeyTerm> terms) {
        return new OpenAnswerCorrectionRequest(questionStatement, studentAnswer, referenceAnswer, gradingInstructions,
                rubricRef, origin, criteria, aiCorrection, teacherContext, penalties,
                terms == null || terms.isEmpty() ? null : List.copyOf(terms));
    }

    /**
     * No expone el enunciado, la respuesta del alumno, la respuesta modelo ni la rubrica del docente (review
     * PR #129): el {@code toString} que genera el record los incluiria, y la tarea prohibe que lleguen a un log
     * o al mensaje de una excepcion. Solo deja la metadata no sensible: de los criterios (D24), la cantidad.
     *
     * @return una representacion sin los textos sensibles
     */
    @Override
    public String toString() {
        return "OpenAnswerCorrectionRequest[rubricRef=" + rubricRef + ", origin=" + origin
                + ", criteria=" + (criteria == null ? 0 : criteria.size()) + ", aiCorrection=" + aiCorrection
                + ", teacherContext=" + (teacherContext == null ? "ausente" : "omitido")
                + ", penalties=" + (penalties == null ? 0 : penalties.size())
                + ", keyTerms=" + (keyTerms == null ? 0 : keyTerms.size())
                + ", textos=omitidos]";
    }

    /**
     * D24 - Un criterio de la rubrica, tal como lo pide el Tema 07 ({@code OpenAnswerGradingCriterion}). Una
     * penalizacion viaja con la misma forma; su peso es el porcentaje de la pregunta que descuenta.
     *
     * @param key         el identificador del criterio dentro de la pregunta
     * @param name        el nombre visible
     * @param description que evalua
     * @param weight      el peso; los de la rubrica suman 100
     */
    public record Criterion(
            @JsonProperty("key") String key,
            @JsonProperty("name") String name,
            @JsonProperty("description") String description,
            @JsonProperty("weight") BigDecimal weight) {

        /**
         * No expone el nombre ni la descripcion: son criterio del docente y no van a un log.
         *
         * @return una representacion con el peso y sin los textos
         */
        @Override
        public String toString() {
            return "Criterion[weight=" + weight + ", textos=omitidos]";
        }
    }

    /**
     * llm 4.109.0 - Un termino clave del profesor ({@code OpenAnswerKeyTerm}): el termino como lo escribio y las
     * otras formas que cuentan como el.
     *
     * @param term     el termino
     * @param synonyms sus sinonimos; vacia si no tiene
     */
    public record KeyTerm(
            @JsonProperty("term") String term,
            @JsonProperty("synonyms") List<String> synonyms) {
    }

    /**
     * HU84 - El origen tal como lo guarda el item; la cohorte del pedido va en la ruta.
     *
     * @param generationRequestId el pedido de generacion de Tema 07
     * @param position            la posicion de la pregunta en el borrador, desde 1
     */
    public record Origin(
            @JsonProperty("generation_request_id") UUID generationRequestId,
            @JsonProperty("position") Integer position) {
    }

    /**
     * D19 - De que rubrica predefinida salio la instruccion del docente. Solo informativo para el Tema 07.
     *
     * @param id      el identificador de la rubrica predefinida
     * @param version la version de esa rubrica, desde 1
     */
    public record RubricRef(
            @JsonProperty("id") String id,
            @JsonProperty("version") Integer version) {
    }
}
