package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.KeyTermDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

/**
 * llm 4.109.0 - Lo que el profesor deja para el corrector sin IA del Tema 07 y como viaja: los terminos clave de la
 * pregunta del cuestionario, con sus sinonimos.
 *
 * <p>Se guardan como JSON en {@code content_items.key_terms}. Cambiarlos sube la revision de la pregunta, que entra
 * en la {@code Idempotency-Key}: el Tema 07 rechaza la misma clave con otro cuerpo. En la revision 0 el pedido y la
 * clave quedan como antes.</p>
 */
public final class TeacherCorrectorInputs {

    /** Sin terminos: el pedido de siempre. */
    static final ManualCorrectionRepository.CorrectorInputs NONE =
            new ManualCorrectionRepository.CorrectorInputs(null, 0);

    /** La clave de cada termino en el JSON guardado. */
    private static final String TERM = "term";

    /** La clave de los sinonimos de cada termino en el JSON guardado. */
    private static final String SYNONYMS = "synonyms";

    private TeacherCorrectorInputs() {
    }

    /**
     * El pedido con los terminos que dejo el profesor.
     *
     * @param mapper  para leer el JSON guardado
     * @param request el pedido armado con la version que vio el alumno
     * @param inputs  lo guardado para la pregunta
     * @return el pedido; igual al de antes si no hay nada guardado
     */
    public static OpenAnswerCorrectionRequest apply(final JsonMapper mapper, final OpenAnswerCorrectionRequest request,
                                                    final ManualCorrectionRepository.CorrectorInputs inputs) {
        final List<OpenAnswerCorrectionRequest.KeyTerm> terms = keyTerms(mapper, inputs.keyTerms()).stream()
                .map(term -> new OpenAnswerCorrectionRequest.KeyTerm(term.term(), term.synonyms()))
                .toList();
        return request.withKeyTerms(terms);
    }

    /**
     * La clave del pedido de sugerencia de una respuesta, con la revision de lo guardado.
     *
     * @param evaluationItemId la fila de {@code evaluation_item} de la respuesta
     * @param inputs           lo guardado para la pregunta
     * @return la clave; la de siempre en la revision 0
     */
    public static UUID suggestionKey(final long evaluationItemId,
                                     final ManualCorrectionRepository.CorrectorInputs inputs) {
        return SuggestionIdempotencyKey.of(evaluationItemId, inputs.revision());
    }

    /**
     * Lee los terminos guardados. Un JSON roto o ausente se lee como sin terminos: el Tema 07 los elige solo.
     *
     * @param mapper para leer el JSON
     * @param json   los terminos guardados, o {@code null}
     * @return los terminos, en el orden en que los dejo el profesor
     */
    public static List<KeyTermDto> keyTerms(final JsonMapper mapper, final String json) {
        final JsonNode node = OpenAnswerTexts.read(mapper, json);
        if (!node.isArray()) {
            return List.of();
        }
        return node.valueStream()
                .filter(term -> isText(OpenAnswerTexts.text(term.path(TERM))))
                .map(term -> new KeyTermDto(OpenAnswerTexts.text(term.path(TERM)), term.path(SYNONYMS).valueStream()
                        .map(OpenAnswerTexts::text)
                        .filter(TeacherCorrectorInputs::isText)
                        .toList()))
                .toList();
    }

    private static boolean isText(final String text) {
        return text != null && !text.isBlank();
    }

    /**
     * Escribe los terminos para guardarlos: recortados, sin sinonimos vacios ni repetidos. Una lista vacia se guarda
     * como {@code null}, que deja que el Tema 07 los elija solo.
     *
     * @param mapper para escribir el JSON
     * @param terms  los terminos del profesor
     * @return el JSON, o {@code null} sin terminos
     */
    public static String keyTermsJson(final JsonMapper mapper, final List<KeyTermDto> terms) {
        final List<KeyTermDto> clean = terms == null ? List.of() : terms.stream()
                .map(KeyTermDto::normalized)
                .filter(term -> !term.term().isEmpty())
                .toList();
        return clean.isEmpty() ? null : mapper.writeValueAsString(clean);
    }
}
