package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.SuggestionSource;
import ar.edu.utn.frc.tup.p4.validation.impl.RubricCriteriaRules;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * HU91 - Arma el cuerpo del pedido de sugerencia al Tema 07 desde la version de la pregunta que vio el alumno: el
 * enunciado, la respuesta modelo, la rubrica del docente (D19) y sus criterios con peso (D24).
 *
 * <p>Vive aparte de {@link CorrectionSuggestionService}, que se ocupa de cuando pedir y de guardar el resultado.</p>
 */
final class OpenAnswerCorrectionBody {

    private OpenAnswerCorrectionBody() {
    }

    /**
     * El pedido: el enunciado y la rubrica de la version que vio el alumno, no los de la vigente. Asi un
     * reintento manda el mismo cuerpo aunque el profesor edite la pregunta mientras tanto, y el Tema 07 no
     * lo rechaza con {@code 422 idempotency_key_reused}.
     *
     * <p><strong>Excepcion aceptada (HU123):</strong> {@code ai_correction} sale de la version con la que se corrige
     * y se lee en cada intento, asi que cambiarla entre dos intentos cambia el fingerprint. El riesgo y por que se
     * acepta estan en {@code hu123-corregir-con-ia-por-pregunta.md}, seccion 4.</p>
     *
     * @param mapper para leer el criterion guardado
     * @param source la respuesta y su pregunta
     * @param answer lo que escribio el alumno
     * @return el cuerpo, sin datos del alumno (HU91-CA4)
     */
    static OpenAnswerCorrectionRequest of(final JsonMapper mapper, final SuggestionSource source, final String answer) {
        final JsonNode criterion = OpenAnswerTexts.read(mapper, source.criterion());
        final String rubric = OpenAnswerTexts.text(criterion.path("rubric"));
        // D19: la rubrica o instruccion del docente y la referencia de rubrica, tomadas de la version que vio el
        // alumno (como el enunciado y la referencia). Si el profesor las edita despues, el reintento manda las de antes.
        final String gradingInstructions = OpenAnswerTexts.text(criterion.path("grading_instructions"));
        final OpenAnswerCorrectionRequest.RubricRef rubricRef = rubricRef(criterion.path("rubric_ref"));
        // D24: los criterios con peso, si la pregunta los tiene; sin ellos el campo no viaja.
        final List<OpenAnswerCorrectionRequest.Criterion> criteria = exactTotal(criteria(criterion.path("criteria")));
        // Penalizaciones: con la forma de un criterio y de la version que vio el alumno; sin ellas no viajan.
        final List<OpenAnswerCorrectionRequest.Criterion> penalties = criteria(criterion.path("penalties"));
        // HU123: el origin solo viaja en la ruta del generador, o sea cuando esta su cohorte (originCourseCohortId).
        // Si falta -aunque haya generationRequestId y position, como en una importacion parcial (D1)- se omite,
        // porque la ruta usa la cohorte del curso del item (HU111): mandar origin contra esa cohorte haria que el
        // Tema 07 lo matchee contra otro material y devuelva NO_SUPPORT en vez de buscar por enunciado (STATEMENT_SEARCH).
        final OpenAnswerCorrectionRequest.Origin origin = source.courseCohortId() != null
                && source.generationRequestId() != null && source.position() != null
                ? new OpenAnswerCorrectionRequest.Origin(source.generationRequestId(), source.position()) : null;
        final boolean noInstructions = gradingInstructions == null || gradingInstructions.isBlank();
        // D24: el Tema 07 responde 400 a un rubric_ref sin texto. El alta ya lo exige; esto cubre las filas de antes.
        return new OpenAnswerCorrectionRequest(source.statement(), answer,
                rubric == null || rubric.isBlank() ? null : rubric,
                noInstructions ? null : gradingInstructions,
                noInstructions ? null : rubricRef, origin, criteria.isEmpty() ? null : criteria,
                // HU123: sin la marca del profesor, solo sin IA. Con ella el campo no viaja y el cuerpo queda
                // igual que antes, asi un reintento de un pedido viejo no cambia de fingerprint.
                source.aiCorrection() ? null : Boolean.FALSE,
                // Re-analisis: la aclaracion del docente la suma SuggestionReanalysisSweep; la sugerencia no la lleva.
                null, penalties.isEmpty() ? null : penalties, null);
    }

