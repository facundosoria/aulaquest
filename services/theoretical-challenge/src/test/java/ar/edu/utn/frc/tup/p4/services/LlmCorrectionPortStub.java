package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * HU91 (#8455): el Tema 07 de mentira para los tests que no prueban el cliente HTTP.
 *
 * <p>Responde lo que el test le diga y guarda cada pedido, para poder mirar que se mando, con que
 * organization, cohort and idempotency key. By default it suggests "correct" with {@code FULL_COVERAGE}.</p>
 */
public final class LlmCorrectionPortStub implements LlmCorrectionPort {

    /** Un pedido recibido. */
    public record Call(UUID organizationId, UUID courseCohortId, OpenAnswerCorrectionRequest request,
                       UUID idempotencyKey) {
    }

    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private final AtomicReference<Outcome> next = new AtomicReference<>(suggested(true, "FULL_COVERAGE"));
    private final AtomicReference<Runnable> during = new AtomicReference<>(() -> { });

    @Override
    public Outcome suggest(final UUID organizationId, final UUID courseCohortId,
                           final OpenAnswerCorrectionRequest request, final UUID idempotencyKey) {
        calls.add(new Call(organizationId, courseCohortId, request, idempotencyKey));
        during.get().run();
        return next.get();
    }

    /**
     * Lo que va a responder desde ahora.
     *
     * @param outcome el resultado
     */
    public void answer(final Outcome outcome) {
        next.set(outcome);
    }

    /**
     * Algo que pasa mientras el Tema 07 responde, como un profesor que corrige la misma respuesta.
     *
     * @param action lo que corre en cada pedido, antes de responder
     */
    public void whileAnswering(final Runnable action) {
        during.set(action);
    }

    /**
     * Los pedidos recibidos, en orden.
     *
     * @return una copia de los pedidos
     */
    public List<Call> calls() {
        return List.copyOf(calls);
    }

    /** Olvida los pedidos y vuelve a la respuesta por defecto. */
    public void reset() {
        calls.clear();
        next.set(suggested(true, "FULL_COVERAGE"));
        during.set(() -> { });
    }

    /**
     * Una sugerencia como la del camino con IA del Tema 07 (LLM-EP12-H02).
     *
     * @param correct     si es correcta
     * @param reason      el {@code review_reason} del camino con IA
     * @param needsReview {@code false} solo con {@code JUDGED_CONFIDENT}
     * @return el resultado
     */
    public static Outcome judged(final boolean correct, final String reason, final boolean needsReview) {
        return new Suggested(new OpenAnswerCorrectionResponse(correct, needsReview, reason, "AI", "GENERATOR_SOURCE",
                0.5, List.of("pila"), List.of("lifo", "tope"), false, "open-answer-ai-v1",
                null, null, null, null, null, null, null, null, null));
    }

    /**
     * Una sugerencia como la del camino sin IA del Tema 07.
     *
     * @param correct si es correcta
     * @param reason  el {@code review_reason}
     * @return el resultado
     */
    public static Outcome suggested(final boolean correct, final String reason) {
        return new Suggested(new OpenAnswerCorrectionResponse(correct, true, reason, "NO_AI", "GENERATOR_SOURCE",
                correct ? 0.8 : 0.1, List.of("pila", "lifo"), List.of("tope"), false, "open-answer-no-ai-v1",
                null, null, null, null, null, null, null, null, null));
    }

    /**
     * Cambio D21 (2026-11-08) - Una cobertura parcial del camino sin IA, con la cobertura que se quiera.
     *
     * @param coverage la cobertura de 0 a 1
     * @return el resultado
     */
    public static Outcome partial(final double coverage) {
        return new Suggested(new OpenAnswerCorrectionResponse(false, true, "PARTIAL_COVERAGE", "NO_AI",
                "GENERATOR_SOURCE", coverage, List.of("pila"), List.of("lifo", "tope"), false, "open-answer-no-ai-v1",
                null, null, null, null, null, null, null, null, null));
    }

    /**
     * Respaldo lexico - La IA fallo ({@code ai_outcome: UNAVAILABLE}) pero la respuesta trae el resultado de
     * terminos clave del camino sin IA.
     *
     * @param correct si el resultado sin IA dice que es correcta
     * @param reason  el {@code review_reason} del camino sin IA
     * @return el resultado
     */
    public static Outcome aiUnavailable(final boolean correct, final String reason) {
        return new AiUnavailable(new OpenAnswerCorrectionResponse(correct, true, reason, "NO_AI", "GENERATOR_SOURCE",
                correct ? 0.8 : 0.1, List.of("pila", "lifo"), List.of("tope"), false, "open-answer-no-ai-v1",
                "UNAVAILABLE", null, null, null, null, null, null, null, null));
    }

    /**
     * D19 - Una sugerencia del camino con IA por rubrica del docente que corrigio ({@code ai_outcome = APPLIED}),
     * con su puntaje y su fundamento para el profesor.
     *
     * @param correct       si sugiere correcta
     * @param reason        el {@code review_reason} ({@code RUBRIC_MET}/{@code RUBRIC_NOT_MET})
     * @param score         el puntaje sugerido de 0 a 1
     * @param justification el fundamento para el profesor
     * @return el resultado
     */
    public static Outcome applied(final boolean correct, final String reason, final Double score,
                                  final String justification) {
        return new Suggested(new OpenAnswerCorrectionResponse(correct, true, reason, "AI", "RUBRIC",
                null, List.of(), List.of(), false, "open-answer-ai-v2",
                "APPLIED", score, justification, "prompt-r1", "modelo-r1", null, null, null, null));
    }

    /**
     * D24 - Una sugerencia del camino con IA sobre una rubrica con criterios: suma el desglose por criterio.
     *
     * @param score  el total ponderado, de 0 a 1
     * @param scores el desglose, en el orden del pedido
     * @return el resultado
     */
    public static Outcome appliedWithCriteria(final Double score,
                                              final List<OpenAnswerCorrectionResponse.CriterionScore> scores) {
        return new Suggested(new OpenAnswerCorrectionResponse(true, true, "RUBRIC_MET", "AI", "RUBRIC",
                null, List.of(), List.of(), false, "open-answer-ai-v3",
                "APPLIED", score, "Cumple casi todo", "open-answer-rubric-v2", "modelo-r1", scores, null, null, null));
    }

    /**
     * D19 - Una sugerencia del camino con IA que no correspondia aplicar ({@code ai_outcome = NOT_APPLIED}): se
     * guarda y la confirma el profesor, sin puntaje ni fundamento de la IA.
     *
     * @param correct si sugiere correcta
     * @param reason  el {@code review_reason}
     * @return el resultado
     */
    public static Outcome notApplied(final boolean correct, final String reason) {
        return new Suggested(new OpenAnswerCorrectionResponse(correct, true, reason, "NO_AI", "RUBRIC",
                null, List.of(), List.of(), false, "open-answer-ai-v2",
                "NOT_APPLIED", null, null, null, null, null, null, null, null));
    }
}
