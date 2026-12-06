package ar.edu.utn.frc.tup.p4.challenges.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Activation of the practical publication revision gate. Disabled by default: publication keeps
 * its legacy behavior until Tema 05 agrees the freeze contract. When enabled, publication fails
 * closed unless a confirmed freeze matches the draft.
 * @param enabled whether the gate applies
 */
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.challenge.publication-revision")
public record PublicationRevisionProperties(boolean enabled) {
}