    /**
     * D24 - Los criterios de la rubrica, de la version que vio el alumno, en el orden en que los cargo el docente.
     * El alta ya los valido con las mismas reglas que el Tema 07, asi que se mandan tal cual; el peso viaja como
     * decimal, no como {@code double}. Las penalizaciones se leen igual: tienen la misma forma.
     *
     * @param node el valor de {@code criteria} (o de {@code penalties}) del criterion
     * @return los criterios; vacia si la pregunta no los tiene
     */
    private static List<OpenAnswerCorrectionRequest.Criterion> criteria(final JsonNode node) {
        final List<OpenAnswerCorrectionRequest.Criterion> criteria = new ArrayList<>();
        if (!node.isArray()) {
            return criteria;
        }
        for (final JsonNode criterion : node) {
            final JsonNode weight = criterion.path("weight");
            criteria.add(new OpenAnswerCorrectionRequest.Criterion(OpenAnswerTexts.text(criterion.path("key")),
                    OpenAnswerTexts.text(criterion.path("name")), OpenAnswerTexts.text(criterion.path("description")),
                    weight.isNumber() ? weight.decimalValue() : null));
        }
        return criteria;
    }

    /**
     * D24 - El alta acepta pesos que suman 100 con la tolerancia de {@link RubricCriteriaRules#SUM_TOLERANCE}, pero el
     * Tema 07 exige la suma exacta. El resto (de centesimos) se suma al criterio de mayor peso, el primero si hay
     * empate, para que el pedido llegue con 100. Si el desvio supera la tolerancia o falta algun peso, se manda tal
     * cual: esa fila no la aceptaria el alta.
     *
     * @param criteria los criterios de la version que vio el alumno
     * @return los criterios con la suma exacta, o los mismos si no hace falta o no se puede
     */
    private static List<OpenAnswerCorrectionRequest.Criterion> exactTotal(
            final List<OpenAnswerCorrectionRequest.Criterion> criteria) {
        if (criteria.isEmpty() || criteria.stream().anyMatch(c -> c.weight() == null)) {
            return criteria;
        }
        BigDecimal sum = BigDecimal.ZERO;
        int heaviest = 0;
        for (int i = 0; i < criteria.size(); i++) {
            final BigDecimal weight = criteria.get(i).weight();
            sum = sum.add(weight);
            if (weight.compareTo(criteria.get(heaviest).weight()) > 0) {
                heaviest = i;
            }
        }
        final BigDecimal rest = RubricCriteriaRules.TOTAL_WEIGHT.subtract(sum);
        if (rest.signum() == 0 || rest.abs().compareTo(RubricCriteriaRules.SUM_TOLERANCE) > 0) {
            return criteria;
        }
        final List<OpenAnswerCorrectionRequest.Criterion> adjusted = new ArrayList<>(criteria);
        final OpenAnswerCorrectionRequest.Criterion top = criteria.get(heaviest);
        adjusted.set(heaviest, new OpenAnswerCorrectionRequest.Criterion(top.key(), top.name(), top.description(),
                top.weight().add(rest)));
        return adjusted;
    }

    /**
     * D19 - Arma la referencia de rubrica del pedido desde el {@code criterion}. Solo si viene completa: la
     * validacion del alta la exige entera, asi que una incompleta aca seria una fila vieja que no se manda.
     *
     * @param node el valor de {@code rubric_ref} del criterion
     * @return la referencia, o {@code null} si no esta o esta incompleta
     */
    private static OpenAnswerCorrectionRequest.RubricRef rubricRef(final JsonNode node) {
        if (!node.isObject()) {
            return null;
        }
        final JsonNode id = node.path("id");
        final JsonNode version = node.path("version");
        if (!id.isString() || !version.isIntegralNumber() || !version.canConvertToInt()) {
            return null;
        }
        return new OpenAnswerCorrectionRequest.RubricRef(id.stringValue(), version.asInt());
    }
}
