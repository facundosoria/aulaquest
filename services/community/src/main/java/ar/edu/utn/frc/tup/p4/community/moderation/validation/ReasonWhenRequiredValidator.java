package ar.edu.utn.frc.tup.p4.community.moderation.validation;

import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Rejects a blank reason only for the actions that require one, and reports it
 * on the {@code reason} field so the front shows it under the text box.
 */
// Bean Validation can use the implicit constructor; no instance setup is needed.
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class ReasonWhenRequiredValidator
        implements ConstraintValidator<ReasonWhenRequired, ModerationActionRequest> {

    /**
     * Checks the reason against the action of the request.
     *
     * @param request request to validate
     * @param context context in which the constraint is evaluated
     * @return true when the action needs no reason or one was written
     */
    @Override
    public boolean isValid(final ModerationActionRequest request, final ConstraintValidatorContext context) {
        if (request == null || request.action() == null || !request.action().requiresReason()) {
            return true;
        }
        if (request.reason() != null && !request.reason().isBlank()) {
            return true;
        }
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                .addPropertyNode("reason")
                .addConstraintViolation();
        return false;
    }
}
