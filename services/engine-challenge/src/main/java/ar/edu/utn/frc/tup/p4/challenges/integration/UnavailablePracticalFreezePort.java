package ar.edu.utn.frc.tup.p4.challenges.integration;

import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

/**
 * Fail-closed stand-in used while the publication revision gate is disabled (the default). It sends
 * nothing and never confirms, so no publication can succeed through it.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
@ConditionalOnProperty(prefix = "app.challenge.publication-revision", name = "enabled", havingValue = "false",
        matchIfMissing = true)
public final class UnavailablePracticalFreezePort implements PracticalFreezePort {

    @Override
    public FreezeAnswer freeze(FreezeRequest request) {
        return FreezeAnswer.unavailable("The practical freeze exchange is not wired");
    }
}
