package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.FormulaEvaluator;
import org.springframework.stereotype.Component;

/** Corrige calculada (HU38, #3098): respuesta libre con margen de error. */
@Component
public final class CalculatedCorrector extends FreeCalculatedCorrector {

    /**
     * Crea el corrector.
     *
     * @param numericCorrector el corrector de numerica, que aplica el margen (HU37)
     * @param formulaEvaluator el motor de formulas
     */
    public CalculatedCorrector(final NumericCorrector numericCorrector, final FormulaEvaluator formulaEvaluator) {
        super(numericCorrector, formulaEvaluator);
    }

    @Override
    public ItemType supportedType() {
        return ItemType.CALCULATED;
    }
}
