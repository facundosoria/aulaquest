package ar.edu.utn.frc.tup.p4.composition.application;

/**
 * Deployment settings of one web stack, read from {@code app.fullstack.stacks.<id>}. Every member is optional:
 * a stack with nothing configured is simply not available.
 *
 * @param enabled whether this deployment opted in to the stack; never inferred from another setting
 * @param gradingProfileId Sandbox grading profile id the deployment confirms for the stack
 * @param templateRepository {@code owner/name} slug or URL of the template repository
 * @param templateCommitSha full 40-character commit SHA of the template
 */
@SuppressWarnings("PMD.CommentSize")
public record WebStackSettings(boolean enabled, String gradingProfileId, String templateRepository,
        String templateCommitSha) {

    /** Settings of a stack the deployment did not configure. */
    public static final WebStackSettings NONE = new WebStackSettings(false, null, null, null);
}
