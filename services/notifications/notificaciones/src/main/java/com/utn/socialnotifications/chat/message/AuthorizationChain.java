package com.utn.socialnotifications.chat.message;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Deny by default: every registered rule must pass, and an empty chain refuses everything.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class AuthorizationChain {

    /** Rules in evaluation order. */
    private final List<AuthorizationRule> rules;

    /**
     * Creates the chain.
     *
     * @param orderedRules rules in evaluation order.
     */
    public AuthorizationChain(final List<AuthorizationRule> orderedRules) {
        this.rules = List.copyOf(orderedRules);
    }

    /**
     * Requires every rule to pass.
     *
     * @param context sender and room.
     * @throws SendDeniedException when a rule refuses, or when no rule is registered.
     */
    public void require(final SendContext context) {
        if (rules.isEmpty()) {
            throw new SendDeniedException(DenialReason.NO_RULES);
        }
        for (AuthorizationRule rule : rules) {
            Optional<DenialReason> refusal = rule.check(context);
            if (refusal.isPresent()) {
                throw new SendDeniedException(refusal.get());
            }
        }
    }
}
