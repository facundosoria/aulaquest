package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

import java.util.List;

/**
 * One rule of the static validation. It is the extension point of the validator: a rule is a Spring bean, receives
 * the immutable {@link ValidationContext} and answers findings, with no state shared with other rules. Later work,
 * such as the validation of a composition of components, plugs in as more rules with their own code prefix.
 *
 * <p>A rule must never execute anything of the repository and never put file content in a finding.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TemplateValidationRule {

    /**
     * Stable code of the rule, the prefix of its findings, for example {@code INV-003}.
     * @return the code
     */
    String code();

    /**
     * Tells when the rule runs: rules that only read the inventory run first, then the content of the files read is
     * made available, and the rules that decide structure and support run last.
     * @return the stage
     */
    Stage stage();

    /**
     * Evaluates the rule.
     * @param context the immutable context
     * @return its findings, empty when the template satisfies it
     */
    List<TemplateDiagnostic> evaluate(ValidationContext context);

    /**
     * Order in which the rules run.
     */
    enum Stage {

        /** Reads only the inventory: paths, modes and sizes. */
        INVENTORY,

        /** Reads the bytes of the few files the validation fetched. */
        CONTENT,

        /** Decides structure and support from inventory and content together. */
        STRUCTURE
    }
}
