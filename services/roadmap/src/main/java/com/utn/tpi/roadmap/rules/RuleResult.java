package com.utn.tpi.roadmap.rules;

/**
 * Resultado de evaluar una regla para un alumno.
 * @param satisfied true si el alumno cumple la regla
 * @param gap lo que falta; nulo si se cumple
 */
public record RuleResult(boolean satisfied, RuleGap gap) {

    /** Resultado de una regla cumplida. */
    public static final RuleResult MET = new RuleResult(true, null);

    /**
     * Resultado de una regla no cumplida.
     * @param gap lo que falta
     * @return el resultado
     */
    public static RuleResult unmet(RuleGap gap) {
        return new RuleResult(false, gap);
    }
}
