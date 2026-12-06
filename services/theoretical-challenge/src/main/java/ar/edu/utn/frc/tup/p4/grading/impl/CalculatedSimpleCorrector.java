package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import org.springframework.stereotype.Component;

/**
 * Corrige calculada simple (HU38, #3098): se corrige igual que la calculada; lo simple
 * es el alta, no la correccion.
 */
@Component
public final class CalculatedSimpleCorrector extends FreeCalculatedCorrector {

    /**
     * Crea el corrector.
     *
     * @param numericCorrector el corrector de numerica, que aplica el margen (HU37)
     * @param formulaEvaluator el motor de formulas
     */
    public CalculatedSimpleCorrector(final NumericCorrector numericCorrector, final FormulaEvaluator formulaEvaluator) {
        super(numericCorrector, formulaEvaluator);
    }

    @Override
    public ItemType supportedType() {
        return ItemType.CALCULATED_SIMPLE;
    }
}
