package ar.edu.utn.frc.tup.p4.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Validates {@link WholeCoins}: the amount, without its trailing zeros, has
 * no decimals and fits in the allowed integer digits.
 */
@NoArgsConstructor
public class WholeCoinsValidator implements ConstraintValidator<WholeCoins, BigDecimal> {

    /**
     * Maximum integer digits, read from the annotation.
     */
    private int maxIntegerDigits;

    /**
     * {@inheritDoc}
     */
    @Override
    public void initialize(WholeCoins annotation) {
        this.maxIntegerDigits = annotation.integer();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isValid(BigDecimal value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() <= 0 && stripped.precision() - stripped.scale() <= maxIntegerDigits;
    }
}
