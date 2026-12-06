package ar.edu.utn.frc.tup.p4.services;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * HU91 (#10479): corre el pedido de sugerencias al Tema 07 cada
 * {@code app.correction.suggestion.sweep-delay}, y en la misma vuelta los re-analisis que pidieron los profesores.
 * Apagado en los tests, que lo llaman a mano.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.correction.suggestion.sweep-enabled", havingValue = "true")
public class CorrectionSuggestionScheduler {

    /** Quien pide y guarda las sugerencias. */
    private final CorrectionSuggestionService suggestions;

    /** Quien pide y guarda los re-analisis. */
    private final SuggestionReanalysisSweep reanalyses;

    /**
     * Una vuelta del barrido.
     */
    @Scheduled(fixedDelayString = "${app.correction.suggestion.sweep-delay}")
    public void run() {
        suggestions.requestAwaiting();
        reanalyses.requestAwaiting();
    }
}
